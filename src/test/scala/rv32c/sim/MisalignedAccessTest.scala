package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** Misaligned integer load/store behaviour.
  *
  * The hart does not implement native misaligned access. Every integer load or
  * store whose effective address is not a multiple of its own access width must
  * raise a standing trap (cause 4 for loads, cause 6 for stores) with `mtval`
  * holding the faulting address, and must not touch memory.
  *
  * Naturally aligned accesses still have to work, including the RV64 case where
  * a word access sits in the high half of the 64-bit bus word (address 4).
  */
class MisalignedAccessTest extends AnyFunSuite {
  import TAsm._

  /** Skeleton: mtvec -> handler. The handler records mcause/mtval, re-reads
    * memory word 0 to prove a faulting store had no side effect, and sets the
    * x30 sentinel. `body` holds the access under test.
    */
  private def program(setup: TAsm => Unit, body: TAsm => Unit): Seq[Long] = {
    val a = new TAsm
    a.label("patch_mtvec")
    a.addi(5, 0, 0) // patched with the handler address below
    a.csrrw(0, MTVEC, 5)

    // memory[0..7] = 0x55667788_11223344
    a.li(2, 0x11223344)
    a.sw(2, 0, 0)
    a.li(3, 0x55667788)
    a.sw(3, 0, 4)
    a.li(6, 0) // no-trap marker, overwritten with mcause by the handler
    setup(a)
    body(a)

    a.li(30, 0xAA)
    a.label("spin")
    a.j("spin")

    a.label("handler")
    a.csrrs(6, MCAUSE, 0)
    a.csrrs(7, MTVAL, 0)
    a.lw(8, 0, 0)
    a.li(30, 0xAA)
    a.j("spin")

    val patched = a.build
    val handlerAddr = a.indexOf("handler") * 4
    val patchIdx = a.indexOf("patch_mtvec")
    patched.updated(patchIdx, TAsm.encI(handlerAddr, 0, 0, 5, 0x13))
  }

  private def run(config: CoreConfig, prog: Seq[Long])(
      check: (BigInt, BigInt, BigInt, BigInt) => Unit): Unit = {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new CpuTb(config, prog))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        dut.io.timerInterrupt #= false
        dut.clockDomain.waitSampling(5)

        var cycles = 0
        while (cycles < 400 && dut.io.debugRegs(30).toBigInt != 0xAA) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        // Let the handler's own CSR reads / loads retire before sampling.
        dut.clockDomain.waitSampling(12)
        assert(cycles < 400, s"x30 sentinel never reached (pc=0x${dut.io.debugPc.toBigInt.toString(16)})")
        check(
          dut.io.debugRegs(6).toBigInt, // mcause (0 when no trap)
          dut.io.debugRegs(7).toBigInt, // mtval
          dut.io.debugRegs(10).toBigInt, // loaded value
          dut.io.debugRegs(8).toBigInt // memory word 0 after the faulting access
        )
      }
  }

  private def rv32: CoreConfig = CoreConfig(isa = IsaConfig.rv32im)

  private def rv64: CoreConfig =
    CoreConfig(isa = IsaConfig(64, Set(RvExtension.Zicsr, RvExtension.MulDiv), PrivConfig.MU))

  // ---- traps ---- //

  test("RV32 misaligned LW traps with cause 4 and the faulting address") {
    val prog = program(a => a.li(1, 2), a => a.lw(10, 1, 0))
    run(rv32, prog) { (cause, tval, _, _) =>
      assert(cause == 4, s"expected load-address-misaligned, got mcause=$cause")
      assert(tval == 2, s"expected mtval=2, got $tval")
    }
  }

  test("RV32 misaligned SW traps with cause 6 and leaves memory untouched") {
    val prog = program(
      a => {
        a.li(1, 2)
        a.li(11, 0x5a5a5a5a)
      },
      a => a.sw(11, 1, 0)
    )
    run(rv32, prog) { (cause, tval, _, mem0) =>
      assert(cause == 6, s"expected store-address-misaligned, got mcause=$cause")
      assert(tval == 2, s"expected mtval=2, got $tval")
      assert(mem0 == 0x11223344L, s"faulting store corrupted memory (word0=0x${mem0.toString(16)})")
    }
  }

  test("RV32 odd-address LH traps with cause 4") {
    val prog = program(a => a.li(1, 3), a => a.lh(10, 1, 0))
    run(rv32, prog) { (cause, tval, _, _) =>
      assert(cause == 4, s"expected load-address-misaligned, got mcause=$cause")
      assert(tval == 3, s"expected mtval=3, got $tval")
    }
  }

  test("RV32 odd-address SH traps with cause 6") {
    val prog = program(
      a => {
        a.li(1, 3)
        a.li(11, 0x5aa5)
      },
      a => a.sh(11, 1, 0)
    )
    run(rv32, prog) { (cause, tval, _, mem0) =>
      assert(cause == 6, s"expected store-address-misaligned, got mcause=$cause")
      assert(tval == 3, s"expected mtval=3, got $tval")
      assert(mem0 == 0x11223344L, s"faulting store corrupted memory (word0=0x${mem0.toString(16)})")
    }
  }

  test("RV64 misaligned LD traps with cause 4") {
    val prog = program(a => a.li(1, 2), a => a.ld(10, 1, 0))
    run(rv64, prog) { (cause, tval, _, _) =>
      assert(cause == 4, s"expected load-address-misaligned, got mcause=$cause")
      assert(tval == 2, s"expected mtval=2, got $tval")
    }
  }

  // ---- aligned accesses must keep working ---- //

  test("RV32 aligned LW returns the loaded word") {
    val prog = program(_ => (), a => a.lw(10, 0, 0))
    run(rv32, prog) { (cause, tval, loaded, _) =>
      assert(cause == 0, s"aligned load trapped (mcause=$cause, mtval=$tval)")
      assert(loaded == 0x11223344L, s"expected 0x11223344, got 0x${loaded.toString(16)}")
    }
  }

  test("RV32 aligned halfword at address 2 returns the right half") {
    val prog = program(a => a.li(1, 2), a => a.lh(10, 1, 0))
    run(rv32, prog) { (cause, tval, loaded, _) =>
      assert(cause == 0, s"aligned halfword load trapped (mcause=$cause, mtval=$tval)")
      assert(loaded == 0x1122L, s"expected 0x1122, got 0x${loaded.toString(16)}")
    }
  }

  test("RV64 aligned LW at the high half of a bus word returns that word") {
    val prog = program(a => a.li(1, 4), a => a.lw(10, 1, 0))
    run(rv64, prog) { (cause, tval, loaded, _) =>
      assert(cause == 0, s"aligned RV64 word access trapped (mcause=$cause, mtval=$tval)")
      assert(loaded == 0x55667788L, s"expected 0x55667788, got 0x${loaded.toString(16)}")
    }
  }

  test("RV64 aligned LD at address 0 returns the full doubleword") {
    val prog = program(_ => (), a => a.ld(10, 0, 0))
    run(rv64, prog) { (cause, tval, loaded, _) =>
      assert(cause == 0, s"aligned doubleword load trapped (mcause=$cause, mtval=$tval)")
      assert(
        loaded == BigInt("5566778811223344", 16),
        s"expected 0x5566778811223344, got 0x${loaded.toString(16)}")
    }
  }
}