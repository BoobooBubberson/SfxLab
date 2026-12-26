#!/usr/bin/env python3
"""Draws the video for a song: six worlds in GLSL, cut to its bars, driven by features.py.

    render.py features.npz still OUT.png  T [T ...]       # a contact sheet of moments, in seconds
    render.py features.npz video OUT.mp4  FROM TO [--size 1920x1080] [--fps 60] [--sub 4]   # picture only
"""
import os, subprocess, sys
import numpy as np
import moderngl
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
BAR = 240 / 132
# world, first bar, crossfade into it in seconds (0 = cut)
SCENES = [("water", 1, 0), ("ridges", 23, 2.2), ("strings", 65, 1.4), ("tower", 98, 1.3), ("machine", 134, 0),
          ("water", 157, .5), ("ridges", 165, 1.4), ("water", 173, .3), ("finale", 202, 0), ("hole", 1 + 401.3 / BAR, .3)]
# what carries over from scene to scene, as points in time (seconds), eased between: mood (dusk to blood), the horizon's height on
# screen, the sun's height above it and its radius, the sea's wildness, how far the ridges stand up, their quarter turn, the dive
KEYS = {
    "mood": [(0, 0), (40, .1), (116, .35), (176, .1), (221.8, .45), (223, .6), (241.8, 1), (346, 1), (353, .3), (357, 0), (362, 0), (365.3, .95), (410, 1)],
    "hz": [(0, -.054), (33, -.054), (41, .06), (241, .06), (241.8, -.03), (278.2, -.03), (283.4, -.10), (290, -.054), (298.5, .06), (314, .0), (350, -.054), (360, -.054), (365.4, -.14), (410, -.14)],
    "up": [(0, -.29), (15, .26), (33, .26), (41, .34), (241, .34), (241.8, .055), (278.2, .055), (283.4, .26), (290, .26), (298.5, .34), (313, .34), (350, .26), (360, .26), (365.4, .20), (410, .20)],
    "sunr": [(0, .2), (33, .2), (41, .3), (112.5, .3), (115.9, 0), (241, .16), (278.2, .16), (283.4, .2), (290, .2), (298.5, .3), (313, .3), (350, .2), (358, .2), (365.4, .56), (400, .56), (401.45, 0)],
    "storm": [(0, 0), (279, 0), (284, .10), (297, .22), (312.6, .5), (313.0, .92), (330, 1), (348.8, 1), (354.8, 0), (361, 0), (365.4, .12), (365.6, 0)],
    "rise": [(0, 0), (40.3, 0), (43.8, 1), (112.5, 1), (115.6, 0), (290, 0), (297.6, 0), (300, 1), (311, 1), (313, 1.5)],
    "turn": [(0, 0), (113.2, 0), (116.6, 1), (119, 1), (119.1, 0)],
    "dawn": [(0, .30), (12, 1), (18, .95), (32.7, .10), (36, 0)],                                     # sunrise, put out by the eclipse
    "moon": [(0, 2.1), (13.5, 2.1), (16, 1.9), (30, .35), (32.8, 0)],
    "gap": [(0, 0), (394.55, 0), (397.4, 1.6), (399.2, 9), (400.05, 40), (400.7, 100)],                  # the sea parts, and is gone by the last hit
    "space": [(0, 0), (395.5, 0), (399.6, 1)],
    "dive": [(0, 0), (171.6, 0), (177.4, 1), (179, 1), (179.1, 0)],
}
INCLUDE = {"finale": ["space"], "hole": ["space"], "strings": ["ember"], "water": ["water_lib"], "machine": ["water_lib", "tracers"], "tower": ["tracers"]}
END = 408.5                       # the picture outlasts the song by a few seconds

POST = """
uniform sampler2D img; uniform sampler2D b0,b1,b2,b3,b4; uniform float dark, ca, seed, expo;
vec3 aces(vec3 x){ return clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.); }
void main(){ vec2 u=frag, d=u-.5; float k=ca*dot(d,d);
  vec3 c=vec3(texture(img,u+d*k).r,texture(img,u).g,texture(img,u-d*k).b);
  c+=texture(b0,u).rgb*.16+texture(b1,u).rgb*.13+texture(b2,u).rgb*.11+texture(b3,u).rgb*.09+texture(b4,u).rgb*.08;
  c*=1.-.55*smoothstep(.25,.85,length(d*vec2(1.,.8))); c=aces(c*expo)*dark; c=pow(c,vec3(1./2.2));
  float g=fract(sin(dot(gl_FragCoord.xy+seed,vec2(12.9898,78.233)))*43758.5453)+fract(sin(dot(gl_FragCoord.xy-seed,vec2(39.346,11.135)))*24634.634)-1.;
  col=vec4(c+g*(.012+1./255.),1); }
"""


class Film:
    def __init__(s, path, size, sub):
        d = np.load(path)
        s.F, s.notes, s.n, s.size, s.sub = d["F"], d["notes"], d["F"].shape[1], size, sub
        s.ctx = c = moderngl.create_standalone_context(backend="egl", require=430)
        s.buf = [c.buffer(np.ascontiguousarray(d[k], np.float32).tobytes()) for k in ("F", "spec", "nylon", "notes", "leads", "hits", "ridge")]; s.leads, s.hits = d["leads"], d["hits"]
        for i, b in enumerate(s.buf): b.bind_to_storage_buffer(i)
        s.vbo = c.buffer(np.array([-1, -1, 3, -1, -1, 3], np.float32).tobytes())
        s.common = open(f"{HERE}/common.glsl").read()
        s.world = {w: s.prog(s.common + "".join(open(f"{HERE}/{q}.glsl").read() for q in INCLUDE.get(w, []) + [w])) for w in {x[0] for x in SCENES}}
        head = "#version 430\nin vec2 frag; out vec4 col;\n"
        s.post = s.prog(head + POST)
        s.down = s.prog(head + """uniform sampler2D img; uniform vec2 px; uniform float cut;
void main(){ vec3 c=vec3(0); for(int y=-1;y<=2;y++) for(int x=-1;x<=2;x++) c+=min(texture(img,frag+(vec2(x,y)-.5)*px).rgb,vec3(12.)); c/=16.; col=vec4(max(c-cut,0.),1); }""")
        s.blur = s.prog(head + """uniform sampler2D img; uniform vec2 dir;
void main(){ vec3 c=vec3(0); float w=0.; for(int i=-6;i<=6;i++){ float g=exp(-float(i*i)/11.); c+=texture(img,frag+dir*float(i)).rgb*g; w+=g; } col=vec4(c/w,1); }""")
        W, H = size
        s.acc = s.target(W, H); s.out = c.framebuffer([c.texture(size, 3)])
        s.mips = [(s.target(W >> i, H >> i), s.target(W >> i, H >> i)) for i in range(1, 6)]
        c.enable(moderngl.BLEND); c.blend_func = moderngl.ONE, moderngl.ONE

    def target(s, w, h):
        t = s.ctx.texture((w, h), 4, dtype="f2"); t.repeat_x = t.repeat_y = False
        return s.ctx.framebuffer([t])

    def prog(s, src):
        p = s.ctx.program(vertex_shader="#version 430\nin vec2 v; out vec2 frag; void main(){ frag=v*.5+.5; gl_Position=vec4(v,0,1); }", fragment_shader=src)
        return p, s.ctx.vertex_array(p, [(s.vbo, "2f", "v")])

    def set(s, pv, **k):
        for n, v in k.items():
            if n in pv[0]: pv[0][n].value = v

    def f(s, ch, t): return float(s.F[ch, min(s.n - 1, max(0, int(t * 60)))])

    def key(s, k, t):
        p = KEYS[k]
        for (a, x), (b, y) in zip(p, p[1:]):
            if t < b: u = max(0, (t - a) / (b - a)); return x + (y - x) * u * u * (3 - 2 * u)
        return p[-1][1]

    def scenes(s, t):
        b = t / BAR + 1
        i = max(k for k, x in enumerate(SCENES) if b >= x[1] - 1e-6)
        t0 = (SCENES[i][1] - 1) * BAR; fade = SCENES[i][2]
        if i and t - t0 < fade:
            a = (t - t0) / fade; a = a * a * (3 - 2 * a)
            return [(i - 1, 1 - a), (i, a)]
        return [(i, 1)]

    def frame(s, t, fps):
        s.acc.use(); s.acc.clear()
        for j in range(s.sub):
            tj = t + (j + .5) / s.sub * .5 / fps                          # half-shutter motion blur, and the same samples smooth edges
            jx, jy = ((j * .7548776662 + .25) % 1 - .5, (j * .5698402910 + .25) % 1 - .5)
            q = {k: s.key(k, tj) for k in KEYS}; rng = lambda a, back: (int(np.searchsorted(a[:, 0], tj - back)), int(np.searchsorted(a[:, 0], tj)))
            for i, a in s.scenes(tj):
                w, b0, _ = SCENES[i]
                pv = s.world[w]
                s.set(pv, res=s.size, T=tj, frames=s.n, jit=(jx, jy), noteRange=rng(s.notes, 9), leadRange=rng(s.leads, 1.5), hitRange=rng(s.hits, 1.6), local=tj - (b0 - 1) * BAR, sunK=(q['hz'], q['up'], q['sunr']), mood=q['mood'], storm=q['storm'], rise=q['rise'], turn=q['turn'], dive=q['dive'], dawn=q['dawn'], moon=q['moon'], gap=q['gap'], space=q['space'], weight=a / s.sub)
                pv[1].render()
        s.ctx.disable(moderngl.BLEND)
        src = s.acc.color_attachments[0]
        for i, (a, b) in enumerate(s.mips):
            a.use(); src.use(0); s.set(s.down, img=0, px=(1 / src.width, 1 / src.height), cut=.55 if i == 0 else 0.); s.down[1].render()
            b.use(); a.color_attachments[0].use(0); s.set(s.blur, img=0, dir=(1 / a.width, 0)); s.blur[1].render()
            a.use(); b.color_attachments[0].use(0); s.set(s.blur, img=0, dir=(0, 1 / a.height)); s.blur[1].render()
            src = a.color_attachments[0]
        s.out.use(); s.acc.color_attachments[0].use(0)
        for i, (a, _) in enumerate(s.mips): a.color_attachments[0].use(i + 1)
        dark = min(1, t / 2.5) * (1 - min(1, max(0, (t - END + 2.1) / 2)))
        s.set(s.post, img=0, b0=1, b1=2, b2=3, b3=4, b4=5, dark=dark, ca=.004 + .03 * s.f(0, t) * s.f(18, t), seed=(t * 61.7) % 97, expo=1.0)
        s.post[1].render(); s.ctx.enable(moderngl.BLEND)

    def pixels(s): return s.out.read(components=3, alignment=1)


def main(a):
    if a[1] == "still":
        ts = [float(x) for x in a[3:]]; f = Film(a[0], (960, 540), 4); cols = 3 if len(ts) > 4 else 2
        sheet = Image.new("RGB", (cols * 640, -(-len(ts) // cols) * 360))
        for i, t in enumerate(ts):
            f.frame(t, 60); im = Image.frombytes("RGB", f.size, f.pixels()).transpose(Image.FLIP_TOP_BOTTOM).resize((640, 360), Image.LANCZOS)
            ImageDraw.Draw(im).text((6, 4), f"{t:.1f}s bar {t / BAR + 1:.1f}", (255, 255, 255)); sheet.paste(im, (i % cols * 640, i // cols * 360))
        sheet.save(a[2]); return
    opt = lambda k, d: a[a.index(k) + 1] if k in a else d
    size = tuple(int(x) for x in opt("--size", "1920x1080").split("x")); fps = int(opt("--fps", "60"))
    f = Film(a[0], size, int(opt("--sub", "4")))
    i0, i1 = round(float(a[3]) * fps), round(float(a[4]) * fps)
    ff = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{size[0]}x{size[1]}", "-r", str(fps), "-i", "-",
                           "-vf", "vflip,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p", "-c:v", "h264_nvenc", "-preset", "p6", "-rc", "vbr", "-cq", opt("--cq", "25"), "-b:v", "0", "-maxrate", "24M", "-bufsize", "48M",
                           "-g", str(fps * 2), "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", a[2]], stdin=subprocess.PIPE)
    for i in range(i0, i1): f.frame(i / fps, fps); ff.stdin.write(f.pixels())
    ff.stdin.close(); sys.exit(ff.wait())


if __name__ == "__main__":
    main(sys.argv[1:])
