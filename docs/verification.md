# 验证策略

rv32c 采用**定向指令流仿真**作为当前阶段的主要验证手段，逐级覆盖数据冒险、控制冒险与访存通路。

## 验证层次

```mermaid
graph LR
    A["指令级测试"] --> B["流水线冒险测试"]
    B --> C["访存通路测试"]
    C --> D["RTL 生成检查"]
```

## 当前测试

全部为定向指令流 / 单元测试，`sbt test` 共 171 项。

### 指令与流水线（`src/test/scala/rv32c/sim/RiscvCoreTest.scala`）

| 用例 | 覆盖点 | 关键断言 |
|------|--------|----------|
| RV32I basic program | 基本 ALU、RAW 旁路、访存写读、load-use 冒险、分支、跳转自循环 | x3==12、x4==12、x6==17、被跳过指令未执行 |
| RV32M program | mul/mulh/mulhsu/mulhu、div/divu/rem/remu（含负数、除零、MIN/-1 溢出）与除法结果旁路 | 逐项结果 + 除法器结果转入后续 add |
| RV64I program | 64 位 `addi/slli/srai`、`*W` 截断与符号扩展、`sd/ld/lw/lwu` 载入扩展 | 逐项 64 位结果 |
| RV64M program | `MULW/DIVW/DIVUW/REMW/REMUW`（32 位判定、溢出、除零、结果符号扩展）与旁路 | 逐项结果 |
| RV64C program | RV64 专属压缩编码：`C.LD/C.SD`、`C.LDSP/C.SDSP`（doubleword 存取）、`C.ADDIW`、`C.SUBW/C.ADDW`、6 位 shamt 压缩移位（`C.SLLI 40`、`C.SRAI 33`）；并以起始于 `pc[1]=1` 的 32 位 `addi` 验证 xlen=64 下的半字拼接 | x9==1<<37、x10=-1、x11=0xFFFFFFFF80000001、x12==5、x13==0x7FFFFFFF、x14==x15==x16==0x100000001、x1==7（跨半字 32 位指令） |
| RV32C program | 压缩取指（2 字节 PC 粒度）、`pc[1]=1` 起始的 32 位指令拼接、Q0/Q1/Q2 代表指令（`C.LI/C.SWSP/C.LWSP/C.ADD/C.ADDI4SPN/C.SW/C.LW`） | x1==27、x3==7、x8==4、x10==7 |
| RV32C arith coverage | `C.ADDI/C.LUI/C.ADDI16SP/C.ANDI/C.SRLI/C.SRAI/C.SLLI/C.MV/C.ADD/C.SUB/C.XOR/C.OR/C.AND`，以及 imm=64 的 `C.SW/C.LW`（锁定 CRS2' 与 uimm[6] 字段） | x1==8、x16==0x1000、x2==36、x8==20、x9==7、x10==0xfffffffe、x11==32、x12==35、x13==8、x15==20 |
| RV32C flow coverage | `C.JAL`/`C.JR`/`C.BEQZ`（不跳）/`C.BNEZ`（跳）/`C.JALR`（链接=PC+2）/`C.J` 自循环 | x21==0x06、x1==0x22、x9==30、x10==1、x11==0、x15==4、x12==11 |
| RV32C reserved encoding traps | 保留压缩编码（`C.SRLI` shamt[5]=1）| `mcause==2`、`mepc` 指向故障压缩指令 |
| RV32A atomics program | `LR.W/SC.W` 成功与地址不匹配失败、9 种 `AMO*.W` 的旧值返回与内存结果、AMO 结果旁路（紧随的 `add` 依赖） | 逐项旧值/内存值，x9==0（SC 成功）、x13==1（SC 失败）、失败 SC 目标哨兵值不变 |
| RV64A atomics program | `LR.D/SC.D`、`AMOADD.D` 64 位运算、`AMO*.W` 在 RV64 上的低字/高字访问（含地址 12 的高 32 位）与符号扩展回写、`AMOMAXU.W` 32 位无符号比较 | x2==5、x4==8、x12==1、x19==0xFFFFFFFF80000000、x28==1、x29==0x600000000，其余逐项 |
| RV32A misaligned LR trap | `LR.W` 地址未按宽度对齐 | `mcause==4`、`mepc` 指向故障指令 |
| RV32A misaligned AMO trap | `AMOADD.W` 地址未按宽度对齐 | `mcause==6`、`mepc` 指向故障指令 |
| RV32F load/store + fcsr + FS dirtying | `FLW/FSW` 往返（含 FP load-use 停顿）、`fcsr` 写读、`mstatus.FS` 提交置位 | x2==42、x6==0x5F、`mstatus & 0x6000 == 0x6000` |
| RV32F arithmetic / compare / classify / FMA | `fcvt.s.w`、`fadd.s/fsub.s/fmul.s/fdiv.s/fsqrt.s`、`fmadd.s`、`flt.s/feq.s`、`fclass.s`、`fmv.x.w` 全链路 | x4=0x40E00000(7.0)、x5=0x3F800000(1.0)、x6=0x41400000(12.0)、x7=0x3FAAAAAB(4/3)、x8=0x40000000(2.0)、x9=0x41700000(15.0)、x10==1、x11==1、x12==0x40 |
| RV32F FP op with FS=Off traps | `FS=Off` 时执行 `FLW` | `mcause==2`、`mepc` 指向故障指令 |
| RV32F fcsr access with FS=Off traps | `FS=Off` 时访问 `fcsr` | `mcause==2`、`mepc` 指向故障 CSR 访问 |
| RV32F misaligned FLW traps | `FLW` 地址未按宽度对齐 | `mcause==4`、`mepc` 指向故障指令 |
| RV32F misaligned FSW traps | `FSW` 地址未按宽度对齐 | `mcause==6`、`mepc` 指向故障指令 |
| FpUnit standalone sanity (F) | 直接驱动参数化 `FpUnit(8,23)` 的 ADD/SUB/MUL/DIV/SQRT | 3+4=0x40E00000、4-3=1.0、3*4=0x41400000、4/3=0x3FAAAAAB、sqrt(4)=0x40000000、1+1=2.0、1+2=3.0、1*1=1.0 |
| FpUnit spec battery (F) | 5 种舍入模式（含 ties-to-even/away 与 RDN/RUP）、DIV/SQRT 边界、min/max（NaN/±0/sNaN NV）、FSGNJ 系列、FCMP、FCLASS 全 10 类、FMA 四变体、整数↔浮点转换（含负值→无符号 NV、饱和、NX/carry）、次正规结果（min normal×0.5、min normal×min subnormal） | 逐项结果与 NV/DZ/OF/UF/NX 标志位 |
| FpUnit spec battery (D) | 直接驱动 `FpUnit(11,52)`：FADD/FSUB/FMUL/FDIV/FSQRT、`FCVT.S.D`/`FCVT.D.S` 格式桥、OF/UF/NX 边界 | 3.0=`0x4008000000000000`、4/3=`0x3FF5555555555555`(NX)、sqrt(2)=`0x3FF6A09E667F3BCD`(NX)、`fcvt.d.s(3.0)=0x4008000000000000`、`fcvt.s.d(sNaN)=0x7FF8000000000000`(NV)、`1e300→0x7F800000`(OF+NX)、`2^-150→0`(UF+NX) |
| RV64D arithmetic, conversions, NaN-boxing | `FLD/FSD`、`fadd.d/fmul.d/fdiv.d`、`fcvt.s.d`/`fcvt.d.s`、`flt.d`、`fmadd.d`、`fclass.d` 全链路与单精度结果 NaN-boxing | x4=`0x401C000000000000`(7.0)、x5=1.0、x6=12.0、x7=`0x3FF5555555555555`(4/3)、x8=`0x40400000`(fcvt.s.d)、x9=3.0(fcvt.d.s)、x10==1、x11=15.0(fmadd.d)、x12==0x40(fclass.d)、x14=`0xFFFFFFFF40400000`(NaN-boxed) |
| RV32B (Zbb) bit manipulation | `andn/orn/xnor`、`min/minu/max/maxu`、`clz/ctz/cpop`（含 `clz 0`/`ctz 0`/`cpop 0` 边界）、`sext.b/sext.h/zext.h`、`orc.b/rev8`、`rol/ror/rori` | x4==12、x5==0xFFFFFFFF、x7==3、x8==15、x9==0xFFFFFFFF、x11==28、x14==32、x15==32、x16==0、x21==0xFFFFFF80、x25==0xFF、x26==0x0F000000、x27==0x78 |
| RV64B (Zbb) bit manipulation and W forms | 64 位计数/字节操作、`clzw/cpopw`、`rolw/rorw`、`zext.h`、6 位 shamt 的 `rori` 与 `roriw` | x5==60、x6==0、x8==`0x0F00000000000000`、x12==28、x16==`0xFFFFFFFF80000000`、x18==0xFFFF、x19==`0xE000000000000001`、x20==`0x1E0000000`、x21==`0xFFFFFFFF80000000` |
| RV32B (Zbs) single-bit operations | `bset/bclr/binv/bext` 寄存器与立即数形式、位索引回绕、`bexti` 0/1 | x3==8、x5==0xFFFFFFF7、x7==1、x9==0、x11==0xFFFFFFFE、x12==0x80000000、x15==1、x16==0、x19==8（索引 35 回绕到 bit3） |
| RV64B (Zbs) single-bit operations with 6-bit indices | 6 位位索引（`funct7` 低位携带 shamt[5]）与全宽结果 | x3==x4==`0x10000000000`(bit40)、x5==`0xFFFFFEFFFFFFFFFF`、x8==`0x8000000000000000`(bit63)、x10==`0x100000000`(bit32)、x11==`0xFFFFFFFFFFFFFFDF`（索引 69 回绕到 bit5） |
| RV32B (Zba) address generation | `sh1add/sh2add/sh3add`（交换操作数） | x3==13、x4==23、x5==43、x6==11 |
| RV64B (Zba) word forms zero-extend rs1 | `add.uw`（rs1 bit31=1 零扩展）、`slli.uw`（6 位 shamt）、`sh*add.uw`、64 位 `sh1add` | x7==`0x80000003`、x8==`0x800000000`、x9==`0x100000003`、x10==`0x200000003`、x11==`0x400000003`、x13==`0x200000003` |
| RV32B (Zbc) carry-less multiply | `clmul`（0b1011×0b1101）、`clmulh`/`clmulr`（跨 bit31 的积）、全 1 操作数 | x3==0x7F、x6==0、x7==1、x8==2、x10==x11==`0x55555555`、x12==`0xAAAAAAAA` |
| RV64B (Zbc) carry-less multiply across the 64-bit boundary | `clmulh`/`clmulr`（跨 bit63 的积）、全 1 操作数 | x3==0、x4==1、x5==2、x7==x8==`0x5555555555555555`、x9==`0xAAAAAAAAAAAAAAAA` |
| RV32B (Zbkb) pack / brev8 / zip / unzip | `pack`/`packh`（半字/字节拼接）、逐字节 `brev8`、`zip`/`unzip` 半字交织 | x3==`0xDEF05678`、x4==`0xF078`、x5==`0x8040C020`、x6==`0xCCCCCCCC`、x7==`0xFFFF0000` |
| RV64B (Zbkb) pack / packw / brev8 | 64 位 `pack`、`packw`（32 位结果符号扩展）、逐字节 `brev8` | x3==`0x9ABCDEF012345678`、x4==`0xF078`、x5==`0xFFFFFFFFDEF05678`、x6==`0x8040C020` |
| RV32B (Zbkc) carry-less multiply subset | `clmul`（0b1011×0b1101）、`clmulh`（跨 bit31 的积），不含 `clmulr` | x3==0x7F、x6==1 |
| RV64B (Zbkc) carry-less multiply across the 64-bit boundary | `clmulh`（跨 bit63 的积） | x3==0、x4==1 |
| RV32B (Zbkx) xperm4 / xperm8 | `xperm8` 索引 0 广播、混合索引、`xperm4` 恒等置换 | x3==`0xDDDDDDDD`、x5==`0xDD00BBCC`、x7==`0xAABBCCDD` |
| RV64B (Zbkx) xperm4 / xperm8 over eight groups | 64 位 `xperm8`（8 个字节组）、`xperm4`（16 个 nibble 组，高位零填充） | x3==`0xDDDDDDDDDDDDDDDD`、x5==`0xDDDDDDDDDD00BBCC`、x8==`0x8888888812345678` |
| RV32B (Zknh) sha256 and sha512 split forms | `sha256sum0`/`sum1`/`sig0`/`sig1` 与 `sha512sum0r`/`sum1r`/`sig0l`/`sig0h`/`sig1l`/`sig1h` | x10==`0x66146474`、x11==`0x3561ABDA`、x12==`0xE7FCE6EE`、x13==`0xA1F78649`、x14==`0xB7C57A10`、x15==`0x77031123`、x16==`0xB192C77C`、x17==`0x6F92C77C`、x18==`0xCCA3460D`、x19==`0x70A3460D` |
| RV64B (Zknh) full-width sha256 and sha512 | `sha256sum0`/`sum1`/`sig0`/`sig1` 与 `sha512sum0`/`sum1`/`sig0`/`sig1`（64 位） | x10==`0x66146474`、x11==`0x3561ABDA`、x12==`0xFFFFFFFFE7FCE6EE`、x13==`0xFFFFFFFFA1F78649`、x14==`0xB7C57A100C7EC1AB`、x15==`0x7703112333475567`、x16==`0x6F92C77C6C4F1AA1`、x17==`0x70A3460DBBD4317A` |
| RV32 (Zks) sm3p0/sm3p1 and sm4ed/sm4ks | `sm3p0`/`sm3p1` 与 `sm4ed`/`sm4ks`（`bs`=0..3） | x10==`0xD6688234`、x11==`0x05014549`、x12==`0x9494E8D9`、x13==`0xCE7C17CE`、x14==`0x6F488282`、x15==`0x57CFCF3D`、x16==`0x25AC83E9`、x17==`0xBEC87FE5`、x18==`0xC16C853C`、x19==`0x3FE5B6E8` |
| RV64 (Zks) 32-bit hash ops sign-extended | `sm3p0`/`sm3p1`、`sm4ed`/`sm4ks` 的 32 位结果符号扩展到 64 位 | x10==`0xFFFFFFFFD6688234`、x11==`0x0000000005014549`、x12==`0xFFFFFFFF9494E8D9`、x14==`0x000000006F488282`、x17==`0xFFFFFFFFBEC87FE5`、x19==`0x000000003FE5B6E8` |
| RV32 (Zkn) aes32 round and mix-column ops | `aes32esi`/`aes32esmi`/`aes32dsi`/`aes32dsmi`（`bs`=0/1） | x10==`0x123456F4`、x11==`0x12344B78`、x12==`0x9DB8DA7B`、x13==`0x0F296C5F`、x14==`0x1234566F`、x15==`0x1234CA78`、x16==`0x93C7F9B2`、x17==`0x4424BF4B` |
| RV64 (Zkn) aes64 round, mix-column and key-schedule ops | `aes64es`/`esm`/`ds`/`dsm`/`im`、`aes64ks1i`（`rcon`=0/3/10）、`aes64ks2` | x10==`0xA7862385BB206EDF`、x11==`0x6443F5555927D88C`、x12==`0x0F93800A09FDC061`、x13==`0xA9440AF11B8378B5`、x14==`0xC66C82284EE40AA0`、x15==`0x857C266F857C266F`、x16==`0x857C2666857C2666`、x17==`0x7C266E857C266E85`、x18==`0x89ABCDEF77777777` |
| RV32 (Zicond) conditional zero | `czero.eqz`/`czero.nez`（rs2 为零与非零，含负数操作数） | x10==`0x00000000`、x11==`0x12345678`、x12==`0x12345678`、x13==`0x00000000`、x14==`0xFFFFFFFF`、x15==`0x00000000` |
| RV64 (Zicond) full-width conditional zero | `czero.eqz`/`czero.nez`（64 位操作数） | x10==`0x0000000000000000`、x11==`0x0123456789ABCDEF`、x12==`0x0123456789ABCDEF`、x13==`0x0000000000000000` |
| RV32 (Zcb) compressed memory and ALU | `c.lbu/c.lhu/c.lh/c.sb/c.sh/c.zext.b/c.sext.b/c.zext.h/c.sext.h/c.not/c.mul`（uimm 0..3 字节 / 0、2 半字） | x16==`0x00000078`、x17==`0x00000034`、x18==`0x00005678`、x19==`0x00001234`、x20==`0x00000080`、x21==`0x00008000`、x22==`0xFFFF8000`、x9==`0x000000FF`、x10==`0xFFFFFF80`、x11==`0x0000FF80`、x12==`0xFFFFFF80`、x13==`0x0000007F`、x14==63 |
| RV32 (Zifencei) fence.i legal NOP | `fence.i` 后继续执行下一条指令 | x10==7、x13==0（未进入 handler） |
| RV32 (no Zifencei) fence.i traps | 未使能时 `fence.i` 触发 cause 2 | x13==1、x11==2、x12==`0x0C`、x10==0 |
| RV32 (Zicntr) counters advance | `cycle/time/instret` 读取，50 条 `addi` 后再次读取 | `cycle` 增量 ≥50、`time` 跟踪 `cycle`、`cycleh/instreth`==0、`instret` 增量==3 |
| RV32 (Zicntr) mcountinhibit freezes counters independently | `mcountinhibit.CY/TM/IR` 分别冻结 `cycle/time/instret` | CY 置位时 `cycle` 不变、IR 清除时 `instret` 增量==11、TM 置位时 `time` 不变 |
| RV32 (Zicntr) U-mode counter reads gated by mcounteren | `mcounteren.CY=0` 时 U 读 `cycle` 触发 cause 2，handler 置位后重试 | x10==0（被拒绝的读不写 rd）、x13==1、x14==`0xAA`、x11!=0、结束时仍在 U |
| RV64 (Zcb) c.zext.w and compressed memory | `c.lbu/c.lhu/c.lh/c.sh/c.zext.w/c.mul`（64 位符号扩展） | x16==`0x0000000000000078`、x17==`0x0000000000005678`、x18==`0x0000000000001234`、x19==`0xFFFFFFFFFFFF8000`、x13==`0x00000000FFFFFFFF`、x14==63 |

### 特权/CSR/中断（`src/test/scala/rv32c/sim/ZicsrTrapTest.scala`）

CSR 读写与 WARL、M 模式同步异常（ecall/ebreak/非法指令/CSR 违例）、机器定时器中断 + MRET、U 模式往返。

S 模式用例：

| 用例 | 覆盖点 | 关键断言 |
|------|--------|----------|
| S-mode ECALL delegates to the S handler and SRET returns | `medeleg[9]` 委托、`stvec` 入口、`sepc/scause` 保存、`SPP` 置位、`SRET` 返回 | x13==1、x11==9、x12==ECALL pc、x15==`0x100`、x14==`0x66`、x30==`0x1234` |
| undelegated S-mode ECALL is taken in M | `medeleg=0` 时 S 的 ECALL 仍进入 M | x11==9、x12==ECALL pc、x13==0、结束时 `debugMode`==M |
| SRET in M mode traps as illegal | `SRET` 的 M 模式合法性检查 | cause 2、mepc 指向 `SRET` |
| Sstc stimecmp raises a supervisor timer interrupt | RV64 `menvcfg.STCE`、`stimecmp = time + 64`、`mie.STIE` + `mideleg[7]`、`MRET` 进入 S | scause==`0x8000000000000005`、`debugMode`==S、S 循环已执行 |
| Sstc works on an RV32 hart via menvcfgh and stimecmph | RV32 高半字 `menvcfgh(0x31A)`/`stimecmph(0x15D)` 与 64 位比较 | scause==`0x80000005`、`debugMode`==S |

### 访存对齐与分页（`MisalignedAccessTest.scala` / `Sv39MmuTest.scala` / `Sv39Test.scala`）

| 用例组 | 覆盖点 | 关键断言 |
|--------|--------|----------|
| `MisalignedAccessTest`（9 项） | RV32/RV64 非对齐 `lw/sw/lh/sh/ld` 站立陷阱；对齐访问不受影响（含 RV64 落在 64 位总线字高半部的 `lw`@4 与 `ld`@0） | `mcause` 4/6、`mtval` 为故障地址、出错的 store 不改动内存 |
| `Sv39MmuTest`（7 项） | MMU 隔离测试：无效根项时取指/数据侧必须报页错误而不是悬空；Svade 缺 D 位的写报页错误；1 GiB 与 2 MiB 超级页的 PA 拼接；走表地址 = `satp.PPN` + VPN 槽位；flush 撤掉后可重试 | `iFault`/`dFault` 在有限周期内拉高；`iPaddr`/`dPaddr` 等于恒等映射地址 |
| `FpFlagsTest` / `FpFlagsCoreTest`（5 项） | 精确运算不得报 NX；下溢到 ulp 以下必须报 NX；`csrw fflags, x0` 必须清零；flw 不得产生 flags | 逐项检查结果与 `fflags` |
| `FpCompareTest`（2 项） | 同指数不同尾数的 `flt/fle`；NaN 的 NV 语义（lt/le 任意 NaN、eq 仅 sNaN） | 比较结果与 `fflags` |
| `CompressedLoadTest`（1 项） | RV64 `C.LW` / `C.LWSP` 必须符号扩展（与 LW 一致） | 读回 `0xfffffffffedcba98`，零扩展即失败 |
| `ZicsrTrapTest` FS 冒险用例（1 项） | `csrs mstatus`（置 FS）后紧跟 `csrwi fcsr` 与 FP 运算不得报非法 | 无陷阱，`mcause=0` |
| `Sv39Test`（6 项） | RV64 M/S 全流程：`mret` 进 S（ecall cause 9）、恒等映射下的翻译访存、未映射页的 load/store/fetch 分别报 13/15/12、页错误经 `medeleg` 委派 | `mcause` 具体值、`medeleg` 接受 bit 12/13/15 |

> 注：仿真数据 RAM 上电为未定义值，测试中用到的页表项必须显式写入（`Sv39Test` 同时写 `root[0]` 与 `root[1]`），否则走表器会拿到 X 值持续下潜。

### 配置模型单元测试

`IsaConfigSpec`（misa 推导、特权栈结构规则、F/D 结构规则、Zba/Zbb/Zbs/Zbc/Zbkb/Zbkc/Zbkx/Zknh/Zksh/Zksed/Zknd/Zkne/Zicond/Zcb/Zifencei/Zicntr/Sstc 结构规则、S 模式预置与 S 级 CSR 可见性、命名与 `reserved` 为空）与 `CsrMapSpec`（CSR 地址唯一性、只读集、FP CSR 可见性、S 模式 CSR 门控、Zicntr 计数器与 RV32 高半字可见性、Sstc CSR 可见性、异常码）共 74 项。

## 运行方式

```bash
sbt test
```

单类运行：`sbt "testOnly rv32c.sim.RiscvCoreTest"`。SpinalSim 默认使用 iverilog 后端（`SimConfig.withIVerilog`），结果输出到 `simWork/`。

## riscv-tests 加载框架

除定向测试外，仓库提供了一个独立的 ELF 加载与运行框架，用于跑官方 `riscv-tests` 的 `-p-` 镜像：

```bash
./scripts/run-riscv-tests.sh --selftest     # 无工具链自检
XLEN=64 ./scripts/fetch-riscv-tests.sh      # 需要 RISC-V 工具链
XLEN=64 ./scripts/run-riscv-tests.sh
```

框架包含 ELF32/ELF64 解析、共享指令/数据 RAM、`tohost` 写监视与失败现场打印。详细说明、内存窗口限制和已知会失败的用例见 [riscv-tests.md](riscv-tests.md)。

## 待补强方向

1. **指令集全覆盖测试**：为 RV32I / RV64I 每条指令生成独立的定向测试
2. **随机化测试**：随机指令流 + 参考模型（如 Spike ISA 模拟器）对拍
3. **波形分析**：打开 SpinalSim 波形，人工检查冒险停顿拍数与旁路行为
4. **覆盖率**：指令/分支/冒险路径的功能覆盖率统计
5. **签名比对**：接 `riscv-arch-test`，用 `RISCOF` 做逐指令签名校验

## 测试平台说明

`CpuTb` 将 `RiscvCore` 与两个零等待内存相连：

- 指令内存：复位后从 `resetVector` 取指
- 数据内存：字节掩码读写

两者均为组合读、同步写，方便直接观察流水线行为。接入真实 SRAM/缓存后，此测试平台可继续复用（仅需替换内存模型）。
