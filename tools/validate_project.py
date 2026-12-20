import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_DIR = ROOT / "src" / "main" / "java"

errors = []

# 1. Required root build files
required_root = [
    "build.gradle",
    "settings.gradle",
    "gradle.properties",
    "build.bat",
    "build.ps1",
    "tools/validate_resources.py",
    "tools/validate_project.py",
]
for rel in required_root:
    if not (ROOT / rel).is_file():
        errors.append(f"Missing required project file: {rel}")

# 2. Check gradle.properties geckolib_version
gp = ROOT / "gradle.properties"
if gp.is_file():
    gp_txt = gp.read_text(encoding="utf-8")
    m = re.search(r"geckolib_version\s*=\s*([^\s]+)", gp_txt)
    if not m or m.group(1) != "4.9.6":
        errors.append(f"gradle.properties geckolib_version={m.group(1) if m else 'missing'} (expected 4.9.6)")

# 3. Parse BaseNexusMod declared constants
mod_java = JAVA_DIR / "com" / "basenexus" / "BaseNexusMod.java"
declared = set()
if not mod_java.is_file():
    errors.append("Missing BaseNexusMod.java")
else:
    mod_txt = mod_java.read_text(encoding="utf-8")
    declared = set(re.findall(r"public\s+static\s+final\s+[\w<>?,\s\[\]]+\s+([A-Z0-9_]+)\s*=", mod_txt))

# 4. Collect all Java classes under com.basenexus
known_classes = set()
java_files = sorted(JAVA_DIR.rglob("*.java"))
for jf in java_files:
    rel = jf.relative_to(JAVA_DIR).with_suffix("")
    known_classes.add(".".join(rel.parts))

# 5. Validate all Java files: BaseNexusMod.X refs, internal imports, package, braces
ref_count = 0
imp_count = 0
for jf in java_files:
    txt = jf.read_text(encoding="utf-8")
    rel_str = str(jf.relative_to(ROOT)).replace("\\", "/")
    expected_pkg = ".".join(jf.relative_to(JAVA_DIR).parent.parts)
    pkg_m = re.search(r"^\s*package\s+([\w.]+)\s*;", txt, re.MULTILINE)
    if not pkg_m or pkg_m.group(1) != expected_pkg:
        errors.append(f"Package mismatch in {rel_str}: found {pkg_m.group(1) if pkg_m else 'none'}, expected {expected_pkg}")

    if txt.count("{") != txt.count("}"):
        errors.append(f"Brace mismatch in {rel_str}")
    if txt.count("(") != txt.count(")"):
        errors.append(f"Paren mismatch in {rel_str}")

    for i, line in enumerate(txt.splitlines(), 1):
        for m in re.finditer(r"\bBaseNexusMod\.([A-Z0-9_]+)\b", line):
            ref_count += 1
            sym = m.group(1)
            if sym not in declared:
                errors.append(f"Undeclared BaseNexusMod.{sym} at {rel_str}:{i}")

        imp_m = re.match(r"^\s*import\s+(?:static\s+)?(com\.basenexus\.[\w.]+)\s*;", line)
        if imp_m:
            imp_count += 1
            fqn = imp_m.group(1)
            if fqn.endswith(".*"):
                continue
            parts = fqn.split(".")
            # Check exact class or outer class (for static imports or nested classes)
            found = any(".".join(parts[:k]) in known_classes for k in range(3, len(parts) + 1))
            if not found:
                errors.append(f"Unresolved internal import '{fqn}' at {rel_str}:{i}")

print(
    f"Checked {len(java_files)} Java files, {len(declared)} BaseNexusMod constants, "
    f"{ref_count} BaseNexusMod.X refs, {imp_count} internal imports."
)
if errors:
    print(f"ERRORS: {len(errors)}")
    for e in errors:
        print("  ERR:", e)
    sys.exit(1)
print("PROJECT VALIDATION PASSED (0 errors)!")
