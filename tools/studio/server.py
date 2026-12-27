#!/usr/bin/env python3
"""
BaseNexus Web Studio local backend server (Python stdlib only).

Serves:
  - /                       -> tools/studio/index.html
  - /...                    -> static files under tools/studio/
  - /assets/...             -> read-only from src/main/resources/assets/basenexus/
  - /workspace/...          -> files under tools/studio/workspace/
  - /exports/...            -> files under tools/studio/exports/
  - GET  /api/geos          -> lists .geo.json files under assets/basenexus/geo/
  - GET  /api/geo?path      -> returns requested .geo.json (path-traversal safe)
  - GET  /api/textures      -> lists .png files under assets/basenexus/textures/{block,entity,item}/
  - POST /api/export        -> saves exported file strictly inside tools/studio/exports/
  - GET  /api/audio/list    -> lists mod/workspace/export audio files + FFmpeg status & presets
  - GET  /api/audio/probe   -> probes audio metadata via ffprobe
  - POST /api/audio/upload  -> uploads base64 audio into tools/studio/workspace/audio/
  - POST /api/audio/process -> processes audio with FFmpeg FX into workspace/audio or exports/audio
  - GET  /api/project/state -> loads persistent studio project state (re-hydrating slot PNGs)
  - POST /api/project/state -> saves persistent studio project state & slot PNGs atomically
  - GET  /api/project/snapshots -> lists saved project snapshots
  - POST /api/project/snapshot  -> saves a named project snapshot
  - POST /api/project/restore   -> restores a named snapshot as active project state
"""

from __future__ import annotations

import base64
import json
import mimetypes
import os
import re
import sys
import threading
from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, quote, unquote, urlparse

HOST = "0.0.0.0"
PORT = 8780
MAX_EXPORT_BYTES = 40 * 1024 * 1024  # 40 MiB

STUDIO_DIR = Path(__file__).resolve().parent
REPO_ROOT = STUDIO_DIR.parent.parent
ASSETS_DIR = (REPO_ROOT / "src" / "main" / "resources" / "assets" / "basenexus").resolve()
GEO_DIR = (ASSETS_DIR / "geo").resolve()
TEXTURES_DIR = (ASSETS_DIR / "textures").resolve()
MOD_SOUNDS_DIR = (ASSETS_DIR / "sounds").resolve()
MOD_VOICE_EN_DIR = (ASSETS_DIR / "voice" / "en").resolve()
MOD_VOICE_RU_DIR = (ASSETS_DIR / "voice" / "ru").resolve()

EXPORTS_DIR = (STUDIO_DIR / "exports").resolve()
EXPORTS_AUDIO_DIR = (EXPORTS_DIR / "audio").resolve()
WORKSPACE_DIR = (STUDIO_DIR / "workspace").resolve()
WORKSPACE_AUDIO_DIR = (WORKSPACE_DIR / "audio").resolve()
WORKSPACE_SLOTS_DIR = (WORKSPACE_DIR / "slots").resolve()
WORKSPACE_SNAPSHOTS_DIR = (WORKSPACE_DIR / "snapshots").resolve()
PROJECT_STATE_FILE = (WORKSPACE_DIR / "project_state.json").resolve()

try:
    from . import audio_fx  # type: ignore[no-redef]
except ImportError:
    if str(STUDIO_DIR) not in sys.path:
        sys.path.insert(0, str(STUDIO_DIR))
    import audio_fx  # type: ignore[no-redef]

ALLOWED_TEXTURE_SUBDIRS = ("block", "entity", "item")
ALLOWED_EXPORT_SUFFIXES = (".geo.json", "_glowmask.png", ".png", ".uv.json", ".java.txt", ".project.json", ".slots.json")
ALLOWED_AUDIO_EXTS = (".wav", ".ogg", ".mp3", ".flac", ".m4a")
ALLOWED_OUTPUT_AUDIO_FORMATS = ("wav", "ogg", "mp3")
SAFE_NAME_RE = re.compile(r"^[A-Za-z0-9._\-]+$")

AUDIO_SOURCE_DIRS: dict[str, Path] = {
    "mod_sounds": MOD_SOUNDS_DIR,
    "mod_voice_en": MOD_VOICE_EN_DIR,
    "mod_voice_ru": MOD_VOICE_RU_DIR,
    "workspace": WORKSPACE_AUDIO_DIR,
    "exports": EXPORTS_AUDIO_DIR,
}

EXPLICIT_MIME = {
    ".html": "text/html; charset=utf-8",
    ".htm": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".mjs": "application/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".txt": "text/plain; charset=utf-8",
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".svg": "image/svg+xml",
    ".ico": "image/x-icon",
    ".woff2": "font/woff2",
    ".wav": "audio/wav",
    ".ogg": "audio/ogg",
    ".mp3": "audio/mpeg",
    ".flac": "audio/flac",
    ".m4a": "audio/mp4",
}


def _guess_content_type(path: Path) -> str:
    lower = path.name.lower()
    if lower.endswith(".geo.json") or lower.endswith(".uv.json") or lower.endswith(".project.json") or lower.endswith(".slots.json"):
        return "application/json; charset=utf-8"
    if lower.endswith(".java.txt"):
        return "text/plain; charset=utf-8"
    ext = path.suffix.lower()
    if ext in EXPLICIT_MIME:
        return EXPLICIT_MIME[ext]
    guessed, _ = mimetypes.guess_type(str(path))
    return guessed or "application/octet-stream"


def _is_within(child: Path, parent: Path) -> bool:
    try:
        child.resolve().relative_to(parent.resolve())
        return True
    except ValueError:
        return False


def _safe_resolve(base: Path, rel_path: str) -> Path | None:
    if not rel_path or "\x00" in rel_path:
        return None
    normalized = unquote(rel_path).replace("\\", "/").lstrip("/")
    # Reject drive letters or explicit parent segments before resolving.
    if ":" in normalized:
        return None
    parts = [p for p in normalized.split("/") if p]
    if any(p == ".." for p in parts):
        return None
    candidate = (base / Path(*parts)).resolve() if parts else base.resolve()
    if not _is_within(candidate, base):
        return None
    return candidate


def _list_geos() -> list[dict[str, str]]:
    results: list[dict[str, str]] = []
    if not GEO_DIR.is_dir():
        return results
    for path in sorted(GEO_DIR.rglob("*.geo.json")):
        if not path.is_file() or not _is_within(path, GEO_DIR):
            continue
        rel_to_geo = path.relative_to(GEO_DIR).as_posix()
        rel_to_assets = path.relative_to(ASSETS_DIR).as_posix()
        category = rel_to_geo.split("/", 1)[0] if "/" in rel_to_geo else "root"
        results.append(
            {
                "name": path.name,
                "path": rel_to_geo,
                "assetPath": f"/assets/{rel_to_assets}",
                "category": category,
            }
        )
    return results


def _list_textures() -> list[dict[str, str]]:
    results: list[dict[str, str]] = []
    if not TEXTURES_DIR.is_dir():
        return results
    for sub in ALLOWED_TEXTURE_SUBDIRS:
        sub_dir = (TEXTURES_DIR / sub).resolve()
        if not sub_dir.is_dir() or not _is_within(sub_dir, TEXTURES_DIR):
            continue
        for path in sorted(sub_dir.rglob("*.png")):
            if not path.is_file() or not _is_within(path, sub_dir):
                continue
            rel_to_tex = path.relative_to(TEXTURES_DIR).as_posix()
            rel_to_assets = path.relative_to(ASSETS_DIR).as_posix()
            results.append(
                {
                    "name": path.name,
                    "path": rel_to_tex,
                    "assetPath": f"/assets/{rel_to_assets}",
                    "category": sub,
                }
            )
    return results


def _sanitize_export_filename(raw_name: str) -> str | None:
    if not isinstance(raw_name, str):
        return None
    name = raw_name.strip()
    if not name or "\x00" in name:
        return None
    # Strictly single filename inside exports/ (no subdirectories or traversal).
    if "/" in name or "\\" in name or ":" in name or ".." in name:
        return None
    if not SAFE_NAME_RE.match(name):
        return None
    if name.startswith("."):
        return None
    lower = name.lower()
    if not any(lower.endswith(suffix) for suffix in ALLOWED_EXPORT_SUFFIXES):
        return None
    return name


def _sanitize_audio_filename(raw_name: str, force_ext: str | None = None) -> str | None:
    if not isinstance(raw_name, str):
        return None
    name = raw_name.strip()
    if not name or "\x00" in name:
        return None
    # Reject any path separators, drive letters, or parent traversal segments.
    if "/" in name or "\\" in name or ":" in name or ".." in name:
        return None

    if force_ext is not None:
        ext = "." + str(force_ext).strip().lower().lstrip(".")
        if ext not in ALLOWED_AUDIO_EXTS:
            return None
        lower = name.lower()
        if lower.endswith(ext):
            stem = name[: -len(ext)]
        else:
            existing_ext = Path(name).suffix.lower()
            stem = name[: -len(existing_ext)] if existing_ext in ALLOWED_AUDIO_EXTS else name
    else:
        ext = Path(name).suffix.lower()
        if ext not in ALLOWED_AUDIO_EXTS:
            return None
        stem = name[: -len(ext)]

    clean_stem = re.sub(r"[^A-Za-z0-9._\-]+", "_", stem)
    clean_stem = re.sub(r"\.{2,}", "_", clean_stem)
    clean_stem = clean_stem.strip("._-")
    if not clean_stem or not any(ch.isalnum() for ch in clean_stem):
        return None
    if len(clean_stem) > 120:
        clean_stem = clean_stem[:120].rstrip("._-")
        if not clean_stem:
            return None

    final_name = f"{clean_stem}{ext}"
    if final_name.startswith(".") or ".." in final_name or not SAFE_NAME_RE.match(final_name):
        return None
    return final_name


def _sanitize_identifier(raw_name: str, max_len: int = 80) -> str | None:
    if not isinstance(raw_name, str):
        return None
    name = raw_name.strip()
    if not name or "\x00" in name:
        return None
    if "/" in name or "\\" in name or ":" in name or ".." in name:
        return None
    clean = re.sub(r"[^A-Za-z0-9._\-]+", "_", name)
    clean = re.sub(r"\.{2,}", "_", clean)
    clean = clean.strip("._-")
    if not clean or not any(ch.isalnum() for ch in clean):
        return None
    if len(clean) > max_len:
        clean = clean[:max_len].rstrip("._-")
        if not clean:
            return None
    if clean.startswith(".") or ".." in clean or not SAFE_NAME_RE.match(clean):
        return None
    return clean


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _atomic_write_bytes(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = path.with_name(f".{path.name}.tmp.{os.getpid()}.{threading.get_ident()}")
    try:
        tmp_path.write_bytes(data)
        os.replace(tmp_path, path)
    except Exception:
        try:
            tmp_path.unlink(missing_ok=True)
        except OSError:
            pass
        raise


def _decode_base64_payload(raw_value: str) -> bytes:
    text = raw_value.strip()
    if text.startswith("data:"):
        if "," not in text:
            raise ValueError("Malformed data URL")
        text = text.split(",", 1)[1]
    text = re.sub(r"\s+", "", text)
    return base64.b64decode(text, validate=True)


def _encode_png_data_url(data: bytes) -> str:
    return "data:image/png;base64," + base64.b64encode(data).decode("ascii")


def _list_audio_dir(
    base_dir: Path,
    source_type: str,
    url_prefix: str,
    default_category: str,
) -> list[dict[str, Any]]:
    results: list[dict[str, Any]] = []
    if not base_dir.is_dir():
        return results
    for path in sorted(base_dir.rglob("*")):
        if not path.is_file() or not _is_within(path, base_dir):
            continue
        ext = path.suffix.lower()
        if ext not in ALLOWED_AUDIO_EXTS:
            continue
        rel_path = path.relative_to(base_dir).as_posix()
        category = rel_path.split("/", 1)[0] if "/" in rel_path else default_category
        try:
            size_bytes = path.stat().st_size
        except OSError:
            size_bytes = 0
        results.append(
            {
                "name": path.name,
                "relPath": rel_path,
                "category": category,
                "sourceType": source_type,
                "url": f"{url_prefix}/{quote(rel_path, safe='/')}",
                "sizeBytes": size_bytes,
                "ext": ext,
            }
        )
    return results


def _list_audio() -> dict[str, Any]:
    ffmpeg_bin, _ = audio_fx.find_ffmpeg()
    return {
        "ffmpegAvailable": bool(ffmpeg_bin),
        "presets": audio_fx.PRESETS,
        "sounds": _list_audio_dir(MOD_SOUNDS_DIR, "mod_sounds", "/assets/sounds", "sounds"),
        "voice_en": _list_audio_dir(MOD_VOICE_EN_DIR, "mod_voice_en", "/assets/voice/en", "voice_en"),
        "voice_ru": _list_audio_dir(MOD_VOICE_RU_DIR, "mod_voice_ru", "/assets/voice/ru", "voice_ru"),
        "workspace": _list_audio_dir(WORKSPACE_AUDIO_DIR, "workspace", "/workspace/audio", "workspace"),
        "exports": _list_audio_dir(EXPORTS_AUDIO_DIR, "exports", "/exports/audio", "exports"),
    }


def _resolve_audio_source(
    source_type: str | None,
    rel_path: str | None,
    source_url: str | None = None,
) -> tuple[Path | None, HTTPStatus, str]:
    resolved: Path | None = None

    if source_type and rel_path:
        base_dir = AUDIO_SOURCE_DIRS.get(source_type.strip())
        if base_dir is None:
            return None, HTTPStatus.BAD_REQUEST, f"Unknown sourceType '{source_type}'"
        resolved = _safe_resolve(base_dir, rel_path)
        if resolved is None:
            return None, HTTPStatus.FORBIDDEN, "Invalid audio path"
    elif source_url:
        parsed_url = urlparse(str(source_url).strip())
        url_path = parsed_url.path
        if url_path.startswith("/assets/"):
            resolved = _safe_resolve(ASSETS_DIR, url_path[len("/assets/"):])
        elif url_path.startswith("/workspace/"):
            resolved = _safe_resolve(WORKSPACE_DIR, url_path[len("/workspace/"):])
        elif url_path.startswith("/exports/"):
            resolved = _safe_resolve(EXPORTS_DIR, url_path[len("/exports/"):])
        else:
            return None, HTTPStatus.FORBIDDEN, "Unsupported sourceUrl prefix"
        if resolved is None:
            return None, HTTPStatus.FORBIDDEN, "Invalid sourceUrl path"
    else:
        return None, HTTPStatus.BAD_REQUEST, "Provide either (sourceType, relPath) or sourceUrl"

    if resolved.suffix.lower() not in ALLOWED_AUDIO_EXTS:
        return None, HTTPStatus.BAD_REQUEST, "Requested file is not an allowed audio format"

    return resolved, HTTPStatus.OK, ""


def _parse_byte_range(range_header: str, total_size: int) -> tuple[int, int] | None:
    """Parse a single HTTP byte range header. Returns (start, end) inclusive, or None if invalid/unsatisfiable."""
    spec = range_header.strip()
    if not spec.lower().startswith("bytes="):
        return None
    first_range = spec[6:].split(",", 1)[0].strip()
    if "-" not in first_range or total_size <= 0:
        return None
    start_str, end_str = first_range.split("-", 1)
    start_str = start_str.strip()
    end_str = end_str.strip()

    try:
        if not start_str:
            # Suffix byte range: bytes=-N
            if not end_str:
                return None
            suffix_len = int(end_str)
            if suffix_len <= 0:
                return None
            start = max(0, total_size - suffix_len)
            end = total_size - 1
        else:
            start = int(start_str)
            if start < 0 or start >= total_size:
                return None
            if not end_str:
                end = total_size - 1
            else:
                end = int(end_str)
                if end < start:
                    return None
                end = min(end, total_size - 1)
    except ValueError:
        return None

    return start, end


def _load_project_state() -> dict[str, Any] | None:
    if not PROJECT_STATE_FILE.is_file():
        return None
    raw_text = PROJECT_STATE_FILE.read_text(encoding="utf-8")
    state = json.loads(raw_text)
    if not isinstance(state, dict):
        return None

    slots_png_files = state.get("slotsPngFiles")
    if isinstance(slots_png_files, dict):
        rehydrated: dict[str, dict[str, str]] = {}
        existing_inline = state.get("slotsPng")
        if isinstance(existing_inline, dict):
            for k, v in existing_inline.items():
                if isinstance(v, dict):
                    rehydrated[str(k)] = dict(v)

        for slot_id, refs in slots_png_files.items():
            if not isinstance(refs, dict):
                continue
            slot_entry = dict(rehydrated.get(str(slot_id), {}))
            for kind in ("albedo", "glow"):
                fname = refs.get(kind)
                if not isinstance(fname, str) or not fname:
                    continue
                fpath = _safe_resolve(WORKSPACE_SLOTS_DIR, fname)
                if fpath is not None and fpath.is_file():
                    try:
                        slot_entry[kind] = _encode_png_data_url(fpath.read_bytes())
                    except OSError:
                        pass
            if slot_entry:
                rehydrated[str(slot_id)] = slot_entry
        state["slotsPng"] = rehydrated

    return state


def _save_project_state(raw_state: dict[str, Any]) -> tuple[str, int]:
    state_to_save = dict(raw_state)
    saved_at = str(state_to_save.get("savedAt") or "").strip() or _utc_now_iso()
    state_to_save["savedAt"] = saved_at

    slots_png = state_to_save.pop("slotsPng", None)
    if isinstance(slots_png, dict):
        WORKSPACE_SLOTS_DIR.mkdir(parents=True, exist_ok=True)
        slots_png_files: dict[str, dict[str, str]] = {}
        for slot_id, slot_data in slots_png.items():
            safe_slot_id = _sanitize_identifier(str(slot_id))
            if safe_slot_id is None or not isinstance(slot_data, dict):
                continue
            entry: dict[str, str] = {}
            for kind, suffix in (("albedo", ".png"), ("glow", "_glowmask.png")):
                raw_val = slot_data.get(kind)
                if not isinstance(raw_val, str) or not raw_val.strip():
                    continue
                png_bytes = _decode_base64_payload(raw_val)
                if len(png_bytes) > MAX_EXPORT_BYTES:
                    raise ValueError(f"Slot '{slot_id}' {kind} PNG exceeds max size")
                fname = f"{safe_slot_id}{suffix}"
                fpath = (WORKSPACE_SLOTS_DIR / fname).resolve()
                if not _is_within(fpath, WORKSPACE_SLOTS_DIR):
                    raise ValueError(f"Invalid slot path for '{slot_id}'")
                _atomic_write_bytes(fpath, png_bytes)
                entry[kind] = fname
            if entry:
                slots_png_files[str(slot_id)] = entry
        state_to_save["slotsPngFiles"] = slots_png_files

    state_bytes = json.dumps(state_to_save, ensure_ascii=False, indent=2).encode("utf-8")
    _atomic_write_bytes(PROJECT_STATE_FILE, state_bytes)
    return saved_at, len(state_bytes)


def _list_snapshots() -> list[dict[str, Any]]:
    snapshots: list[dict[str, Any]] = []
    if not WORKSPACE_SNAPSHOTS_DIR.is_dir():
        return snapshots
    for path in sorted(WORKSPACE_SNAPSHOTS_DIR.glob("*.json")):
        if not path.is_file() or path.name.startswith(".") or not _is_within(path, WORKSPACE_SNAPSHOTS_DIR):
            continue
        try:
            st = path.stat()
            size_bytes = st.st_size
            fallback_saved_at = datetime.fromtimestamp(st.st_mtime, tz=timezone.utc).isoformat().replace("+00:00", "Z")
        except OSError:
            size_bytes = 0
            fallback_saved_at = ""
        saved_at = fallback_saved_at
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            if isinstance(data, dict) and isinstance(data.get("savedAt"), str) and data["savedAt"].strip():
                saved_at = data["savedAt"].strip()
        except (OSError, json.JSONDecodeError, UnicodeDecodeError):
            pass
        snapshots.append(
            {
                "name": path.stem,
                "savedAt": saved_at,
                "sizeBytes": size_bytes,
            }
        )
    snapshots.sort(key=lambda item: (item.get("savedAt", ""), item.get("name", "")), reverse=True)
    return snapshots


class StudioHandler(BaseHTTPRequestHandler):
    server_version = "BaseNexusStudio/1.1"

    def log_message(self, format: str, *args) -> None:
        try:
            sys.stdout.write(f"[studio] {self.address_string()} - {format % args}\n")
            sys.stdout.flush()
        except OSError:
            pass

    def _send_json(self, status: int, payload: object) -> None:
        body = json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        try:
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def _read_json_body(self) -> dict[str, Any] | None:
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Invalid Content-Length"})
            return None

        if length <= 0 or length > MAX_EXPORT_BYTES:
            self._send_json(
                HTTPStatus.REQUEST_ENTITY_TOO_LARGE if length > MAX_EXPORT_BYTES else HTTPStatus.BAD_REQUEST,
                {"error": f"Payload size must be between 1 and {MAX_EXPORT_BYTES} bytes"},
            )
            return None

        try:
            raw_body = self.rfile.read(length)
            payload = json.loads(raw_body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": f"Invalid JSON body: {exc}"})
            return None

        if not isinstance(payload, dict):
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Expected JSON object"})
            return None

        return payload

    def _send_file(self, path: Path, cache_control: str = "no-store") -> None:
        try:
            total_size = path.stat().st_size
        except OSError:
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "File not readable"})
            return

        content_type = _guess_content_type(path)
        range_header = self.headers.get("Range")

        if range_header and range_header.strip().lower().startswith("bytes="):
            byte_range = _parse_byte_range(range_header, total_size)
            if byte_range is None:
                self.send_response(HTTPStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                self.send_header("Content-Range", f"bytes */{total_size}")
                self.send_header("Accept-Ranges", "bytes")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return

            start, end = byte_range
            chunk_len = end - start + 1
            try:
                with path.open("rb") as fh:
                    fh.seek(start)
                    data = fh.read(chunk_len)
            except OSError:
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "File not readable"})
                return

            self.send_response(HTTPStatus.PARTIAL_CONTENT)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Content-Range", f"bytes {start}-{start + len(data) - 1}/{total_size}")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Cache-Control", cache_control)
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            try:
                self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                pass
            return

        try:
            data = path.read_bytes()
        except OSError:
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "File not readable"})
            return
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Cache-Control", cache_control)
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def _handle_get_geo(self, query: dict[str, list[str]]) -> None:
        raw_values = query.get("path")
        if not raw_values or not raw_values[0]:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Missing 'path' query parameter"})
            return
        req_path = unquote(raw_values[0]).replace("\\", "/").lstrip("/")
        # Tolerate optional leading prefixes.
        for prefix in ("assets/basenexus/geo/", "assets/geo/", "geo/"):
            if req_path.startswith(prefix):
                req_path = req_path[len(prefix):]
                break
        if not req_path.lower().endswith(".geo.json"):
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Only .geo.json files are allowed"})
            return
        target = _safe_resolve(GEO_DIR, req_path)
        if target is None:
            self._send_json(HTTPStatus.FORBIDDEN, {"error": "Invalid path"})
            return
        if not target.is_file():
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Geo file not found"})
            return
        self._send_file(target)

    def _handle_get_audio_probe(self, query: dict[str, list[str]]) -> None:
        source_type = (query.get("sourceType") or [""])[0]
        rel_path = (query.get("relPath") or [""])[0]
        source_url = (query.get("sourceUrl") or [""])[0]
        target, status, err = _resolve_audio_source(source_type or None, rel_path or None, source_url or None)
        if target is None:
            self._send_json(status, {"ok": False, "error": err})
            return
        if not target.is_file():
            self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "Audio file not found"})
            return
        probe = audio_fx.probe_audio(target)
        self._send_json(HTTPStatus.OK, {"ok": True, "probe": probe})

    def _handle_get_project_state(self) -> None:
        if not PROJECT_STATE_FILE.is_file():
            self._send_json(HTTPStatus.OK, {"exists": False, "state": None})
            return
        try:
            state = _load_project_state()
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": f"Failed to read project state: {exc}"})
            return
        if state is None:
            self._send_json(HTTPStatus.OK, {"exists": False, "state": None})
            return
        self._send_json(HTTPStatus.OK, {"exists": True, "state": state})

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        route = parsed.path

        if route == "/api/geos":
            self._send_json(HTTPStatus.OK, {"files": _list_geos()})
            return

        if route == "/api/geo":
            self._handle_get_geo(parse_qs(parsed.query))
            return

        if route == "/api/textures":
            self._send_json(HTTPStatus.OK, {"files": _list_textures()})
            return

        if route == "/api/audio/list":
            self._send_json(HTTPStatus.OK, _list_audio())
            return

        if route == "/api/audio/probe":
            self._handle_get_audio_probe(parse_qs(parsed.query))
            return

        if route == "/api/project/state":
            self._handle_get_project_state()
            return

        if route == "/api/project/snapshots":
            self._send_json(HTTPStatus.OK, {"snapshots": _list_snapshots()})
            return

        if route.startswith("/assets/"):
            rel = route[len("/assets/"):]
            target = _safe_resolve(ASSETS_DIR, rel)
            if target is None:
                self._send_json(HTTPStatus.FORBIDDEN, {"error": "Invalid asset path"})
                return
            if not target.is_file():
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Asset not found"})
                return
            self._send_file(target, cache_control="no-cache")
            return

        if route.startswith("/workspace/"):
            rel = route[len("/workspace/"):]
            target = _safe_resolve(WORKSPACE_DIR, rel)
            if target is None:
                self._send_json(HTTPStatus.FORBIDDEN, {"error": "Invalid workspace path"})
                return
            if not target.is_file():
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Workspace file not found"})
                return
            self._send_file(target, cache_control="no-store")
            return

        if route.startswith("/exports/"):
            rel = route[len("/exports/"):]
            target = _safe_resolve(EXPORTS_DIR, rel)
            if target is None:
                self._send_json(HTTPStatus.FORBIDDEN, {"error": "Invalid export path"})
                return
            if not target.is_file():
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Export file not found"})
                return
            self._send_file(target, cache_control="no-store")
            return

        # Static files from tools/studio/
        if route in ("/", ""):
            index_path = (STUDIO_DIR / "index.html").resolve()
            if index_path.is_file() and _is_within(index_path, STUDIO_DIR):
                self._send_file(index_path)
            else:
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "index.html not found"})
            return

        rel = route.lstrip("/")
        # Prevent reading server source or exports arbitrarily via static traversal edge cases.
        target = _safe_resolve(STUDIO_DIR, rel)
        if target is None:
            self._send_json(HTTPStatus.FORBIDDEN, {"error": "Invalid path"})
            return
        if target.is_dir():
            index_candidate = (target / "index.html").resolve()
            if index_candidate.is_file() and _is_within(index_candidate, STUDIO_DIR):
                self._send_file(index_candidate)
                return
            self._send_json(HTTPStatus.FORBIDDEN, {"error": "Directory listing disabled"})
            return
        if not target.is_file():
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Not found"})
            return
        self._send_file(target)

    def _handle_post_export(self, payload: dict[str, Any]) -> None:
        filename = _sanitize_export_filename(payload.get("filename", ""))
        if filename is None:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {
                    "error": (
                        "Invalid filename. Use simple name ending with "
                        ".geo.json, .png, _glowmask.png, .uv.json, .java.txt, .project.json, or .slots.json"
                    )
                },
            )
            return

        raw_content = payload.get("content")
        encoding = str(payload.get("encoding", "")).lower()
        is_base64 = encoding == "base64" or bool(payload.get("base64"))

        if raw_content is None and isinstance(payload.get("dataUrl"), str):
            raw_content = payload["dataUrl"]

        try:
            if filename.lower().endswith(".png"):
                if not isinstance(raw_content, str):
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": "PNG content must be a base64 string or data URL"})
                    return
                b64_data = raw_content
                if b64_data.startswith("data:"):
                    if "," not in b64_data:
                        self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Malformed data URL"})
                        return
                    b64_data = b64_data.split(",", 1)[1]
                data_bytes = base64.b64decode(b64_data, validate=True)
            elif is_base64:
                if not isinstance(raw_content, str):
                    self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Base64 content must be a string"})
                    return
                data_bytes = base64.b64decode(raw_content, validate=True)
            elif isinstance(raw_content, (dict, list)):
                data_bytes = json.dumps(raw_content, ensure_ascii=False, indent=2).encode("utf-8")
            elif isinstance(raw_content, str):
                data_bytes = raw_content.encode("utf-8")
            else:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Missing or invalid 'content' field"})
                return
        except Exception as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"error": f"Failed to decode content: {exc}"})
            return

        if len(data_bytes) > MAX_EXPORT_BYTES:
            self._send_json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"error": "Decoded file exceeds max size"})
            return

        EXPORTS_DIR.mkdir(parents=True, exist_ok=True)
        out_path = (EXPORTS_DIR / filename).resolve()
        if not _is_within(out_path, EXPORTS_DIR):
            self._send_json(HTTPStatus.FORBIDDEN, {"error": "Export path escapes exports directory"})
            return

        try:
            out_path.write_bytes(data_bytes)
        except OSError as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": f"Write failed: {exc}"})
            return

        rel_saved = out_path.relative_to(REPO_ROOT).as_posix() if _is_within(out_path, REPO_ROOT) else str(out_path)
        self._send_json(
            HTTPStatus.OK,
            {
                "ok": True,
                "filename": filename,
                "bytes": len(data_bytes),
                "savedPath": rel_saved,
                "url": f"/exports/{filename}",
            },
        )

    def _handle_post_audio_upload(self, payload: dict[str, Any]) -> None:
        safe_name = _sanitize_audio_filename(payload.get("filename", ""))
        if safe_name is None:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "Invalid audio filename. Allowed extensions: .wav, .ogg, .mp3, .flac, .m4a"},
            )
            return

        raw_b64 = payload.get("dataBase64")
        if not isinstance(raw_b64, str) or not raw_b64.strip():
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Missing or invalid 'dataBase64' field"})
            return

        try:
            data_bytes = _decode_base64_payload(raw_b64)
        except Exception as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": f"Failed to decode base64 audio: {exc}"})
            return

        if not data_bytes:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Audio payload is empty"})
            return
        if len(data_bytes) > MAX_EXPORT_BYTES:
            self._send_json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"ok": False, "error": "Decoded audio exceeds max size"})
            return

        WORKSPACE_AUDIO_DIR.mkdir(parents=True, exist_ok=True)
        out_path = (WORKSPACE_AUDIO_DIR / safe_name).resolve()
        if not _is_within(out_path, WORKSPACE_AUDIO_DIR) or _is_within(out_path, ASSETS_DIR):
            self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Upload path escapes workspace audio directory"})
            return

        try:
            _atomic_write_bytes(out_path, data_bytes)
        except OSError as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Write failed: {exc}"})
            return

        raw_cat = payload.get("category")
        category = _sanitize_identifier(raw_cat, max_len=40) if isinstance(raw_cat, str) and raw_cat.strip() else "workspace"
        if not category:
            category = "workspace"

        probe = audio_fx.probe_audio(out_path)
        item = {
            "name": safe_name,
            "relPath": safe_name,
            "category": category,
            "sourceType": "workspace",
            "url": f"/workspace/audio/{quote(safe_name, safe='/')}",
            "sizeBytes": len(data_bytes),
            "ext": out_path.suffix.lower(),
            "probe": probe,
        }
        self._send_json(HTTPStatus.OK, {"ok": True, "item": item})

    def _handle_post_audio_process(self, payload: dict[str, Any]) -> None:
        source_type = payload.get("sourceType")
        rel_path = payload.get("relPath")
        source_url = payload.get("sourceUrl")

        src_path, status, err = _resolve_audio_source(
            str(source_type) if source_type else None,
            str(rel_path) if rel_path else None,
            str(source_url) if source_url else None,
        )
        if src_path is None:
            self._send_json(status, {"ok": False, "error": err})
            return
        if not src_path.is_file():
            self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": "Source audio file not found"})
            return

        fmt = str(payload.get("format") or "wav").strip().lower().lstrip(".")
        if fmt not in ALLOWED_OUTPUT_AUDIO_FORMATS:
            self._send_json(
                HTTPStatus.BAD_REQUEST,
                {"ok": False, "error": "Invalid output format. Allowed: wav, ogg, mp3"},
            )
            return

        raw_out_name = payload.get("outputName")
        if raw_out_name is None or (isinstance(raw_out_name, str) and not raw_out_name.strip()):
            raw_out_name = f"{src_path.stem}_fx.{fmt}"
        safe_out_name = _sanitize_audio_filename(str(raw_out_name), force_ext=fmt)
        if safe_out_name is None:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Invalid outputName"})
            return

        save_to = str(payload.get("saveTo") or "workspace").strip().lower()
        if save_to == "exports":
            target_dir = EXPORTS_AUDIO_DIR
            url_prefix = "/exports/audio"
            out_source_type = "exports"
        else:
            target_dir = WORKSPACE_AUDIO_DIR
            url_prefix = "/workspace/audio"
            out_source_type = "workspace"

        target_dir.mkdir(parents=True, exist_ok=True)
        out_path = (target_dir / safe_out_name).resolve()
        if not _is_within(out_path, target_dir) or _is_within(out_path, ASSETS_DIR):
            self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Output path is not allowed"})
            return

        res = audio_fx.process_audio(
            input_path=src_path,
            output_path=out_path,
            fx=payload.get("fx"),
            output_format=fmt,
            sample_rate=payload.get("sampleRate"),
            channels=payload.get("channels"),
        )
        if not res.get("ok"):
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, res)
            return

        out_url = f"{url_prefix}/{quote(safe_out_name, safe='/')}"
        rel_out_path = out_path.relative_to(REPO_ROOT).as_posix() if _is_within(out_path, REPO_ROOT) else str(out_path)
        item = {
            "name": safe_out_name,
            "relPath": safe_out_name,
            "category": out_source_type,
            "sourceType": out_source_type,
            "url": out_url,
            "sizeBytes": res["sizeBytes"],
            "ext": out_path.suffix.lower(),
        }
        self._send_json(
            HTTPStatus.OK,
            {
                "ok": True,
                "filename": safe_out_name,
                "url": out_url,
                "outputPath": rel_out_path,
                "durationSec": res["durationSec"],
                "sampleRate": res["sampleRate"],
                "channels": res["channels"],
                "sizeBytes": res["sizeBytes"],
                "filterGraph": res["filterGraph"],
                "item": item,
            },
        )

    def _handle_post_project_state(self, payload: dict[str, Any]) -> None:
        state_obj = payload
        if (
            isinstance(payload.get("state"), dict)
            and not any(k in payload for k in ("model", "slotsPng", "audio", "ui", "tools"))
        ):
            state_obj = payload["state"]

        try:
            saved_at, num_bytes = _save_project_state(state_obj)
        except ValueError as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(exc)})
            return
        except OSError as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Failed to save project state: {exc}"})
            return

        self._send_json(HTTPStatus.OK, {"ok": True, "savedAt": saved_at, "bytes": num_bytes})

    def _handle_post_project_snapshot(self, payload: dict[str, Any]) -> None:
        raw_name = payload.get("name", "")
        if isinstance(raw_name, str) and raw_name.strip().lower().endswith(".json") and "/" not in raw_name and "\\" not in raw_name and ".." not in raw_name:
            raw_name = raw_name.strip()[:-5]
        safe_name = _sanitize_identifier(raw_name)
        if safe_name is None:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Missing or invalid snapshot name"})
            return

        raw_state = payload.get("state")
        if raw_state is None:
            try:
                active = _load_project_state()
            except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
                self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Failed to read active state: {exc}"})
                return
            snap_state: dict[str, Any] = active if isinstance(active, dict) else {}
        elif isinstance(raw_state, dict):
            snap_state = dict(raw_state)
        else:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "'state' must be a JSON object"})
            return

        saved_at = str(snap_state.get("savedAt") or "").strip() or _utc_now_iso()
        snap_state["savedAt"] = saved_at

        WORKSPACE_SNAPSHOTS_DIR.mkdir(parents=True, exist_ok=True)
        snap_path = (WORKSPACE_SNAPSHOTS_DIR / f"{safe_name}.json").resolve()
        if not _is_within(snap_path, WORKSPACE_SNAPSHOTS_DIR):
            self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Invalid snapshot path"})
            return

        try:
            snap_bytes = json.dumps(snap_state, ensure_ascii=False, indent=2).encode("utf-8")
            _atomic_write_bytes(snap_path, snap_bytes)
        except OSError as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Failed to write snapshot: {exc}"})
            return

        self._send_json(HTTPStatus.OK, {"ok": True, "name": safe_name, "savedAt": saved_at})

    def _handle_post_project_restore(self, payload: dict[str, Any]) -> None:
        raw_name = payload.get("name", "")
        if isinstance(raw_name, str) and raw_name.strip().lower().endswith(".json") and "/" not in raw_name and "\\" not in raw_name and ".." not in raw_name:
            raw_name = raw_name.strip()[:-5]
        safe_name = _sanitize_identifier(raw_name)
        if safe_name is None:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": "Missing or invalid snapshot name"})
            return

        snap_path = _safe_resolve(WORKSPACE_SNAPSHOTS_DIR, f"{safe_name}.json")
        if snap_path is None:
            self._send_json(HTTPStatus.FORBIDDEN, {"ok": False, "error": "Invalid snapshot path"})
            return
        if not snap_path.is_file():
            self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": f"Snapshot '{safe_name}' not found"})
            return

        try:
            snap_state = json.loads(snap_path.read_text(encoding="utf-8"))
        except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Failed to load snapshot: {exc}"})
            return

        if not isinstance(snap_state, dict):
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": "Snapshot file does not contain a JSON object"})
            return

        try:
            _save_project_state(snap_state)
            restored = _load_project_state()
        except ValueError as exc:
            self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(exc)})
            return
        except OSError as exc:
            self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"ok": False, "error": f"Failed to restore snapshot: {exc}"})
            return

        self._send_json(HTTPStatus.OK, {"ok": True, "state": restored if restored is not None else snap_state})

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        route = parsed.path

        if route not in (
            "/api/export",
            "/api/audio/upload",
            "/api/audio/process",
            "/api/project/state",
            "/api/project/snapshot",
            "/api/project/restore",
        ):
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Unknown API endpoint"})
            return

        payload = self._read_json_body()
        if payload is None:
            return

        if route == "/api/export":
            self._handle_post_export(payload)
        elif route == "/api/audio/upload":
            self._handle_post_audio_upload(payload)
        elif route == "/api/audio/process":
            self._handle_post_audio_process(payload)
        elif route == "/api/project/state":
            self._handle_post_project_state(payload)
        elif route == "/api/project/snapshot":
            self._handle_post_project_snapshot(payload)
        elif route == "/api/project/restore":
            self._handle_post_project_restore(payload)


def _list_lan_urls(port: int) -> list[str]:
    import socket
    urls = [f"http://127.0.0.1:{port}/"]
    seen = {"127.0.0.1"}
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, family=socket.AF_INET):
            ip = info[4][0]
            if ip not in seen and not ip.startswith("169.254."):
                seen.add(ip)
                urls.append(f"http://{ip}:{port}/")
    except OSError:
        pass
    return urls


def main() -> int:
    for directory in (
        EXPORTS_DIR,
        EXPORTS_AUDIO_DIR,
        WORKSPACE_DIR,
        WORKSPACE_AUDIO_DIR,
        WORKSPACE_SLOTS_DIR,
        WORKSPACE_SNAPSHOTS_DIR,
    ):
        directory.mkdir(parents=True, exist_ok=True)
    server = ThreadingHTTPServer((HOST, PORT), StudioHandler)
    print(f"BaseNexus Web Studio serving on {HOST}:{PORT}:")
    for u in _list_lan_urls(PORT):
        print(f"  Open URL    : {u}")
    print(f"  Studio root : {STUDIO_DIR}")
    print(f"  Assets (RO) : {ASSETS_DIR}")
    print(f"  Workspace   : {WORKSPACE_DIR}")
    print(f"  Exports dir : {EXPORTS_DIR}")
    print("Press Ctrl+C to stop.")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down BaseNexus Web Studio...")
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
