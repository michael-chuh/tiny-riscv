package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** RV64 compressed loads must sign-extend their 32-bit result, exactly like LW.
  *
  * C.LW / C.LWSP load a word; on RV64 the architectural result is the
  * sign-extended word, not the zero-extended one. The memSize field alone is
  * not sufficient: the LSU's sign bit has to be set as well.
  */
class CompressedLoadTest extends AnyFunSuite {

  private def u64(v: BigInt): BigInt = v & BigInt("ffffffffffffffff", 16)

  test("RV64 C.LW and C.LWSP sign-extend the loaded word") {
    val program = Seq[Long](
      0x00000413L, // addi x8, x0, 0        ; base for C.LW  (x8..x15 only)
      0x00000113L, // addi x2, x0, 0        ; base for C.LWSP
      0xfedcc2b7L, // lui  x5, 0xfedcc      ; x5 = 0xFEDCC000
      0xa9828293L, // addi x5, x5, -0x568   ; x5 = 0xFEDCBA98
      0x00502023L, // sw   x5, 0(x0)        ; memory word 0 = 0xFEDCBA98
      0x00014008L, // c.lw x10, 0(x8) ; c.nop
      0x00014582L, // c.lwsp x11, 0(x2) ; c.nop
      0x0aa00f13L, // li   x30, 0xAA        ; done marker
      0x0000006fL // jal  x0, 0
    )

    val cfg = CoreConfig.rv64imc
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new CpuTb(cfg, program))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        dut.io.timerInterrupt #= false
        dut.clockDomain.waitSampling(5)

        var cycles = 0
        while (cycles < 200 && dut.io.debugRegs(30).toBigInt != 0xAA) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 200, s"program did not finish (pc=0x${dut.io.debugPc.toBigInt.toString(16)})")
        dut.clockDomain.waitSampling(4)

        val expected = BigInt("fffffffffedcba98", 16)
        assert(u64(dut.io.debugRegs(10).toBigInt) == expected,
          s"C.LW must sign-extend: got 0x${u64(dut.io.debugRegs(10).toBigInt).toString(16)}")
        assert(u64(dut.io.debugRegs(11).toBigInt) == expected,
          s"C.LWSP must sign-extend: got 0x${u64(dut.io.debugRegs(11).toBigInt).toString(16)}")
      }
  }
}
