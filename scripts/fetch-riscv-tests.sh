#!/usr/bin/env bash
# Fetch and build the official riscv-tests suite.
#
# Requires a RISC-V bare-metal toolchain in PATH (default prefix
# riscv64-unknown-elf-). Override with RISCV_PREFIX=/path/to/prefix- .
#
# If `git clone` is unavailable (proxy/firewall), the script falls back to
# downloading the source archives from codeload.github.com.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="${RISCV_TESTS_DIR:-$ROOT/third_party/riscv-tests}"
REV="${RISCV_TESTS_REV:-master}"
PREFIX="${RISCV_PREFIX:-riscv64-unknown-elf-}"
XLEN="${XLEN:-64}"

if ! command -v "${PREFIX}gcc" >/dev/null 2>&1; then
  echo "error: RISC-V toolchain not found: ${PREFIX}gcc" >&2
  echo "       install one (e.g. apt install gcc-riscv64-unknown-elf) or set RISCV_PREFIX" >&2
  exit 1
fi

if [ ! -d "$DEST/.git" ] && [ ! -f "$DEST/isa/Makefile" ]; then
  mkdir -p "$(dirname "$DEST")"
  if git clone https://github.com/riscv-software-src/riscv-tests.git "$DEST"; then
    :
  else
    echo "git clone failed, falling back to source archives" >&2
    TMP="$(mktemp -d)"
    trap 'rm -rf "$TMP"' EXIT
    curl -sSL -o "$TMP/tests.zip" \
      "https://codeload.github.com/riscv-software-src/riscv-tests/zip/refs/heads/$REV"
    curl -sSL -o "$TMP/env.zip" \
      "https://codeload.github.com/riscv/riscv-test-env/zip/refs/heads/master"
    # riscv-tests carries symlinks that some filesystems reject; the ISA build
    # does not need them, so tolerate unzip's exit status.
    unzip -q "$TMP/tests.zip" -d "$TMP" || true
    unzip -q "$TMP/env.zip" -d "$TMP" || true
    mkdir -p "$DEST"
    cp -r "$TMP/riscv-tests-$REV/." "$DEST/"
    mkdir -p "$DEST/env"
    cp -r "$TMP/riscv-test-env-master/." "$DEST/env/"
    rm -rf "$TMP"
    trap - EXIT
  fi
fi

if [ -d "$DEST/.git" ]; then
  git -C "$DEST" fetch --tags --prune origin
  git -C "$DEST" checkout "$REV"
  git -C "$DEST" submodule update --init --recursive --depth 1 || true
  echo "riscv-tests at $(git -C "$DEST" rev-parse --short HEAD) ($REV)"
else
  echo "riscv-tests archive snapshot in $DEST"
fi

make -C "$DEST/isa" XLEN="$XLEN" RISCV_PREFIX="$PREFIX" -j"$(nproc)"
echo "built: $DEST/isa/rv${XLEN}ui-p-*"
