package rv32c.sim.riscv

import spinal.core._
import rv32c._
import rv32c.isa._

/** Simulation-only RAM shared by the instruction and data ports.
  *
  * One array, one write port, two combinational read ports. Sharing the array
  * (rather than mirroring an i-mem and a d-mem) means a store followed by a
  * fetch sees the new bytes, which is what `fence.i` tests need.
  */
class SimRam(
    dataWidth: Int,
    addrWidth: Int,
    depth: Int,
    base: BigInt,
    init: Seq[BigInt]
) extends Component {
  val io = new Bundle {
    val iAddr = in UInt (addrWidth bits)
    val iData = out Bits (32 bits)
    val dAddr = in UInt (addrWidth bits)
    val dReadData = out Bits (dataWidth bits)
    val dWrite = in Bool()
    val dWriteData = in Bits (dataWidth bits)
    val dWriteMask = in Bits (dataWidth / 8 bits)
  }

  private val bytesPerWord = dataWidth / 8
  private val indexBits = log2Up(depth)
  private val baseU = U(base, addrWidth bits)
  private val limit = base + BigInt(depth) * bytesPerWord
  require(limit < (BigInt(1) << addrWidth),
    s"memory window [0x${base.toString(16)}, 0x${limit.toString(16)}) does not fit in $addrWidth bits")
  private val limitU = U(limit, addrWidth bits)

  val mem = Mem(Bits(dataWidth bits), depth)
  mem.initBigInt(init)

  private def index(addr: UInt): UInt =
    ((addr - baseU) >> log2Up(bytesPerWord)).resize(indexBits)
  private def inRange(addr: UInt): Bool = addr >= baseU && addr < limitU

  val iWord = mem.readAsync(index(io.iAddr))
  val iDataFull = Mux(inRange(io.iAddr), iWord, B(0, dataWidth bits))
  if (dataWidth > 32) {
    // Instructions are 4-byte aligned; on a 64-bit memory the fetch address is
    // either the low or the high half of the fetched doubleword.
    io.iData := Mux(io.iAddr(2), iDataFull(63 downto 32), iDataFull(31 downto 0))
  } else {
    io.iData := iDataFull
  }

  val dWord = mem.readAsync(index(io.dAddr))
  io.dReadData := Mux(inRange(io.dAddr), dWord, B(0, dataWidth bits))
  mem.write(index(io.dAddr), io.dWriteData, io.dWrite && inRange(io.dAddr), io.dWriteMask)
}

/** Bare-metal test harness: core + shared RAM + a `tohost` store watcher.
  *
  * The image is packed into the RAM at elaboration time. A store that lands on
  * `tohost` latches `tohostValue` and raises `tohostSeen`, which is how the
  * riscv-tests `RVTEST_PASS` / `RVTEST_FAIL` epilogues report their verdict.
  */
class RiscvTestHarness(
    config: CoreConfig,
    image: ElfImage,
    tohostAddr: BigInt,
    memBase: BigInt = BigInt(0x80000000L),
    depthWords: Int = 1 << 15
) extends Component {
  val xlen = config.xlen
  val wordBytes = xlen / 8

  val io = new Bundle {
    val timerInterrupt = in Bool()
    val tohostSeen = out Bool()
    val tohostValue = out Bits (xlen bits)
    val debugPc = out UInt (xlen bits)
    val debugRegs = out Vec (Bits(xlen bits), 32)
    val debugMepc = out UInt (xlen bits)
    val debugMcause = out Bits (xlen bits)
    val debugMode = out UInt (2 bits)
    val debugWrites = out UInt (32 bits)
    val debugLastAddr = out UInt (xlen bits)
    val debugLastData = out Bits (xlen bits)
  }

  require(tohostAddr >= memBase && tohostAddr < memBase + BigInt(depthWords * wordBytes),
    s"tohost=0x${tohostAddr.toString(16)} is outside the simulated window " +
      s"[0x${memBase.toString(16)}, 0x${(memBase + BigInt(depthWords * wordBytes)).toString(16)})")

  val core = new RiscvCore(config)
  core.io.timerInterrupt := io.timerInterrupt

  val ram = new SimRam(xlen, xlen, depthWords, memBase, image.words(wordBytes, memBase, depthWords))

  ram.io.iAddr := core.io.iBus.pc
  core.io.iBus.ready := True
  core.io.iBus.instruction := ram.io.iData

  ram.io.dAddr := core.io.dBus.address
  ram.io.dWrite := core.io.dBus.valid && core.io.dBus.write
  ram.io.dWriteData := core.io.dBus.writeData
  ram.io.dWriteMask := core.io.dBus.writeMask
  core.io.dBus.ready := True
  core.io.dBus.readData := ram.io.dReadData

  // Any store whose word-aligned address equals tohost ends the test.
  private val alignedTohost = (tohostAddr / wordBytes) * wordBytes
  // Mask off the byte offset so a store to any byte of the tohost word matches.
  private val addrMaskValue = ((BigInt(1) << xlen) - 1) ^ BigInt(wordBytes - 1)
  private val addrMask = U(addrMaskValue, xlen bits)
  val tohostSeen = RegInit(False)
  val tohostValue = Reg(Bits(xlen bits)) init B(0, xlen bits)
  when(core.io.dBus.valid && core.io.dBus.write &&
       (core.io.dBus.address & addrMask) === U(alignedTohost, xlen bits)) {
    tohostSeen := True
    tohostValue := core.io.dBus.writeData
  }

  val writeCount = Reg(UInt(32 bits)) init U(0, 32 bits)
  val lastAddr = Reg(UInt(xlen bits)) init U(0, xlen bits)
  val lastData = Reg(Bits(xlen bits)) init B(0, xlen bits)
  when(core.io.dBus.valid && core.io.dBus.write) {
    writeCount := writeCount + 1
    lastAddr := core.io.dBus.address
    lastData := core.io.dBus.writeData
  }

  io.tohostSeen := tohostSeen
  io.tohostValue := tohostValue
  io.debugWrites := writeCount
  io.debugLastAddr := lastAddr
  io.debugLastData := lastData
  io.debugPc := core.io.debugPc
  io.debugRegs := core.io.debugRegs
  io.debugMepc := core.io.debugMepc
  io.debugMcause := core.io.debugMcause
  io.debugMode := core.io.debugMode
}
