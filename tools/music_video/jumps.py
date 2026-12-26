#!/usr/bin/env python3
"""jumps.py video.mp4 [start] : the moments the picture changes far more in one frame than around it. Expect the cuts and the big hits."""
import subprocess, sys
import numpy as np
W, H = 64, 36
v = np.frombuffer(subprocess.run(["ffmpeg", "-v", "error", "-i", sys.argv[1], "-vf", f"scale={W}:{H}:flags=area", "-f", "rawvideo", "-pix_fmt", "gray", "-"], capture_output=True, check=True).stdout, np.uint8).reshape(-1, W * H).astype(float)
d = np.abs(np.diff(v, axis=0)).mean(1); t0 = float(sys.argv[2]) if len(sys.argv) > 2 else 0
med = np.array([np.median(d[max(0, i - 15):i + 16]) for i in range(len(d))])
print("jumps:", " ".join(f"{t0 + (i + 1) / 60:.2f}s({d[i]:.0f})" for i in np.where((d > 7) & (d > 5 * med))[0]) or "none")
