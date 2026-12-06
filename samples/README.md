# samples/

Recordings that sample, choir and partials clips play. Projects reference them
by path relative to this folder (`file=pyretic/fire_loop.ogg`); if a file has
since been sorted into another subfolder, SfxLab falls back to the first file
under `samples/` with the same name.

Tracked in git: the sets the regulator families play (`pyretic/`, `gravitic/`,
`luminal/`, `aqueous/`, `cryic/`, `resonant/`, `voltaic/`), and `cat/` (meows, the music's instruments: the `.ogg`s are
the `.mp3`s beside them through `tools/sfx_batch.sh`), `weapons/` (the spike driver), `monsters/` (the monsters' voices: own recordings and Pixabay downloads, kept under
their download names), `blade/sword_swoosh_00001.ogg` and `blade/sword-blade-slicing-flesh.wav`, and three single files the
music projects play (`songs/GPLoop1.WAV`, the amen break in `songs/`, `random/old-camera-flash.wav`), all cleared for use (see `CREDITS.md`).
Everything else in the local library is git-ignored until its license has been checked.
A family layer must play an `.ogg`: the game reads nothing else, and the bake refuses
other formats.

Adding a recording: press **W** in the lab (anything ffmpeg can read; non-wav
files are decoded into `.decoded/` on first use), or drop files here and use the
docked browser (**A**). `tools/sfx_batch.sh` batch-cleans raw recordings
(declip, normalize, mono ogg) the way the Audacity workflow did.
