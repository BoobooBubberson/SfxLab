#!/usr/bin/env python3
"""flash.py video.mp4 [start seconds] : the most flashes in any second, after WCAG 2.3.1 (no more than 3).
A flash is a pair of opposing swings of 10% relative luminance, darker side under 0.8, over a quarter of a 10-degree field;
measured on a 16x9 grid as the share of the picture swinging together, saturated red counted as well."""
import subprocess, sys
import numpy as np
W, H, R = 64, 36, 30
raw = subprocess.run(["ffmpeg", "-v", "error", "-i", sys.argv[1], "-vf", f"fps={R},scale={W}:{H}:flags=area", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True, check=True).stdout
v = np.frombuffer(raw, np.uint8).reshape(-1, H * W, 3) / 255.
lin = np.where(v <= .04045, v / 12.92, ((v + .055) / 1.055) ** 2.4)
sig = {"luminance": (lin @ [.2126, .7152, .0722], .1), "red": (np.maximum(0, lin[..., 0] - lin[..., 1] - lin[..., 2]) * (lin[..., 0] / (lin.sum(-1) + 1e-6) >= .8), 20 / 320)}
t0 = float(sys.argv[2]) if len(sys.argv) > 2 else 0
for name, (y, th) in sig.items():
    n, m = y.shape; ext = y[0].copy(); d = np.zeros(m); sw = np.zeros((n, m), bool)
    for i in range(1, n):
        up, dn = y[i] - ext >= th, ext - y[i] >= th
        dark = np.minimum(y[i], ext) < .8
        new = ((up & (d <= 0)) | (dn & (d >= 0))) & dark
        sw[i] = new; d = np.where(up, 1, np.where(dn, -1, d))
        ext = np.where(up | dn, y[i], np.where(d > 0, np.maximum(ext, y[i]), np.where(d < 0, np.minimum(ext, y[i]), ext)))
    c = np.cumsum(np.vstack([np.zeros((1, m)), sw]), 0); a, b = c[:-R] if n > R else c[:1], c[R:] if n > R else c[-1:]
    fl = np.sort((b - a) / 2, 1)[:, int(m * .75)]                 # reached by a quarter of the picture
    i = int(fl.argmax()); print(f"{sys.argv[1].split('/')[-1]} {name}: worst second {fl[i]:.1f} flashes at {t0 + i / R:.1f}s; seconds over 3: {(fl > 3).sum() / R:.1f}")
