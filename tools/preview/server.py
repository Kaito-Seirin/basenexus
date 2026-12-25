#!/usr/bin/env python3
"""
Local read/write preview server for BaseNexus (tools/preview/).
Serves:
  - /               -> tools/preview/index.html
  - /three.min.js   -> tools/preview/three.min.js
  - /assets/...     -> src/main/resources/assets/basenexus/...
  - GET /api/dump   -> tools/preview/mc_dump.json (or empty schema if not dumped yet)
  - GET /api/assets -> discovered geo, block/gui/item textures, sounds, voice clips
  - GET /api/state  -> tools/preview/state.json
  - POST /api/save  -> writes tools/preview/state.json and tools/preview/markup.png
"""
from __future__ import annotations

import base64
import json
import mimetypes
import os
import sys
import urllib.parse
import webbrowser
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

PREVIEW_DIR = Path(__file__).resolve().parent
REPO_ROOT = PREVIEW_DIR.parent.parent
ASSETS_DIR = REPO_ROOT / "src" / "main" / "resources" / "assets" / "basenexus"
DUMP_PATH = PREVIEW_DIR / "mc_dump.json"
STATE_PATH = PREVIEW_DIR / "state.json"
MARKUP_PATH = PREVIEW_DIR / "markup.png"

HOST = "127.0.0.1"
PORT = 8765


def rel_list(subdir: str, exts: tuple[str, ...]) -> list[str]:
    base = ASSETS_DIR / subdir
    if not base.is_dir():
        return []
    out: list[str] = []
    for p in sorted(base.rglob("*")):
        if p.is_file() and p.suffix.lower() in exts:
            out.append(p.relative_to(ASSETS_DIR).as_posix())
    return out


class PreviewHandler(SimpleHTTPRequestHandler):
    def log_message(self, format: str, *args) -> None:  # noqa: A002
        pass

    def send_json(self, data: object, status: int = 200) -> None:
        raw = json.dumps(data, ensure_ascii=False, indent=2).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def serve_file(self, path: Path) -> None:
        if not path.is_file():
            self.send_error(404, "Not found")
            return
        ctype, _ = mimetypes.guess_type(str(path))
        if path.suffix.lower() == ".geo.json" or path.suffix.lower() == ".json":
            ctype = "application/json; charset=utf-8"
        elif path.suffix.lower() == ".ogg":
            ctype = "audio/ogg"
        elif path.suffix.lower() == ".wav":
            ctype = "audio/wav"
        elif not ctype:
            ctype = "application/octet-stream"
        data = path.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self) -> None:  # noqa: N802
        parsed = urllib.parse.urlparse(self.path)
        req_path = urllib.parse.unquote(parsed.path)

        if req_path in ("/", "/index.html"):
            self.serve_file(PREVIEW_DIR / "index.html")
            return
        if req_path == "/three.min.js":
            self.serve_file(PREVIEW_DIR / "three.min.js")
            return
        if req_path == "/markup.png":
            self.serve_file(MARKUP_PATH)
            return

        if req_path.startswith("/assets/"):
            rel = req_path[len("/assets/"):]
            target = (ASSETS_DIR / rel).resolve()
            if not str(target).startswith(str(ASSETS_DIR.resolve())):
                self.send_error(403, "Forbidden")
                return
            self.serve_file(target)
            return

        if req_path == "/api/dump":
            if DUMP_PATH.is_file():
                try:
                    self.send_json(json.loads(DUMP_PATH.read_text(encoding="utf-8")))
                except Exception as exc:
                    self.send_json({"error": str(exc), "blocks": {}}, 500)
            else:
                self.send_json({"missing": True, "blocks": {}})
            return

        if req_path == "/api/state":
            if STATE_PATH.is_file():
                try:
                    self.send_json(json.loads(STATE_PATH.read_text(encoding="utf-8")))
                except Exception as exc:
                    self.send_json({"error": str(exc)}, 500)
            else:
                self.send_json({"comments": {}, "audioNotes": {}, "guiNotes": {}, "selectedBlock": ""})
            return

        if req_path == "/api/assets":
            self.send_json({
                "geos": rel_list("geo", (".json",)),
                "blockTextures": rel_list("textures/block", (".png",)),
                "entityTextures": rel_list("textures/entity", (".png",)),
                "guiTextures": rel_list("textures/gui", (".png",)),
                "itemTextures": rel_list("textures/item", (".png",)),
                "sounds": rel_list("sounds", (".ogg", ".wav")),
                "voicesEn": rel_list("voice/en", (".wav", ".ogg")),
                "voicesRu": rel_list("voice/ru", (".wav", ".ogg")),
            })
            return

        self.send_error(404, "Not found")

    def do_POST(self) -> None:  # noqa: N802
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path != "/api/save":
            self.send_error(404, "Not found")
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            body = self.rfile.read(length)
            payload = json.loads(body.decode("utf-8"))

            state_data = payload.get("state", {})
            STATE_PATH.write_text(json.dumps(state_data, ensure_ascii=False, indent=2), encoding="utf-8")

            markup_b64 = payload.get("markupPng", "")
            saved_markup = False
            if isinstance(markup_b64, str) and markup_b64.startswith("data:image/png;base64,"):
                raw_png = base64.b64decode(markup_b64.split(",", 1)[1])
                MARKUP_PATH.write_bytes(raw_png)
                saved_markup = True

            self.send_json({
                "ok": True,
                "statePath": str(STATE_PATH),
                "markupSaved": saved_markup,
                "markupPath": str(MARKUP_PATH) if saved_markup else None,
            })
        except Exception as exc:
            self.send_json({"ok": False, "error": str(exc)}, 500)


def main() -> None:
    os.chdir(PREVIEW_DIR)
    no_browser = "--no-browser" in sys.argv
    server = ThreadingHTTPServer((HOST, PORT), PreviewHandler)
    url = f"http://{HOST}:{PORT}/"
    print(f"[BaseNexus Preview] Running at {url}")
    print(f"[BaseNexus Preview] Assets: {ASSETS_DIR}")
    print("[BaseNexus Preview] Close this window or press Ctrl+C to stop.")
    if not no_browser:
        webbrowser.open(url)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[BaseNexus Preview] Stopped.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
