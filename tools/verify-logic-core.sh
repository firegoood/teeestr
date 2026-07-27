#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Sect Stream - logic-core verification harness
#
# WHY THIS EXISTS
# ---------------
# The development sandbox used to author this repository has no network access
# to Maven Central, dl.google.com or services.gradle.org, and ships no JDK and
# no Android SDK. Gradle therefore cannot run here and NO Android build,
# lint run or instrumentation test can be executed in that environment.
#
# To avoid shipping untested logic, the most defect-prone parts of this project
# (URL policy, range/segment arithmetic, retry & backoff, scheduling windows,
# completion thresholds, filename/sidecar handling, redaction) are written as
# PURE Kotlin/JVM code with zero Android and zero third-party dependencies,
# under app/src/main/java/ir/sectstream/**.
#
# Those exact production sources are compiled and executed by this script using
# a standalone Kotlin compiler, so their tests are really run - not asserted.
#
# This harness is a supplement to, never a replacement for, the Gradle gates
# defined in docs/TESTING.md. See docs/VERIFICATION_STATUS.md for the honest
# record of which gates have and have not been executed.
#
# USAGE
#   tools/verify-logic-core.sh
#
# TOOLCHAIN BOOTSTRAP (offline-hostile environments)
#   JRE            : pip3 install --break-system-packages jdk4py==17.0.9.2
#   Kotlin compiler: npm pack kotlin-compiler@2.4.10  (then extract)
# Override autodetection with KOTLINC_HOME and JAVA_HOME.
# ---------------------------------------------------------------------------
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_DIR="${REPO_ROOT}/.logic-core-build"
SRC_ROOT="${REPO_ROOT}/app/src/main/java"
TEST_ROOT="${REPO_ROOT}/app/src/test/java"

# --- locate a JVM -----------------------------------------------------------
if [[ -z "${JAVA_HOME:-}" ]]; then
  CANDIDATE="$(python3 -c 'import jdk4py;print(jdk4py.JAVA_HOME)' 2>/dev/null || true)"
  if [[ -n "${CANDIDATE}" && -x "${CANDIDATE}/bin/java" ]]; then
    JAVA_HOME="${CANDIDATE}"
  fi
fi
if [[ -z "${JAVA_HOME:-}" || ! -x "${JAVA_HOME}/bin/java" ]]; then
  echo "FATAL: no JVM found. Set JAVA_HOME, or: pip3 install --break-system-packages jdk4py==17.0.9.2" >&2
  exit 127
fi
export JAVA_HOME
export PATH="${JAVA_HOME}/bin:${PATH}"

# --- locate the Kotlin compiler --------------------------------------------
if [[ -z "${KOTLINC_HOME:-}" ]]; then
  for guess in "/tmp/kctest/package" "${REPO_ROOT}/.kotlinc/package" "${HOME}/.kotlinc/package"; do
    if [[ -x "${guess}/bin/kotlinc" ]]; then KOTLINC_HOME="${guess}"; break; fi
  done
fi
if [[ -z "${KOTLINC_HOME:-}" || ! -x "${KOTLINC_HOME}/bin/kotlinc" ]]; then
  echo "FATAL: kotlinc not found. Set KOTLINC_HOME, or:" >&2
  echo "  mkdir -p ~/.kotlinc && cd ~/.kotlinc && npm pack kotlin-compiler@2.4.10 && tar xzf *.tgz" >&2
  exit 127
fi
chmod +x "${KOTLINC_HOME}"/bin/kotlinc* 2>/dev/null || true

echo "== Sect Stream logic-core verification =="
echo "JAVA_HOME    : ${JAVA_HOME}"
echo "java         : $(java -version 2>&1 | head -1)"
echo "KOTLINC_HOME : ${KOTLINC_HOME}"
echo "kotlin       : $("${KOTLINC_HOME}/bin/kotlinc" -version 2>&1 | head -1 || true)"
echo

# --- collect the pure-JVM production sources --------------------------------
# Membership is declared explicitly so an accidental Android import in a file
# that is meant to stay pure is caught as a compile error rather than silently
# dropping the file from verification.
mapfile -t PURE_SOURCES < "${REPO_ROOT}/tools/logic-core-sources.txt"
mapfile -t TEST_SOURCES < "${REPO_ROOT}/tools/logic-core-tests.txt"

ABS_SRC=()
for rel in "${PURE_SOURCES[@]}"; do
  [[ -z "${rel}" || "${rel}" == \#* ]] && continue
  path="${SRC_ROOT}/${rel}"
  if [[ ! -f "${path}" ]]; then echo "FATAL: missing declared logic-core source: ${rel}" >&2; exit 1; fi
  ABS_SRC+=("${path}")
done
for rel in "${TEST_SOURCES[@]}"; do
  [[ -z "${rel}" || "${rel}" == \#* ]] && continue
  path="${TEST_ROOT}/${rel}"
  if [[ ! -f "${path}" ]]; then echo "FATAL: missing declared logic-core test: ${rel}" >&2; exit 1; fi
  ABS_SRC+=("${path}")
done

# --- guard: logic-core must remain dependency free --------------------------
echo "-- purity guard --"
VIOLATION=0
for f in "${ABS_SRC[@]}"; do
  if grep -nE '^import (android|androidx|dagger|javax\.inject|okhttp3|org\.jsoup|kotlinx\.(serialization|coroutines))' "${f}" >/dev/null 2>&1; then
    echo "IMPURE: ${f#${REPO_ROOT}/}" >&2
    grep -nE '^import (android|androidx|dagger|javax\.inject|okhttp3|org\.jsoup|kotlinx\.(serialization|coroutines))' "${f}" >&2
    VIOLATION=1
  fi
done
if [[ ${VIOLATION} -ne 0 ]]; then
  echo "FATAL: logic-core sources must not depend on Android or third-party libraries." >&2
  exit 1
fi
echo "OK: ${#ABS_SRC[@]} files are dependency-free"
echo

# --- compile ----------------------------------------------------------------
rm -rf "${BUILD_DIR}"
mkdir -p "${BUILD_DIR}"
echo "-- compiling ${#ABS_SRC[@]} sources --"
"${KOTLINC_HOME}/bin/kotlinc" \
  -jvm-target 17 \
  -nowarn \
  -d "${BUILD_DIR}/logic-core.jar" \
  "${ABS_SRC[@]}"
echo "OK: compiled -> ${BUILD_DIR}/logic-core.jar"
echo

# --- source consistency guards ----------------------------------------------
# These invariants span files that cannot import each other (one half must stay
# dependency-free). The guard makes the "kept in sync" claims executable.
echo "-- source consistency --"
python3 "${REPO_ROOT}/tools/check-source-consistency.py" || exit 1
echo

# --- run --------------------------------------------------------------------
echo "-- running tests --"
set +e
java -cp "${BUILD_DIR}/logic-core.jar:${KOTLINC_HOME}/lib/kotlin-stdlib.jar" \
  ir.sectstream.test.LogicCoreTestSuiteKt
STATUS=$?
set -e
echo
if [[ ${STATUS} -eq 0 ]]; then
  echo "== logic-core verification PASSED =="
else
  echo "== logic-core verification FAILED (exit ${STATUS}) ==" >&2
fi
exit ${STATUS}
