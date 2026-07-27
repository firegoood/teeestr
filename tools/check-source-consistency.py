#!/usr/bin/env python3
"""
Source-consistency guard for Sect Stream.

Some invariants in this project span two files that cannot import each other, because one half
must stay dependency-free so it can be executed by tools/verify-logic-core.sh. Code comments
claim these halves stay in sync; this script makes that claim true and executable instead of
aspirational.

Checks performed:
  1. DownloadStatus (Room layer) and DownloadState (pure model) declare identical constants.
  2. DesignTokens (pure) and SectColors (Compose) declare identical colour values.
  3. Persian and English string resources declare identical keys, with no duplicates.
  4. Every file listed in tools/logic-core-sources.txt exists and is dependency-free.
  5. No forbidden marker (TODO / FIXME / STOPSHIP / PLACEHOLDER) exists in production source.

Exit code 0 when every check passes.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
MAIN = REPO / "app/src/main/java"
RES = REPO / "app/src/main/res"

failures: list[str] = []
checks_run = 0


def check(name: str, ok: bool, detail: str = "") -> None:
    global checks_run
    checks_run += 1
    if ok:
        print(f"  PASS  {name}")
    else:
        print(f"  FAIL  {name}: {detail}")
        failures.append(f"{name}: {detail}")


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def enum_constants(source: str, enum_name: str) -> set[tuple[str, str]]:
    """Extracts (CONSTANT, "wire") pairs from a single named enum class."""
    match = re.search(
        r"enum class " + re.escape(enum_name) + r"\(.*?\)\s*\{(.*?)\n\s*;",
        source,
        re.S,
    )
    if not match:
        return set()
    return set(re.findall(r"([A-Z][A-Z_0-9]*)\(\s*\"([^\"]+)\"\s*\)", match.group(1)))


print("== Sect Stream source consistency ==")

# --- 1. download state enums -------------------------------------------------
status = enum_constants(read(MAIN / "ir/sectstream/core/database/DownloadStatus.kt"), "DownloadStatus")
state = enum_constants(read(MAIN / "ir/sectstream/core/model/DownloadState.kt"), "DownloadState")
check(
    "DownloadStatus (Room) matches DownloadState (pure model)",
    bool(status) and status == state,
    f"db-only={sorted(n for n, _ in status - state)} model-only={sorted(n for n, _ in state - status)}",
)

# --- 2. design tokens --------------------------------------------------------
tokens_src = read(MAIN / "ir/sectstream/core/model/ColorContrast.kt")
colors_src = read(MAIN / "ir/sectstream/core/designsystem/Theme.kt")

tokens = {
    name: value.upper()
    for name, value in re.findall(r"public const val ([A-Z_]+): Long = 0x([0-9A-Fa-f]{8})", tokens_src)
}
colors = {
    name: value.upper()
    for name, value in re.findall(r"public val (\w+): Color = Color\(0x([0-9A-Fa-f]{8})\)", colors_src)
}


def to_snake(camel: str) -> str:
    return re.sub(r"(?<!^)(?=[A-Z])", "_", camel).upper()


mismatched = []
for camel, value in colors.items():
    snake = to_snake(camel)
    if snake in tokens and tokens[snake] != value:
        mismatched.append(f"{camel}: theme=0x{value} tokens=0x{tokens[snake]}")

shared = {to_snake(c) for c in colors} & set(tokens)
check(
    "DesignTokens (pure) matches SectColors (Compose)",
    not mismatched and len(shared) >= 8,
    f"mismatched={mismatched} shared={len(shared)}",
)

# --- 3. string resource parity ----------------------------------------------
fa_keys = re.findall(r'<string name="([^"]+)"', read(RES / "values/strings.xml"))
en_keys = re.findall(r'<string name="([^"]+)"', read(RES / "values-en/strings.xml"))

check(
    "Persian and English string keys match",
    set(fa_keys) == set(en_keys),
    f"missing_in_en={sorted(set(fa_keys) - set(en_keys))} extra_in_en={sorted(set(en_keys) - set(fa_keys))}",
)
duplicates = {k for k in fa_keys if fa_keys.count(k) > 1}
check("No duplicate string keys", not duplicates, f"duplicates={sorted(duplicates)}")

# --- 4. logic-core manifest --------------------------------------------------
manifest = REPO / "tools/logic-core-sources.txt"
declared = [
    line.strip()
    for line in manifest.read_text(encoding="utf-8").splitlines()
    if line.strip() and not line.startswith("#")
]
missing = [rel for rel in declared if not (MAIN / rel).is_file()]
check("Every declared logic-core source exists", not missing, f"missing={missing}")

FORBIDDEN_IMPORT = re.compile(
    r"^import (android|androidx|dagger|javax\.inject|okhttp3|org\.jsoup|kotlinx\.(serialization|coroutines))",
    re.M,
)
impure = [rel for rel in declared if FORBIDDEN_IMPORT.search(read(MAIN / rel))]
check("Logic-core sources are dependency-free", not impure, f"impure={impure}")

# --- 5. no unfinished-work markers ------------------------------------------
markers = re.compile(r"\b(TODO:|FIXME:|STOPSHIP|PLACEHOLDER)\b")
offenders = []
for path in list(MAIN.rglob("*.kt")) + list((REPO / "benchmark/src").rglob("*.kt")):
    for number, line in enumerate(read(path).splitlines(), start=1):
        if markers.search(line):
            offenders.append(f"{path.relative_to(REPO)}:{number}")
check("No TODO/FIXME/STOPSHIP/PLACEHOLDER in production source", not offenders, f"found={offenders[:10]}")

print()
if failures:
    print(f"== source consistency FAILED ({len(failures)}/{checks_run} checks failed) ==")
    sys.exit(1)
print(f"== source consistency PASSED ({checks_run}/{checks_run} checks) ==")
