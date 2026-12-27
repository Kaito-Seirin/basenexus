# BaseNexus v1.4 — Colab L4 GPU Media Pipeline

All scripts in this folder work identically on:
- **Google Colab Pro L4** (`/content/blender/blender`, Blender 4.3.2 `OPTIX`)
- **Local Windows workstation** (`Blender 5.3.1`, `CUDA` / `OPTIX` / `CPU`)

## Files
- [render_item_icons.py](render_item_icons.py) — Renders all 40 genuine 3D Cycles studio item icons (`256→128` RGBA PNG, AgX color-managed, auto-framed, zero AI image gen) + builds an 8×5 contact sheet with `16×16` & `20×20` inventory readability stamps.
- [render_v14_showcase.py](render_v14_showcase.py) — Parses GeckoLib 4.9.6 `.geo.json` (`Rz(-rz) @ Ry(+ry) @ Rx(-rx)`), attaches real diffuse + `_glowmask.png` emissive textures, and renders 1080p `.mp4` + `.gif` turntables (`base_core_t5`, `outpost_node*`, `outpost_teleporter`) or T0→T5 Infected Core evolution timelapses.
- [audio_presets.json](audio_presets.json) — 6 dynamic music presets, 2 Intercom AI mastering chains (`allied_cassie`, `corrupted_protomind`), and 6 CC0 SFX replacement specs.
- [master_sfx_colab.py](master_sfx_colab.py) — Honest FFmpeg mastering wrapper (NEVER synthesizes fake procedural `.ogg` tones!).

## Colab Jupyter Contents API Quirk (Important!)
When automating via Colab proxy URL + `X-Colab-Runtime-Proxy-Token`:
- **Upload:** `PUT /api/contents/<filename>` writes to `/<filename>` (filesystem root!). Move or invoke via `/<filename>`.
- **Download:** `GET /api/contents/content/out/<filename>?content=1` reads from `/content/out/<filename>`.
- **Tokens expire ~1h** after issue — refresh via `get_runtime` before launching long batches.

## Quick Commands (Colab L4)
```bash
# 1. Showcase turntable for Base Core T5 (1080p OptiX)
/content/blender/blender --background --python /render_v14_showcase.py -- \
  --mode turntable \
  --geo /content/in/base_core_t5.geo.json \
  --tex /content/in/base_core_t5.png \
  --glow /content/in/base_core_t5_glowmask.png \
  --out-prefix /content/out/base_core_t5_showcase \
  --width 1920 --height 1080 --frames 120 --samples 48 --fps 30 --device OPTIX

# 2. Infected Core T0-T5 evolution timelapse (1080p OptiX)
/content/blender/blender --background --python /render_v14_showcase.py -- \
  --mode timelapse \
  --geo-dir /content/in/infected_geos \
  --tex-dir /content/in/infected_tex \
  --out-prefix /content/out/infected_evolution_v14 \
  --width 1920 --height 1080 --frames-per-stage 20 --samples 40 --fps 24 --device OPTIX

# 3. Master real CC0 SFX -> 44.1kHz Mono Ogg Vorbis q=5
python3 master_sfx_colab.py --mode sfx \
  --raw-dir /content/in/raw_cc0_sfx \
  --out-dir /content/out/sounds
```

See [AUDIO_PRESETS_V14.md](../../docs/AUDIO_PRESETS_V14.md) for full music/intercom/CC0 specs.
