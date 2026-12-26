"""Convert the three pinned ArbDR ONNX files to native NHWC LiteRT graphs.

Python 3.13, onnx==1.19.1, onnxruntime==1.23.2, numpy==2.3.5,
ai-edge-litert==2.5.0, flatbuffers==26.12.11. See docs/architecture.md.
"""

import argparse
import hashlib
from collections import Counter
from pathlib import Path
from tempfile import TemporaryDirectory

import numpy as np
import onnx
import onnxruntime as ort
from ai_edge_litert import schema_py_generated as fb
from ai_edge_litert.interpreter import Interpreter
from litert_graph import Graph, table

SOURCE = {
    "lnet": "9f18453c365465f45572d9506d551d1c5bedc0ff33731e8d0693be59ac647e18",
    "cnet": "1554c78b77d255fa2e1f2906b295f92fc4d98667ea927240ca143730398721ec",
    "fnet": "dfcec19e898859628c2eaea59cc6b4d8854f5038ee599a78de869851c2103cdd",
}
OUTPUT = Path(__file__).resolve().parents[1] / "engine/src/main/assets/arbdr"
INPUT = [1, 712, 488, 3]


def convert(graph):
    out = Graph(INPUT)
    const = {i.name: onnx.numpy_helper.to_array(i) for i in graph.initializer}
    refs = Counter(x for n in graph.node for x in n.input)
    relus = {n.input[0]: n.output[0] for n in graph.node if n.op_type == "Relu"}
    names = {"image": 0}
    for node in graph.node:
        op = node.op_type
        attrs = {a.name: onnx.helper.get_attribute_value(a) for a in node.attribute}
        src = names[node.input[0]]
        _, h, w, _ = shape = out.tensors[src].shape
        name = node.output[0]
        fused = op in ("Conv", "Add") and name in relus and refs[name] == 1
        activation = (
            fb.ActivationFunctionType.RELU if fused else fb.ActivationFunctionType.NONE
        )
        if op == "Conv":
            idx = out.conv(
                src, const[node.input[1]], const[node.input[2]], attrs, name, activation
            )
        elif op == "Add":
            other = names[node.input[1]]
            if out.tensors[other].shape != shape:
                raise ValueError("Mismatched residual connection")
            idx = out.op(
                "ADD",
                [src, other],
                name,
                shape,
                table(fb.AddOptionsT, fusedActivationFunction=activation),
            )
        elif op == "Relu":
            idx = names[name] if name in names else out.op("RELU", [src], name, shape)
        elif op == "Pad":
            if (
                attrs["mode"] != b"reflect"
                or const[node.input[1]].tolist() != [0, 0, 2, 2] * 2
            ):
                raise ValueError("Unexpected pad")
            idx = out.pad(src, 2, mirror=True)
        elif op == "PRelu":
            alpha = float(const[node.input[1]].item())
            idx = out.op(
                "LEAKY_RELU",
                [src],
                name,
                shape,
                table(fb.LeakyReluOptionsT, alpha=alpha),
            )
        elif op == "Concat" and attrs["axis"] == 1:
            inputs = [names[x] for x in node.input]
            channels = sum(out.tensors[x].shape[3] for x in inputs)
            idx = out.op(
                "CONCATENATION",
                inputs,
                name,
                [1, h, w, channels],
                table(fb.ConcatenationOptionsT, axis=3),
            )
        else:
            raise ValueError(op)
        names[name] = idx
        if fused:
            names[relus[name]] = idx
    return out.build([names["grid2d"]], "ArbDR NHWC")


def prepare(source, target, scratch):
    options = ort.SessionOptions()
    options.optimized_model_filepath = str(scratch / "folded.onnx")
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    reference = ort.InferenceSession(
        str(source), options, providers=["CPUExecutionProvider"]
    )
    data = convert(onnx.load(options.optimized_model_filepath).graph)
    lite = Interpreter(model_content=data, num_threads=3)
    lite.allocate_tensors()
    image = np.random.default_rng(42).random(INPUT, dtype=np.float32)
    expected = reference.run(["grid2d"], {"image": image.transpose(0, 3, 1, 2)})[0]
    lite.set_tensor(lite.get_input_details()[0]["index"], image)
    lite.invoke()
    actual = lite.get_tensor(lite.get_output_details()[0]["index"])
    error = np.abs(actual - expected.transpose(0, 2, 3, 1)).max()
    print(target.name, len(data), hashlib.sha256(data).hexdigest(), "max error", error)
    if not error < 0.005:
        raise ValueError("LiteRT grid mismatch")
    target.write_bytes(data)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "source", type=Path, help="Directory with upstream arbdr_*.onnx"
    )
    parser.add_argument("--out", type=Path, default=OUTPUT)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory() as work:
        for stage, digest in SOURCE.items():
            src = args.source / f"arbdr_{stage}.onnx"
            if hashlib.sha256(src.read_bytes()).hexdigest() != digest:
                raise ValueError(f"Incorrect source {src}")
            prepare(src, args.out / f"arbdr_{stage}.tflite", Path(work))
