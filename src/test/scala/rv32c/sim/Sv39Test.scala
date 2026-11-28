package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** Sv39 translation tests (RV64, M/S/U).
  *
  * The program maps VA 0x0000_0000-0x3FFF_FFFF to the same physical range with
  * a single 1 GiB leaf at root[0], leaves root[1] zero so VA 0x4000_0000 is
  * unmapped, then MRETs into S mode so translation is live. It pins the three
  * page-fault causes and checks that ordinary translated traffic still works.
  */
class Sv39Test extends AnyFunSuite {
  import TAsm._

  private val rootPa = 0x1000 // page table root; root[1] stays 0 -> VA 0x4000_0000 unmapped
  private val leafPte = 0x0cfL // PPN=0 | V|R|W|X|A|D (no U, no G) -> identity 1 GiB page
  private val satpSv39 = (BigInt(8) << 60) | (rootPa >> 12)
  private val unmapped = BigInt(0x40000000L)

  private def config: CoreConfig = CoreConfig.rv64imsu

  /** Assemble and run an Sv39 program; the lambda emits the S-mode body. */
  private def run(emitSCode: TAsm => Unit, maxCycles: Int = 1200)(
      check: (BigInt, BigInt, Int) => Unit): Unit = {
    val a = new TAsm
    a.label("patch_mtvec")
    a.addi(5, 0, 0)
    a.csrrw(0, MTVEC, 5)
    // The simulation RAM starts undefined, so both root slots we depend on must
    // be written explicitly: root[0] = identity leaf, root[1] = invalid.
    a.li(6, rootPa)
    a.li(7, leafPte.toInt)
    a.sd(7, 6, 0)
    a.sd(0, 6, 8)
    a.li(8, (satpSv39 >> 60).toInt)
    a.slli(8, 8, 60)
    a.li(9, rootPa >> 12)
    a.add(8, 8, 9)
    a.csrrw(0, SATP, 8)
    a.li(10, 0x800)
    a.csrrw(0, MSTATUS, 10)
    a.label("patch_mepc")
    a.addi(11, 0, 0)
    a.csrrw(0, MEPC, 11)
    a.mret()

    a.label("s_code")
    emitSCode(a)
    a.li(30, 0xAA)
    a.label("spin")
    a.j("spin")

    a.label("handler")
    a.csrrs(28, MCAUSE, 0)
    a.csrrs(29, MTVAL, 0)
    a.li(30, 0xAA)
    a.j("spin")

    val handlerAddr = a.indexOf("handler") * 4
    val sCodeAddr = a.indexOf("s_code") * 4
    val prog = a.build
      .updated(a.indexOf("patch_mtvec"), TAsm.encI(handlerAddr, 0, 0, 5, 0x13))
      .updated(a.indexOf("patch_mepc"), TAsm.encI(sCodeAddr, 0, 0, 11, 0x13))

    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new CpuTb(config, prog))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        dut.io.timerInterrupt #= false
        dut.clockDomain.waitSampling(5)

        var cycles = 0
        while (cycles < maxCycles && dut.io.debugRegs(30).toBigInt != 0xAA) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        if (cycles >= maxCycles) {
          val regs = (0 until 32).map(i => s"x$i=0x${dut.io.debugRegs(i).toBigInt.toString(16)}").grouped(8).map(_.mkString(" ")).mkString(" | ")
          fail(s"no verdict within $maxCycles cycles: pc=0x${dut.io.debugPc.toBigInt.toString(16)} " +
            s"mcause=0x${dut.io.debugMcause.toBigInt.toString(16)} mepc=0x${dut.io.debugMepc.toBigInt.toString(16)} " +
            s"dbusCycles=${dut.io.debugDBusCycles.toBigInt} dbusWrites=${dut.io.debugDBusWrites.toBigInt} " +
            s"dbusLast=0x${dut.io.debugDBusLastAddr.toBigInt.toString(16)} \n  $regs")
        }
        dut.clockDomain.waitSampling(12) // let the handler's CSR reads retire
        check(dut.io.debugRegs(28).toBigInt, dut.io.debugRegs(29).toBigInt, cycles)
      }
  }

test("MRET with MPP=S actually enters supervisor mode") {
    // ECALL from S must report cause 9 (from-U would be 8, from-M 11).
    run { a =>
      a.ecall()
    } { (cause, _, _) =>
      assert(cause == 9, s"expected ecall-from-S (cause 9), got mcause=$cause")
    }
  }
  test("a mapped store/load pair works through Sv39 translation") {
    run { a =>
      a.li(14, 0xabcd)
      a.li(15, 0x3000)
      a.sd(14, 15, 0)
      a.ld(16, 15, 0)
    } { (cause, _, _) =>
      assert(cause == 0, s"translated access trapped (mcause=$cause)")
    }
  }

  test("a load from an unmapped page raises a load page fault (cause 13)") {
    run { a =>
      a.li(1, (unmapped & 0xffffffffL).toInt)
      a.lw(2, 1, 0)
    } { (cause, tval, _) =>
      assert(cause == 13, s"expected load page fault, got mcause=$cause")
      assert(tval == unmapped, s"expected mtval=0x40000000, got 0x${tval.toString(16)}")
    }
  }

  test("a store to an unmapped page raises a store page fault (cause 15)") {
    run { a =>
      a.li(1, (unmapped & 0xffffffffL).toInt)
      a.li(2, 0x5a5a)
      a.sw(2, 1, 0)
    } { (cause, tval, _) =>
      assert(cause == 15, s"expected store page fault, got mcause=$cause")
      assert(tval == unmapped, s"expected mtval=0x40000000, got 0x${tval.toString(16)}")
    }
  }

  test("fetching from an unmapped page raises an instruction page fault (cause 12)") {
    run { a =>
      a.li(1, (unmapped & 0xffffffffL).toInt)
      a.jalr(0, 1, 0)
    } { (cause, tval, _) =>
      assert(cause == 12, s"expected instruction page fault, got mcause=$cause")
      assert(tval == unmapped, s"expected mtval=0x40000000, got 0x${tval.toString(16)}")
    }
  }

  test("page-fault causes are delegable through medeleg") {
    val a = new TAsm
    a.li(2, 0)
    a.label("w13")
    a.li(3, 0xb000) // (1<<12) | (1<<13) | (1<<15)
    a.csrrw(0, MEDELEG, 3)
    a.csrrs(4, MEDELEG, 0)
    a.li(30, 0xAA)
    a.label("spin")
    a.j("spin")

    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new CpuTb(config, a.build))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        dut.io.timerInterrupt #= false
        dut.clockDomain.waitSampling(5)
        var cycles = 0
        while (cycles < 400 && dut.io.debugRegs(30).toBigInt != 0xAA) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 400, "medeleg test did not finish")
        dut.clockDomain.waitSampling(8)
        val written = dut.io.debugRegs(4).toBigInt
        assert((written & BigInt(1 << 13)) != 0,
          s"medeleg must accept bit 13 (load page fault), read 0x${written.toString(16)}")
        assert((written & BigInt(1 << 15)) != 0,
          s"medeleg must accept bit 15 (store page fault), read 0x${written.toString(16)}")
        assert((written & BigInt(1 << 12)) != 0,
          s"medeleg must accept bit 12 (instruction page fault), read 0x${written.toString(16)}")
      }
  }
}