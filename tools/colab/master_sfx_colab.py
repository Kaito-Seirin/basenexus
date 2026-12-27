"""BaseNexus v1.4 — Honest CC0 SFX & Dual-Track Intercom Mastering Pipeline.

Works on Google Colab or local Windows/Linux with FFmpeg (and optional SoX).
STRICT RULE: This script NEVER synthesizes fake/procedural .ogg SFX from sine
waves or noise! It ONLY masters real, user-supplied CC0 / licensed source audio
files listed in a manifest or dropped into `--raw-dir`.

Usage:
  # Master all 6 replacement SFX (requires raw WAV/FLAC/MP3/OGG files named <sfx_id>.*)
  python tools/colab/master_sfx_colab.py --mode sfx \
      --raw-dir ./raw_cc0_sfx \
      --out-dir src/main/resources/assets/basenexus/sounds

  # Master an Allied C.A.S.S.I.E. voice line + its Corrupted Protomind twin
  python tools/colab/master_sfx_colab.py --mode intercom \
      --input voice_line.wav --out-prefix ./out/alert_01

  # Master a licensed music stem using one of the 6 presets
  python tools/colab/master_sfx_colab.py --mode music \
      --preset siege_overdrive --input stem.wav --out-file ./out/siege_overdrive.ogg
"""

from __future__ import annotations

import argparse
import json
import shutil
import subprocess
import sys
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
PRESETS_PATH = SCRIPT_DIR / "audio_presets.json"
RAW_EXTS = (".wav", ".flac", ".mp3", ".ogg", ".m4a", ".aiff")


def require_ffmpeg() -> str:
    exe = shutil.which("ffmpeg")
    if not exe:
        winget = (
            Path(r"C:\Users\drago\AppData\Local\Microsoft\WinGet\Packages")
            / "Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe"
            / "ffmpeg-9.1-full_build"
            / "bin"
            / "ffmpeg.exe"
        )
        if winget.is_file():
            return str(winget)
        raise SystemExit("ERROR: ffmpeg not found in PATH.")
    return exe


def run_ffmpeg(ffmpeg: str, args: list[str]) -> None:
    cmd = [ffmpeg, "-y", "-hide_banner", "-loglevel", "warning", *args]
    res = subprocess.run(cmd, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"ffmpeg failed ({res.returncode}): {' '.join(cmd)}")


def load_presets() -> dict:
    return json.loads(PRESETS_PATH.read_text(encoding="utf-8"))


def find_raw_file(raw_dir: Path, stem: str) -> Path | None:
    for ext in RAW_EXTS:
        cand = raw_dir / f"{stem}{ext}"
        if cand.is_file():
            return cand
    return None


def probe_duration(ffmpeg: str, path: Path) -> float:
    ffprobe = shutil.which("ffprobe") or str(Path(ffmpeg).with_name("ffprobe.exe" if sys.platform == "win32" else "ffprobe"))
    res = subprocess.run(
        [ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "default=nw=1:nk=1", str(path)],
        capture_output=True,
        text=True,
        check=False,
    )
    try:
        return float(res.stdout.strip())
    except ValueError:
        return 0.0


def build_seamless_loop(ffmpeg: str, src: Path, dst_wav: Path, xfade_sec: float) -> None:
    """Apply equal-power tail->head crossfade so looping .ogg files have zero click."""
    dur = probe_duration(ffmpeg, src)
    if dur <= xfade_sec * 2.5 or xfade_sec <= 0.0:
        run_ffmpeg(ffmpeg, ["-i", str(src), "-ar", "44100", "-c:a", "pcm_s16le", str(dst_wav)])
        return
    split_pt = max(0.1, dur - xfade_sec)
    fc = (
        f"[0:a]atrim=0:{xfade_sec:.3f},asetpts=PTS-STARTPTS[head];"
        f"[0:a]atrim={xfade_sec:.3f}:{split_pt:.3f},asetpts=PTS-STARTPTS[body];"
        f"[0:a]atrim={split_pt:.3f}:{dur:.3f},asetpts=PTS-STARTPTS[tail];"
        f"[tail][head]acrossfade=d={xfade_sec:.3f}:c1=qsin:c2=qsin[seam];"
        f"[body][seam]concat=n=2:v=0:a=1[out]"
    )
    run_ffmpeg(ffmpeg, ["-i", str(src), "-filter_complex", fc, "-map", "[out]", "-ar", "44100", "-c:a", "pcm_s16le", str(dst_wav)])


def mode_sfx(args: argparse.Namespace, presets: dict, ffmpeg: str) -> None:
    raw_dir = Path(args.raw_dir)
    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    specs = presets["sfx_replacement_specs"]

    manifest_path = raw_dir / "sources.json"
    if not manifest_path.is_file() and not args.allow_missing_manifest:
        print(
            f"[WARN] No {manifest_path.name} license manifest found in {raw_dir}. "
            "Record CC0 source URLs & authors before shipping on Modrinth!"
        )

    processed = 0
    missing = []
    for sfx_id, spec in specs.items():
        src = find_raw_file(raw_dir, sfx_id)
        if not src:
            missing.append(sfx_id)
            print(f"  [SKIP] {sfx_id}: drop real CC0 recording named {sfx_id}.(wav|flac|mp3|ogg) into {raw_dir}")
            continue
        out_ogg = out_dir / f"{sfx_id}.ogg"
        tmp_wav = out_dir / f"_{sfx_id}_loop.wav"
        try:
            in_path = src
            if spec.get("loop"):
                xf = 0.25 if sfx_id == "shield_hum" else 0.12
                build_seamless_loop(ffmpeg, src, tmp_wav, xf)
                in_path = tmp_wav
            run_ffmpeg(
                ffmpeg,
                [
                    "-i", str(in_path),
                    "-af", spec["mastering_filter"],
                    "-ar", "44100",
                    "-ac", "1",
                    "-c:a", "libvorbis",
                    "-q:a", "5",
                    str(out_ogg),
                ],
            )
            dur = probe_duration(ffmpeg, out_ogg)
            print(f"  [OK]   {out_ogg.name} ({out_ogg.stat().st_size}B, {dur:.2f}s, loop={spec['loop']}, target={spec['target_lufs']} LUFS)")
            processed += 1
        finally:
            if tmp_wav.exists():
                tmp_wav.unlink()

    print(f"[SFX Master] Processed={processed}, Missing={len(missing)} ({', '.join(missing) or 'none'})")


def mode_intercom(args: argparse.Namespace, presets: dict, ffmpeg: str) -> None:
    src = Path(args.input)
    prefix = Path(args.out_prefix)
    prefix.parent.mkdir(parents=True, exist_ok=True)
    tracks = presets["intercom_ai_tracks"]
    for key in ("allied_cassie", "corrupted_protomind"):
        out_ogg = Path(f"{prefix}_{key}.ogg")
        run_ffmpeg(
            ffmpeg,
            [
                "-i", str(src),
                "-af", tracks[key]["ffmpeg_filter"],
                "-ar", "44100",
                "-ac", "1",
                "-c:a", "libvorbis",
                "-q:a", "5",
                str(out_ogg),
            ],
        )
        print(f"  [OK] {out_ogg} ({out_ogg.stat().st_size}B)")


def mode_music(args: argparse.Namespace, presets: dict, ffmpeg: str) -> None:
    mp = presets["music_presets"].get(args.preset)
    if not mp:
        raise SystemExit(f"Unknown preset '{args.preset}'. Choices: {', '.join(presets['music_presets'].keys())}")
    src = Path(args.input)
    out_ogg = Path(args.out_file)
    out_ogg.parent.mkdir(parents=True, exist_ok=True)
    mf = mp["mastering_ffmpeg"]
    tmp_wav = out_ogg.with_suffix(".loop.tmp.wav")
    try:
        in_path = src
        if mp.get("loopable") and mf.get("crossfade_loop_sec", 0) > 0:
            build_seamless_loop(ffmpeg, src, tmp_wav, mf["crossfade_loop_sec"])
            in_path = tmp_wav
        chain = [
            f"highpass=f={mf['highpass_hz']}",
            f"lowpass=f={mf['lowpass_hz']}",
            mf["eq"],
            mf["compressor"],
            mf["loudnorm"],
        ]
        if mf.get("fade_in_sec", 0) > 0:
            chain.append(f"afade=t=in:st=0:d={mf['fade_in_sec']}")
        run_ffmpeg(
            ffmpeg,
            [
                "-i", str(in_path),
                "-af", ",".join(chain),
                "-ar", "44100",
                "-ac", str(mp.get("channels", 2)),
                "-c:a", "libvorbis",
                "-q:a", "5",
                str(out_ogg),
            ],
        )
        print(f"  [OK] {out_ogg} ({out_ogg.stat().st_size}B, preset={args.preset}, target={mp['target_lufs']} LUFS)")
    finally:
        if tmp_wav.exists():
            tmp_wav.unlink()


def main() -> None:
    parser = argparse.ArgumentParser(description="BaseNexus honest CC0 audio mastering pipeline.")
    parser.add_argument("--mode", required=True, choices=["sfx", "intercom", "music"])
    parser.add_argument("--raw-dir", default="raw_cc0_sfx")
    parser.add_argument("--out-dir", default="src/main/resources/assets/basenexus/sounds")
    parser.add_argument("--allow-missing-manifest", action="store_true")
    parser.add_argument("--input", default="")
    parser.add_argument("--out-prefix", default="")
    parser.add_argument("--preset", default="base_calm_drone")
    parser.add_argument("--out-file", default="")
    args = parser.parse_args()

    presets = load_presets()
    ffmpeg = require_ffmpeg()
    if args.mode == "sfx":
        mode_sfx(args, presets, ffmpeg)
    elif args.mode == "intercom":
        if not args.input or not args.out_prefix:
            raise SystemExit("--input and --out-prefix are required for --mode intercom")
        mode_intercom(args, presets, ffmpeg)
    elif args.mode == "music":
        if not args.input or not args.out_file:
            raise SystemExit("--input and --out-file are required for --mode music")
        mode_music(args, presets, ffmpeg)


if __name__ == "__main__":
    main()
