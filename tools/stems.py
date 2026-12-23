#!/usr/bin/env python3
"""Split a song into drums, bass, vocals and everything else (2026-12-22), with Demucs, a neural net by Meta.

    python3 tools/stems.py "clips/Some Song.webm"            # writes clips/stems/Some_Song/{mix,drums,bass,other,vocals}.wav
    python3 tools/stems.py --six "clips/Some Song.webm"      # guitar and piano too (a rougher model), in Some_Song_six/

Any file ffmpeg reads, several at once. About 20 s a song on the graphics card, a few minutes without one.
Drums and bass come out clean; `other` smears where the mix is dense. clips/ is not in git.

Demucs lives in its own Python environment, outside this repo: ~/.local/share/sfxlab-stems/venv (about 5 GB; delete the
folder to be rid of it). To make it again:
    python3 -m venv ~/.local/share/sfxlab-stems/venv
    ~/.local/share/sfxlab-stems/venv/bin/pip install demucs soundfile
"""
import os, re, subprocess, sys, time
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PY = os.path.expanduser("~/.local/share/sfxlab-stems/venv/bin/python")


def main():
    args = sys.argv[1:]
    six = "--six" in args
    files = [a for a in args if a != "--six"]
    if not files or files[0] in ("-h", "--help"):
        sys.exit(__doc__)
    try:
        import demucs                                   # inside its own environment already
    except ImportError:
        if not os.path.exists(PY):
            sys.exit(f"no {PY}: see the note at the top of {__file__}")
        if os.environ.get("SFXLAB_STEMS"):
            sys.exit("the environment is there but demucs is not in it: pip install it again")
        os.environ["SFXLAB_STEMS"] = "1"
        os.execv(PY, [PY, os.path.abspath(__file__), *args])
    import soundfile as sf, torch
    from demucs.apply import apply_model
    from demucs.pretrained import get_model
    dev = "cuda" if torch.cuda.is_available() else "cpu"
    model = get_model("htdemucs_6s" if six else "htdemucs").to(dev).eval()
    for f in files:
        t = time.time()
        name = re.sub(r"[^\w-]+", "_", re.sub(r"\s*\[[\w-]{11}\]$", "", os.path.splitext(os.path.basename(f))[0])).strip("_")
        out = os.path.join(ROOT, "clips", "stems", name + ("_six" if six else ""))
        os.makedirs(out, exist_ok=True)
        mix = os.path.join(out, "mix.wav")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", f, "-vn", "-ac", "2", "-ar", str(model.samplerate), mix], check=True)
        x = torch.from_numpy(sf.read(mix, dtype="float32")[0].T)
        mid, dev_ = x.mean(), x.std() + 1e-8
        with torch.no_grad():
            y = apply_model(model, ((x - mid) / dev_)[None], device=dev, overlap=0.25, shifts=1)[0].cpu() * dev_ + mid
        for stem, s in zip(model.sources, y):
            sf.write(os.path.join(out, stem + ".wav"), s.numpy().T.clip(-1, 1), model.samplerate, subtype="PCM_16")
        print(f"{out}: {', '.join(model.sources)} ({time.time() - t:.0f} s on {dev})")


if __name__ == "__main__":
    main()
