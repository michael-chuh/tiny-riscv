package rv32c.sim.riscv

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** End-to-end check of the riscv-tests harness: a hand-assembled program stores
  * 1 into `tohost` and the harness must latch that store as a pass indication.
  */
class RiscvTestHarnessSpec extends AnyFunSuite {

  private def wordsToBytes(words: Seq[Long]): Array[Byte] =
    words.flatMap { w =>
      Seq(w & 0xff, (w >> 8) & 0xff, (w >> 16) & 0xff, (w >> 24) & 0xff).map(_.toByte)
    }.toArray

  test("a store of 1 to tohost is observed as a pass indication") {
    val base = BigInt(0x80000000L)
    val tohost = BigInt(0x80000100L)

    val program = wordsToBytes(Seq(
      0x800002b7L, // lui   t0, 0x80000
      0x10028293L, // addi  t0, t0, 0x100
      0x00100313L, // addi  t1, x0, 1
      0x0062a023L, // sw    t1, 0(t0)
      0x0000006fL // jal   x0, 0
    ))

    val image = ElfLoader.parse(ElfTestBuilder.build(
      is64 = false,
      entry = base,
      base = base,
      program = program,
      symbols = Seq(ElfTestBuilder.Sym("tohost", tohost))
    ))

    val config = CoreConfig(
      isa = IsaConfig(32, Set(RvExtension.Zicsr, RvExtension.MulDiv), PrivConfig.MU),
      resetVector = base
    )

    SimConfig.withIVerilog
      .workspacePath("simWork/riscv-tests")
      .compile(new RiscvTestHarness(config, image, tohost, base))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        dut.io.timerInterrupt #= false
        dut.clockDomain.waitSampling(5) // flush reset

        var cycles = 0
        while (cycles < 500 && !dut.io.tohostSeen.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(dut.io.tohostSeen.toBoolean, "the harness never observed a store to tohost")
        assert(dut.io.tohostValue.toBigInt == 1, s"expected tohost=1, got ${dut.io.tohostValue.toBigInt}")
      }
  }
}