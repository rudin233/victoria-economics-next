# F1-P0 · 离线经济实验

[FP-01 已确认的 114 条研究原则及待决清单](../../docs/design/VE-Macroeconomic-Research-Design-v1.0.md) · [FP-03 商品与生产研究](../../docs/design/VE-Goods-and-Production-Research-Design-v1.0.md) · [LAB 路线与压力实验](LAB-roadmap.md) · [实验结果与边界](RESULTS.md) · [测试参数](scenarios.json)

在仓库根运行，建议 Python 3.11+。核心模拟、CSV 与测试只用标准库。输入是独立 JSON，输出是本地实验文件。工具不连接游戏或 SQLite，不参加 Gradle 构建。所有金额、倾向、价格和设备参数均为隔离测试值。

## 运行和复现

```powershell
$simDir = 'research/economic-simulation'
$runDir = Join-Path $simDir ('results/' + [guid]::NewGuid().ToString('N'))
python -B "$simDir/simulate.py" --config "$simDir/scenarios.json" --out $runDir
if ($LASTEXITCODE) { throw 'Simulation failed' }
Import-Csv "$runDir/summary.csv" | Format-Table
python -B -m unittest discover -s $simDir -v
```

省略 `--config` 使用随工具提供的场景。省略 `--out` 使用工具目录下的 `results/baseline`。已有目录拒绝覆盖。每次运行保存参数快照，同一输入确定性地产生同一批 CSV。复制快照到另一个文件后编辑，保留原实验供对照。

```powershell
$variant = "$runDir-low-demand.json"
$settings = Get-Content -Raw -Encoding utf8 "$runDir/inputs.json" | ConvertFrom-Json
$settings.demand_units = 1
$settings | ConvertTo-Json -Depth 8 | Set-Content -Encoding utf8 $variant
python -B "$simDir/simulate.py" --config $variant --out "$runDir-low-demand"
```

可选绘图使用 Matplotlib。本机已在 `.gradle/f1-plot` 准备独立研究依赖。如需在新机器准备，可另用 Python 虚拟环境安装 `matplotlib==3.11.2`。准备后绘图可离线运行。以下命令在当前仓库用子进程临时指定搜索路径。

```powershell
python -B -c "import runpy, sys; sys.path.insert(0, '.gradle/f1-plot'); sys.path.insert(0, 'research/economic-simulation'); runpy.run_module('simulate', run_name='__main__')" --config "$runDir/inputs.json" --plot --out "$runDir-plot"
```

若当前 Python 环境可以直接导入 Matplotlib，在普通运行命令追加 `--plot` 即可。图例的两个百分比分别是日衰退率和开工门槛，右下角显示第一组组合。缺少支持的中文字体时使用英文标签。

## 输入与口径

[simulate.py](simulate.py) 从同一期初快照分别运行 A、B、C。单一固定聚合居民部门、企业部门、玩家资本所有者部门各一个，`public` 可省略。初值表示分配后的截面，未模拟公共发行。以日为步长研究，有效日为 1,200 刻，周 7 日、月 15 日、季度 45 日、年 180 日。第 1 日对应 [0,1200)，第 180 日末为 216000 刻。日标签从 1 起，周独立于月。日历常量沿用 TIME V1.2，配置 `days` 控制实验长度。模拟不采样现实时间。

| 配置 | 含义 |
|---|---|
| `initial_minor`、`wage_minor` | 各部门期初余额和企业每日目标工资，非负整数，100 最小单位为 1 币 |
| `demand_units`、`unit_price_minor` | 固定日需求量和测试单价，相乘限定消费额。假设可分割消费篮子且供给充足 |
| `income_bp`、`wealth_bp_B` | 实付工资与期初居民余额的消费比例，10000 基点为 100%。存量项只用于 B |
| `equity_C` | 指定日发薪前从所有者现有现金一次性注资。超过所有者余额则拒绝场景 |
| `capacity_D.design`、`new_equipment` | 原机组设计产能、新机组投入日和独立设计产能。设新增量为 0 可作对照 |
| `grace_days`、`decay_bp`、`active_bp` | 宽限日、日衰退率列表、开工阈值列表。运行全部笛卡尔组合 |
| `utilization_bp_by_start_day` | 从第 1 日起，每个键为新利用率生效的经济日，持续至下次变更。所有在场机组共用利用率 |

### A～C 的现金递推假设

每天按注资、发薪、消费的顺序执行。设 F、H 为企业与居民期初现金，I 为当日注资，W 为目标工资，P 为日需求金额上限，a、b 为收入和存量比例。A、C 的 b 为零。用整数基点合并计算后向下取整到最小单位。

```text
实付工资 w = min(W, F + I)
预算       = floor((income_bp × w + wealth_bp × H) / 10000)
实际消费 c = min(预算, H + w, P)
居民期末   = H + w − c
企业期末   = F + I − w + c
所有者期末 = 所有者期初 − I
```

只记录已支付的款项。工资缺口是观测量，当前模型不生成欠薪债权。未用余额归居民。股权注资只模拟现金腿，无股份定价和发行登记。经营净现金流 `c − w` 排除融资，不能据此读出利润。每次非零转移校验付款能力和全部门总额。

### D 的独立候选函数

D 无资金流。每组设备拥有独立的有效产能 K 和闲置计数 n。新增设备在指定日开始时加入，原设备状态保留。利用率 u 为外生负荷，模拟产量为当日可用产能乘 u。日末按以下假设更新，计算使用 32 位十进制有效数字。

```text
若 u ≥ 门槛，n' = max(0, n − 1)
否则         n' = n + 1
低于门槛且 n' > 宽限期时，K' = K × (1 − 日衰退率)
其余情形，K' = K
```

持续闲置超出宽限期 k 天后，剩余比例为 (1 − 日衰退率)^k。单日有效开工只抵消一天计数，不返还已损产能。模型不提供通过搬迁、换主或重开重置产能的操作。未模拟正常磨损、维护、折旧、减值、强制退出、开工成本或设备交易。

## LAB-0.1 结果的适用条件

- **A～C 的部分发薪**　现金不足时按可用余额支付部分工资，是为了观察缺口出现后的现金变化。正式工资制度、欠薪处理和清偿顺序仍待设计。
- **B 的条件平衡**　理论固定点依赖工资可持续足额支付、供给充足、实际需求不限制消费、居民有支付能力及取整假设。基准组居民余额达到 200 币，降低需求的对照组在第 11 日已出现工资缺口。余额趋稳不能证明整个经济可持续。
- **C 的一次性股权注资**　首次工资缺口从 A 的第 47 日延至第 77 日。所有者向企业转移现金，未改变后续消费条件，一次性注资无法自动解决长期需求不足。
- **D 的衰退曲线**　每日 1% 和 3% 仅为试验参数。后续在相同负荷下增加更温和的日衰退率做敏感性研究。首期没有主动封存和维修机制，正常生产期间的机械磨损尚未决定。
- **证据留存**　保留[原始记录](RESULTS.md)、输入和输出。若结果与理论有差异，另存参数、运行结果与解释，不为符合推导而改写原数据。记录末尾的研究进度见 [FP-01 入口](FP-01.md) 的更新说明。

## 输出

- `inputs.json` 保存实际配置。`summary.csv` 给出首次工资缺口日、缺口日数、最低企业日末余额、各期末余额及累计收支。无缺口时首次日期为空。
- `cash.csv` 按实验与日期记录现金、实付工资、缺口、消费预算、消费、经营净现金流及注资。`flows.csv` 逐笔记录付款人、收款人、类型和金额。金额列均用最小单位。
- `capacity.csv` 按衰退率和开工门槛分组。`available` 为新增后当日可用量，`output` 为模拟产量，`old_end`、`new_end`、`effective_end` 为日末旧设备、新设备及合计有效产能。
- `experiments.png` 为可选四图。`results/` 和字节码缓存已排除在 Git 之外。归档以输入、源码、[测试](test_simulate.py)和结果记录为准。
