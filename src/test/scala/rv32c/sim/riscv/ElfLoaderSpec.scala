package rv32c.sim.riscv

import org.scalatest.funsuite.AnyFunSuite

class ElfLoaderSpec extends AnyFunSuite {

  private val program = Array[Byte](0x13, 0x00, 0x00, 0x00, 0x6f, 0x00, 0x00, 0x00)

  test("parses an ELF32 image with a PT_LOAD segment and a tohost symbol") {
    val bytes = ElfTestBuilder.build(
      is64 = false,
      entry = BigInt(0x80000000L),
      base = BigInt(0x80000000L),
      program = program,
      symbols = Seq(ElfTestBuilder.Sym("tohost", BigInt(0x80000100L)))
    )

    val img = ElfLoader.parse(bytes)

    assert(!img.is64)
    assert(img.entry == BigInt(0x80000000L))
    assert(img.segments.length == 1)
    assert(img.segments.head.base == BigInt(0x80000000L))
    assert(img.segments.head.data.sameElements(program))
    assert(img.tohost.contains(BigInt(0x80000100L)))
    assert(img.fromhost.isEmpty)
  }

  test("parses an ELF64 image and keeps the 64-bit entry point") {
    val bytes = ElfTestBuilder.build(
      is64 = true,
      entry = BigInt(0x80000000L),
      base = BigInt(0x80000000L),
      program = program,
      symbols = Seq(
        ElfTestBuilder.Sym("tohost", BigInt(0x80000200L)),
        ElfTestBuilder.Sym("fromhost", BigInt(0x80000208L))
      )
    )

    val img = ElfLoader.parse(bytes)

    assert(img.is64)
    assert(img.entry == BigInt(0x80000000L))
    assert(img.tohost.contains(BigInt(0x80000200L)))
    assert(img.fromhost.contains(BigInt(0x80000208L)))
  }

  test("packs segment bytes into little-endian words and zero-fills holes") {
    val bytes = ElfTestBuilder.build(
      is64 = false,
      entry = BigInt(0x80000000L),
      base = BigInt(0x80000000L),
      program = Array[Byte](1, 2, 3, 4, 5, 6)
    )

    val img = ElfLoader.parse(bytes)
    val words = img.words(bytesPerWord = 4, base = BigInt(0x80000000L), depthWords = 4)

    assert(words.length == 4)
    assert(words(0) == BigInt(0x04030201))
    assert(words(1) == BigInt(0x00000605))
    assert(words(2) == BigInt(0))
    assert(words(3) == BigInt(0))
  }

  test("rejects a file that is not an ELF image") {
    val err = intercept[ElfFormatException] {
      ElfLoader.parse(Array[Byte](1, 2, 3, 4))
    }
    assert(err.getMessage.toLowerCase.contains("magic"))
  }
}
