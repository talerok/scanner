"""Pack FSENet SD7K for Scanner. Run with onnx==1.19.1, onnxruntime==1.23.2, numpy==2.3.5."""
import argparse
import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper
import onnxruntime as ort

SOURCE_SHA256 = "8c09b9320a0fb3c53806cdf9cb8410b3706c77caed81f4ec1cb0bf2cbd14b049"
OUTPUT = Path(__file__).resolve().parents[1] / "engine/src/main/assets/fsenet/sd7k.onnx"


def fix_dimensions(source: Path, folder: Path):
    model = onnx.load(source)
    for tensor in [model.graph.input[0], model.graph.output[0]]:
        for dim, size in zip(tensor.type.tensor_type.shape.dim, (1, 3, 256, 256)):
            dim.dim_value = size
    fixed = folder / "fixed.onnx"
    onnx.save(model, fixed)
    # Fold constant shape arithmetic without emitting CPU-specific operators.
    optimized = folder / "optimized.onnx"
    options = ort.SessionOptions()
    options.optimized_model_filepath = str(optimized)
    options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    ort.InferenceSession(str(fixed), options, providers=["CPUExecutionProvider"])
    return onnx.load(optimized)


def pack(model):
    # Store large kernels as symmetric int8 per output channel. The Cast/Mul
    # subgraphs are constant, preserving FP32 inference on the mobile CPU.
    graph = model.graph
    unpack = []
    for weight in list(graph.initializer):
        if weight.data_type != TensorProto.FLOAT or len(weight.dims) < 2:
            continue
        data = numpy_helper.to_array(weight)
        if data.size < 4096:
            continue
        name = weight.name
        scale = np.max(np.abs(data), axis=tuple(range(1, data.ndim)), keepdims=True) / 127
        scale[scale == 0] = 1
        values = np.rint(data / scale).clip(-127, 127).astype(np.int8)
        weight.CopyFrom(numpy_helper.from_array(values, name + "_q"))
        graph.initializer.append(numpy_helper.from_array(scale, name + "_scale"))
        unpack.append(helper.make_node("Cast", [name + "_q"], [name + "_fp"], to=TensorProto.FLOAT))
        unpack.append(helper.make_node("Mul", [name + "_fp", name + "_scale"], [name]))
    original = list(graph.node)
    del graph.node[:]
    graph.node.extend(unpack + original)
    # ORT's internal hash map may expose a different order between platforms.
    ordered = sorted(graph.initializer, key=lambda a: a.name)
    del graph.initializer[:]
    graph.initializer.extend(ordered)
    onnx.checker.check_model(model)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--out", type=Path, default=OUTPUT)
    args = parser.parse_args()
    if hashlib.sha256(args.source.read_bytes()).hexdigest() != SOURCE_SHA256:
        parser.error("Expected docshadow_sd7k.onnx from DocShadow-ONNX-TensorRT v1.0.0")
    with TemporaryDirectory() as tmp:
        model = fix_dimensions(args.source, Path(tmp))
        pack(model)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        onnx.save(model, args.out)
        print(args.out.stat().st_size, hashlib.sha256(args.out.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
