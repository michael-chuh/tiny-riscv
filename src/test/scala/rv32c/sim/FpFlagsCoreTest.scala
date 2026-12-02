package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** fflags must be writable, including the canonical "clear" form `csrw fflags, x0`.
  *
  * CSRRW always writes its CSR (the spec skips only the rd read when rd=x0), so
  * `csrrw x0, fflags, x0` has to clear the accrued flags. Treating the write as
  * "only when rs1 != x0" leaves NX sticky, which is what makes consecutive
  * riscv-tests FP cases fail even though each value is correct.
  */
class FpFlagsCoreTest extends AnyFunSuite {

  test("fflags: loads set nothing, inexact sets NX, csrw x0 clears it") {
    val prog = Seq[Long](
      0x000022b7L, // lui  x5, 2
      0x30029073L, // csrrw x0, mstatus, x5      ; FS=01
      0x3f800337L, // lui  x6, 0x3f800           ; 1.0
      0x00602023L, // sw   x6, 0(x0)
      0x338003b7L, // lui  x7, 0x33800           ; 2^-24
      0x00702223L, // sw   x7, 4(x0)
      0x00002507L, // flw  f10, 0(x0)
      0x00402587L, // flw  f11, 4(x0)
      0x00102573L, // csrrs x10, fflags, x0      ; expect 0
      0x00b506d3L, // fadd.s f13, f10, f11       ; inexact 1.0 + 2^-24
      0x001025f3L, // csrrs x11, fflags, x0      ; expect 1 (NX)
      0x00101073L, // csrrw x0, fflags, x0       ; clear (must always write)
      0x00102673L, // csrrs x12, fflags, x0      ; expect 0
      0x0aa00f13L, // li   x30, 0xAA
      0x0000006fL
    )
    SimConfig.withIVerilog.workspacePath("simWork").compile(new CpuTb(CoreConfig.rv32f, prog)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      dut.io.timerInterrupt #= false
      dut.clockDomain.waitSampling(5)
      var c = 0
      while (c < 200 && dut.io.debugRegs(30).toBigInt != 0xAA) { dut.clockDomain.waitSampling(); c += 1 }
      assert(c < 200, "program did not finish")
      dut.clockDomain.waitSampling(6)
      assert(dut.io.debugRegs(10).toBigInt == 0, s"flw must not accrue flags, got 0x${dut.io.debugRegs(10).toBigInt.toString(16)}")
      assert(dut.io.debugRegs(11).toBigInt == 1, s"inexact add must set NX, got 0x${dut.io.debugRegs(11).toBigInt.toString(16)}")
      assert(dut.io.debugRegs(12).toBigInt == 0,
        s"csrw fflags, x0 must clear NX, got 0x${dut.io.debugRegs(12).toBigInt.toString(16)}")
    }
  }
}
