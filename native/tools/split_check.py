"""Checks that encoder+decoder from split_main give the same audio as the full
voice model (noise scales 0 so the run is deterministic).
usage: python split_check.py model.onnx enc.onnx dec.onnx"""
import sys, time
import numpy as np
import onnxruntime as ort

full, enc, dec = sys.argv[1:4]
so = ort.SessionOptions(); so.log_severity_level = 3
f = ort.InferenceSession(full, so); e = ort.InferenceSession(enc, so); d = ort.InferenceSession(dec, so)
print("enc in", [i.name for i in e.get_inputs()], "out", [(o.name, o.type, o.shape) for o in e.get_outputs()])
print("dec in", [(i.name, i.type, i.shape) for i in d.get_inputs()], "out", [o.name for o in d.get_outputs()])
ids = np.array([[1, 0, 20, 0, 31, 0, 14, 0, 25, 0, 3, 0, 40, 0, 18, 0, 59, 0, 22, 0, 2]], dtype=np.int64)
feeds = {"input": ids, "input_lengths": np.array([ids.shape[1]], dtype=np.int64),
         "scales": np.array([0.0, 1.0, 0.0], dtype=np.float32)}
names = {i.name for i in f.get_inputs()}
if "sid" in names:
    feeds["sid"] = np.array([0], dtype=np.int64)
a = f.run(None, feeds)[0].reshape(-1)
efeeds = {k: v for k, v in feeds.items() if k in {i.name for i in e.get_inputs()}}
z = e.run(None, efeeds)[0]
dfeeds = {"z": z}
if "sid" in {i.name for i in d.get_inputs()}:
    dfeeds["sid"] = feeds["sid"]
b = d.run(None, dfeeds)[0].reshape(-1)
print("z", z.shape, z.dtype, "samples", a.size, b.size, "max abs diff", float(np.max(np.abs(a - b))) if a.size == b.size else "size mismatch")
