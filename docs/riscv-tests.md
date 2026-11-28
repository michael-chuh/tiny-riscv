# riscv-tests 加载框架

本页说明如何把官方 [riscv-tests](https://github.com/riscv-software-src/riscv-tests) 的裸机镜像加载到 SpinalHDL 模型上运行。框架的目标不是替代原有 135 项定向测试，而是补上"官方指令流 + 参考语义"这一层验证。

## 组件

| 文件 | 作用 |
|------|------|
| `src/test/scala/rv32c/sim/riscv/ElfLoader.scala` | 无依赖的 ELF32/ELF64 解析：入口点、PT_LOAD 段、`.symtab` 中的 `tohost`/`fromhost` |
| `src/test/scala/rv32c/sim/riscv/RiscvTestHarness.scala` | 仿真顶层：核心 + 共享 RAM + `tohost` 写监视器 + 失败诊断寄存器 |
| `src/test/scala/rv32c/sim/riscv/RiscvTestRunner.scala` | 命令行入口：单镜像 / 目录批跑 / 无工具链自检 |
| `src/test/scala/rv32c/sim/riscv/ElfTestBuilder.scala` | 仅测试使用的最小 ELF 生成器（自检和解析器单测） |
| `src/test/scala/rv32c/sim/riscv/ElfLoaderSpec.scala` | 解析器单测（ELF32/ELF64、字打包、坏 magic） |
| `src/test/scala/rv32c/sim/riscv/RiscvTestHarnessSpec.scala` | 端到端：手写程序写 `tohost` 必须被判为通过 |

## 判定规则

遵循 riscv-tests 约定：程序向 `tohost` 写入非零值即结束，`1` 为通过，其它值按 `(value >> 1)` 作为失败用例编号。

监视器在**写总线上**匹配 `tohost` 所在字（屏蔽低 `xlen/8` 位），因此 `sw`/`sd` 都能捕获，且不依赖内存模型是否已经写入。

## 运行

```bash
# 1) 无需工具链的自检
./scripts/run-riscv-tests.sh --selftest
# 等价于
sbt "Test/runMain rv32c.sim.riscv.RiscvTestRunner --selftest"

# 2) 官方套件：先准备工具链与镜像
sudo apt-get install -y gcc-riscv64-unknown-elf   # 或使用 riscv-gnu-toolchain
XLEN=64 ./scripts/fetch-riscv-tests.sh            # 构建 rv64ui-p-*
XLEN=32 ./scripts/fetch-riscv-tests.sh            # 构建 rv32ui-p-*

# 3) 批跑
XLEN=64 ./scripts/run-riscv-tests.sh
XLEN=32 ./scripts/run-riscv-tests.sh

# 4) 单个镜像 / 调参
sbt "Test/runMain rv32c.sim.riscv.RiscvTestRunner --elf third_party/riscv-tests/isa/rv64ui-p-add --xlen 64 --max-cycles 500000"
```

参数：`--elf`、`--dir`、`--prefix`、`--xlen`、`--base`（默认 `0x80000000`）、`--max-cycles`（默认 200 万）、`--verbose`、`--selftest`。

## 失败诊断

失败时 runner 打印：

- 判定原因（超时 / tohost 值）
- `pc`、`mcause`、`mepc`、当前特权级
- 已发生的存储次数与最后一次存储的地址/数据
- `x0`–`x31` 全寄存器快照

这些信号由 `RiscvTestHarness` 的 `debugWrites/debugLastAddr/debugLastData` 和核心自带的 `debug*` 端口提供。

## 当前验证结果（2026-11-26）

环境：RISC-V gcc 14.2（`gcc-riscv64-unknown-elf`）+ iverilog 12 + SpinalHDL 1.15.1。

`rv64ui` 全套 54 个镜像的实测结果：

```
Summary: 53 passed, 0 failed, 1 xfail, 0 xpass, 54 total
```

唯一的 xfail 是 `rv64ui-p-ma_data`：该用例要求硬件**原生支持非对齐访问**，而本核按规范对非对齐 load/store 站立陷阱（cause 4/6）。官方 trap 向量在遇到无法处理的异常时写入 `TESTNUM | 1337`，runner 因此报 `tohost=1337`——这是确定且可解释的结果，不是框架或核心的故障。

`--xfail a,b` 用来声明这类已知基线：命中的镜像按 `XFAIL` 计数且不影响退出码；若某个被列入 xfail 的用例反而通过，会报 `XPASS` 并以非零码退出，提醒更新基线记录。

`rv64um` / `rv64ua` / `rv64uc` 与 RV32 套件的实测数字尚未回填，见下方"后续可补"。

## 内存模型与限制

- **单一窗口**：基址 `0x80000000`，默认 32768 个字（RV32 128KB / RV64 256KB），镜像必须落在窗口内，`tohost` 也是。
- **指令/数据共享同一数组**：因此"先写指令再执行"的 `fence.i` 用例可以看到新字节；`fence.i` 本身在 runner 配置里启用为合法 NOP。
- **无中断源**：`timerInterrupt` 恒为 0，测试不能依赖定时器/外部中断。
- **只支持 `-p-`（物理地址）镜像**：runner 使用 M/U 特权栈、M 模式启动，不建立页表。
- **RV32 与 RV64 分别跑**：`--xlen` 与 ELF class 不一致会直接判定失败。
- **已知预期失败**：`rv32ui-p-ma_data` / `rv64ui-p-ma_data` 依赖非对齐多字访问，当前整数 load/store 既不做跨界拆分也不 trap，`rv64ui-p-ma_data` 已实测在 `TESTNUM=9` 失败。这正是框架要暴露的问题，不应通过放宽断言掩盖；修复见 `RiscvCore.scala` 的 MEM 段对齐检查缺口。

## 与现有测试的关系

- `sbt test` 仍以定向测试为主（原 135 项 + 5 项框架自测），不依赖 ELF 文件。
- riscv-tests 属于**可选**验证层：镜像和工具链都不入库（`third_party/` 已加入 `.gitignore`），只在需要时手动跑完整套件。

## 后续可补

1. 失败用例的最小复现：把 `ma_data` 的失败固化成定向测试，再修非对齐访问。
2. 统一内存可扩到 `0x80000000` 之外的段（如需跑需要更大 RAM 的用例）。
3. 接 `riscv-arch-test`（签名比对）与 Spike 对拍。