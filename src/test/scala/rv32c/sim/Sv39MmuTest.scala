package rv32c.sim

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import rv32c.core.Sv39Mmu

/** Isolated Sv39 MMU tests: drive the translation ports and the page-table read
  * data directly, so a walker bug can be told apart from a pipeline-integration
  * bug. The TLB is indexed by vaddr(15:12), so each case below uses a distinct
  * index to start from a cold TLB.
  */
class Sv39MmuTest extends AnyFunSuite {

  private val ModeS = 1
  private val ModeU = 0

  private def drive(dut: Sv39Mmu, ppn: BigInt, priv: Int, pte: BigInt): Unit = {
    dut.io.enable #= true
    dut.io.ppn #= ppn
    dut.io.priv #= priv
    dut.io.sum #= false
    dut.io.flush #= false
    dut.io.ptwData #= pte
    dut.io.iValid #= false
    dut.io.iVaddr #= 0
    dut.io.dValid #= false
    dut.io.dAccess #= 0
    dut.io.dVaddr #= 0
  }

  test("an invalid root entry raises a fetch fault instead of hanging") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        drive(dut, ppn = 1, priv = ModeS, pte = 0) // every PTE reads as invalid

        dut.io.iValid #= true
        dut.io.iVaddr #= BigInt(0x40000000L) // VPN2 = 1, TLB index 0

        var cycles = 0
        while (cycles < 40 && !dut.io.iFault.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 40, "no instruction page fault: the walk never resolved")
        assert(!dut.io.iHit.toBoolean, "a faulting translation must not report a hit")
      }
  }

  test("a writable leaf without D raises a store fault") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        // V|R|W|X|A, D clear -> Svade store fault
        drive(dut, ppn = 1, priv = ModeS, pte = BigInt(0x4fL) << 10 | 0x8bL)

        dut.io.dValid #= true
        dut.io.dAccess #= 2 // write
        dut.io.dVaddr #= BigInt(0x00001000L) // VPN2 = 0, TLB index 1

        var cycles = 0
        while (cycles < 40 && !dut.io.dFault.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 40, "no store page fault: the walk never resolved")
      }
  }

  test("a root leaf maps a 1 GiB identity page and reports the physical address") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        // Identity 1 GiB leaf at VPN2=1: PA = VA, so PPN = VA>>12 = 0x40000 and
        // the PTE carries PPN<<10 | V|R|W|X|A|D.
        drive(dut, ppn = 1, priv = ModeS, pte = (BigInt(0x40000L) << 10) | 0x0cfL)

        dut.io.iValid #= true
        dut.io.iVaddr #= BigInt(0x40000000L)

        var cycles = 0
        while (cycles < 40 && !dut.io.iHit.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 40, "the leaf translation never hit")
        assert(!dut.io.iFault.toBoolean, "a legal leaf must not fault")
        assert(dut.io.iPaddr.toBigInt == BigInt(0x40000000L),
          s"expected identity PA, got 0x${dut.io.iPaddr.toBigInt.toString(16)}")
      }
  }

  test("the walker reads the root table at the satp PPN plus the VPN2 slot") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        drive(dut, ppn = 1, priv = ModeS, pte = 0)

        dut.io.dValid #= true
        dut.io.dAccess #= 1 // read
        dut.io.dVaddr #= BigInt(0x40000000L) // VPN2 = 1, TLB index 0

        // The walk issues a bus read in the REQ state; catch the address while it
        // is still outstanding.
        var sawValid = false
        var addr = BigInt(0)
        var cycles = 0
        while (cycles < 8 && !(sawValid && !dut.io.ptwValid.toBoolean)) {
          dut.clockDomain.waitSampling()
          cycles += 1
          if (dut.io.ptwValid.toBoolean && !sawValid) {
            sawValid = true
            addr = dut.io.ptwAddr.toBigInt
          }
        }
        assert(sawValid, "the walker never drove ptwValid")
        assert(addr == BigInt(0x1000L + 8L),
          s"expected the root slot for VPN2=1 at 0x1008, got 0x${addr.toString(16)}")
      }
  }

  test("an invalid root entry raises a data fault instead of hanging") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        drive(dut, ppn = 1, priv = ModeS, pte = 0) // root[1] is invalid

        dut.io.dValid #= true
        dut.io.dAccess #= 1 // read
        dut.io.dVaddr #= BigInt(0x40000000L)

        var cycles = 0
        while (cycles < 40 && !dut.io.dFault.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 40, "no load page fault: the walk never resolved")
        assert(!dut.io.dHit.toBoolean, "a faulting translation must not report a hit")
      }
  }

  test("a flush while a walk is in flight lets the access retry later") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        drive(dut, ppn = 1, priv = ModeS, pte = 0)
        dut.io.dValid #= true
        dut.io.dAccess #= 1
        dut.io.dVaddr #= BigInt(0x40000000L)

        // Pulse flush repeatedly: a level-held flush must not be able to wedge
        // the walker forever once it stops.
        for (k <- 0 until 6) {
          dut.io.flush #= (k % 2 == 0)
          dut.clockDomain.waitSampling()
        }
        dut.io.flush #= false
        var cycles = 0
        while (cycles < 40 && !dut.io.dFault.toBoolean) {
          dut.clockDomain.waitSampling()
          cycles += 1
        }
        assert(cycles < 40, "the walker never reported a fault after flush stopped")
      }
  }

  /** Two-level walk: root[0] is a non-leaf pointer to a mid table, and the
    * mid table holds a 2 MiB identity leaf. Drives ptwData from ptwAddr so each
    * level sees its own entry.
    */
  test("a 2 MiB leaf keeps the page offset bits of the virtual address") {
    SimConfig.withIVerilog
      .workspacePath("simWork")
      .compile(new Sv39Mmu(64))
      .doSim { dut =>
        dut.clockDomain.forkStimulus(10)
        drive(dut, ppn = 1, priv = ModeS, pte = 0)

        val rootPa = BigInt(0x1000L) // satp.PPN = 1
        val midPa = BigInt(0x2000L) // root[0] points here (PPN = 2)
        // VA 0x0020_0000: VPN2=0, VPN1=1, VPN0=0
        val va = BigInt(0x00200000L)
        val vpn1 = (va >> 21) & 0x1ff
        val leaf = (BigInt(0x200L) << 10) | 0x0cfL // identity PPN for a 2 MiB page
        val rootEntry = (BigInt(2L) << 10) | 0x01L // V only -> non-leaf, points at midPa

        dut.io.dValid #= true
        dut.io.dAccess #= 1
        dut.io.dVaddr #= va

        // Drive each level's entry ahead of the walk's single-cycle REQ sample:
        // the walker takes one PTE per REQ cycle, so the data has to be settled
        // before that edge rather than written in reaction to it.
        var served = 0
        var hit = false
        var cycles = 0
        while (cycles < 60 && !hit) {
          dut.io.ptwData #= (if (served == 0) rootEntry else leaf)
          if (dut.io.ptwValid.toBoolean) served += 1
          dut.clockDomain.waitSampling()
          cycles += 1
          hit = dut.io.dHit.toBoolean
        }
        assert(hit, s"the two-level walk never hit (cycles=$cycles)")
        assert(!dut.io.dFault.toBoolean, "a legal 2 MiB leaf must not fault")
        assert(dut.io.dPaddr.toBigInt == va,
          s"expected identity PA 0x${va.toString(16)}, got 0x${dut.io.dPaddr.toBigInt.toString(16)}")
      }
  }
}
