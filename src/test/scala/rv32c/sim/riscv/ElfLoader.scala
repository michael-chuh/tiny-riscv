package rv32c.sim.riscv

import java.nio.file.{Files, Path}
import java.nio.{ByteBuffer, ByteOrder}

/** Raised when an image is not a little-endian RISC-V ELF file this loader can
  * consume. Kept separate from generic exceptions so the runner can print a
  * useful, user-facing message instead of a stack trace.
  */
final class ElfFormatException(message: String) extends RuntimeException(message)

/** One PT_LOAD segment, already copied out of the file image. */
final case class ElfSegment(base: BigInt, data: Array[Byte])

/** A loaded ELF image: entry point, loadable segments and the symbols tests care
  * about (`tohost`/`fromhost`). Addresses stay byte-granular; packing into
  * words happens later, once the hart width is known.
  */
final case class ElfImage(
    is64: Boolean,
    entry: BigInt,
    segments: Seq[ElfSegment],
    symbols: Map[String, BigInt]
) {
  def tohost: Option[BigInt] = symbols.get("tohost")
  def fromhost: Option[BigInt] = symbols.get("fromhost")

  def lowestAddress: BigInt = segments.map(_.base).min
  def highestAddress: BigInt = segments.map(s => s.base + s.data.length).max

  /** Pack the image into `depthWords` little-endian words starting at `base`.
    * Bytes outside every segment read as zero, so a sparse image can be dropped
    * straight into a dense simulation memory.
    */
  def words(bytesPerWord: Int, base: BigInt, depthWords: Int): Vector[BigInt] = {
    require(bytesPerWord > 0, s"bytesPerWord must be positive, got $bytesPerWord")
    val span = BigInt(depthWords) * bytesPerWord
    val out = Array.fill[BigInt](depthWords)(BigInt(0))
    for (segment <- segments; i <- segment.data.indices) {
      val addr = segment.base + i
      if (addr >= base && addr < base + span) {
        val rel = addr - base
        val idx = (rel / bytesPerWord).toInt
        val shift = ((rel % bytesPerWord).toInt) * 8
        out(idx) = out(idx) | (BigInt(segment.data(i) & 0xff) << shift)
      }
    }
    out.toVector
  }

  /** Byte at `addr`, or None when no segment covers it. */
  def byteAt(addr: BigInt): Option[Byte] =
    segments.collectFirst {
      case s if addr >= s.base && addr < s.base + s.data.length =>
        s.data((addr - s.base).toInt)
    }

  def summary: String =
    s"ELF${if (is64) "64" else "32"} entry=0x${entry.toString(16)} " +
      s"segments=${segments.map(s => s"0x${s.base.toString(16)}+${s.data.length}").mkString(",")} " +
      s"tohost=${tohost.map(a => s"0x${a.toString(16)}").getOrElse("?")}"
}

/** Minimal, dependency-free ELF32/ELF64 reader for RISC-V test images.
  *
  * Only the pieces a bare-metal test harness needs are implemented: the entry
  * point, PT_LOAD segments and the symbol table (to locate `tohost`). Section
  * names, relocations and dynamic linking are deliberately out of scope — the
  * images produced by `riscv-tests/isa/Makefile` are static bare-metal ELFs.
  */
object ElfLoader {

  private val HeaderMagic = Array[Byte](0x7f.toByte, 'E'.toByte, 'L'.toByte, 'F'.toByte)
  private val MachineRiscv = 243
  private val PtLoad = 1
  private val ShtSymtab = 2

  def load(path: Path): ElfImage = parse(Files.readAllBytes(path))

  def parse(bytes: Array[Byte]): ElfImage = {
    if (bytes.length < 16 || !bytes.take(4).sameElements(HeaderMagic)) {
      throw new ElfFormatException(
        s"not an ELF image (bad magic; first bytes: ${bytes.take(4).map(b => f"${b & 0xff}%02x").mkString(" ")})")
    }

    val elfClass = bytes(4) & 0xff
    if (elfClass != 1 && elfClass != 2) {
      throw new ElfFormatException(s"unsupported ELF class $elfClass (expected 1=ELF32 or 2=ELF64)")
    }
    val is64 = elfClass == 2

    if ((bytes(5) & 0xff) != 1) {
      throw new ElfFormatException("only little-endian ELF images are supported")
    }

    val headerSize = if (is64) 64 else 52
    if (bytes.length < headerSize) {
      throw new ElfFormatException(s"truncated ELF header (${bytes.length} bytes)")
    }

    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    def u16(off: Int): Int = bb.getShort(off) & 0xffff
    def u32(off: Int): Long = bb.getInt(off) & 0xffffffffL
    def u64(off: Int): BigInt = {
      val v = bb.getLong(off)
      if (v >= 0) BigInt(v) else BigInt(v) + (BigInt(1) << 64)
    }
    def wordAt(off: Int): BigInt = if (is64) u64(off) else BigInt(u32(off))
    def intAt(off: Int): Int = if (is64) u64(off).toInt else u32(off).toInt

    val eType = u16(16)
    if (eType != 2 && eType != 3) {
      throw new ElfFormatException(s"unsupported ELF type $eType (expected 2=ET_EXEC or 3=ET_DYN)")
    }
    val eMachine = u16(18)
    if (eMachine != MachineRiscv) {
      throw new ElfFormatException(s"not a RISC-V image (e_machine=$eMachine, expected $MachineRiscv)")
    }

    val entry =
      if (is64) wordAt(24)
      else BigInt(u32(24))
    val phOff = if (is64) u64(32).toInt else u32(28).toInt
    val shOff = if (is64) u64(40).toInt else u32(32).toInt
    val phEntSize = if (is64) u16(54) else u16(42)
    val phNum = if (is64) u16(56) else u16(44)
    val shEntSize = if (is64) u16(58) else u16(46)
    val shNum = if (is64) u16(60) else u16(48)

    if (phNum > 0 && (phEntSize == 0 || phOff + phNum * phEntSize > bytes.length)) {
      throw new ElfFormatException("program header table is outside the file")
    }

    val segments = (0 until phNum).flatMap { i =>
      val o = phOff + i * phEntSize
      val pType = u32(o)
      if (pType != PtLoad) None
      else {
        val pOffset = if (is64) u64(o + 8).toInt else u32(o + 4).toInt
        val pVaddr = if (is64) u64(o + 16) else BigInt(u32(o + 8))
        val pFilesz = if (is64) u64(o + 32).toInt else u32(o + 16).toInt
        val pMemsz = if (is64) u64(o + 40) else BigInt(u32(o + 20))
        if (pFilesz < 0 || pOffset < 0 || pOffset + pFilesz > bytes.length) {
          throw new ElfFormatException(s"PT_LOAD segment $i lies outside the file")
        }
        if (BigInt(pFilesz) > pMemsz) {
          throw new ElfFormatException(s"PT_LOAD segment $i has p_filesz > p_memsz")
        }
        Some(ElfSegment(pVaddr, bytes.slice(pOffset, pOffset + pFilesz)))
      }
    }

    if (segments.isEmpty) {
      throw new ElfFormatException("image has no PT_LOAD segment")
    }

    val symbols = readSymbols(bb, bytes, shOff, shNum, shEntSize, is64, u32, u64, intAt)
    ElfImage(is64, entry, segments, symbols)
  }

  private def readSymbols(
      bb: ByteBuffer,
      bytes: Array[Byte],
      shOff: Int,
      shNum: Int,
      shEntSize: Int,
      is64: Boolean,
      u32: Int => Long,
      u64: Int => BigInt,
      intAt: Int => Int
  ): Map[String, BigInt] = {
    if (shNum == 0 || shEntSize == 0 || shOff <= 0) return Map.empty
    if (shOff + shNum * shEntSize > bytes.length) return Map.empty

    final case class Section(shType: Long, shOffset: Long, shSize: Long, shLink: Int, shEntSize: Long)

    val sections = (0 until shNum).map { i =>
      val o = shOff + i * shEntSize
      if (is64) {
        Section(
          shType = u32(o + 4),
          shOffset = u64(o + 24).toLong,
          shSize = u64(o + 32).toLong,
          shLink = u32(o + 40).toInt,
          shEntSize = u64(o + 56).toLong
        )
      } else {
        Section(
          shType = u32(o + 4),
          shOffset = u32(o + 16),
          shSize = u32(o + 20),
          shLink = u32(o + 24).toInt,
          shEntSize = u32(o + 36)
        )
      }
    }

    val symtab = sections.find(_.shType == ShtSymtab).getOrElse(return Map.empty)
    if (symtab.shEntSize <= 0 || symtab.shSize <= 0) return Map.empty

    val strtab = sections.lift(symtab.shLink).getOrElse(return Map.empty)
    if (strtab.shOffset < 0 || strtab.shSize < 0 ||
        strtab.shOffset + strtab.shSize > bytes.length) return Map.empty

    val strBytes = bytes.slice(strtab.shOffset.toInt, (strtab.shOffset + strtab.shSize).toInt)
    def nameAt(off: Int): String = {
      if (off < 0 || off >= strBytes.length) ""
      else {
        var end = off
        while (end < strBytes.length && strBytes(end) != 0) end += 1
        new String(strBytes, off, end - off, "US-ASCII")
      }
    }

    val count = (symtab.shSize / symtab.shEntSize).toInt
    val out = scala.collection.mutable.LinkedHashMap.empty[String, BigInt]
    for (i <- 1 until count) {
      val o = (symtab.shOffset + i * symtab.shEntSize).toInt
      if (o + symtab.shEntSize <= bytes.length) {
        val nameOff = u32(o).toInt
        val info = bytes(o + (if (is64) 4 else 12)) & 0xff
        val symType = info & 0xf
        val value = if (is64) u64(o + 8) else BigInt(u32(o + 4))
        val name = nameAt(nameOff)
        // STT_NOTYPE(0)/OBJECT(1)/FUNC(2)/TLS(6) are the ones that can name a
        // data address; skip section/file symbols, which have no value.
        if (name.nonEmpty && (symType == 0 || symType == 1 || symType == 2 || symType == 6)) {
          out.getOrElseUpdate(name, value)
        }
      }
    }
    out.toMap
  }
}