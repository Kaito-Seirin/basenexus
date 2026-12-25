#!/usr/bin/env python3
"""Read-only server safety check for BaseNexus.

Scans all .java files under src/main/java/com/basenexus/ (excluding client/
and mixins declared under "client" in basenexus.mixins.json) for forbidden
references to net.minecraft.client.* or com.basenexus.client.* (imports and FQNs).
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_ROOT = ROOT / "src" / "main" / "java" / "com" / "basenexus"
MIXINS_JSON = ROOT / "src" / "main" / "resources" / "basenexus.mixins.json"

FORBIDDEN_RE = re.compile(r"\b(?:net\.minecraft\.client|com\.basenexus\.client)\.[A-Za-z0-9_.*$]*")
STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|\"\"\"[\s\S]*?\"\"\"|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\])*'"
)


def strip_comments_and_strings(source: str) -> str:
    """Replace comments and string/char literals with spaces, preserving newlines."""

    def _repl(match: re.Match[str]) -> str:
        text = match.group(0)
        return "".join("\n" if ch == "\n" else " " for ch in text)

    return STRIP_RE.sub(_repl, source)


def load_allowed_client_mixins() -> set[Path]:
    """Return resolved absolute Paths for mixins listed in the 'client' section."""
    if not MIXINS_JSON.is_file():
        return set()
    data = json.loads(MIXINS_JSON.read_text(encoding="utf-8"))
    package = data.get("package", "")
    client_mixins = data.get("client", [])
    src_java = ROOT / "src" / "main" / "java"
    allowed: set[Path] = set()
    for name in client_mixins:
        fqn = f"{package}.{name}" if package else name
        path = src_java.joinpath(*fqn.split(".")).with_suffix(".java").resolve()
        allowed.add(path)
    return allowed


def main() -> int:
    if not JAVA_ROOT.is_dir():
        print(f"ERROR: Java root not found: {JAVA_ROOT}", file=sys.stderr)
        return 2

    allowed_client_mixins = load_allowed_client_mixins()
    checked = 0
    skipped_client_pkg = 0
    skipped_client_mixins = 0
    violations: list[tuple[str, int, str, str]] = []

    for java_file in sorted(JAVA_ROOT.rglob("*.java")):
        rel_under_pkg = java_file.relative_to(JAVA_ROOT)
        if "client" in rel_under_pkg.parts[:-1]:
            skipped_client_pkg += 1
            continue
        if java_file.resolve() in allowed_client_mixins:
            skipped_client_mixins += 1
            continue

        checked += 1
        raw_text = java_file.read_text(encoding="utf-8", errors="replace")
        cleaned = strip_comments_and_strings(raw_text)
        raw_lines = raw_text.splitlines()
        cleaned_lines = cleaned.splitlines()
        rel_repo = java_file.relative_to(ROOT).as_posix()

        for idx, line in enumerate(cleaned_lines):
            for match in FORBIDDEN_RE.finditer(line):
                snippet = raw_lines[idx].strip() if idx < len(raw_lines) else line.strip()
                violations.append((rel_repo, idx + 1, match.group(0), snippet))

    print(
        f"Server safety scan: checked={checked}, "
        f"skipped_client_pkg={skipped_client_pkg}, "
        f"skipped_client_mixins={skipped_client_mixins}, "
        f"violations={len(violations)}"
    )
    if violations:
        for rel_repo, lineno, token, snippet in violations:
            print(f"  [FORBIDDEN] {rel_repo}:{lineno} ({token}) -> {snippet}")
        return 1

    print("OK: No forbidden client imports or FQNs found in common/server sources.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
