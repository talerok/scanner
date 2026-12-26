"""Small NHWC FlatBuffer writer for the fixed, checksum-pinned Scanner networks."""

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as fb


def table(cls, **fields):
    obj = cls()
    for key, value in fields.items():
        if not hasattr(obj, key):
            raise ValueError(f"{cls.__name__}.{key}")
        setattr(obj, key, value)
    return obj


class Graph:
    def __init__(self, shape, half=True):
        self.half = half
        self.buffers = [fb.BufferT()]
        self.codes = {}
        self.ops = []
        self.tensors = []
        self.tensor("image", shape)

    def tensor(self, name, shape, data=None, dtype=fb.TensorType.FLOAT32):
        buf = 0
        if data is not None:
            buf = len(self.buffers)
            raw = np.ascontiguousarray(data).view(np.uint8).reshape(-1)
            self.buffers.append(table(fb.BufferT, data=raw))
        self.tensors.append(
            table(
                fb.TensorT,
                name=name,
                shape=list(shape),
                type=dtype,
                hasRank=True,
                buffer=buf,
            )
        )
        return len(self.tensors) - 1

    def op(self, op, inputs, name, shape, option=None, version=1):
        output = self.tensor(name, shape)
        code = getattr(fb.BuiltinOperator, op)
        key = (code, version)
        if key not in self.codes:
            self.codes[key] = table(
                fb.OperatorCodeT,
                builtinCode=code,
                version=version,
                deprecatedBuiltinCode=min(code, 127),
            )
        option_type = (
            0
            if option is None
            else getattr(fb.BuiltinOptions, type(option).__name__[:-1])
        )
        self.ops.append(
            table(
                fb.OperatorT,
                opcodeIndex=list(self.codes).index(key),
                inputs=inputs,
                outputs=[output],
                builtinOptionsType=option_type,
                builtinOptions=option,
            )
        )
        return output

    def pad(self, src, pad, mirror=False):
        name = f"pad{len(self.ops)}"
        amounts = np.array([[0, 0], [pad, pad], [pad, pad], [0, 0]], dtype="<i4")
        params = self.tensor(name + "_sizes", [4, 2], amounts, fb.TensorType.INT32)
        _, h, w, c = self.tensors[src].shape
        return self.op(
            "MIRROR_PAD" if mirror else "PAD",
            [src, params],
            name,
            [1, h + 2 * pad, w + 2 * pad, c],
            table(fb.MirrorPadOptionsT, mode=fb.MirrorPadMode.REFLECT)
            if mirror
            else fb.PadOptionsT(),
        )

    def conv(self, src, kernel, bias, attrs, name, activation):
        weights = kernel.transpose(0, 2, 3, 1)  # OIHW -> OHWI
        channels, k, _, _ = weights.shape
        stride = attrs["strides"][0]
        dilation = attrs["dilations"][0]
        pad = attrs["pads"][0]
        _, h, w, c = self.tensors[src].shape
        depthwise = attrs["group"] == c == channels
        if depthwise:
            weights = kernel.transpose(1, 2, 3, 0)
        elif kernel.shape != (channels, c, k, k) or attrs["group"] != 1:
            raise ValueError("Unexpected kernel")
        if (
            attrs["pads"] != [pad] * 4
            or attrs["strides"] != [stride] * 2
            or attrs["dilations"] != [dilation] * 2
        ):
            raise ValueError("Expected symmetric convolution")
        extent = (k - 1) * dilation
        shape = [
            1,
            (h + 2 * pad - extent - 1) // stride + 1,
            (w + 2 * pad - extent - 1) // stride + 1,
            channels,
        ]
        # SAME shifts even-sized strided inputs by one pixel versus ONNX symmetric padding.
        same = pad * 2 == extent and (stride == 1 or (h % stride == w % stride == 1))
        if pad and not same:
            src = self.pad(src, pad)
        if self.half:
            coeff = self.tensor(
                name + "_fp16",
                weights.shape,
                weights.astype("<f2"),
                fb.TensorType.FLOAT16,
            )
            coeff = self.op(
                "DEQUANTIZE",
                [coeff],
                name + "_kernel",
                weights.shape,
                fb.DequantizeOptionsT(),
                version=3,
            )
        else:
            coeff = self.tensor(name + "_kernel", weights.shape, weights.astype("<f4"))
        offset = self.tensor(name + "_bias", bias.shape, bias.astype("<f4"))
        options = table(
            fb.DepthwiseConv2DOptionsT if depthwise else fb.Conv2DOptionsT,
            padding=fb.Padding.SAME if same else fb.Padding.VALID,
            strideH=stride,
            strideW=stride,
            dilationHFactor=dilation,
            dilationWFactor=dilation,
            fusedActivationFunction=activation,
        )
        if depthwise:
            options.depthMultiplier = 1
            return self.op(
                "DEPTHWISE_CONV_2D", [src, coeff, offset], name, shape, options
            )
        return self.op("CONV_2D", [src, coeff, offset], name, shape, options)

    def build(self, outputs, description):
        subgraph = table(
            fb.SubGraphT,
            name="main",
            tensors=self.tensors,
            inputs=[0],
            outputs=outputs,
            operators=self.ops,
        )
        model = table(
            fb.ModelT,
            version=3,
            operatorCodes=list(self.codes.values()),
            buffers=self.buffers,
            subgraphs=[subgraph],
            description=description,
        )
        builder = flatbuffers.Builder(16 * 1024 * 1024)
        builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
        return bytes(builder.Output())
