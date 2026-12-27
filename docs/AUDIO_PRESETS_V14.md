# BaseNexus v1.4 — Audio, Music & Intercom Mastering Specification

> **Strict Modrinth & Legal Policy:** Procedural/code-generated fake `.ogg` SFX (sine sweeps, white-noise bursts) are **STRICTLY FORBIDDEN** (see [AUDIO_SPEC.md](AUDIO_SPEC.md)). Every shipped `.ogg` sound effect MUST originate from a real **CC0 / public-domain / properly licensed** recording or studio render, mastered honestly via FFmpeg/SoX.

Machine-readable preset manifest: [audio_presets.json](../tools/colab/audio_presets.json)  
Mastering automation script: [master_sfx_colab.py](../tools/colab/master_sfx_colab.py)

---

## 1. Six Dynamic Music Presets

All music tracks export as **Ogg Vorbis `q=5`, `44100 Hz`, Stereo, True Peak `-1.0 dBFS`**, `stream: true` in `sounds.json`.

| Preset ID | Trigger State | BPM / Key | Duration | Loop | Target LUFS | Notes |
|---|---|---:|---:|:---:|---:|---|
| `base_calm_drone` | Normal / FE > 40% / No siege | 62 / Dm | 150s | Yes (3s xfade) | `-18.0` | Warm analog bunker drone, air vents, soft crystal pulse |
| `grid_warning` | FE < 25% / Heat > 70% / Shield < 50% | 92 / C#m | 120s | Yes (2s xfade) | `-16.0` | Turbine sub pulse, relay clicks, distant warning horn |
| `siege_overdrive` | Active wave / Turrets + Overdrive | 134 / E Phrygian | 135s | Yes (1.5s xfade) | `-14.0` | Driving industrial drums, sawtooth bass, anvil hits |
| `bio_infection_ambience` | Infected Core T0–T5 / Corrupted Outpost | 54 / F# Locrian | 140s | Yes (4s xfade) | `-17.5` | Organic heartbeat sub, bowed contrabass, fungal scrapes |
| `evac_countdown` | Integrity < 20% / Evac armed | 148 / D harm. min | 95s | No | `-13.5` | Clock-tick percussion, rising brass, urgent ostinato |
| `meltdown_core` | Self-destruct / Liquidation climax | 160 / Cm tritone | 133s | No | `-12.5` | Colossal sub drops, musical klaxons (pairs with existing `self_destruct.ogg` / `infected_liquidation.ogg`) |

Usage:
```bash
python tools/colab/master_sfx_colab.py --mode music \
  --preset siege_overdrive \
  --input stems/siege_overdrive_raw.wav \
  --out-file src/main/resources/assets/basenexus/sounds/music/siege_overdrive.ogg
```

---

## 2. Dual-Track Intercom AI Mastering Specs

Every voice line (from existing `tools/generate_cassie_xtts.py` or human VA) can be rendered into two synchronized tracks:

### A. Allied AI (`allied_cassie` — Clean Facility PA)
- **Target:** Mono, `44100 Hz`, `-15.0 LUFS`, True Peak `-1.0 dBFS`.
- **Character:** Crisp underground bunker intercom — intelligible over turrets & gunfire.
- **FFmpeg chain:**
  `highpass=f=290,lowpass=f=3600,equalizer=f=1850:q=1.4:g=2.5,equalizer=f=480:q=2.0:g=-1.8,acompressor=threshold=-18dB:ratio=3.5:attack=12:release=160:makeup=3.0,asoftclip=type=tanh:threshold=0.92,aecho=0.82:0.78:52|108:0.22|0.10,loudnorm=I=-15:TP=-1.0:LRA=6`

### B. Corrupted AI (`corrupted_protomind` — Bio-Hive Override)
- **Target:** Mono, `44100 Hz`, `-14.0 LUFS`, True Peak `-1.0 dBFS`.
- **Character:** Possessed transmission — pitch `-3.5 semitones`, tempo `0.92x`, 9-bit logarithmic crush/decimation, dark 3-tap cavern echo (`95 / 195 / 310 ms`).
- **FFmpeg chain:**
  `asetrate=44100*0.8169,aresample=44100,atempo=1.1262,highpass=f=110,lowpass=f=2500,acrusher=level_in=1:level_out=0.9:bits=9:mode=log:aa=1:samples=2,equalizer=f=220:q=1.2:g=3.0,equalizer=f=1450:q=1.6:g=2.0,acompressor=threshold=-16dB:ratio=4.5:attack=8:release=140:makeup=3.0,aecho=0.75:0.70:95|195|310:0.38|0.24|0.14,loudnorm=I=-14:TP=-1.0:LRA=7`
- **Boss mixing tip:** Layer 100% corrupted track with 30% dry track pitch-shifted `-7 semitones` delayed `+38 ms`.

Generate both twins in one call:
```bash
python tools/colab/master_sfx_colab.py --mode intercom \
  --input raw_voice/shield_breach.wav \
  --out-prefix out/intercom/shield_breach
```

---

## 3. Six Placeholder `.ogg` SFX Replacement Guide (CC0 Sourcing)

All 6 files below are currently tiny placeholders (`6.8–14.8 KB`). Minecraft OpenAL 3D spatialization requires **Mono, `44100 Hz`, Ogg Vorbis `q=5`**.

| SFX ID | Current Size / Dur | Target Dur | Loop | Target LUFS | Verified CC0 Search Queries |
|---|---:|---:|:---:|---:|---|
| `gate_open.ogg` | `10,978 B` / `0.72s` | `1.2–1.6s` | No | `-14.0` | `freesound.org`: `"sci-fi hydraulic door open CC0"`, `"pneumatic airlock hiss heavy metal open CC0"` |
| `gate_close.ogg` | `10,766 B` / `0.68s` | `1.2–1.6s` | No | `-14.0` | `freesound.org`: `"heavy bunker door close magnetic lock CC0"`, `"metal blast door slam latch CC0"` |
| `mob_teleport.ogg` | `6,882 B` / `0.55s` | `0.6–0.9s` | No | `-14.0` | `freesound.org`: `"energy shield deflect zap CC0"`, `"plasma repulsion burst CC0"` |
| `shield_hum.ogg` | `9,348 B` / `2.60s` | `4.0–6.0s` | **Yes** | `-20.0` | `freesound.org`: `"force field hum seamless loop CC0"`, `"transformer low electric hum loop CC0"` |
| `shield_disable.ogg` | `14,821 B` / `1.15s` | `1.8–2.5s` | No | `-12.0` | `freesound.org`: `"sci-fi power down pitch drop sparks CC0"`, `"shield collapse electricity crash CC0"` |
| `siren_alarm.ogg` | `11,525 B` / `1.75s` | `2.0–3.0s` | **Yes** | `-12.0` | `freesound.org`: `"industrial bunker quarantine siren CC0"`, `"submarine klaxon alarm loop CC0"` |

> [!TIP]
> Always store a `sources.json` file alongside raw downloads listing each file's exact Freesound/Sonniss/OpenGameArt URL, author, and license (`CC0 1.0`). Even though CC0 requires no attribution, keeping a manifest protects your Modrinth project review.

### Colab / Local Batch Mastering Workflow
1. Download the 6 CC0 recordings and save them in `raw_cc0_sfx/` named:
   `gate_open.wav`, `gate_close.wav`, `mob_teleport.wav`, `shield_hum.wav`, `shield_disable.wav`, `siren_alarm.wav`
2. Run:
```bash
python tools/colab/master_sfx_colab.py --mode sfx \
  --raw-dir raw_cc0_sfx \
  --out-dir src/main/resources/assets/basenexus/sounds
```
3. Verify each output `.ogg` is Mono, `44100 Hz`, peak `<= -1.0 dBFS`, and audition `shield_hum.ogg` / `siren_alarm.ogg` on loop in Audacity/Reaper.

*(Existing finished tracks: `self_destruct.ogg` 1.29 MB / 132.76s, `infected_liquidation.ogg` 812 KB / 91.00s — do NOT overwrite.)*
