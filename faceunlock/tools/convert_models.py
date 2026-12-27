#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Write the face models in the small format that jni/net.cpp reads.

    pip install onnx numpy
    python3 convert_models.py <folder with the ONNX files> ../assets

Every batch normalization goes into the convolution before it. The weights of the 1x1 convolutions and of the fully
connected layers are stored on 8 bits, with one scale per output channel, except in the small detection model.
"""
import hashlib
import struct
import sys
from pathlib import Path

import numpy as np
import onnx
from onnx import numpy_helper

# output, source file, SHA-256, outputs to keep, 8 bit weights
MODELS = [
    ("detect.bin", "face_detection_yunet_2023mar.onnx",
     "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4",
     [f"{n}_{s}" for s in (8, 16, 32) for n in ("cls", "obj", "bbox", "kps")], False),
    ("recognize.bin", "face_recognition_sface_2021dec.onnx",
     "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79", ["fc1"], True),
    ("live27.bin", "MiniFASNetV2.onnx", "b32929adc2d9c34b9486f8c4c7bc97c1b69bc0ea9befefc380e4faae4e463907", ["output"], True),
    ("live40.bin", "MiniFASNetV1SE.onnx", "ebab7f90c7833fbccd46d3a555410e78d969db5438e169b6524be444862b3676", ["output"], True),
]
CONV1, CONVDW, CONV, POOL, UP, ADD, GAP, MULC, FC, SIGMOID, SCALE = range(1, 12)
NONE, RELU, PRELU = range(3)


def convert(source, wanted, quantize):
    graph = onnx.load(source).graph
    const = {i.name: numpy_helper.to_array(i).astype(np.float32) for i in graph.initializer}
    for node in graph.node:
        if node.op_type == "Constant":
            const[node.output[0]] = numpy_helper.to_array(node.attribute[0].t)
    uses = {}
    for node in graph.node:
        for name in node.input:
            uses[name] = uses.get(name, 0) + 1
    real_input = [i.name for i in graph.input if i.name not in const][0]
    alias = {}       # tensors that only change shape
    ops = []         # dictionaries
    made_by = {}     # tensor name -> operation that writes it
    shape = {}       # tensor name -> True when it is still a picture (needed by Flatten)
    pending = None

    def name_of(tensor):
        while tensor in alias:
            tensor = alias[tensor]
        return tensor

    def add(kind, inputs, output, **more):
        op = dict(kind=kind, inputs=[name_of(i) for i in inputs], output=output, cin=0, cout=0, k=1, s=1, p=0,
                  act=NONE, w=None, b=None, slope=None)
        op.update(more)
        ops.append(op)
        made_by[output] = op

    def rename(op, new):
        del made_by[op["output"]]
        op["output"] = new
        made_by[new] = op

    for node in graph.node:
        kind, ins, out = node.op_type, list(node.input), node.output[0]
        attr = {a.name: onnx.helper.get_attribute_value(a) for a in node.attribute}
        if kind == "Constant":
            continue
        if kind == "Sub":
            pending = float(const[ins[1]].item())
            alias[out] = ins[0]
        elif kind == "Mul" and ins[1] in const:
            a = float(const[ins[1]].item())
            add(SCALE, [ins[0]], out, cin=3, cout=3, w=np.full(3, a, np.float32),
                b=np.full(3, -pending * a, np.float32))
        elif kind == "Conv":
            w = const[ins[1]]
            b = const[ins[2]] if len(ins) > 2 else np.zeros(w.shape[0], np.float32)
            k, s, p = attr["kernel_shape"][0], attr["strides"][0], attr.get("pads", [0])[0]
            assert len(set(attr["kernel_shape"])) == 1 and len(set(attr["strides"])) == 1
            assert len(set(attr.get("pads", [0]))) == 1 and set(attr.get("dilations", [1])) == {1}
            group = attr.get("group", 1)
            if group > 1 or (k > 1 and w.shape[:2] == (1, 1)):
                assert group == w.shape[0] and w.shape[1] == 1
                code, cin = CONVDW, w.shape[0]
            else:
                code, cin = (CONV1 if k == 1 else CONV), w.shape[1]
            add(code, [ins[0]], out, cin=cin, cout=w.shape[0], k=k, s=s, p=p, w=w.copy(), b=b.copy())
        elif kind == "BatchNormalization":
            gamma, beta, mean, var = (const[i] for i in ins[1:5])
            a = gamma / np.sqrt(var + attr["epsilon"])
            c = beta - mean * a
            op = made_by.get(name_of(ins[0]))
            if op and op["kind"] in (CONV1, CONVDW, CONV, FC) and op["act"] == NONE and uses[ins[0]] == 1:
                op["w"] = op["w"] * a.reshape((-1,) + (1,) * (op["w"].ndim - 1))
                op["b"] = op["b"] * a + c
                rename(op, out)
            else:
                add(SCALE, [ins[0]], out, cin=len(a), cout=len(a), w=a, b=c)
        elif kind in ("Relu", "PRelu"):
            op = made_by[name_of(ins[0])]
            assert op["act"] == NONE and uses[ins[0]] == 1
            op["act"] = RELU if kind == "Relu" else PRELU
            if kind == "PRelu":
                op["slope"] = const[ins[1]].reshape(-1)
            rename(op, out)
        elif kind == "MaxPool":
            assert attr["kernel_shape"] == [2, 2] and attr["strides"] == [2, 2]
            add(POOL, [ins[0]], out)
        elif kind == "Resize":
            assert list(const[ins[2]]) == [1, 1, 2, 2] and attr["mode"] == b"nearest"
            add(UP, [ins[0]], out)
        elif kind == "Add":
            add(ADD, ins, out)
        elif kind == "Mul":
            add(MULC, ins, out)
        elif kind == "GlobalAveragePool":
            add(GAP, ins, out)
        elif kind == "Sigmoid":
            add(SIGMOID, ins, out)
        elif kind in ("Gemm", "MatMul"):
            w = const[ins[1]]
            if kind == "MatMul" or not attr.get("transB", 0):
                w = w.T
            b = const[ins[2]] if len(ins) > 2 else np.zeros(w.shape[0], np.float32)
            before = made_by[name_of(ins[0])]
            side = {(1024, 50176): 49}.get((before["cout"], w.shape[1]), w.shape[1] // before["cout"])
            assert before["cout"] * side == w.shape[1]
            # The engine stores the channels by groups of four: same order for the weights
            c4 = w.reshape(w.shape[0], before["cout"] // 4, 4, side).transpose(0, 1, 3, 2)
            add(FC, [ins[0]], out, cin=w.shape[1], cout=w.shape[0], w=c4.reshape(w.shape[0], -1), b=b.copy())
        elif kind in ("Dropout", "Flatten", "Reshape", "Transpose"):
            alias[out] = ins[0]     # a Transpose to N x H x W x C only appears before the decoding of YuNet
        else:
            raise SystemExit(f"unknown operation {kind}")

    ids = {real_input: 0}
    data = bytearray()
    for op in ops:
        ids.setdefault(op["output"], len(ids))
    for op in ops:
        i = [ids[n] for n in op["inputs"]] + [-1]
        eight = quantize and op["kind"] in (CONV1, FC)
        data += struct.pack("<11i", op["kind"], i[0], i[1], ids[op["output"]], op["cin"], op["cout"], op["k"],
                            op["s"], op["p"], op["act"], int(eight))
        if op["w"] is None:
            continue
        w = np.ascontiguousarray(op["w"], np.float32)
        if eight:
            rows = w.reshape(op["cout"], -1)
            scale = np.maximum(np.abs(rows).max(axis=1) / 127, 1e-12).astype(np.float32)
            data += scale.tobytes()
            data += np.clip(np.rint(rows / scale[:, None]), -127, 127).astype(np.int8).tobytes()
            data += b"\0" * (-len(data) % 4)
        else:
            data += w.tobytes()
        data += np.ascontiguousarray(op["b"], np.float32).tobytes()
        if op["act"] == PRELU:
            slope = np.broadcast_to(op["slope"], (op["cout"],))
            data += np.ascontiguousarray(slope, np.float32).tobytes()
    outputs = [ids[name_of(n)] for n in wanted]
    head = struct.pack("<4s3i", b"XFN1", len(ids), len(ops), len(outputs)) + struct.pack(f"<{len(outputs)}i", *outputs)
    return head + bytes(data), len(ops)


def main():
    source, target = Path(sys.argv[1]), Path(sys.argv[2])
    for name, file, digest, wanted, quantize in MODELS:
        found = hashlib.sha256((source / file).read_bytes()).hexdigest()
        if found != digest:
            raise SystemExit(f"{file}: unexpected SHA-256 {found}")
        data, count = convert(str(source / file), wanted, quantize)
        (target / name).write_bytes(data)
        print(f"{name}: {count} operations, {len(data)} bytes")


if __name__ == "__main__":
    main()
