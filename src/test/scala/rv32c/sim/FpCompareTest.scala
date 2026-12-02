package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c.core.FpUnit

/** Ordered comparisons must look at the significand, not just the exponent.
  *
  * 1.25 and 1.5 share an exponent; -1.5 < -1.25 as well. Comparing only the
  * exponent makes flt/fle return 0 for all of these.
  */
class FpCompareTest extends AnyFunSuite {

  private def cmp(dut: FpUnit, op: Int, a: Long, b: Long): Int = {
    def u64(v: Long): BigInt = BigInt(v) & ((BigInt(1) << 64) - 1)
    dut.io.op #= op
    dut.io.a #= u64(a)
    dut.io.b #= u64(b)
    dut.io.c #= 0
    dut.io.rm #= 0
    dut.clockDomain.waitSampling(2)
    (dut.io.result.toBigInt.toLong & 1L).toInt
  }

  test("flt/fle order values that share an exponent") {
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      val one25 = 0x3FA00000L
      val one50 = 0x3FC00000L
      val neg125 = one25 | 0x80000000L
      val neg150 = one50 | 0x80000000L

      assert(cmp(dut, 11, one25, one50) == 1, "1.25 < 1.5")
      assert(cmp(dut, 12, one25, one50) == 1, "1.25 <= 1.5")
      assert(cmp(dut, 11, one50, one25) == 0, "1.5 < 1.25 is false")
      assert(cmp(dut, 11, neg150, neg125) == 1, "-1.5 < -1.25")
      assert(cmp(dut, 12, neg150, neg125) == 1, "-1.5 <= -1.25")
      assert(cmp(dut, 11, neg125, neg150) == 0, "-1.25 < -1.5 is false")
    }
  }

  test("lt/le raise NV for any NaN, eq only for sNaN") {
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      def run(op: Int, a: Long, b: Long): (Long, Int) = {
        def u64(v: Long): BigInt = BigInt(v) & ((BigInt(1) << 64) - 1)
        dut.io.op #= op; dut.io.a #= u64(a); dut.io.b #= u64(b); dut.io.c #= 0; dut.io.rm #= 0
        dut.clockDomain.waitSampling(2)
        ((dut.io.result.toBigInt.toLong & 0xffffffffL), dut.io.flags.toBigInt.toInt)
      }
      val qNaN = 0x7FC00000L
      val sNaN = 0x7F800001L
      val (r1, f1) = run(11, qNaN, qNaN)      // flt qNaN,qNaN -> 0, NV
      assert(r1 == 0, f"result $r1%08x")
      assert(f1 == 0x10, f"flt(qNaN,qNaN) flags=0x$f1%02x expect 0x10")
      val (r2, f2) = run(10, qNaN, 0L)         // feq qNaN,0 -> 0, no NV
      assert(r2 == 0, f"result $r2%08x")
      assert(f2 == 0x00, f"feq(qNaN,0) flags=0x$f2%02x expect 0")
      val (r3, f3) = run(10, sNaN, 0L)         // feq sNaN,0 -> 0, NV
      assert(r3 == 0, f"result $r3%08x")
      assert(f3 == 0x10, f"feq(sNaN,0) flags=0x$f3%02x expect 0x10")
    }
  }
}
