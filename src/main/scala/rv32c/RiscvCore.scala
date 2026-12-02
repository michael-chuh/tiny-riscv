package rv32c

import spinal.core._
import spinal.lib._
import rv32c.bus._
import rv32c.core._
import rv32c.isa._

class IfIdBundle(xlen: Int) extends Bundle {
  val valid = Bool()
  val pc = UInt(xlen bits)
  val instruction = Bits(32 bits)
  val compressed = Bool()      // RV32C: instruction is 16 bits wide
  val pageFault = Bool()       // Sv39: this fetch raised an instruction page fault
}
object IfIdBundle {
  def zero(xlen: Int): IfIdBundle = {
    val b = new IfIdBundle(xlen)
    b.valid := False
    b.pc := U(0, xlen bits)
    b.instruction := B(0, 32 bits)
    b.compressed := False
    b.pageFault := False
    b
  }
}

class IdExBundle(xlen: Int) extends Bundle {
  val valid = Bool()
  val pc = UInt(xlen bits)
  val compressed = Bool()      // RV32C: instruction is 16 bits wide
  val regWrite = Bool()
  val aluSrc = Bool()
  val wbSel = UInt(3 bits)     // WbSel: ALU / MEM / PC4 / CSR
  val branch = Bool()
  val jump = Bool()
  val jalr = Bool()
  val aluOp = AluOp()
  val branchType = BranchOp()
  val aluASrc = UInt(2 bits)
  val memRead = Bool()
  val memWrite = Bool()
  val memSize = UInt(2 bits)
  val memSign = Bool()
  // --- A extension (LR/SC/AMO) ---
  val atomic = Bool()          // SC / AMO*: result is produced in MEM, not EX
  val isLr = Bool()
  val isSc = Bool()
  val amoOp = UInt(5 bits)     // funct5 for AMO*
  // --- F/D floating point ---
  val fp = Bool()              // floating-point instruction
  val fpWrite = Bool()         // writes the FP register file
  val fpLoad = Bool()          // FP load (FLW/FLD)
  val fpStore = Bool()         // FP store (FSW/FSD)
  val fpIntRd = Bool()         // result goes to an integer register
  val fpOp = UInt(6 bits)      // FPU operation selector (FpOp)
  val fpRm = UInt(3 bits)      // rounding mode field (DYN = 111)
  val fpFmt = Bool()           // false = single (S), true = double (D)
  val rs1 = UInt(5 bits)
  val rs2 = UInt(5 bits)
  val rs3 = UInt(5 bits)
  val rd = UInt(5 bits)
  val imm = SInt(xlen bits)
  val bs = UInt(2 bits)        // Zksed/Zkne/Zknd byte-select
  val rcon = UInt(4 bits)      // Zkne/Zknd aes64ks1i round constant
  // --- Zicsr / exception control ---
  val illegal = Bool()         // statically illegal instruction (decoder)
  val csrOp = CsrOp()          // NONE unless this is a CSR access
  val csrImm = Bool()          // immediate (CSRRW*I) form: operand is zimm
  val csrAddr = UInt(12 bits)  // CSR address (instr[31:20])
  val csrWe = Bool()           // instruction performs a CSR write
  val sysOp = SysOp()          // SYSTEM sub-op (ecall/ebreak/mret/wfi/illegal)
  val pageFault = Bool()       // instruction page fault raised by the fetch
}
object IdExBundle {
  def zero(xlen: Int): IdExBundle = {
    val b = new IdExBundle(xlen)
    b.valid := False
    b.pc := U(0, xlen bits)
    b.compressed := False
    b.regWrite := False
    b.aluSrc := False
    b.wbSel := U(0, 3 bits)
    b.branch := False
    b.jump := False
    b.jalr := False
    b.aluOp := AluOp.ADD
    b.branchType := BranchOp.NONE
    b.aluASrc := U(0, 2 bits)
    b.memRead := False
    b.memWrite := False
    b.memSize := U(0, 2 bits)
    b.memSign := False
    b.atomic := False
    b.isLr := False
    b.isSc := False
    b.amoOp := U(0, 5 bits)
    b.fp := False
    b.fpWrite := False
    b.fpLoad := False
    b.fpStore := False
    b.fpIntRd := False
    b.fpOp := U(0, 6 bits)
    b.fpRm := U(0, 3 bits)
    b.fpFmt := False
    b.rs1 := U(0, 5 bits)
    b.rs2 := U(0, 5 bits)
    b.rs3 := U(0, 5 bits)
    b.rd := U(0, 5 bits)
    b.imm := S(0, xlen bits)
    b.bs := U(0, 2 bits)
    b.rcon := U(0, 4 bits)
    b.illegal := False
    b.csrOp := CsrOp.NONE
    b.csrImm := False
    b.csrAddr := U(0, 12 bits)
    b.csrWe := False
    b.sysOp := SysOp.NONE
    b.pageFault := False
    b
  }
}

class ExMemBundle(xlen: Int) extends Bundle {
  val valid = Bool()
  val memRead = Bool()
  val memWrite = Bool()
  val memSize = UInt(2 bits)
  val memSign = Bool()
  // --- A extension (LR/SC/AMO) ---
  val atomic = Bool()
  val isLr = Bool()
  val isSc = Bool()
  val amoOp = UInt(5 bits)
  // --- F/D floating point ---
  val fp = Bool()
  val fpWrite = Bool()         // writes the FP register file at WB
  val fpLoad = Bool()          // FP load: WB data comes from the load path
  val fpStore = Bool()         // FP store: store data comes from the FP file
  val fpFlags = Bits(5 bits)   // accrued FP exception flags
  val fpAccrues = Bool()       // this FP op produces flags (compute, not load/store)
  val fpRs2Data = Bits(xlen bits) // FP store data (flen bits, zero-extended)
  val regWrite = Bool()
  val rd = UInt(5 bits)
  val wbSel = UInt(3 bits)     // WbSel: ALU / MEM / PC4 / CSR
  val aluResult = Bits(xlen bits)
  val paddr = Bits(xlen bits)  // Sv39 translated address (equals aluResult on BARE)
  val rs2Data = Bits(xlen bits)
  val csrOp = CsrOp()
  val csrWe = Bool()
  val csrAddr = UInt(12 bits)
  val csrWrData = Bits(xlen bits)
  val sysOp = SysOp()          // SYSTEM sub-op (SFENCE.VMA ordering)
}
object ExMemBundle {
  def zero(xlen: Int): ExMemBundle = {
    val b = new ExMemBundle(xlen)
    b.valid := False
    b.memRead := False
    b.memWrite := False
    b.memSize := U(0, 2 bits)
    b.memSign := False
    b.atomic := False
    b.isLr := False
    b.isSc := False
    b.amoOp := U(0, 5 bits)
    b.fp := False
    b.fpWrite := False
    b.fpLoad := False
    b.fpStore := False
    b.fpFlags := B(0, 5 bits)
    b.fpAccrues := False
    b.fpRs2Data := B(0, xlen bits)
    b.regWrite := False
    b.rd := U(0, 5 bits)
    b.wbSel := U(0, 3 bits)
    b.aluResult := B(0, xlen bits)
    b.paddr := B(0, xlen bits)
    b.rs2Data := B(0, xlen bits)
    b.csrOp := CsrOp.NONE
    b.csrWe := False
    b.csrAddr := U(0, 12 bits)
    b.csrWrData := B(0, xlen bits)
    b.sysOp := SysOp.NONE
    b
  }
}

class MemWbBundle(xlen: Int) extends Bundle {
  val valid = Bool()
  val regWrite = Bool()
  val rd = UInt(5 bits)
  val wbSel = UInt(3 bits)     // WbSel: ALU / MEM / PC4 / CSR
  val wbData = Bits(xlen bits)
  val fp = Bool()              // floating-point instruction
  val fpWrite = Bool()         // writes the FP register file
  val fpFlags = Bits(5 bits)   // accrued FP exception flags
  val fpAccrues = Bool()       // this FP op produces flags
  val csrOp = CsrOp()
  val csrWe = Bool()
  val csrAddr = UInt(12 bits)
  val csrWrData = Bits(xlen bits)
  val sysOp = SysOp()          // SYSTEM sub-op (SFENCE.VMA ordering)
}
object MemWbBundle {
  def zero(xlen: Int): MemWbBundle = {
    val b = new MemWbBundle(xlen)
    b.valid := False
    b.regWrite := False
    b.rd := U(0, 5 bits)
    b.wbSel := U(0, 3 bits)
    b.wbData := B(0, xlen bits)
    b.fp := False
    b.fpWrite := False
    b.fpFlags := B(0, 5 bits)
    b.fpAccrues := False
    b.csrOp := CsrOp.NONE
    b.csrWe := False
    b.csrAddr := U(0, 12 bits)
    b.csrWrData := B(0, xlen bits)
    b.sysOp := SysOp.NONE
    b
  }
}

class RiscvCore(config: CoreConfig) extends Component {
  val io = new Bundle {
    val iBus = master(IBusInterface(config.xlen))
    val dBus = master(DBusInterface(config.xlen))
    val timerInterrupt = in Bool()
    val debugPc = out UInt(config.xlen bits)
    val debugRegs = out Vec(Bits(config.xlen bits), 32)
    val debugMepc = out UInt(config.xlen bits)
    val debugMcause = out Bits(config.xlen bits)
    val debugMode = out UInt(2 bits)
  }

  val xlen = config.xlen
  val MODE_U = U(PrivMode.U.encoding, 2 bits)
  val MODE_S = U(PrivMode.S.encoding, 2 bits)
  val MODE_M = U(PrivMode.M.encoding, 2 bits)

  // ---- Capability check: which configurations this RTL can actually run ----
  require((config.isa.extensions -- RvExtension.implemented).isEmpty,
    s"extensions not implemented by this core: ${(config.isa.extensions -- RvExtension.implemented).toSeq.sorted.mkString(", ")}")
  require(config.isa.hasZicsr, "Zicsr decode is currently unconditional; it cannot be disabled")
  require(config.priv.hasUser, "rv32c implements the M/U stack (pure-M is not supported)")
  require(!config.priv.hasHypervisor,
    "H mode is a roadmap feature and is not implemented yet")

  // ===== Privilege-mode legality (configuration driven) =====
  // The configured stack is the authoritative set of encodings the hart may
  // hold or return to. This keeps MPP/MRET/ECALL checks correct when the stack
  // grows from M/U to M/S/U (roadmap).
  def modeSupported(enc: UInt): Bool = {
    val alternatives = config.priv.supportedEncodings.toSeq.sorted
    alternatives.map(e => enc === U(e, 2 bits)).reduceOption(_ || _).getOrElse(False)
  }

  /** Privilege check: is `curMode` at least as privileged as `req`? RISC-V
    * encodes higher privilege as a larger value, so a numeric compare works. */
  def privAtLeast(req: PrivMode): Bool = curMode >= U(req.encoding, 2 bits)

  /** Synchronous `mcause` code for an ECALL from `mode`. */
  def ecallCause(mode: UInt): UInt =
    Mux(mode === MODE_U, U(ExceptionCode.ecallFromU),
      Mux(mode === U(PrivMode.S.encoding, 2 bits), U(ExceptionCode.ecallFromS),
        U(ExceptionCode.ecallFromM)))

  // ===== Sv39 MMU outputs (instance created after the EX trap decode) =====
  val mmuIHit = Bool()
  val mmuIFault = Bool()
  val mmuIPaddr = UInt(xlen bits)
  val mmuDHit = Bool()
  val mmuDFault = Bool()
  val mmuDPaddr = UInt(xlen bits)

  // ===== Fetch stage =====
  // Without C, pcReg keeps its 4-byte granularity and a full word is delivered
  // each cycle. With C the PC is 2-byte granular: the bus always fetches the
  // aligned word and the core selects/splices halfwords. A 32-bit instruction
  // that starts at the upper halfword needs one extra cycle to latch the high
  // half and fetch the next word; that cycle presents itself as a fetch stall.
  val withCompressed = config.isa.hasCompressed
  val withAtomic = config.isa.hasAtomic
  val pcReg = RegInit(U(config.resetVector, xlen bits))
  val mis32 = Reg(Bool) init False
  val hiReg = Reg(Bits(16 bits)) init B(0, 16 bits)

  val mis32Start = Bool()
  val mis32Stall = Bool()
  val fetchInstr = Bits(32 bits)
  val fetchLen = UInt(3 bits)
  val fetchCompressed = Bool()
  val fetchVaddr = UInt(xlen bits)
  val fetchFault = Bool()

  io.iBus.valid := True
  io.iBus.pc := mmuIPaddr
  fetchFault := mmuIFault
  if (withCompressed) {
    val alignedPc = Cat(pcReg(xlen - 1 downto 2), U(0, 2 bits)).asUInt
    fetchVaddr := Mux(mis32, alignedPc + U(4, xlen bits), alignedPc)

    val word = io.iBus.instruction
    val lowHalf = word(15 downto 0)
    val highHalf = word(31 downto 16)
    mis32Start := !fetchFault && !mis32 && pcReg(1) && (highHalf(1 downto 0) === B"11")
    mis32Stall := mis32Start

    when(fetchFault) {
      mis32 := False
    } elsewhen (mis32) {
      mis32 := False
    } elsewhen (mis32Start) {
      mis32 := True
    }
    when(mis32Start) {
      hiReg := highHalf
    }

    when(mis32) {
      fetchInstr := Cat(word(15 downto 0), hiReg)
      fetchLen := U(4, 3 bits)
      fetchCompressed := False
    } elsewhen (pcReg(1)) {
      fetchInstr := Cat(B(0, 16 bits), highHalf)
      fetchLen := U(2, 3 bits)
      fetchCompressed := True
    } elsewhen (lowHalf(1 downto 0) === B"11") {
      fetchInstr := word
      fetchLen := U(4, 3 bits)
      fetchCompressed := False
    } otherwise {
      fetchInstr := Cat(B(0, 16 bits), lowHalf)
      fetchLen := U(2, 3 bits)
      fetchCompressed := True
    }
  } else {
    fetchVaddr := pcReg
    mis32Start := False
    mis32Stall := False
    fetchInstr := io.iBus.instruction
    fetchLen := U(4, 3 bits)
    fetchCompressed := False
  }

  // ===== IF/ID pipeline register =====
  val ifId = Reg(new IfIdBundle(xlen)) init (IfIdBundle.zero(xlen))

  // ===== Decode =====
  val decoder = new Decoder(xlen, config.isa)
  decoder.io.instruction := ifId.instruction
  val dec = decoder.io.output

  // ===== Register file =====
  // The read ports are addressed from the EX stage. A consumer whose operands
  // are not covered by forwarding re-reads them combinationally here, so it
  // observes a write committed at the end of the producer's WB cycle instead of
  // a value latched one cycle early at the ID/EX boundary.
  val regFile = new RegisterFile(xlen)

  // ===== Floating-point register file (F/D) =====
  val withFloat = config.hasFloat
  val withDouble = config.hasDoubleFloat
  val flen = config.flen
  val fpRegFile = if (withFloat) Some(new FpRegisterFile(flen)) else None

  // ===== Floating-point units (F/D) =====
  // A D-capable core instantiates both a binary32 and a binary64 unit and routes
  // each instruction by its format. Widening single-precision work into the
  // binary64 datapath would introduce double-rounding, so the two formats keep
  // independent, bit-exact units; only the FCVT.S.D/FCVT.D.S bridge runs on the
  // binary64 unit. Both units are combinational and share the one-cycle freeze.
  val fpUnit32 = if (withFloat) Some(new FpUnit(8, 23)) else None
  val fpUnit64 = if (withDouble) Some(new FpUnit(11, 52)) else None

  // ===== CSR file =====
  val csrFile = new CsrFile(xlen, config.hartId, config.isa)
  
  // ===== AIA Interrupt Controller =====
  val aiaMeip = Bool()
  if (xlen == 64) {
    val aia = new AiaAplic(numSources = 16, addrWidth = xlen)
    aia.io.enable := True
    aia.io.irqIn := B(0, 16 bits)
    aiaMeip := aia.io.meip
  } else {
    aiaMeip := False
  }
  
  // Merge interrupts (single assignment)
  csrFile.io.timerInterrupt := io.timerInterrupt || aiaMeip

  // ===== I/D Cache (stub for future integration) =====
  // Cache integration requires careful pipeline timing analysis
  // Current status: components ready, integration pending
  
  // Placeholders for cache data paths (currently bypassed)
  val iFetchDataCache = io.iBus.instruction
  val dBusReadDataCache = io.dBus.readData

  // ===== ID/EX, EX/MEM, MEM/WB pipeline registers =====
  val idEx = Reg(new IdExBundle(xlen)) init (IdExBundle.zero(xlen))
  val exMem = Reg(new ExMemBundle(xlen)) init (ExMemBundle.zero(xlen))
  val memWb = Reg(new MemWbBundle(xlen)) init (MemWbBundle.zero(xlen))

  regFile.io.rs1 := idEx.rs1
  regFile.io.rs2 := idEx.rs2

  // FP register file read ports (addressed from EX, like the integer file).
  val fpRs1Data = Bits(flen max 1 bits)
  val fpRs2Data = Bits(flen max 1 bits)
  val fpRs3Data = Bits(flen max 1 bits)
  if (withFloat) {
    val frf = fpRegFile.get
    frf.io.rs1 := idEx.rs1
    frf.io.rs2 := idEx.rs2
    frf.io.rs3 := idEx.rs3
    fpRs1Data := frf.io.rs1Data
    fpRs2Data := frf.io.rs2Data
    fpRs3Data := frf.io.rs3Data
  } else {
    fpRs1Data := B(0, flen max 1 bits)
    fpRs2Data := B(0, flen max 1 bits)
    fpRs3Data := B(0, flen max 1 bits)
  }

  // ===== CSR state readouts used by EX / trap logic =====
  val curMode = csrFile.io.curMode
  val mstatusMie = csrFile.io.mstatusMie
  val mstatusMpp = csrFile.io.mstatusMpp
  val mstatusSpp = csrFile.io.mstatusSpp
  val mstatusSie = csrFile.io.mstatusSie
  val mieStie = csrFile.io.mieStie
  val medelegBits = csrFile.io.medeleg
  val midelegBits = csrFile.io.mideleg
  val stvecRegBits = csrFile.io.stvec
  val sepcRead = csrFile.io.sepc
  val counterEnM = csrFile.io.counterEnM
  val counterEnS = csrFile.io.counterEnS
  val sTimerPending = csrFile.io.sTimerPending
  val mstatusFs = csrFile.io.mstatusFs
  val csrFrm = csrFile.io.frm
  val mieMtie = csrFile.io.mieMtie
  val mtvecRegBits = csrFile.io.mtvec
  val mepcRead = csrFile.io.mepc

  // ===== Forwarding =====
  // exMem ALU results are forwardable. Loads and CSR reads produce their rd
  // only when they reach WB (a CSR's rd is its pre-write value, read at WB), so
  // they are excluded here and handled by a stall in the hazard section.
  val wbWriteData = Bits(xlen bits)
  wbWriteData := Mux(memWb.wbSel === WbSel.CSR, csrFile.io.rdData, memWb.wbData)

  val forwardRs1 = Bits(xlen bits)
  when(exMem.valid && exMem.regWrite && exMem.rd =/= U(0) && !exMem.memRead &&
       !exMem.atomic &&
       exMem.wbSel =/= WbSel.CSR && exMem.rd === idEx.rs1) {
    forwardRs1 := exMem.aluResult
  } elsewhen (memWb.valid && memWb.regWrite && memWb.rd =/= U(0) && memWb.rd === idEx.rs1) {
    forwardRs1 := wbWriteData
  } otherwise {
    // Read the architectural value at EX time. A producer writes the regfile at
    // the end of its WB cycle; re-reading here lets a consumer issued any
    // distance behind (>=3 slots) see the committed value instead of a value
    // latched a cycle early at the ID/EX boundary.
    forwardRs1 := regFile.io.rs1Data
  }

  val forwardRs2 = Bits(xlen bits)
  when(exMem.valid && exMem.regWrite && exMem.rd =/= U(0) && !exMem.memRead &&
       !exMem.atomic &&
       exMem.wbSel =/= WbSel.CSR && exMem.rd === idEx.rs2) {
    forwardRs2 := exMem.aluResult
  } elsewhen (memWb.valid && memWb.regWrite && memWb.rd =/= U(0) && memWb.rd === idEx.rs2) {
    forwardRs2 := wbWriteData
  } otherwise {
    forwardRs2 := regFile.io.rs2Data
  }

  // ===== FP operand forwarding =====
  // The FP register file has no EX/MEM result bus, so a consumer whose FP source
  // was produced 1-2 slots earlier stalls (fpStallData); a producer that has
  // reached WB is forwarded here. This mirrors the integer file's structure.
  val fpFwdRs1 = Bits(flen max 1 bits)
  val fpFwdRs2 = Bits(flen max 1 bits)
  val fpFwdRs3 = Bits(flen max 1 bits)
  if (withFloat) {
    val fpWb = memWb.valid && memWb.fpWrite && memWb.rd =/= U(0)
    fpFwdRs1 := Mux(fpWb && memWb.rd === idEx.rs1, memWb.wbData.resize(flen), fpRs1Data)
    fpFwdRs2 := Mux(fpWb && memWb.rd === idEx.rs2, memWb.wbData.resize(flen), fpRs2Data)
    fpFwdRs3 := Mux(fpWb && memWb.rd === idEx.rs3, memWb.wbData.resize(flen), fpRs3Data)
  } else {
    fpFwdRs1 := B(0, flen max 1 bits)
    fpFwdRs2 := B(0, flen max 1 bits)
    fpFwdRs3 := B(0, flen max 1 bits)
  }

  // ===== Execute stage =====
  val alu = new Alu(xlen)
  val aluA = Bits(xlen bits)
  switch(idEx.aluASrc) {
    is(AluASrc.RS1) {
      aluA := forwardRs1
    }
    is(AluASrc.PC) {
      aluA := idEx.pc.asBits
    }
    default {
      aluA := B(0, xlen bits)
    }
  }
  val aluB = Mux(idEx.aluSrc, idEx.imm.asBits, forwardRs2)
  alu.io.a := aluA
  alu.io.b := aluB
  alu.io.op := idEx.aluOp
  alu.io.bs := idEx.bs
  alu.io.rcon := idEx.rcon

  // Instruction length of the instruction in EX; compressed instructions link
  // to pc+2 instead of pc+4.
  val instrLenEx = Mux(idEx.compressed, U(2, xlen bits), U(4, xlen bits))
  val aluResult = Bits(xlen bits)
  when(idEx.jump) {
    aluResult := (idEx.pc + instrLenEx).asBits
  } otherwise {
    aluResult := alu.io.result
  }

  // CSR write data: register form takes the forwarded rs1 value; the immediate
  // form (CSRRW*I) takes zimm[4:0] (instr[19:15]) zero-extended.
  val csrWrDataEx = Bits(xlen bits)
  when(idEx.csrImm) {
    csrWrDataEx := idEx.rs1.resize(xlen).asBits
  } otherwise {
    csrWrDataEx := forwardRs1
  }

  val branchCond = Bool()
  switch(idEx.branchType) {
    is(BranchOp.BEQ) {
      branchCond := forwardRs1 === forwardRs2
    }
    is(BranchOp.BNE) {
      branchCond := forwardRs1 =/= forwardRs2
    }
    is(BranchOp.BLT) {
      branchCond := forwardRs1.asSInt < forwardRs2.asSInt
    }
    is(BranchOp.BGE) {
      branchCond := forwardRs1.asSInt >= forwardRs2.asSInt
    }
    is(BranchOp.BLTU) {
      branchCond := forwardRs1.asUInt < forwardRs2.asUInt
    }
    is(BranchOp.BGEU) {
      branchCond := forwardRs1.asUInt >= forwardRs2.asUInt
    }
    default {
      branchCond := False
    }
  }

  val branchTaken = idEx.valid && idEx.branch && branchCond
  val jumpTaken = idEx.valid && idEx.jump
  val ctrlFlush = branchTaken || jumpTaken

  val ctrlTarget = UInt(xlen bits)
  when(idEx.jalr) {
    ctrlTarget := (forwardRs1.asUInt + idEx.imm.asUInt) & ~U(1, xlen bits)
  } otherwise {
    ctrlTarget := (idEx.pc + idEx.imm.asUInt).resize(xlen)
  }

  val divInEx = idEx.valid &&
    (idEx.aluOp === AluOp.DIV || idEx.aluOp === AluOp.DIVU ||
     idEx.aluOp === AluOp.REM || idEx.aluOp === AluOp.REMU ||
     idEx.aluOp === AluOp.DIVW || idEx.aluOp === AluOp.DIVUW ||
     idEx.aluOp === AluOp.REMW || idEx.aluOp === AluOp.REMUW)

  // ===== CSR legality checks (EX stage) =====
  // A CSR access is illegal when performed from U mode (no U-accessible CSR is
  // implemented), when the address is not implemented, when a full write
  // (CSRRW/I) targets a read-only CSR, or when an mtvec write would set a
  // nonzero MODE field. CSRRS/CSRRC touching only read-only bits are legal
  // reads (R1.8).
  val isCsrInst = idEx.csrOp =/= CsrOp.NONE
  // mstatus.FS gates FP instructions and the FP CSRs, but the check runs in EX
  // against the committed mstatus. A write still in EX/MEM or MEM/WB (typically
  // the "enable FP" csrs) must land first, so the FP access is held for a cycle
  // instead of trapping against the stale FS=Off value.
  def fsCsrAddr(addr: UInt): Bool =
    addr === U(0x300, 12 bits) || addr === U(0x100, 12 bits)
  // The mstatus write can be in EX, MEM or WB relative to the FP instruction
  // sitting in ID; all three have to be considered.
  val csrAffectsFs = (idEx.valid && idEx.csrWe && fsCsrAddr(idEx.csrAddr)) ||
    (exMem.valid && exMem.csrWe && fsCsrAddr(exMem.csrAddr)) ||
    (memWb.valid && memWb.csrWe && fsCsrAddr(memWb.csrAddr))
  // The hazard is detected while the FP instruction is still in ID: stallData
  // holds IF/ID and bubbles EX, so holding in ID is the only safe place to wait
  // for the in-flight mstatus write. (Checking it in EX would discard the very
  // instruction that must be re-issued.)
  val fpCsrInId = dec.csrOp =/= CsrOp.NONE && (dec.csrAddr === U(0x001, 12 bits) ||
    dec.csrAddr === U(0x002, 12 bits) || dec.csrAddr === U(0x003, 12 bits))
  val fpFsStall = if (withFloat) (dec.fp || fpCsrInId) && csrAffectsFs else False
  // Implemented / read-only address sets are derived from the ISA-level CsrMap,
  // so this legality check and the CSR file share a single source of truth.
  private val csrDefs = CsrMap.implementedFor(config.isa)
  private val csrReadOnlyDefs = CsrMap.readOnlyFor(config.isa)
  require(csrDefs.nonEmpty, "a hart must implement at least one CSR")
  val csrImplemented = csrDefs.map(d => idEx.csrAddr === U(d.addr, 12 bits)).reduce(_ || _)
  val csrReadOnly = csrReadOnlyDefs.map(d => idEx.csrAddr === U(d.addr, 12 bits)).reduce(_ || _)

  val csrRoWrite = isCsrInst && csrReadOnly && idEx.csrOp === CsrOp.WRITE && idEx.csrWe
  val csrUnimpl = isCsrInst && !csrImplemented
  // FP CSRs (fcsr/fflags/frm) are inaccessible while the FP unit is off.
  val csrFsOff = if (withFloat) isCsrInst && mstatusFs === U(0, 2 bits) &&
    (idEx.csrAddr === U(0x001, 12 bits) || idEx.csrAddr === U(0x002, 12 bits) ||
      idEx.csrAddr === U(0x003, 12 bits)) else False
  // A CSR is illegal unless the current mode is at least the minimum privilege
  // of the *addressed* CSR (each CsrDef carries that level), so supervisor
  // code may touch S CSRs while machine CSRs stay M-only.
  val csrPrivIllegal = isCsrInst &&
    csrDefs.map(d => (idEx.csrAddr === U(d.addr, 12 bits)) && !privAtLeast(d.minPriv)).reduce(_ || _)
  // mtvec.MODE after the write (the stored mode is always 0: nonzero writes trap).
  val mtvecModeBad = isCsrInst && idEx.csrWe && idEx.csrAddr === U(0x305, 12 bits) &&
    (idEx.csrOp === CsrOp.WRITE || idEx.csrOp === CsrOp.SET) &&
    csrWrDataEx(1 downto 0) =/= B(0, 2 bits)
  // stvec follows the same WARL rule as mtvec: only direct (MODE=0) is legal.
  val stvecModeBad = if (config.priv.hasSupervisor) isCsrInst && idEx.csrWe &&
    idEx.csrAddr === U(0x105, 12 bits) &&
    (idEx.csrOp === CsrOp.WRITE || idEx.csrOp === CsrOp.SET) &&
    csrWrDataEx(1 downto 0) =/= B(0, 2 bits) else False
  // Zicntr: the user counters (cycle/time/instret and RV32 high halves) are
  // readable from M unconditionally; below M the matching mcounteren bit must
  // be set, and U additionally needs scounteren in an M/S/U hart.
  val counterIdx = UInt(2 bits)
  counterIdx := U(0)
  when(idEx.csrAddr === U(0xC01, 12 bits) || idEx.csrAddr === U(0xC81, 12 bits)) {
    counterIdx := U(1)
  }
  when(idEx.csrAddr === U(0xC02, 12 bits) || idEx.csrAddr === U(0xC82, 12 bits)) {
    counterIdx := U(2)
  }
  val counterCsr = isCsrInst &&
    (idEx.csrAddr === U(0xC00, 12 bits) || idEx.csrAddr === U(0xC80, 12 bits) ||
      idEx.csrAddr === U(0xC01, 12 bits) || idEx.csrAddr === U(0xC81, 12 bits) ||
      idEx.csrAddr === U(0xC02, 12 bits) || idEx.csrAddr === U(0xC82, 12 bits))
  val mCounterDenied = curMode =/= MODE_M && !counterEnM(counterIdx)
  val sCounterDenied =
    if (config.priv.hasSupervisor) curMode === MODE_U && !counterEnS(counterIdx) else False
  val counterDenied = counterCsr && (mCounterDenied || sCounterDenied)
  val csrIllegal = (csrRoWrite || csrUnimpl || csrPrivIllegal || mtvecModeBad ||
    stvecModeBad || csrFsOff || counterDenied) && idEx.valid

  // SFENCE.VMA requires supervisor mode (M included); TVM is not implemented,
  // so it stays legal in M when S mode exists.
  val sfenceLegal = if (config.priv.hasSupervisor) idEx.valid &&
    idEx.sysOp === SysOp.SFENCE &&
    (curMode === MODE_S || curMode === MODE_M) else False

  // ===== Synchronous exception decode (EX stage) =====
  // Only one case applies per instruction (SYSTEM ops and CSR ops are mutually
  // exclusive), so last-write-wins assignment ordering is safe.
  val exTrapEna = Bool()
  val exTrapCause = Bits(xlen bits)
  val exTrapTval = Bits(xlen bits)
  exTrapEna := False
  exTrapCause := B(0, xlen bits)
  exTrapTval := B(0, xlen bits)

  // MRET returns to mstatus.MPP, which must name a mode this hart implements;
  // any other encoding is a reserved/unsupported target and traps as illegal.
  val mppSupported = modeSupported(mstatusMpp)
  // SRET returns to SPP; SPP must name a mode this hart implements (SPP=0 is U,
  // which a pure M/S stack does not provide).
  val sppTarget = Mux(mstatusSpp, MODE_S, MODE_U)
  val sppSupported = modeSupported(sppTarget)
  val sretLegal = if (config.priv.hasSupervisor) idEx.valid &&
    idEx.sysOp === SysOp.SRET && curMode === MODE_S && sppSupported else False

  when(idEx.valid) {
    when(idEx.sysOp === SysOp.ECALL) {
      exTrapEna := True
      exTrapCause := B(ecallCause(curMode), xlen bits)
    }
    when(idEx.sysOp === SysOp.EBREAK) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.breakpoint, xlen bits)
    }
    when(idEx.sysOp === SysOp.MRET && (curMode =/= MODE_M || !mppSupported)) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
    }
    when(idEx.sysOp === SysOp.SRET && !sretLegal) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
    }
    when(csrIllegal) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
      exTrapTval := idEx.csrAddr.resize(xlen).asBits
    }
    when(idEx.illegal || idEx.sysOp === SysOp.ILLEGAL) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
    }
    // Integer loads/stores take a standing trap when the address is not a
    // multiple of the access width: this hart implements no native misaligned
    // path, so a crossing access would silently return/store garbage. Cause 4
    // for loads, cause 6 for stores, mtval = the faulting address. The trap is
    // raised in EX, so the access never reaches the data bus.
    // LR/SC/AMO and FP accesses have their own checks below.
    val intMemAccess = (idEx.memRead || idEx.memWrite) &&
      !idEx.atomic && !idEx.isLr && !idEx.fpLoad && !idEx.fpStore
    when(intMemAccess) {
      val alignMask = Mux(idEx.memSize === U(0, 2 bits), B"000",
        Mux(idEx.memSize === U(1, 2 bits), B"001",
          Mux(idEx.memSize === U(2, 2 bits), B"011", B"111")))
      when((aluResult(2 downto 0) & alignMask) =/= B"000") {
        exTrapEna := True
        exTrapCause := Mux(idEx.memWrite,
          U(ExceptionCode.storeMisaligned, xlen bits),
          U(ExceptionCode.loadMisaligned, xlen bits)).asBits
        exTrapTval := aluResult
      }
    }
    // A-extension ops require natural alignment (W: 4 bytes, D: 8 bytes).
    // LR uses the load-misaligned cause, SC/AMO the store/AMO one.
    when(idEx.atomic || idEx.isLr) {
      val alignCheck = Mux(idEx.memSize === U(2, 2 bits),
        aluResult(1 downto 0) === B"00", aluResult(2 downto 0) === B"000")
      when(!alignCheck) {
        exTrapEna := True
        exTrapCause := Mux(idEx.isLr,
          U(ExceptionCode.loadMisaligned, xlen bits),
          U(ExceptionCode.storeMisaligned, xlen bits)).asBits
        exTrapTval := aluResult
      }
    }
    // FP instructions are illegal while the FP state is Off (mstatus.FS=Off).
    when(idEx.fp && mstatusFs === U(0, 2 bits)) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
    }
    // SFENCE.VMA is a supervisor instruction: illegal in U mode.
    when(idEx.sysOp === SysOp.SFENCE && !sfenceLegal) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionIllegal, xlen bits)
    }
    // FP loads/stores require natural alignment (W: 4 bytes, D: 8 bytes).
    when(idEx.fpLoad || idEx.fpStore) {
      val fpAlignOk = Mux(idEx.memSize === U(3, 2 bits),
        aluResult(2 downto 0) === B"000", aluResult(1 downto 0) === B"00")
      when(!fpAlignOk) {
        exTrapEna := True
        exTrapCause := Mux(idEx.fpLoad,
          U(ExceptionCode.loadMisaligned, xlen bits),
          U(ExceptionCode.storeMisaligned, xlen bits)).asBits
        exTrapTval := aluResult
      }
    }
    // Sv39 page faults. A fetch fault is carried with the instruction; data
    // faults come from the MMU once the walk reports a bad translation.
    when(idEx.pageFault) {
      exTrapEna := True
      exTrapCause := B(ExceptionCode.instructionPageFault, xlen bits)
      exTrapTval := idEx.pc.asBits
    }
    when(mmuDFault) {
      exTrapEna := True
      // A write-ish access (store, SC, or an AMO read-modify-write) reports the
      // store/AMO page fault; a read (including LR) reports the load one.
      val storeLike = idEx.memWrite || (idEx.atomic && !idEx.isLr)
      exTrapCause := B(Mux(storeLike,
        U(ExceptionCode.storePageFault, xlen bits),
        U(ExceptionCode.loadPageFault, xlen bits)), xlen bits)
      exTrapTval := aluResult
    }
  }

  // ===== Sv39 MMU =====
  // Active for S/U accesses when satp.MODE selects Sv39; M-mode and BARE pass
  // through. Unresolved translations stall the core; page-table walks drive the
  // data bus while the pipeline is frozen. Sv39 is RV64-only, so RV32 configs
  // keep the direct address path.
  val mmuIValid = io.iBus.valid && !exTrapEna && !(idEx.valid && idEx.pageFault)
  val mmuDValid = idEx.valid && !idEx.pageFault &&
    (idEx.memRead || idEx.memWrite || idEx.atomic)
  val mmuAmoAccess = idEx.atomic && !idEx.isLr && !idEx.isSc
  val ptwAccess = Bool()
  val ptwAddr = UInt(xlen bits)

  if (xlen == 64) {
    val mmu = new Sv39Mmu(64)
    mmu.io.enable := csrFile.io.satpMode === U(8, 4 bits) && curMode =/= MODE_M
    mmu.io.ppn := csrFile.io.satpPpn
    mmu.io.priv := curMode
    mmu.io.sum := csrFile.io.mstatusSum
    mmu.io.flush := csrFile.io.satpWrite ||
      (memWb.valid && memWb.sysOp === SysOp.SFENCE)
    mmu.io.iValid := mmuIValid
    mmu.io.iVaddr := fetchVaddr
    mmu.io.dValid := mmuDValid
    mmu.io.dAccess := Cat(idEx.memWrite || mmuAmoAccess,
      idEx.memRead || idEx.isLr || mmuAmoAccess).asUInt
    mmu.io.dVaddr := aluResult.asUInt
    mmu.io.ptwData := io.dBus.readData.asBits

    mmuIHit := mmu.io.iHit
    mmuIFault := mmu.io.iFault
    mmuIPaddr := mmu.io.iPaddr
    mmuDHit := mmu.io.dHit
    mmuDFault := mmu.io.dFault
    mmuDPaddr := mmu.io.dPaddr
    ptwAccess := mmu.io.ptwValid
    ptwAddr := mmu.io.ptwAddr
  } else {
    mmuIHit := True
    mmuIFault := False
    mmuIPaddr := fetchVaddr
    mmuDHit := True
    mmuDFault := False
    mmuDPaddr := aluResult.asUInt
    ptwAccess := False
    ptwAddr := U(0, xlen bits)
  }

  // A miss whose fault has not been reported yet keeps the pipeline frozen.
  val mmuStall = (mmuIValid && !mmuIHit && !mmuIFault) ||
    (mmuDValid && !mmuDHit && !mmuDFault)

  // ===== MRET / interrupt resolution =====
  val mretLegal = idEx.valid && idEx.sysOp === SysOp.MRET && curMode === MODE_M && mppSupported

  // MRET reads mepc/mstatus.MPP and SRET reads sepc/mstatus.SPP, which a CSR
  // instruction 1-2 slots behind (still in EX/MEM or MEM/WB) has not yet
  // committed. Stall the return until those writes have reached WB. sstatus
  // writes share mstatus storage, hence 0x100 is included too.
  def xretCsrAddr(addr: UInt): Bool =
    addr === U(0x300, 12 bits) || addr === U(0x100, 12 bits) ||
      addr === U(0x341, 12 bits) || addr === U(0x141, 12 bits)
  val csrAffectsXret = (memWb.valid && memWb.csrWe && xretCsrAddr(memWb.csrAddr)) ||
    (exMem.valid && exMem.csrWe && xretCsrAddr(exMem.csrAddr))
  val csrXretStall = (mretLegal || sretLegal) && csrAffectsXret
  val exMretRaw = mretLegal && !csrXretStall
  val exSretRaw = sretLegal && !csrXretStall

  // Machine timer interrupt: delegated to S when mideleg[7] is set. A
  // machine-level interrupt is always enabled while running below M, and
  // gated by mstatus.MIE in M. The supervisor timer is taken in S/U when
  // sie.STIE and (running below S, or SIE while in S).
  val delegTimer = midelegBits(7)
  val intrM = io.timerInterrupt && mieMtie && !delegTimer &&
    (curMode =/= MODE_M || mstatusMie)
  val intrS = (io.timerInterrupt || sTimerPending) && mieStie && delegTimer &&
    (curMode === MODE_U || (curMode === MODE_S && mstatusSie))
  val intrReq = intrM || intrS

  // ===== Hazard detection =====
  // Loads and CSR reads produce rd only at WB, so a consumer in ID whose source
  // is produced by such an instruction currently in EX must be bubbled one cycle
  // (the existing load-use stall extended to CSR results).
  val intStallData = idEx.valid && !idEx.fpWrite && idEx.rd =/= U(0) &&
    (idEx.memRead || idEx.atomic || (idEx.wbSel === WbSel.CSR && idEx.regWrite)) &&
    (idEx.rd === dec.rs1 || idEx.rd === dec.rs2)
  // FP consumer stall: an FP result is not forwarded from EX/MEM, so a consumer
  // in ID whose FP source is produced by an FP instruction in EX or MEM waits
  // until the producer reaches WB (where it is forwarded).
  def fpSrcMatch(rd: UInt): Bool =
    dec.fp && (rd === dec.rs1 || rd === dec.rs2 || rd === dec.rs3)
  val fpProducerEx = idEx.valid && idEx.fpWrite && idEx.rd =/= U(0)
  val fpProducerMem = exMem.valid && exMem.fpWrite && exMem.rd =/= U(0)
  val fpStallData = (fpProducerEx && fpSrcMatch(idEx.rd)) ||
    (fpProducerMem && fpSrcMatch(exMem.rd))
  // A satp write or SFENCE.VMA in MEM/WB must order before any younger
  // translation: hold the front end until it retires and the MMU flushes.
  val exOrdersMmu = exMem.valid && (exMem.sysOp === SysOp.SFENCE ||
    (exMem.csrWe && exMem.csrAddr === U(0x180, 12 bits)))
  val wbOrdersMmu = memWb.valid && (memWb.sysOp === SysOp.SFENCE ||
    (memWb.csrWe && memWb.csrAddr === U(0x180, 12 bits)))
  val mmuOrderStall = exOrdersMmu || wbOrdersMmu
  val stallData = intStallData || fpStallData || mmuOrderStall || fpFsStall
  val fetchStall = !io.iBus.ready
  val memStall = exMem.valid && (exMem.memRead || exMem.memWrite) && !exMem.atomic && !io.dBus.ready

  // ===== RV32M / RV64M divide/remainder (multi-cycle divider in EX) =====
  // The divider is only instantiated when the M-extension is enabled. With it
  // disabled the decoder never issues a DIV/REM op, so the pipeline behaves as
  // a plain RV32I core (freezeAll collapses back to the bus stalls).
  //
  // W-suffix division uses the same xlen-wide divider. Signed W operands are
  // sign-extended / unsigned W operands zero-extended from the low 32 bits, and
  // the 32-bit result is sign-extended back to xlen, per the RISC-V spec.
  val divIsDiv = (idEx.aluOp === AluOp.DIV) || (idEx.aluOp === AluOp.DIVU) ||
    (idEx.aluOp === AluOp.DIVW) || (idEx.aluOp === AluOp.DIVUW)
  val divIsRem = (idEx.aluOp === AluOp.REM) || (idEx.aluOp === AluOp.REMU) ||
    (idEx.aluOp === AluOp.REMW) || (idEx.aluOp === AluOp.REMUW)
  val divSigned = (idEx.aluOp === AluOp.DIV) || (idEx.aluOp === AluOp.REM) ||
    (idEx.aluOp === AluOp.DIVW) || (idEx.aluOp === AluOp.REMW)
  val divIsW = (idEx.aluOp === AluOp.DIVW) || (idEx.aluOp === AluOp.DIVUW) ||
    (idEx.aluOp === AluOp.REMW) || (idEx.aluOp === AluOp.REMUW)

  val divStall = Bool()
  val exAluResult = Bits(xlen bits)

  if (config.hasMulDiv) {
    val divider = new Divider(xlen)
    val aRaw = alu.io.a.asUInt
    val bRaw = alu.io.b.asUInt
    val aLowW = aRaw(31 downto 0)
    val bLowW = bRaw(31 downto 0)
    divider.io.a := Mux(divIsW,
      Mux(divSigned, aLowW.asSInt.resize(xlen).asUInt, aLowW.resize(xlen)), aRaw)
    divider.io.b := Mux(divIsW,
      Mux(divSigned, bLowW.asSInt.resize(xlen).asUInt, bLowW.resize(xlen)), bRaw)
    divider.io.signed := divSigned

    divider.io.start := divInEx && !divider.io.busy && !divider.io.done && !(memStall || fetchStall)
    divider.io.ack := divInEx && divider.io.done && !(memStall || fetchStall)

    val divResult = Mux(divIsRem, divider.io.remainder, divider.io.quotient)
    val divResultW = divResult(31 downto 0).asSInt.resize(xlen).asBits

    divStall := divInEx && !divider.io.done && !(memStall || fetchStall)
    exAluResult := Mux(divInEx && divider.io.done,
      Mux(divIsW, divResultW, divResult.asBits), aluResult)
  } else {
    divStall := False
    exAluResult := aluResult
  }

  // ===== F/D floating-point execute =====
  // Arithmetic/comparison/conversion run combinationally here; FP loads/stores
  // use the ordinary memory path with the FP register file as data source/sink.
  val isFpCompute = idEx.valid && idEx.fp && !idEx.fpLoad && !idEx.fpStore
  // FP <- integer operand sources (FCVT.S.W/L*, FMV.W.X) read the integer file.
  val isFpFromInt = idEx.fpOp === FpOp.CVT_S_W || idEx.fpOp === FpOp.CVT_S_WU ||
    idEx.fpOp === FpOp.CVT_S_L || idEx.fpOp === FpOp.CVT_S_LU ||
    idEx.fpOp === FpOp.MV_W_X
  val isFpMvW = idEx.fpOp === FpOp.MV_W_X
  val isFpMvX = idEx.fpOp === FpOp.MV_X_W
  // Rounding mode 111 (DYN) selects the dynamic frm CSR value.
  val fpRmEx = Mux(idEx.fpRm === U(7, 3 bits), csrFrm.asUInt, idEx.fpRm)

  val fpuResult = Bits(64 bits)
  val fpuFlags = Bits(5 bits)
  if (withFloat) {
    val sUnit = fpUnit32.get
    // FCVT.S.D/FCVT.D.S cross formats: the source of FCVT.S.D is double, the
    // source of FCVT.D.S is single, so their source format is fixed rather than
    // taken from fpFmt. Both run on the binary64 unit, which owns the bridge.
    val isCvtDSrc = idEx.fpOp === FpOp.CVT_D_S
    val isCvtSDst = idEx.fpOp === FpOp.CVT_S_D
    val isFmtCvt = isCvtDSrc || isCvtSDst
    val srcAIsDouble = Mux(isCvtDSrc, False, Mux(isCvtSDst, True, idEx.fpFmt))
    // On a D core a single-precision operand whose upper half is not all ones is
    // a non-NaN-boxed value and is read as the canonical NaN (RISC-V 11.2). The
    // box decision is taken from the raw sources, never from the driven nets, to
    // avoid a combinational loop.
    val aSrc = Mux(isFpFromInt, forwardRs1.resize(64), fpFwdRs1.resize(64))
    val bSrc = fpFwdRs2.resize(64)
    val cSrc = fpFwdRs3.resize(64)
    val aBoxed = Bits(64 bits)
    aBoxed := aSrc
    val bBoxed = Bits(64 bits)
    bBoxed := bSrc
    val cBoxed = Bits(64 bits)
    cBoxed := cSrc
    if (flen == 64) {
      when(!isFpFromInt && !srcAIsDouble && !aSrc(63 downto 32).andR) {
        aBoxed(31 downto 0) := B(0x7FC00000L, 32 bits)
      }
      when(!idEx.fpFmt && !bSrc(63 downto 32).andR) { bBoxed(31 downto 0) := B(0x7FC00000L, 32 bits) }
      when(!idEx.fpFmt && !cSrc(63 downto 32).andR) { cBoxed(31 downto 0) := B(0x7FC00000L, 32 bits) }
    }
    sUnit.io.op := idEx.fpOp
    sUnit.io.rm := fpRmEx
    sUnit.io.a := aBoxed
    sUnit.io.b := bBoxed
    sUnit.io.c := cBoxed
    if (withDouble) {
      val dUnit = fpUnit64.get
      dUnit.io.op := idEx.fpOp
      dUnit.io.rm := fpRmEx
      dUnit.io.a := aBoxed
      dUnit.io.b := bBoxed
      dUnit.io.c := cBoxed
      val useD = idEx.fpFmt || isFmtCvt
      fpuResult := Mux(useD, dUnit.io.result, sUnit.io.result)
      fpuFlags := Mux(useD, dUnit.io.flags, sUnit.io.flags)
    } else {
      fpuResult := sUnit.io.result
      fpuFlags := sUnit.io.flags
    }
  } else {
    fpuResult := B(0, 64 bits)
    fpuFlags := B(0, 5 bits)
  }

  // FP -> integer result. Conversions already return a 64-bit (sign/zero)
  // extended value; FMV.X.W needs an explicit sign extension of bit 31 on RV64.
  val fpToIntResult = Bits(xlen bits)
  if (flen == 64) {
    fpToIntResult := Mux(isFpMvX && !idEx.fpFmt,
      fpuResult(31 downto 0).asSInt.resize(xlen).asBits, fpuResult.resize(xlen))
  } else {
    fpToIntResult := Mux(isFpMvX,
      fpuResult(31 downto 0).asSInt.resize(xlen).asBits, fpuResult.resize(xlen))
  }
  // FP -> FP result. On a D core any single-precision result is NaN-boxed: the
  // upper 32 bits are forced to all ones (RISC-V 11.2). A double result already
  // occupies all FLEN bits.
  val fpToFpResult = Bits(xlen bits)
  val fpResultIsSingle = isFpCompute && !idEx.fpIntRd && !idEx.fpFmt
  if (flen == 64) {
    fpToFpResult := Mux(fpResultIsSingle,
      Cat(B((BigInt(1) << 32) - 1, 32 bits), fpuResult(31 downto 0)).resize(xlen),
      fpuResult.resize(xlen))
  } else {
    fpToFpResult := fpuResult.resize(xlen)
  }
  val exAluResultFp = Bits(xlen bits)
  exAluResultFp := Mux(isFpCompute, Mux(idEx.fpIntRd, fpToIntResult, fpToFpResult), exAluResult)

  // ===== A extension: LR/SC reservation + AMO read-modify-write =====
  // LR is an ordinary load that also sets a reservation; SC is a conditional
  // store whose rd carries 0 (success) / 1 (failure); AMO runs a two-step
  // read-then-write in MEM, freezing the pipeline so the update is atomic.
  val scSuccess = Bool()
  val amoStall = Bool()
  val amoDriveRead = Bool()
  val amoDriveWrite = Bool()
  val amoNewValue = Bits(xlen bits)
  val amoOldValue = Bits(xlen bits)

  // AMO operation combiner at a given width; `default` never uses the result
  // (illegal funct5 is rejected by the decoder).
  def amoCombine(width: Int, op: UInt, lhs: Bits, rhs: Bits): Bits = {
    val l = lhs.asUInt.resize(width)
    val r = rhs.asUInt.resize(width)
    val res = Bits(width bits)
    switch(op) {
      is(U(0x00, 5 bits)) { res := (l + r).asBits }                       // AMOADD
      is(U(0x01, 5 bits)) { res := r.asBits }                             // AMOSWAP
      is(U(0x04, 5 bits)) { res := (l ^ r).asBits }                       // AMOXOR
      is(U(0x08, 5 bits)) { res := (l | r).asBits }                       // AMOOR
      is(U(0x0c, 5 bits)) { res := (l & r).asBits }                       // AMOAND
      is(U(0x10, 5 bits)) { res := Mux(l.asSInt < r.asSInt, l, r).asBits } // AMOMIN
      is(U(0x14, 5 bits)) { res := Mux(l.asSInt > r.asSInt, l, r).asBits } // AMOMAX
      is(U(0x18, 5 bits)) { res := Mux(l < r, l, r).asBits }              // AMOMINU
      is(U(0x1c, 5 bits)) { res := Mux(l > r, l, r).asBits }              // AMOMAXU
      default { res := l.asBits }
    }
    res
  }

  val otherFreeze = memStall || fetchStall || divStall || mis32Stall || mmuStall

  if (withAtomic) {
    val resvValid = RegInit(False)
    val resvAddr = Reg(UInt(xlen bits))
    val memAddrEx = exMem.aluResult.asUInt
    val isLrMem = exMem.valid && exMem.isLr
    val isScMem = exMem.valid && exMem.isSc
    val isAmoMem = exMem.valid && exMem.atomic && !exMem.isSc

    val scOk = resvValid && (resvAddr === memAddrEx)

    // AMO FSM: 0 = issue read (latch the old word), 1 = issue write (release).
    val amoState = RegInit(U(0, 2 bits))
    val amoOld = Reg(Bits(xlen bits))
    val shiftWidth = log2Up(xlen)
    val amoWordShift = if (xlen > 32)
      Mux(memAddrEx(log2Up(xlen / 8) - 1), U(32, shiftWidth bits), U(0, shiftWidth bits))
    else
      U(0, shiftWidth bits)
    val amoIsW = exMem.memSize === U(2, 2 bits)
    val amoOldWord = (amoOld >> amoWordShift)(31 downto 0)

    amoOldValue := Mux(amoIsW, amoOldWord.asSInt.resize(xlen).asBits, amoOld)
    val wNew = amoCombine(32, exMem.amoOp, (amoOld >> amoWordShift)(31 downto 0), exMem.rs2Data(31 downto 0))
    val dNew = amoCombine(xlen, exMem.amoOp, amoOld, exMem.rs2Data)
    amoNewValue := Mux(amoIsW, wNew.asSInt.resize(xlen).asBits, dNew)

    amoDriveRead := isAmoMem && mmuDHit && amoState === U(0)
    amoDriveWrite := isAmoMem && amoState === U(1)
    amoStall := isAmoMem && (!mmuDHit || amoState === U(0) || !io.dBus.ready)
    scSuccess := scOk

    when(isAmoMem) {
      when(amoState === U(0)) {
        when(mmuDHit && io.dBus.ready) { amoOld := io.dBus.readData; amoState := U(1) }
      } elsewhen (amoState === U(1)) {
        when(io.dBus.ready) { amoState := U(0) }
      }
    } otherwise {
      amoState := U(0)
    }

    // LR establishes a reservation; any store, SC or committed AMO clears it.
    when(!otherFreeze) {
      when(isLrMem) {
        resvValid := True
        resvAddr := memAddrEx
      }
      when(isScMem || (exMem.valid && exMem.memWrite) ||
           (isAmoMem && amoState === U(1) && io.dBus.ready)) {
        resvValid := False
      }
    }
  } else {
    amoStall := False
    amoDriveRead := False
    amoDriveWrite := False
    amoNewValue := B(0, xlen bits)
    amoOldValue := B(0, xlen bits)
    scSuccess := False
  }

  val freezeAll = otherFreeze || amoStall

  // ===== Interrupt acceptance (instruction boundary) =====
  // Taken only when the pipeline is otherwise advancing and nothing older in
  // EX/MEM is redirecting or still running a divide; synchronous exceptions
  // (EX) always win over the timer interrupt (R4.4).
  val intrTake = intrReq && !exTrapEna && !ctrlFlush && !exMretRaw && !exSretRaw &&
    !csrXretStall &&
    !divInEx && !stallData && !freezeAll

  // Address of the interrupted instruction: the instruction in EX if any, else
  // the one in ID, else the fetch address (pipeline-drained case).
  val intrEpc = UInt(xlen bits)
  when(idEx.valid) {
    intrEpc := idEx.pc
  } elsewhen (ifId.valid) {
    intrEpc := ifId.pc
  } otherwise {
    intrEpc := pcReg
  }

  val trapCommit = (exTrapEna || intrTake) && !freezeAll
  val exMret = exMretRaw && !freezeAll
  val exSret = exSretRaw && !freezeAll
  val exXret = exMret || exSret

  // Trap delegation: a trap never targets S when it was taken in M, and a
  // synchronous cause only delegates when medeleg[cause] is set. Interrupt
  // delegation was already resolved by intrS.
  val exCauseIdx = exTrapCause.resize(log2Up(xlen)).asUInt
  val exDelegated = medelegBits(exCauseIdx)
  val trapToS = (intrTake && intrS) || (exTrapEna && curMode =/= MODE_M && exDelegated)

  val mtvecBase = (mtvecRegBits & B((BigInt(1) << xlen) - 4, xlen bits)).asUInt
  val stvecBase = (stvecRegBits & B((BigInt(1) << xlen) - 4, xlen bits)).asUInt
  val trapEntry = Mux(trapToS, stvecBase, mtvecBase)
  val intrCauseVal = Mux(intrS,
    B((BigInt(1) << (xlen - 1)) | ExceptionCode.supervisorTimer, xlen bits),
    B((BigInt(1) << (xlen - 1)) | 7, xlen bits))

  // ===== CSR file commit ports =====
  csrFile.io.csrAddr := memWb.csrAddr
  csrFile.io.csrOp := memWb.csrOp
  csrFile.io.csrWe := memWb.valid && memWb.csrWe
  csrFile.io.csrWrData := memWb.csrWrData
  csrFile.io.trapEna := trapCommit
  csrFile.io.trapEpc := Mux(intrTake, intrEpc, idEx.pc)
  csrFile.io.trapCause := Mux(intrTake, intrCauseVal, exTrapCause)
  csrFile.io.trapTval := Mux(intrTake, B(0, xlen bits), exTrapTval)
  csrFile.io.mretEna := exMret
  csrFile.io.sretEna := exSret
  csrFile.io.trapToS := trapToS

  // An FP instruction (register write or FP CSR write) committed at WB marks the
  // FP state dirty (mstatus.FS <- Dirty).
  if (withFloat) {
    val isFpCsr = memWb.csrAddr === U(0x001, 12 bits) ||
      memWb.csrAddr === U(0x002, 12 bits) || memWb.csrAddr === U(0x003, 12 bits)
    csrFile.io.fpDirty := memWb.valid && (memWb.fpWrite || (memWb.csrWe && isFpCsr))
    csrFile.io.fpFlagsWe := memWb.valid && memWb.fpAccrues
    csrFile.io.fpFlags := memWb.fpFlags
  } else {
    csrFile.io.fpDirty := False
    csrFile.io.fpFlagsWe := False
    csrFile.io.fpFlags := B(0, 5 bits)
  }

  // ===== Control redirection =====
  // A branch/jump flush only invalidates the two younger stages; the
  // redirecting instruction itself still flows to WB (needed for JAL link
  // writes). A trap / MRET / interrupt additionally bubbles EX/MEM so the
  // faulted or interrupted instruction never reaches WB.
  val flushYounger = ctrlFlush || trapCommit || exXret || intrTake
  val bubbleEx = trapCommit || exXret || csrXretStall

  // ===== PC update =====
  when(!freezeAll) {
    when(trapCommit) {
      pcReg := trapEntry
    } elsewhen (exMret) {
      pcReg := mepcRead
    } elsewhen (exSret) {
      pcReg := sepcRead
    } elsewhen (ctrlFlush) {
      pcReg := ctrlTarget
    } elsewhen (stallData || csrXretStall) {
      pcReg := pcReg // hold
    } otherwise {
      pcReg := pcReg + fetchLen
    }
  }

  // ===== IF/ID update =====
  when(!freezeAll) {
    when(stallData || csrXretStall) {
      // hold
    } elsewhen (flushYounger) {
      ifId.valid := False
    } otherwise {
      ifId.pc := pcReg
      ifId.instruction := fetchInstr
      ifId.compressed := fetchCompressed
      ifId.pageFault := fetchFault
      ifId.valid := True
    }
  }

  // ===== ID/EX update =====
  when(!freezeAll && !csrXretStall) {
    when(stallData || flushYounger) {
      idEx.valid := False
    } otherwise {
      idEx.valid := ifId.valid
    }
    idEx.pc := ifId.pc
    idEx.compressed := ifId.compressed
    idEx.regWrite := dec.regWrite
    idEx.aluSrc := dec.aluSrc
    idEx.wbSel := dec.wbSel
    idEx.branch := dec.branch
    idEx.jump := dec.jump
    idEx.jalr := dec.jalr
    idEx.aluOp := dec.aluOp
    idEx.branchType := dec.branchType
    idEx.aluASrc := dec.aluASrc
    idEx.memRead := dec.memRead
    idEx.memWrite := dec.memWrite
    idEx.memSize := dec.memSize
    idEx.memSign := dec.memSign
    idEx.atomic := dec.atomic
    idEx.isLr := dec.isLr
    idEx.isSc := dec.isSc
    idEx.amoOp := dec.amoOp
    idEx.fp := dec.fp
    idEx.fpWrite := dec.fpWrite
    idEx.fpLoad := dec.fpLoad
    idEx.fpStore := dec.fpStore
    idEx.fpIntRd := dec.fpIntRd
    idEx.fpOp := dec.fpOp
    idEx.fpRm := dec.fpRm
    idEx.fpFmt := dec.fpFmt
    idEx.rs1 := dec.rs1
    idEx.rs2 := dec.rs2
    idEx.rs3 := dec.rs3
    idEx.rd := dec.rd
    idEx.imm := dec.imm
    idEx.bs := dec.bs
    idEx.rcon := dec.rcon
    idEx.illegal := dec.illegal
    idEx.csrOp := dec.csrOp
    idEx.csrImm := dec.csrImm
    idEx.csrAddr := dec.csrAddr
    idEx.csrWe := dec.csrWe
    idEx.sysOp := dec.sysOp
    idEx.pageFault := ifId.pageFault
  }

  // ===== EX/MEM update =====
  when(!freezeAll) {
    when(bubbleEx) {
      exMem.valid := False
    } otherwise {
      exMem.valid := idEx.valid
    }
    exMem.paddr := mmuDPaddr.asBits
    exMem.memRead := idEx.memRead
    exMem.memWrite := idEx.memWrite
    exMem.memSize := idEx.memSize
    exMem.memSign := idEx.memSign
    exMem.atomic := idEx.atomic
    exMem.isLr := idEx.isLr
    exMem.isSc := idEx.isSc
    exMem.amoOp := idEx.amoOp
    exMem.fp := idEx.fp
    exMem.fpWrite := idEx.fpWrite
    exMem.fpLoad := idEx.fpLoad
    exMem.fpStore := idEx.fpStore
    exMem.fpFlags := fpuFlags
    exMem.fpAccrues := isFpCompute
    exMem.fpRs2Data := fpFwdRs2.resize(xlen)
    exMem.regWrite := idEx.regWrite
    exMem.rd := idEx.rd
    exMem.wbSel := idEx.wbSel
    exMem.aluResult := exAluResultFp
    exMem.rs2Data := forwardRs2
    exMem.csrOp := idEx.csrOp
    exMem.csrWe := idEx.csrWe
    exMem.csrAddr := idEx.csrAddr
    exMem.sysOp := idEx.sysOp
    exMem.csrWrData := csrWrDataEx
  }

  // ===== Memory stage =====
  val memAddr = exMem.aluResult
  // An SC drives the bus only when its reservation check succeeds; AMO read /
  // write phases are driven by the FSM instead of the ordinary load/store path.
  val effMemWrite = exMem.memWrite && Mux(exMem.isSc, scSuccess, True)
  val normalRead = exMem.valid && exMem.memRead && !exMem.atomic
  val normalWrite = exMem.valid && effMemWrite
  io.dBus.valid := ptwAccess || normalRead || normalWrite || amoDriveRead || amoDriveWrite
  io.dBus.write := !ptwAccess && (normalWrite || amoDriveWrite)
  io.dBus.size := exMem.memSize
  io.dBus.address := Mux(ptwAccess, ptwAddr, exMem.paddr.asUInt)

  // Byte offset within the data-memory word; the word is xlen/8 bytes wide, so
  // RV64 needs 3 offset bits to reach the high half of a word (addresses 4..7).
  val byteOffsetWidth = log2Up(xlen / 8)
  val storeOffset = memAddr(byteOffsetWidth - 1 downto 0).asUInt
  // AMO write uses the combined value; ordinary stores use rs2; FP stores use
  // the FP register file's rs2 read port.
  val intStoreValue = Mux(amoDriveWrite, amoNewValue, exMem.rs2Data)
  val storeValue = Mux(exMem.fpStore, exMem.fpRs2Data, intStoreValue)
  io.dBus.writeData := B(0, xlen bits)
  io.dBus.writeMask := B(0, xlen / 8 bits)
  switch(exMem.memSize) {
    is(U(0)) { // byte
      io.dBus.writeData := (storeValue << (storeOffset * 8)).resize(xlen)
      io.dBus.writeMask := (U(1, xlen / 8 bits) << storeOffset).resize(xlen / 8).asBits
    }
    is(U(1)) { // half
      io.dBus.writeData := (storeValue << (storeOffset * 8)).resize(xlen)
      io.dBus.writeMask := (U(3, xlen / 8 bits) << storeOffset).resize(xlen / 8).asBits
    }
    is(U(2)) { // word: low 4 bytes, or the high half of the bus word on RV64
      if (xlen > 32) {
        io.dBus.writeData := (storeValue << (storeOffset * 8)).resize(xlen)
        io.dBus.writeMask := (U(0xf, xlen / 8 bits) << storeOffset).resize(xlen / 8).asBits
      } else {
        io.dBus.writeData := storeValue
        io.dBus.writeMask := B(0xf, xlen / 8 bits)
      }
    }
    default { // doubleword (RV64)
      io.dBus.writeData := storeValue
      io.dBus.writeMask := B((BigInt(1) << (xlen / 8)) - 1, xlen / 8 bits)
    }
  }

  val loadResult = Bits(xlen bits)
  switch(exMem.memSize) {
    is(U(0)) { // byte
      val byte = (io.dBus.readData >> (storeOffset * 8))(7 downto 0)
      loadResult := Mux(exMem.memSign, byte.asSInt.resize(xlen).asBits, byte.resize(xlen))
    }
    is(U(1)) { // half
      val half = (io.dBus.readData >> (storeOffset * 8))(15 downto 0)
      loadResult := Mux(exMem.memSign, half.asSInt.resize(xlen).asBits, half.resize(xlen))
    }
    is(U(2)) { // word: sign-extend (lw) or zero-extend (lwu) on RV64
      val word = (io.dBus.readData >> (storeOffset * 8))(31 downto 0)
      loadResult := Mux(exMem.memSign, word.asSInt.resize(xlen).asBits, word.resize(xlen))
    }
    default { // doubleword
      loadResult := io.dBus.readData
    }
  }

  // FP load result: FLW yields a 32-bit value (NaN-boxed into the high half when
  // FLEN=64); FLD passes the full 64-bit doubleword.
  val fpLoadData = Bits(flen max 1 bits)
  if (withFloat) {
    if (flen == 64) {
      fpLoadData := Mux(exMem.memSize === U(3, 2 bits), loadResult,
        B((BigInt(1) << 32) - 1, 32 bits) ## loadResult(31 downto 0))
    } else {
      fpLoadData := loadResult(31 downto 0)
    }
  } else {
    fpLoadData := B(0, flen max 1 bits)
  }

  // ===== MEM/WB update =====
  when(!freezeAll) {
    memWb.valid := exMem.valid
    memWb.regWrite := exMem.regWrite
    memWb.rd := exMem.rd
    memWb.wbSel := exMem.wbSel
    memWb.fp := exMem.fp
    memWb.fpWrite := exMem.fpWrite
    memWb.fpFlags := exMem.fpFlags
    memWb.fpAccrues := exMem.fpAccrues
    when(exMem.fpLoad) {
      memWb.wbData := fpLoadData.resize(xlen)
    } elsewhen (exMem.atomic) {
      // SC returns 0 on success / 1 on failure; AMO returns the original value.
      memWb.wbData := Mux(exMem.isSc,
        Mux(scSuccess, B(0, xlen bits), B(1, xlen bits)), amoOldValue)
    } elsewhen (exMem.memRead) {
      memWb.wbData := loadResult
    } otherwise {
      memWb.wbData := exMem.aluResult
    }
    memWb.csrOp := exMem.csrOp
    memWb.csrWe := exMem.csrWe
    memWb.csrAddr := exMem.csrAddr
    memWb.sysOp := exMem.sysOp
    memWb.csrWrData := exMem.csrWrData
  }

  // One instruction commits per advancing cycle; a frozen WB holds its value.
  csrFile.io.retire := memWb.valid && !freezeAll

  // ===== Writeback =====
  // CSR instructions write the pre-write CSR value to rd (wbSel==CSR); loads
  // write the loaded value (folded into wbData at MEM); everything else writes
  // the ALU/PC4 result.
  regFile.io.rd := memWb.rd
  regFile.io.writeData := wbWriteData
  regFile.io.writeEnable := memWb.valid && memWb.regWrite

  // FP register file write port (single writer, same WB point as the integer
  // file). FLW/FLD and (later) FP compute results commit here.
  if (withFloat) {
    val frf = fpRegFile.get
    frf.io.rd := memWb.rd
    frf.io.writeData := memWb.wbData.resize(flen)
    frf.io.writeEnable := memWb.valid && memWb.fpWrite
  }

  // ===== Debug =====
  io.debugPc := pcReg
  io.debugRegs := regFile.io.debugRegs
  io.debugMepc := csrFile.io.debugMepc
  io.debugMcause := csrFile.io.debugMcause
  io.debugMode := csrFile.io.debugMode
}
