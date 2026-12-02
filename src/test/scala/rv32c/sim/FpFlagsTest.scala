package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c.core.FpUnit

/** fflags correctness for exactly representable results.
  *
  * IEEE-754 requires NX (inexact) to be raised only when the delivered result
  * differs from the infinitely precise one. 2.5 +/- 1.0 is exact, so flags must
  * be zero; the rv64uf failures show NX being raised here.
  */
class FpFlagsTest extends AnyFunSuite {

  private def ev(dut: FpUnit, op: Int, a: Long, b: Long = 0L, rm: Int = 0): (Long, Int) = {
    def u64(v: Long): BigInt = BigInt(v) & ((BigInt(1) << 64) - 1)
    dut.io.op #= op
    dut.io.a #= u64(a)
    dut.io.b #= u64(b)
    dut.io.c #= 0
    dut.io.rm #= rm
    dut.clockDomain.waitSampling(2)
    ((dut.io.result.toBigInt.toLong & 0xffffffffL), dut.io.flags.toBigInt.toInt)
  }

  test("exact SUB (2.5 - 1.0 = 1.5) must not raise NX") {
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      val (bits, flags) = ev(dut, op = 1, 0x40200000L, 0x3F800000L)
      assert(bits == 0x3FC00000L, f"result ${bits}%08x")
      assert(flags == 0, f"expected flags=0, got 0x$flags%02x (NX set on an exact result)")
    }
  }

  test("exact ADD (2.5 + 1.0 = 3.5) must not raise NX") {
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      val (bits, flags) = ev(dut, op = 0, 0x40200000L, 0x3F800000L)
      assert(bits == 0x40600000L, f"result ${bits}%08x")
      assert(flags == 0, f"expected flags=0, got 0x$flags%02x")
    }
  }

  test("inexact ADD (1.0 + 2^-24) must raise NX and round to 1.0") {
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      val (bits, flags) = ev(dut, op = 0, 0x3F800000L, 0x33800000L)
      assert(bits == 0x3F800000L, f"result ${bits}%08x")
      assert((flags & 1) == 1, f"NX must be set, flags=0x$flags%02x")
    }
  }

  test("ADD whose addend vanishes below the ulp must still raise NX") {
    // 3.14159265f + 1e-8f: the exact sum is not representable, so NX must be
    // set even though the addend is shifted entirely out during alignment.
    SimConfig.withIVerilog.workspacePath("simWork").compile(new FpUnit(8, 23)).doSim { dut =>
      dut.clockDomain.forkStimulus(10)
      val (bits, flags) = ev(dut, op = 0, 0x40490FDBL, 0x322BCC77L)
      assert(bits == 0x40490FDBL, f"result ${bits}%08x")
      assert((flags & 1) == 1, f"NX must be set, flags=0x$flags%02x")
    }
  }
}
