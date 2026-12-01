package rv32c.sim.riscv

import java.nio.file.{Files, Path, Paths}

import scala.util.control.NonFatal

import spinal.core._
import spinal.core.sim._
import rv32c._
import rv32c.isa._

/** Command-line runner for bare-metal riscv-tests images.
  *
  * Two modes:
  *   --elf <file>     run one ELF
  *   --dir <dir>      run every non-`.dump` file in <dir>, optionally filtered by --prefix
  *   --selftest       run a built-in hand-assembled image (no RISC-V toolchain needed)
  *
  * The pass criterion is the riscv-tests convention: the program writes a
  * non-zero value to the `tohost` symbol, with 1 meaning pass.
  */
object RiscvTestRunner {

  private val DefaultBase = BigInt(0x80000000L)
  private val DefaultMaxCycles = 2000000L

  final case class Options(
      elf: Option[Path] = None,
      dir: Option[Path] = None,
      xlen: Int = 0,
      maxCycles: Long = DefaultMaxCycles,
      base: BigInt = DefaultBase,
      prefix: Option[String] = None,
      xfail: Set[String] = Set.empty,
      ext: Set[RvExtension] = Set.empty,
      selftest: Boolean = false,
      verbose: Boolean = false
  )

  final case class Outcome(name: String, passed: Boolean, cycles: Long, detail: String)

  def main(args: Array[String]): Unit = {
    val opts =
      try parse(args.toList, Options())
      catch {
        case e: IllegalArgumentException =>
          System.err.println(s"参数错误: ${e.getMessage}")
          usage()
          System.exit(2)
          return
      }

    val outcomes =
      if (opts.selftest) Seq(runOne("selftest", sampleImage, opts))
      else if (opts.elf.isDefined) Seq(runOne(opts.elf.get.getFileName.toString, load(opts.elf.get), opts))
      else if (opts.dir.isDefined) runDirectory(opts)
      else {
        usage()
        System.exit(2)
        return
      }

    // Split against the recorded baseline: an xfail that passes is a stale
    // expectation and must be reported as a failure of the record, not of the core.
    val (passing, failing) = outcomes.partition(_.passed)
    val (xpassed, realPass) = passing.partition(o => isXfail(o.name, opts.xfail))
    val (xfailed, realFail) = failing.partition(o => isXfail(o.name, opts.xfail))
    xfailed.foreach(o => println(s"[XFAIL] ${o.name}: ${o.detail}"))
    xpassed.foreach(o => println(s"[XPASS] ${o.name} passed but is listed as xfail - update the baseline"))

    println()
    println(s"Summary: ${realPass.length} passed, ${realFail.length} failed, " +
      s"${xfailed.length} xfail, ${xpassed.length} xpass, ${outcomes.length} total")
    if (realFail.nonEmpty || xpassed.nonEmpty) System.exit(1)
  }

  private def isXfail(name: String, patterns: Set[String]): Boolean =
    patterns.exists(name.contains)

  private def parse(args: List[String], acc: Options): Options = args match {
    case Nil => acc
    case "--elf" :: v :: rest => parse(rest, acc.copy(elf = Some(Paths.get(v))))
    case "--dir" :: v :: rest => parse(rest, acc.copy(dir = Some(Paths.get(v))))
    case "--xlen" :: v :: rest => parse(rest, acc.copy(xlen = v.toInt))
    case "--max-cycles" :: v :: rest => parse(rest, acc.copy(maxCycles = v.toLong))
    case "--base" :: v :: rest =>
      val text = if (v.startsWith("0x") || v.startsWith("0X")) v.drop(2) else v
      parse(rest, acc.copy(base = BigInt(text, 16)))
    case "--prefix" :: v :: rest => parse(rest, acc.copy(prefix = Some(v)))
    case "--xfail" :: v :: rest => parse(rest, acc.copy(xfail = acc.xfail ++ v.split(",").toSet))
    case "--ext" :: v :: rest =>
      val mapped = v.split(",").map(_.trim.toLowerCase).filter(_.nonEmpty).map {
        case "a" => RvExtension.Atomic
        case "c" => RvExtension.Compressed
        case "f" => RvExtension.SingleFloat
        case "d" => RvExtension.DoubleFloat
        case "zifencei" => RvExtension.Zifencei
        case other => throw new IllegalArgumentException(s"未知扩展: $other（可用 a,c,f,d）")
      }.toSet
      parse(rest, acc.copy(ext = acc.ext ++ mapped))
    case "--selftest" :: rest => parse(rest, acc.copy(selftest = true))
    case "--verbose" :: rest => parse(rest, acc.copy(verbose = true))
    case "-h" :: _ | "--help" :: _ =>
      usage()
      System.exit(0)
      acc
    case other :: _ => throw new IllegalArgumentException(s"未知参数: $other")
  }

  private def usage(): Unit = {
    println(
      """用法: RiscvTestRunner (--elf <file> | --dir <dir> | --selftest) [选项]
        |
        |  --elf <file>        运行单个 ELF 镜像
        |  --dir <dir>         运行目录下所有测试镜像（跳过 .dump/.hex）
        |  --prefix <p>        只运行文件名以 p 开头的镜像（如 rv32ui-p-）
        |  --xlen <32|64>      覆盖 ELF class 推断出的位宽
        |  --base <addr>       内存窗口基址，默认 0x80000000
        |  --max-cycles <n>    超时周期数，默认 2000000
        |  --selftest          不依赖工具链的自检（内置小程序）
        |  --verbose           打印镜像摘要
        |""".stripMargin)
  }

  private def load(path: Path): ElfImage =
    try ElfLoader.load(path)
    catch {
      case e: ElfFormatException =>
        throw new IllegalArgumentException(s"$path: ${e.getMessage}", e)
    }

  private def runDirectory(opts: Options): Seq[Outcome] = {
    val dir = opts.dir.get
    if (!Files.isDirectory(dir)) {
      System.err.println(s"目录不存在: $dir")
      System.exit(2)
      return Seq.empty
    }
    val files = {
      val stream = Files.list(dir)
      try {
        import scala.jdk.CollectionConverters._
        stream.iterator().asScala
          .filter(p => Files.isRegularFile(p))
          .filterNot(p => p.getFileName.toString.endsWith(".dump"))
          .filterNot(p => p.getFileName.toString.endsWith(".hex"))
          .filter(p => opts.prefix.forall(p.getFileName.toString.startsWith))
          .toSeq
          .sortBy(_.getFileName.toString)
      } finally stream.close()
    }
    if (files.isEmpty) {
      System.err.println(s"目录 $dir 下没有匹配的镜像（prefix=${opts.prefix.getOrElse("*")}）")
      System.exit(2)
    }
    println(s"Running ${files.length} image(s) from $dir")
    files.map { p =>
      try runOne(p.getFileName.toString, load(p), opts)
      catch {
        case NonFatal(e) => Outcome(p.getFileName.toString, passed = false, 0L, s"加载失败: ${e.getMessage}")
      }
    }
  }

  private def runOne(name: String, image: ElfImage, opts: Options): Outcome = {
    val xlen = if (opts.xlen != 0) opts.xlen else if (image.is64) 64 else 32
    if (xlen != 32 && xlen != 64) {
      return Outcome(name, passed = false, 0L, s"非法位宽 $xlen")
    }
    if (image.is64 != (xlen == 64)) {
      return Outcome(name, passed = false, 0L,
        s"ELF class (${if (image.is64) "ELF64" else "ELF32"}) 与 --xlen $xlen 不匹配")
    }
    if (opts.verbose) println(s"[image] $name: ${image.summary}")

    val tohost = image.tohost.getOrElse {
      return Outcome(name, passed = false, 0L, "镜像中没有 `tohost` 符号（是否为 riscv-tests 镜像？）")
    }

    // Zifencei is enabled so the fence.i test decodes; with a shared memory it
    // needs no extra invalidate action. M is enabled because p-tests use it.
    // Extension suites (rv64ua/uc/uf/ud) have to be requested explicitly, and D
    // always drags F along because IsaConfig requires that pair.
    val ext = if (opts.ext.contains(RvExtension.DoubleFloat)) opts.ext + RvExtension.SingleFloat else opts.ext
    val isa = IsaConfig(xlen,
      Set(RvExtension.Zicsr, RvExtension.MulDiv, RvExtension.Zifencei) ++ ext, PrivConfig.MU)
    val config = CoreConfig(isa = isa, resetVector = image.entry)

    var cyclesRun = 0L
    var seen = false
    var value = BigInt(0)
    var pc = BigInt(0)
    var mcause = BigInt(0)
    var mepc = BigInt(0)
    var mode = BigInt(0)
    var writes = BigInt(0)
    var lastAddr = BigInt(0)
    var lastData = BigInt(0)
    val regs = Array.fill[BigInt](32)(BigInt(0))

    try {
      SimConfig.withIVerilog
        .workspacePath("simWork/riscv-tests")
        .compile(new RiscvTestHarness(config, image, tohost, opts.base))
        .doSim { dut =>
          dut.clockDomain.forkStimulus(10)
          dut.io.timerInterrupt #= false
          dut.clockDomain.waitSampling(5)

          var cycles = 0L
          while (cycles < opts.maxCycles && !dut.io.tohostSeen.toBoolean) {
            dut.clockDomain.waitSampling()
            cycles += 1
          }

          cyclesRun = cycles
          seen = dut.io.tohostSeen.toBoolean
          value = dut.io.tohostValue.toBigInt
          pc = dut.io.debugPc.toBigInt
          mcause = dut.io.debugMcause.toBigInt
          mepc = dut.io.debugMepc.toBigInt
          mode = dut.io.debugMode.toBigInt
          writes = dut.io.debugWrites.toBigInt
          lastAddr = dut.io.debugLastAddr.toBigInt
          lastData = dut.io.debugLastData.toBigInt
          for (i <- 0 until 32) regs(i) = dut.io.debugRegs(i).toBigInt
        }
    } catch {
      case NonFatal(e) =>
        return Outcome(name, passed = false, cyclesRun, s"仿真异常: ${e.getClass.getSimpleName}: ${e.getMessage}")
    }

    val passed = seen && value == 1
    if (passed) {
      println(f"[PASS] $name ($cyclesRun cycles)")
      Outcome(name, passed = true, cyclesRun, "")
    } else if (isXfail(name, opts.xfail)) {
      // Recorded baseline: main() reports it once as [XFAIL] after the run.
      Outcome(name, passed = false, cyclesRun, "")
    } else {
      val reason =
        if (!seen) s"超时：$cyclesRun 周期内没有写 tohost"
        else s"tohost=$value（失败码 ${value >> 1}）"
      val detail = new StringBuilder()
      detail.append(reason)
      detail.append(f"，pc=0x$pc%x，mcause=0x$mcause%x，mepc=0x$mepc%x，mode=$mode")
      detail.append(s"，stores=$writes，last=0x${lastAddr.toString(16)}/${lastData.toString(16)}")
      println(s"[FAIL] $name ($cyclesRun cycles): $reason")
      println("       " + detail.toString)
      val regLines = regs.zipWithIndex.grouped(8).map { group =>
        group.map { case (v, i) => f"x$i=0x$v%x" }.mkString(" ")
      }
      regLines.foreach(l => println("       " + l))
      Outcome(name, passed = false, cyclesRun, detail.toString)
    }
  }

  /** Hand-assembled program used by --selftest:
    *   li t0, 0x80000100 ; li t1, 1 ; sw t1, 0(t0) ; j .
    */
  private def sampleImage: ElfImage = {
    val words = Seq(0x800002b7L, 0x10028293L, 0x00100313L, 0x0062a023L, 0x0000006fL)
    val program = words.flatMap { w =>
      Seq(w & 0xff, (w >> 8) & 0xff, (w >> 16) & 0xff, (w >> 24) & 0xff).map(_.toByte)
    }.toArray
    ElfLoader.parse(ElfTestBuilder.build(
      is64 = false,
      entry = DefaultBase,
      base = DefaultBase,
      program = program,
      symbols = Seq(ElfTestBuilder.Sym("tohost", DefaultBase + 0x100))
    ))
  }
}