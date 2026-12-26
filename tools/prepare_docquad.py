"""Convert the pinned DocQuadNet ORT export to LiteRT without changing FP32 weights."""

import argparse
import hashlib
from pathlib import Path

import numpy as np
import onnxruntime as ort
from ai_edge_litert import schema_py_generated as fb
from ai_edge_litert.interpreter import Interpreter
from litert_graph import Graph, table
from onnxruntime.tools.ort_format_model.ort_flatbuffers_py.fbs.InferenceSession import (
    InferenceSession,
)

SOURCE = "f0f2f52d7d79ff02d346c8f9d0c9e903407366aeea1747cdcff160c401e3e72a"
OUTPUT = (
    Path(__file__).resolve().parents[1]
    / "engine/src/main/assets/docquad/docquadnet256.tflite"
)


def convert(data):
    graph = InferenceSession.GetRootAs(data, 0).Model().Graph()
    constants = {}
    for i in range(graph.InitializersLength()):
        t = graph.Initializers(i)
        dtype = {1: np.float32, 7: np.int64}[t.DataType()]
        constants[t.Name()] = t.RawDataAsNumpy().view(dtype).reshape(t.DimsAsNumpy())
    producers = {
        graph.Nodes(i).Outputs(0): graph.Nodes(i) for i in range(graph.NodesLength())
    }
    out = Graph([1, 256, 256, 3], half=False)
    names = {b"input": 0}
    three = out.tensor("three", [1], np.array([3], dtype="<f4"))
    sixth = out.tensor("sixth", [1], np.array([1 / 6], dtype="<f4"))

    def emit(key):
        if key in names:
            return names[key]
        node = producers[key]
        op = node.OpType()
        attrs = {
            node.Attributes(i).Name().decode(): node.Attributes(i)
            for i in range(node.AttributesLength())
        }
        name = key.decode()
        src = emit(node.Inputs(0))
        _, h, w, c = shape = out.tensors[src].shape
        activation = None

        def multiply(a, b, dims):
            return out.op("MUL", [a, b], name, dims, fb.MulOptionsT())

        if op in (b"Conv", b"FusedConv"):
            activation = attrs["activation"].S() if "activation" in attrs else None
            if activation not in (None, b"Relu", b"HardSigmoid"):
                raise ValueError(activation)
            params = {
                k: a.IntsAsNumpy().tolist() for k, a in attrs.items() if a.Type() == 7
            }
            params["group"] = attrs["group"].I()
            idx = out.conv(
                src,
                constants[node.Inputs(1)],
                constants[node.Inputs(2)],
                params,
                name + "_conv",
                fb.ActivationFunctionType.RELU
                if activation == b"Relu"
                else fb.ActivationFunctionType.NONE,
            )
            if node.InputsLength() == 4:
                idx = out.op(
                    "ADD",
                    [idx, emit(node.Inputs(3))],
                    name,
                    out.tensors[idx].shape,
                    fb.AddOptionsT(),
                )
        elif op == b"GlobalAveragePool":
            idx = out.op(
                "AVERAGE_POOL_2D",
                [src],
                name,
                [1, 1, 1, c],
                table(
                    fb.Pool2DOptionsT,
                    padding=fb.Padding.VALID,
                    strideW=1,
                    strideH=1,
                    filterWidth=w,
                    filterHeight=h,
                ),
            )
        elif op == b"Resize":
            if (
                attrs["mode"].S() != b"linear"
                or attrs["coordinate_transformation_mode"].S() != b"half_pixel"
            ):
                raise ValueError("Unexpected interpolation")
            size = constants[node.Inputs(3)][2:].astype("<i4")
            dims = out.tensor(name + "_size", [2], size, fb.TensorType.INT32)
            idx = out.op(
                "RESIZE_BILINEAR",
                [src, dims],
                name,
                [1, *size.tolist(), c],
                table(fb.ResizeBilinearOptionsT, halfPixelCenters=True),
                version=3,
            )
        elif op == b"Mul":
            other = emit(node.Inputs(1))
            idx = multiply(
                src, other, list(np.broadcast_shapes(shape, out.tensors[other].shape))
            )
        elif op == b"HardSigmoid":
            idx = src
            activation = op
        else:
            raise ValueError(op)
        if activation == b"HardSigmoid":
            dims = out.tensors[idx].shape
            tmp = out.op(
                "ADD",
                [idx, three],
                name + "_clip",
                dims,
                table(
                    fb.AddOptionsT,
                    fusedActivationFunction=fb.ActivationFunctionType.RELU6,
                ),
            )
            idx = multiply(tmp, sixth, dims)
        names[key] = idx
        return idx

    maps = emit(b"corner_heatmaps")
    mask = emit(b"mask_logits")
    order = out.tensor(
        "axis", [4], np.array([0, 3, 1, 2], dtype="<i4"), fb.TensorType.INT32
    )
    maps = out.op(
        "TRANSPOSE", [maps, order], "maps", [1, 4, 64, 64], fb.TransposeOptionsT()
    )
    return out.build([maps, mask], "DocQuadNet NHWC")


def prepare(src, target):
    data = src.read_bytes()
    if hashlib.sha256(data).hexdigest() != SOURCE:
        raise ValueError("Incorrect DocQuadNet source")
    model = convert(data)
    lite = Interpreter(model_content=model, num_threads=2)
    lite.allocate_tensors()
    session = ort.InferenceSession(str(src), providers=["CPUExecutionProvider"])
    x = np.random.default_rng(42).random([1, 256, 256, 3], dtype=np.float32)
    lite.set_tensor(lite.get_input_details()[0]["index"], x)
    lite.invoke()
    expected = session.run(None, {"input": x.transpose(0, 3, 1, 2)})
    for info, tensor in zip(lite.get_output_details(), expected, strict=True):
        actual = lite.get_tensor(info["index"]).reshape(tensor.shape)
        print(info["name"], "max error", np.abs(actual - tensor).max())
        np.testing.assert_allclose(actual, tensor, atol=0.001, rtol=0.0001)
    target.write_bytes(model)
    print(target.name, len(model), hashlib.sha256(model).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("--out", type=Path, default=OUTPUT)
    args = parser.parse_args()
    prepare(args.source, args.out)
