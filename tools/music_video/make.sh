#!/usr/bin/env bash
# The whole thing: ./make.sh "../../projects/Song.sfx" out.mp4   (needs moderngl: ~/.local/share/sfxlab-video/venv, made with
#   python3 -m venv --system-site-packages ~/.local/share/sfxlab-video/venv && ~/.local/share/sfxlab-video/venv/bin/pip install moderngl)
# SONG_WAV=file.wav reuses a render of the song. WORK=folder keeps the twelve pieces of the picture: delete the ones a change
# touches (p<start second>.mp4) and run it again, and only those are drawn. The scene list in render.py is cut to Bubby's Futile Struggle.
set -euo pipefail
export here="$(cd "$(dirname "$0")" && pwd)" py=~/.local/share/sfxlab-video/venv/bin/python
sfx="$(realpath "$1")"; out="$(realpath -m "$2")"
if [ -n "${WORK:-}" ]; then mkdir -p "$WORK"; tmp="$(realpath "$WORK")"; else tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT; fi
export tmp; wav="${SONG_WAV:-$tmp/song.wav}"; [ -n "${SONG_WAV:-}" ] || "$here/../../sfxlab" --render "$sfx" "$wav" --no-trim
"$py" "$here/features.py" "$sfx" "$wav" "$tmp/f.npz"
end=$(sed -n 's/^END = \([0-9.]*\).*/\1/p' "$here/render.py")
"$py" - "$end" > "$tmp/pieces" <<'P'
import sys; e=float(sys.argv[1]); s=list(range(0,int(e)-10,34)); print("\n".join(f"{a} {b}" for a,b in zip(s,s[1:]+[e])))
P
piece() { [ -s "$tmp/p$1.mp4" ] || { "$py" "$here/render.py" "$tmp/f.npz" video "$tmp/part$1.mp4" "$1" "$2" && mv "$tmp/part$1.mp4" "$tmp/p$1.mp4" && echo "piece $1 done"; }; }
export -f piece; xargs -P 4 -L 1 bash -c 'piece "$0" "$1"' < "$tmp/pieces"
while read -r a _; do echo "file '$tmp/p$a.mp4'"; done < "$tmp/pieces" > "$tmp/list"
ffmpeg -v error -y -f concat -safe 0 -i "$tmp/list" -i "$wav" -map 0:v -map 1:a -c:v copy -af apad -shortest -c:a aac -b:a 320k -movflags +faststart "$out"
