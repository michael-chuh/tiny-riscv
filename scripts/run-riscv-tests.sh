#!/usr/bin/env bash
# Run riscv-tests ISA images against the SpinalHDL model.
#
#   ./scripts/run-riscv-tests.sh --selftest     # no toolchain needed
#   ./scripts/run-riscv-tests.sh                # uses third_party/riscv-tests
#
# Env: XLEN (32|64), PREFIX (image name prefix), MAX_CYCLES, RISCV_TESTS_DIR
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
XLEN="${XLEN:-64}"
PREFIX="${PREFIX:-rv${XLEN}ui-p-}"
MAX_CYCLES="${MAX_CYCLES:-2000000}"
ISA_DIR="${RISCV_TESTS_DIR:-$ROOT/third_party/riscv-tests}/isa"

SBT="${SBT:-sbt}"

if [ "${1:-}" = "--selftest" ]; then
  exec "$SBT" "Test/runMain rv32c.sim.riscv.RiscvTestRunner --selftest"
fi

if [ ! -d "$ISA_DIR" ]; then
  echo "error: $ISA_DIR not found" >&2
  echo "       run ./scripts/fetch-riscv-tests.sh first (needs a RISC-V toolchain)" >&2
  exit 1
fi

"$SBT" "Test/runMain rv32c.sim.riscv.RiscvTestRunner --dir $ISA_DIR --xlen $XLEN --prefix $PREFIX --max-cycles $MAX_CYCLES"
