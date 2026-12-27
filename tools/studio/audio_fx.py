"""Self-contained FFmpeg audio processing module for BaseNexus Web Studio.

Provides FFmpeg/FFprobe discovery, audio probing, BaseNexus voice/music FX
presets, injection-safe FFmpeg filter-graph construction, and audio transcoding.
"""

from __future__ import annotations

import glob
import json
import math
import os
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

# Default Windows WinGet Gyan.FFmpeg binary location checked as first fallback.
_DEFAULT_WINGET_FFMPEG_BIN = Path(
    r"C:\Users\drago\AppData\Local\Microsoft\WinGet\Packages"
    r"\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe"
    r"\ffmpeg-9.1-full_build\bin"
)

_SUBPROCESS_FLAGS = subprocess.CREATE_NO_WINDOW if sys.platform == "win32" else 0

PRESETS: dict[str, dict[str, Any]] = {
    "raw": {
        "id": "raw",
        "label": "Raw (Pass-Through)",
        "description": "Clean pass-through without EQ, pitch, echo, distortion, or loudness normalization.",
        "highpassHz": 0,
        "lowpassHz": 0,
        "pitchSemitones": 0.0,
        "speed": 1.0,
        "distortion": 0.0,
        "echoDelayMs": 0,
        "echoDecay": 0.0,
        "gainDb": 0.0,
        "fadeInSec": 0.0,
        "fadeOutSec": 0.0,
        "loudnorm": False,
    },
    "cassie_clean": {
        "id": "cassie_clean",
        "label": "C.A.S.S.I.E. PA Intercom",
        "description": "Band-limited facility PA intercom with subtle echo, light saturation, and loudness normalization.",
        "highpassHz": 300,
        "lowpassHz": 3400,
        "gainDb": 1.5,
        "echoDelayMs": 55,
        "echoDecay": 0.28,
        "distortion": 0.08,
        "loudnorm": True,
    },
    "cassie_light": {
        "id": "cassie_light",
        "label": "Light PA Announcer",
        "description": "Wider-band facility PA announcer with mild echo and loudness normalization.",
        "highpassHz": 180,
        "lowpassHz": 4600,
        "gainDb": 1.0,
        "echoDelayMs": 35,
        "echoDecay": 0.16,
        "distortion": 0.0,
        "loudnorm": True,
    },
    "spore_infected": {
        "id": "spore_infected",
        "label": "Infected Proto-Mind / Spore",
        "description": "Down-pitched, slowed, heavily distorted corrupted transmission with dark echo.",
        "pitchSemitones": -3.5,
        "speed": 0.92,
        "highpassHz": 120,
        "lowpassHz": 2300,
        "echoDelayMs": 95,
        "echoDecay": 0.42,
        "distortion": 0.45,
        "gainDb": 2.0,
        "loudnorm": True,
    },
    "alarm_pa": {
        "id": "alarm_pa",
        "label": "Emergency Alarm PA",
        "description": "Harsh emergency PA bandwidth with long corridor echo, noticeable drive, and loudness normalization.",
        "highpassHz": 380,
        "lowpassHz": 3100,
        "echoDelayMs": 120,
        "echoDecay": 0.38,
        "distortion": 0.18,
        "gainDb": 2.5,
        "loudnorm": True,
    },
    "music_master": {
        "id": "music_master",
        "label": "Music Mastering (.ogg)",
        "description": "Sub-bass rumble filter, smooth fade-in/fade-out, and EBU R128 loudness normalization.",
        "highpassHz": 30,
        "lowpassHz": 0,
        "gainDb": 0.0,
        "fadeInSec": 0.25,
        "fadeOutSec": 0.5,
        "loudnorm": True,
    },
}

_FORMAT_SPECS: dict[str, dict[str, Any]] = {
    "wav": {
        "sample_rate": 16000,
        "channels": 1,
        "codec_args": ["-c:a", "pcm_s16le"],
    },
    "ogg": {
        "sample_rate": 44100,
        "channels": 1,
        "codec_args": ["-c:a", "libvorbis", "-q:a", "5"],
    },
    "mp3": {
        "sample_rate": 44100,
        "channels": 2,
        "codec_args": ["-c:a", "libmp3lame", "-b:a", "192k"],
    },
}


def _find_exe_in_dir(directory: Path, stem: str) -> str | None:
    """Locate an executable by stem inside a directory."""
    if not directory.is_dir():
        return None
    names = (f"{stem}.exe", stem) if sys.platform == "win32" else (stem, f"{stem}.exe")
    for name in names:
        candidate = directory / name
        if candidate.is_file():
            return str(candidate)
    return None


def _candidate_winget_bin_dirs() -> list[Path]:
    """Build ordered list of WinGet Gyan.FFmpeg bin directories to probe on Windows."""
    dirs: list[Path] = []
    seen: set[str] = set()

    def _add(path: Path) -> None:
        key = str(path).lower()
        if key not in seen:
            seen.add(key)
            dirs.append(path)

    _add(_DEFAULT_WINGET_FFMPEG_BIN)

    patterns = [
        r"C:\Users\drago\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg*\*\bin",
    ]
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        patterns.append(
            str(Path(local_app_data) / "Microsoft" / "WinGet" / "Packages" / "Gyan.FFmpeg*" / "*" / "bin")
        )

    for pattern in patterns:
        for match in sorted(glob.glob(pattern), reverse=True):
            _add(Path(match))

    return dirs


def find_ffmpeg() -> tuple[str | None, str | None]:
    """Discover FFmpeg and FFprobe binaries on PATH or Windows WinGet fallback locations.

    Returns:
        Tuple of ``(ffmpeg_path, ffprobe_path)`` where missing entries are ``None``.
    """
    ffmpeg_path = shutil.which("ffmpeg")
    ffprobe_path = shutil.which("ffprobe")

    # If one binary is on PATH, check its sibling directory for the other first.
    if ffmpeg_path and not ffprobe_path:
        ffprobe_path = _find_exe_in_dir(Path(ffmpeg_path).parent, "ffprobe")
    elif ffprobe_path and not ffmpeg_path:
        ffmpeg_path = _find_exe_in_dir(Path(ffprobe_path).parent, "ffmpeg")

    if (not ffmpeg_path or not ffprobe_path) and sys.platform == "win32":
        for bin_dir in _candidate_winget_bin_dirs():
            if not ffmpeg_path:
                ffmpeg_path = _find_exe_in_dir(bin_dir, "ffmpeg")
            if not ffprobe_path:
                ffprobe_path = _find_exe_in_dir(bin_dir, "ffprobe")
            if ffmpeg_path and ffprobe_path:
                break

    return ffmpeg_path, ffprobe_path


def _parse_optional_float(value: Any) -> float | None:
    """Strictly parse a finite float, rejecting booleans and invalid strings."""
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        num = float(value)
    elif isinstance(value, str):
        text = value.strip()
        if not text:
            return None
        try:
            num = float(text)
        except ValueError:
            return None
    else:
        return None
    return num if math.isfinite(num) else None


def _clamp_float(value: Any, default: float, min_val: float, max_val: float) -> float:
    """Parse and clamp a finite float into ``[min_val, max_val]``."""
    parsed = _parse_optional_float(value)
    if parsed is None:
        return default
    return max(min_val, min(max_val, parsed))


def _clamp_int(value: Any, default: int, min_val: int, max_val: int) -> int:
    """Parse and clamp an integer into ``[min_val, max_val]``."""
    parsed = _parse_optional_float(value)
    if parsed is None:
        return default
    return max(min_val, min(max_val, int(round(parsed))))


def _parse_bool(value: Any, default: bool = False) -> bool:
    """Safely parse a boolean flag."""
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        return value != 0
    if isinstance(value, str):
        lowered = value.strip().lower()
        if lowered in {"1", "true", "yes", "on"}:
            return True
        if lowered in {"0", "false", "no", "off", ""}:
            return False
    return default


def _resolve_fx_params(fx: dict[str, Any] | str | None) -> dict[str, Any]:
    """Resolve preset references and flatten optional FX dict wrappers."""
    if fx is None:
        return {}
    if isinstance(fx, str):
        return dict(PRESETS.get(fx.strip(), {}))
    if not isinstance(fx, dict):
        return {}

    merged: dict[str, Any] = {}
    preset_name = fx.get("preset")
    if isinstance(preset_name, str) and preset_name.strip() in PRESETS:
        merged.update(PRESETS[preset_name.strip()])

    nested = fx.get("fx")
    if isinstance(nested, dict):
        merged.update(nested)

    for key, val in fx.items():
        if key not in {"preset", "fx"}:
            merged[key] = val

    return merged


def probe_audio(path: Path | str) -> dict[str, Any]:
    """Probe audio metadata using ffprobe with graceful fallback on errors.

    Returns:
        Dict with keys: ``durationSec``, ``sampleRate``, ``channels``, ``codec``, ``sizeBytes``.
    """
    file_path = Path(path)
    size_bytes = 0
    try:
        if file_path.is_file():
            size_bytes = file_path.stat().st_size
    except OSError:
        size_bytes = 0

    result: dict[str, Any] = {
        "durationSec": 0.0,
        "sampleRate": 0,
        "channels": 0,
        "codec": "",
        "sizeBytes": size_bytes,
    }

    if not file_path.is_file():
        return result

    _, ffprobe_bin = find_ffmpeg()
    if not ffprobe_bin:
        return result

    cmd = [
        ffprobe_bin,
        "-v",
        "quiet",
        "-print_format",
        "json",
        "-show_format",
        "-show_streams",
        str(file_path),
    ]

    try:
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            timeout=15,
            creationflags=_SUBPROCESS_FLAGS,
        )
        if proc.returncode != 0 or not proc.stdout:
            return result
        payload = json.loads(proc.stdout)
    except (OSError, subprocess.SubprocessError, json.JSONDecodeError):
        return result

    streams = payload.get("streams") or []
    fmt = payload.get("format") or {}

    audio_stream: dict[str, Any] = {}
    for stream in streams:
        if isinstance(stream, dict) and stream.get("codec_type") == "audio":
            audio_stream = stream
            break
    if not audio_stream and streams and isinstance(streams[0], dict):
        audio_stream = streams[0]

    duration = _parse_optional_float(audio_stream.get("duration"))
    if duration is None or duration <= 0.0:
        duration = _parse_optional_float(fmt.get("duration"))
    if duration is not None and duration >= 0.0:
        result["durationSec"] = round(duration, 4)

    sr = _parse_optional_float(audio_stream.get("sample_rate"))
    if sr is not None and sr > 0:
        result["sampleRate"] = int(round(sr))

    ch = _parse_optional_float(audio_stream.get("channels"))
    if ch is not None and ch > 0:
        result["channels"] = int(round(ch))

    codec = audio_stream.get("codec_name")
    if isinstance(codec, str):
        result["codec"] = codec

    if result["sizeBytes"] <= 0:
        fmt_size = _parse_optional_float(fmt.get("size"))
        if fmt_size is not None and fmt_size > 0:
            result["sizeBytes"] = int(round(fmt_size))

    return result


def build_filter_chain(
    fx: dict[str, Any] | str | None,
    duration_sec: float | None = None,
    base_sample_rate: int = 44100,
) -> list[str]:
    """Build a validated, injection-safe list of FFmpeg audio filter expressions.

    Args:
        fx: Dictionary of FX parameters or a preset key from ``PRESETS``.
        duration_sec: Optional source audio duration in seconds (used for fade-out timing).
        base_sample_rate: Source stream sample rate in Hz (used for accurate pitch shifting).

    Returns:
        Ordered list of FFmpeg ``-af`` filter strings.
    """
    params = _resolve_fx_params(fx)
    if not params:
        return []

    sr = _clamp_int(base_sample_rate, 44100, 8000, 192000)
    eff_duration = _parse_optional_float(duration_sec)
    if eff_duration is not None and eff_duration <= 0.0:
        eff_duration = None

    filters: list[str] = []

    # 1. Trim (atrim + asetpts=PTS-STARTPTS)
    trim_start = _clamp_float(params.get("trimStart"), 0.0, 0.0, 86400.0)
    raw_trim_end = _parse_optional_float(params.get("trimEnd"))
    has_trim_end = raw_trim_end is not None and raw_trim_end > trim_start
    trim_end = min(86400.0, raw_trim_end) if has_trim_end and raw_trim_end is not None else None

    if trim_start > 1e-4 or has_trim_end:
        trim_parts: list[str] = []
        if trim_start > 1e-4:
            trim_parts.append(f"start={trim_start:.4f}")
        if trim_end is not None:
            trim_parts.append(f"end={trim_end:.4f}")
        filters.append(f"atrim={':'.join(trim_parts)}")
        filters.append("asetpts=PTS-STARTPTS")

        if trim_end is not None:
            if eff_duration is not None:
                eff_duration = max(0.0, min(eff_duration, trim_end) - trim_start)
            else:
                eff_duration = max(0.0, trim_end - trim_start)
        elif eff_duration is not None:
            eff_duration = max(0.0, eff_duration - trim_start)

    # 2. Pitch & Speed (asetrate + aresample + chained atempo in [0.5, 2.0])
    pitch_semitones = _clamp_float(params.get("pitchSemitones"), 0.0, -12.0, 12.0)
    speed = _clamp_float(params.get("speed"), 1.0, 0.5, 2.0)
    pitch_factor = 2.0 ** (pitch_semitones / 12.0)

    if abs(pitch_semitones) > 1e-4:
        shifted_sr = max(1000, int(round(sr * pitch_factor)))
        filters.append(f"asetrate={shifted_sr}")
        filters.append(f"aresample={sr}")

    net_tempo = speed / pitch_factor
    if abs(net_tempo - 1.0) > 1e-4:
        remaining = net_tempo
        while remaining > 2.0:
            filters.append("atempo=2.0")
            remaining /= 2.0
        while remaining < 0.5:
            filters.append("atempo=0.5")
            remaining /= 0.5
        if abs(remaining - 1.0) > 1e-4:
            remaining = max(0.5, min(2.0, remaining))
            filters.append(f"atempo={remaining:.5f}")

    if eff_duration is not None and speed > 0.0:
        eff_duration = eff_duration / speed

    # 3. Highpass & Lowpass EQ (Nyquist-safe)
    raw_hp = _parse_optional_float(params.get("highpassHz"))
    if raw_hp is not None and raw_hp > 0.0:
        hp_hz = max(20.0, min(4000.0, raw_hp))
        max_hp = sr * 0.45
        if hp_hz < max_hp:
            filters.append(f"highpass=f={hp_hz:.1f}")

    raw_lp = _parse_optional_float(params.get("lowpassHz"))
    if raw_lp is not None and raw_lp > 0.0:
        lp_hz = max(200.0, min(18000.0, raw_lp))
        if lp_hz < sr * 0.49:
            filters.append(f"lowpass=f={lp_hz:.1f}")

    # 4. Distortion (FFmpeg 9.1 soft-clip overdrive + optional bitcrusher grit)
    distortion = _clamp_float(params.get("distortion"), 0.0, 0.0, 1.0)
    if distortion > 1e-4:
        drive_db = 1.0 + distortion * 14.0
        threshold = max(0.15, 1.0 - distortion * 0.75)
        param = min(3.0, 1.0 + distortion * 1.8)
        output_level = max(0.55, 1.0 - distortion * 0.30)
        filters.append(f"volume={drive_db:.2f}dB")
        filters.append(
            f"asoftclip=type=tanh:threshold={threshold:.3f}:param={param:.3f}:output={output_level:.3f}"
        )
        if distortion >= 0.25:
            bits = max(3.0, 11.0 - distortion * 7.5)
            mix = min(0.60, (distortion - 0.20) * 0.75)
            filters.append(
                f"acrusher=level_in=1:level_out=1:bits={bits:.2f}:mix={mix:.3f}:mode=log"
            )

    # 5. Echo (aecho=in_gain:out_gain:delays:decays)
    raw_echo_delay = _parse_optional_float(params.get("echoDelayMs"))
    if raw_echo_delay is not None and raw_echo_delay > 0.0:
        delay_ms = max(10.0, min(1000.0, raw_echo_delay))
        decay = _clamp_float(params.get("echoDecay"), 0.30, 0.05, 0.85)
        filters.append(f"aecho=0.8:0.88:{delay_ms:.1f}:{decay:.3f}")

    # 6. Gain
    gain_db = _clamp_float(params.get("gainDb"), 0.0, -24.0, 24.0)
    if abs(gain_db) > 1e-4:
        filters.append(f"volume={gain_db:.2f}dB")

    # 7. EBU R128 loudness normalization (placed before fades so fades stay clean)
    if _parse_bool(params.get("loudnorm"), False):
        filters.append("loudnorm=I=-16:TP=-1.5:LRA=11")

    # 8. Fade-in & Fade-out
    fade_in = _clamp_float(params.get("fadeInSec"), 0.0, 0.0, 10.0)
    if fade_in > 1e-4:
        actual_fade_in = min(fade_in, eff_duration) if (eff_duration is not None and eff_duration > 0.0) else fade_in
        if actual_fade_in > 1e-4:
            filters.append(f"afade=t=in:st=0:d={actual_fade_in:.4f}")

    fade_out = _clamp_float(params.get("fadeOutSec"), 0.0, 0.0, 10.0)
    if fade_out > 1e-4 and eff_duration is not None and eff_duration > fade_out:
        fade_out_start = max(0.0, eff_duration - fade_out)
        filters.append(f"afade=t=out:st={fade_out_start:.4f}:d={fade_out:.4f}")

    return filters


def process_audio(
    input_path: Path | str,
    output_path: Path | str,
    fx: dict[str, Any] | str | None,
    output_format: str = "wav",
    sample_rate: int | None = None,
    channels: int | None = None,
) -> dict[str, Any]:
    """Process an audio file with FFmpeg using the given FX settings and output format.

    Returns:
        Dict with keys: ``ok``, ``outputPath``, ``durationSec``, ``sampleRate``,
        ``channels``, ``sizeBytes``, ``filterGraph`` (and ``error`` on failure).
    """
    in_path = Path(input_path)
    out_path = Path(output_path)
    fmt_key = str(output_format or "wav").strip().lower().lstrip(".")

    def _error_response(message: str, filter_graph: str = "") -> dict[str, Any]:
        return {
            "ok": False,
            "error": message,
            "outputPath": str(out_path),
            "durationSec": 0.0,
            "sampleRate": 0,
            "channels": 0,
            "sizeBytes": 0,
            "filterGraph": filter_graph,
        }

    if not in_path.is_file():
        return _error_response(f"Input audio file not found: {in_path}")

    spec = _FORMAT_SPECS.get(fmt_key)
    if spec is None:
        return _error_response(f"Unsupported output format '{output_format}'. Expected one of: wav, ogg, mp3.")

    ffmpeg_bin, _ = find_ffmpeg()
    if not ffmpeg_bin:
        return _error_response("FFmpeg executable not found on PATH or WinGet fallback locations.")

    target_sr = _clamp_int(sample_rate, spec["sample_rate"], 8000, 192000)
    target_channels = _clamp_int(channels, spec["channels"], 1, 2)

    input_info = probe_audio(in_path)
    in_duration = input_info["durationSec"] if input_info["durationSec"] > 0 else None
    in_sr = input_info["sampleRate"] if input_info["sampleRate"] > 0 else 44100

    filters = build_filter_chain(fx, duration_sec=in_duration, base_sample_rate=in_sr)
    filter_graph = ",".join(filters)

    out_path.parent.mkdir(parents=True, exist_ok=True)

    # Support safe in-place processing when input_path and output_path point to the same file.
    same_file = False
    try:
        same_file = in_path.resolve() == out_path.resolve()
    except OSError:
        same_file = False

    write_path = (
        out_path.with_name(f".{out_path.stem}.tmp.{os.getpid()}{out_path.suffix}")
        if same_file
        else out_path
    )

    cmd = [
        ffmpeg_bin,
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        str(in_path),
    ]
    if filter_graph:
        cmd.extend(["-af", filter_graph])
    cmd.extend([
        "-ar",
        str(target_sr),
        "-ac",
        str(target_channels),
        *spec["codec_args"],
        str(write_path),
    ])

    try:
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            timeout=60,
            creationflags=_SUBPROCESS_FLAGS,
        )
    except subprocess.TimeoutExpired:
        if same_file and write_path.exists():
            write_path.unlink(missing_ok=True)
        return _error_response("FFmpeg processing timed out after 60 seconds.", filter_graph)
    except OSError as exc:
        if same_file and write_path.exists():
            write_path.unlink(missing_ok=True)
        return _error_response(f"Failed to launch FFmpeg: {exc}", filter_graph)

    if proc.returncode != 0 or not write_path.is_file():
        if same_file and write_path.exists():
            write_path.unlink(missing_ok=True)
        stderr_msg = (proc.stderr or "").strip() or f"FFmpeg exited with code {proc.returncode}"
        return _error_response(stderr_msg, filter_graph)

    if same_file:
        try:
            os.replace(write_path, out_path)
        except OSError as exc:
            write_path.unlink(missing_ok=True)
            return _error_response(f"Failed to replace output file: {exc}", filter_graph)

    out_info = probe_audio(out_path)
    return {
        "ok": True,
        "outputPath": str(out_path),
        "durationSec": out_info["durationSec"],
        "sampleRate": out_info["sampleRate"],
        "channels": out_info["channels"],
        "sizeBytes": out_info["sizeBytes"],
        "filterGraph": filter_graph,
    }


__all__ = [
    "PRESETS",
    "build_filter_chain",
    "find_ffmpeg",
    "probe_audio",
    "process_audio",
]
