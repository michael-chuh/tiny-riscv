package rv32c.sim.riscv

import java.io.ByteArrayOutputStream
import java.nio.{ByteBuffer, ByteOrder}

/** Test-only minimal ELF32/ELF64 writer.
  *
  * Produces just enough of a little-endian RISC-V ELF to exercise `ElfLoader`:
  * one PT_LOAD segment, an optional `.symtab`/`.strtab` pair carrying the
  * symbols a test wants to look up (typically `tohost`).
  */
object ElfTestBuilder {

  final case class Sym(
      name: String,
      value: BigInt,
      size: BigInt = 8,
      info: Int = 0x11, // GLOBAL OBJECT
      shndx: Int = 1
  )

  private val MachineRiscv = 243
  private val SymtabType = 2
  private val StrtabType = 3

  def build(
      is64: Boolean = false,
      entry: BigInt = 0x80000000L,
      base: BigInt = 0x80000000L,
      program: Array[Byte],
      symbols: Seq[Sym] = Seq.empty,
      machine: Int = MachineRiscv
  ): Array[Byte] = {
    val ehSize = if (is64) 64 else 52
    val phSize = if (is64) 56 else 32
    val shSize = if (is64) 64 else 40
    val symSize = if (is64) 24 else 16

    val phOff = ehSize
    val codeOff = 0x100
    val symOff = 0x200
    val strOff = 0x300
    val shOff = 0x400

    // .strtab: leading NUL, then every symbol name NUL-terminated.
    val strtab = {
      val out = new ByteArrayOutputStream()
      out.write(0)
      symbols.foreach { s =>
        out.write(s.name.getBytes("US-ASCII"))
        out.write(0)
      }
      out.toByteArray
    }
    var nameCursor = 1
    val nameOffsets = symbols.map { s =>
      val o = nameCursor
      nameCursor += s.name.length + 1
      o
    }
    val symCount = symbols.length + 1 // + null symbol
    val shnum = if (symbols.nonEmpty) 3 else 1

    val total = shOff + shnum * shSize
    val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)

    // ---- ELF header ----
    buf.put(0x7f.toByte)
    buf.put('E'.toByte)
    buf.put('L'.toByte)
    buf.put('F'.toByte)
    buf.put(if (is64) 2.toByte else 1.toByte) // EI_CLASS
    buf.put(1.toByte) // EI_DATA = little endian
    buf.put(1.toByte) // EI_VERSION
    buf.put(0.toByte) // EI_OSABI
    (0 until 8).foreach(_ => buf.put(0.toByte)) // padding

    if (is64) {
      buf.putShort(2.toShort) // e_type = ET_EXEC
      buf.putShort(machine.toShort)
      buf.putInt(1)
      buf.putLong(entry.toLong)
      buf.putLong(phOff.toLong)
      buf.putLong(shOff.toLong)
      buf.putInt(0) // e_flags
      buf.putShort(ehSize.toShort)
      buf.putShort(phSize.toShort)
      buf.putShort(1.toShort) // e_phnum
      buf.putShort(shSize.toShort)
      buf.putShort(shnum.toShort)
      buf.putShort((shnum - 1).toShort) // e_shstrndx
    } else {
      buf.putShort(2.toShort)
      buf.putShort(machine.toShort)
      buf.putInt(1)
      buf.putInt(entry.toInt)
      buf.putInt(phOff)
      buf.putInt(shOff)
      buf.putInt(0)
      buf.putShort(ehSize.toShort)
      buf.putShort(phSize.toShort)
      buf.putShort(1.toShort)
      buf.putShort(shSize.toShort)
      buf.putShort(shnum.toShort)
      buf.putShort((shnum - 1).toShort)
    }

    // ---- program header (PT_LOAD) ----
    buf.position(phOff)
    if (is64) {
      buf.putInt(1) // p_type
      buf.putInt(7) // p_flags RWX
      buf.putLong(codeOff.toLong)
      buf.putLong(base.toLong)
      buf.putLong(base.toLong)
      buf.putLong(program.length.toLong)
      buf.putLong(program.length.toLong)
      buf.putLong(0x1000L)
    } else {
      buf.putInt(1)
      buf.putInt(codeOff)
      buf.putInt(base.toInt)
      buf.putInt(base.toInt)
      buf.putInt(program.length)
      buf.putInt(program.length)
      buf.putInt(7)
      buf.putInt(0x1000)
    }

    // ---- segment payload ----
    buf.position(codeOff)
    buf.put(program)

    // ---- .symtab ----
    if (symbols.nonEmpty) {
      buf.position(symOff)
      // null symbol
      if (is64) (0 until symSize).foreach(_ => buf.put(0.toByte))
      else (0 until symSize).foreach(_ => buf.put(0.toByte))

      symbols.zip(nameOffsets).foreach { case (s, nameOff) =>
        if (is64) {
          buf.putInt(nameOff)
          buf.put(s.info.toByte)
          buf.put(0.toByte) // st_other
          buf.putShort(s.shndx.toShort)
          buf.putLong(s.value.toLong)
          buf.putLong(s.size.toLong)
        } else {
          buf.putInt(nameOff)
          buf.putInt(s.value.toInt)
          buf.putInt(s.size.toInt)
          buf.put(s.info.toByte)
          buf.put(0.toByte)
          buf.putShort(s.shndx.toShort)
        }
      }

      buf.position(strOff)
      buf.put(strtab)

      // ---- section headers: null, symtab, strtab ----
      buf.position(shOff)
      (0 until shSize).foreach(_ => buf.put(0.toByte))

      // .symtab
      if (is64) {
        buf.putInt(0) // sh_name
        buf.putInt(SymtabType)
        buf.putLong(0)
        buf.putLong(0)
        buf.putLong(symOff.toLong)
        buf.putLong((symCount * symSize).toLong)
        buf.putInt(shnum - 1) // sh_link -> strtab
        buf.putInt(1) // sh_info -> first non-local
        buf.putLong(8)
        buf.putLong(symSize.toLong)
      } else {
        buf.putInt(0)
        buf.putInt(SymtabType)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(symOff)
        buf.putInt(symCount * symSize)
        buf.putInt(shnum - 1)
        buf.putInt(1)
        buf.putInt(4)
        buf.putInt(symSize)
      }

      // .strtab
      if (is64) {
        buf.putInt(0)
        buf.putInt(StrtabType)
        buf.putLong(0)
        buf.putLong(0)
        buf.putLong(strOff.toLong)
        buf.putLong(strtab.length.toLong)
        buf.putInt(0)
        buf.putInt(0)
        buf.putLong(1)
        buf.putLong(0)
      } else {
        buf.putInt(0)
        buf.putInt(StrtabType)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(strOff)
        buf.putInt(strtab.length)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(1)
        buf.putInt(0)
      }
    }

    buf.array()
  }
}