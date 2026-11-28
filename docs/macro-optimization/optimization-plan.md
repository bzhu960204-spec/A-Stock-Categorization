# 宏观监测模块优化方案（美元流动性监测 + 美股估值监测）

> 评估日期：2026-11-28
> 评估范围：
> - 美元流动性监测（Liquidity Monitor，含放水雷达 QE Radar）：`frontend/src/features/liquidity/**`、`backend/.../service/liquidity/**`、`LiquidityController` / `QeRadarController`、V4/V5 迁移
> - 美股估值监测（Market Valuation）：`frontend/src/features/market-valuation/**`、`backend/.../service/marketvaluation/**`、`MarketValuationController`、V6 迁移
> - 对照文档：[liquidity-monitor/design.md](../liquidity-monitor/design.md)、[liquidity-monitor/qe-radar.md](../liquidity-monitor/qe-radar.md)、[market-valuation/design.md](../market-valuation/design.md)
>
> 评估方式：通读代码；在本地 dev 环境（5173）实际打开两个模块操作；调用 `/sync/status` 查看真实同步日志。
>
> 使用方式：每一项都有编号（`X*` 实测阻断问题、`C*` 跨模块共性、`L*` 流动性、`V*` 估值）。后续按 [第 6 节路线图](#6-分阶段优化路线图) 逐项推进，并在 [第 7 节追踪表](#7-进度追踪表) 中更新状态。
>
> 严重度：🔴 高（影响结论正确性或核心可用性）　🟠 中（明显的体验或维护问题）　🟡 低（打磨项）

---

## 1. 总体诊断

两个模块的**功能已经很全**（数据源、派生指标、阈值、雷达、周报、AI 摘要、手动序列……）。"不好用"的原因主要有以下 5 点：

| # | 根因 | 典型表现 |
|---|------|----------|
| 1 | **数据源脆弱、缺少回退** | 估值模块 Yahoo 返回 403、multpl 连接被拒，5 个温度分量中 4 个"样本不足"，首屏却仍给出"23 · 偏便宜"的结论 |
| 2 | **看不出结论有多可信** | 结论、温度、雷达阶段都不标注"基于几个有效分量、数据是否过期"；过期数据仍参与信号判定 |
| 3 | **信息过载，看不出"所以呢"** | 流动性模块 6 个主 Tab + 4 个子 Tab，雷达页 20 张卡片；同一指标在总览和雷达多处重复；首屏没有"本周变化了什么" |
| 4 | **提醒噪音** | 首页红点"1"：升级可能性档位一变就触发，部分源同步失败也会误触发 |
| 5 | **两个模块大量重复实现** | HTTP 重试、FRED 客户端、同步调度/锁/日志、图表组件、手动序列 UI 各写了一份；估值模块直接 import 流动性模块的内部代码 |

---

## 2. 实测发现的阻断问题（优先处理）

### X1 🔴 估值模块：日度估值全部依赖 Yahoo，Yahoo 403 后整页瘫痪
- 实测：`/api/market-valuation/sync/status` 显示 Yahoo 每次都返回 `HTTP 403`（`query1.finance.yahoo.com/v8/finance/chart` 现在需要 cookie + crumb），**从未成功过**。
- 根因：`SPX_CAPE_D / SPX_PE_D / SPX_PB_D / SPX_PS_D / SPX_DY_D` 都通过 `anchored(...)` 用 `PX_SPX` 日度价格外推（`MvCalcService.java:116-147`）。没有价格，整条日度序列就是空的。所以即使数据库里已有 multpl 的 7892 行月度历史，卡片也显示"暂无数据"。
- 方案：
  1. **价格回退链**：Yahoo（补 cookie/crumb）→ FRED `SP500`（日度，流动性模块已配置 FRED Key）→ Stooq CSV；
  2. **估算回退**：拿不到当日价格时，直接展示最近的月度值（标注"月度值，截至 yyyy-mm"），而不是整张卡片空白；
  3. VIX 同理回退到 FRED `VIXCLS`。流动性模块里 VIX 正常显示 26.80，估值模块却显示"暂无数据"。

### X2 🔴 估值模块：multpl 连续失败，没有备用源
- 实测：11-22 之后 multpl 所有表格都报 `Connection refused / Connect timed out`（疑似网络限制或反爬）。
- 方案：实现设计文档 §12 #3 的 **Shiller `ie_data.xls` 回退**（CAPE、EPS、股息）；某个源连续失败 N 次时，在总览顶部显示红色横幅（见 C4）。
- 实施备注（2026-11-28）：Yale 旧地址 `econ.yale.edu/~shiller/data/ie_data.xls` 只更新到 2023-09，已改用 shillerdata.com（下载链接带版本号，每次先从首页解析）。

### X3 🔴 估值温度在分量严重缺失时仍给出结论
- 实测：温度为 23"偏便宜"，但实际只有"远期 PE"一个分量有效（n=68，2019 年起），其余 4 个都是"样本不足"。
- 方案：
  - 温度卡显示**有效分量 x/5**；有效分量少于 3 个时，温度置灰并显示"数据不足，暂不给结论"；
  - 结论文案"估值偏低且盈利高增长，性价比较高"受同一规则约束。

### X4 🟠 FactSet：误标为 NOT_FOUND 的周永远不会重试
- 实测（已更正）：最初以为是"每小时重扫 60 周"，实际是历史回补在正常推进（406/517 周）。真正的问题是：2026 年大部分周在 11-22 被标记为 `NOT_FOUND`，但这些 PDF 实际存在（HEAD 请求返回 200）；而 NOT_FOUND 超过 3 周就永不重试，远期 PE 历史因此大量缺失。
- 方案：
  - 较旧的 `NOT_FOUND` 周在上次尝试满 7 天后重试；
  - FULL 模式包含所有非 `PARSED` 的周；
  - 有到期待重试的周时，hourly catch-up 也会触发 FactSet。

### X5 🟠 窄屏布局崩坏
- 实测（约 680px 宽）：
  - 流动性模块 Tab 文字竖排（"趋/势/图"），Header 标题折行，图例被分页；
  - 估值模块 Header 挤了约 10 个控件，CSS 里没有任何 `@media` 规则。
- 方案见 C6。

---

## 3. 跨模块共性问题（一次做好，两边受益）

### C1 🟠 后端：HTTP、FRED 客户端和同步框架重复
- 证据：
  - `LiquidityHttp`（115 行）与 `MvHttp`（143 行）的重试、`redact`、`describe` 逻辑几乎相同；
  - `FredClient` 与 `MvFredClient` 重复；
  - 两个 SyncService 各自实现锁、fetch-log、catch-up 和启动恢复；
  - 估值模块直接 import `liquidity.SeriesPoint`、`MissingApiKeyException`、`FredClient.unitDivisor`。
- 方案：抽出公共包 `service/common/`：
  - `ThrottledHttp`（限流、重试、退避、脱敏）
  - `FredApi`（唯一的 FRED 客户端，两个模块共享 Key 和限流）
  - `SeriesPoint`、`MissingApiKeyException` 等公共类型
  - `SyncRunner<S>`（锁、fetch-log、超时、启动恢复、按源失败退避）

### C2 🟠 前端：图表、工具函数、同步与手动序列 UI 重复
- 证据：
  - 估值模块从 `features/liquidity` import `TimeSeriesChart`、`Sparkline` 和 `liquidityUtils`（`todayIso`、`subtractMonths`、`assignAxes`、`parseObservationLines`、`downloadTextFile`、`describeProgress` 等）；
  - 两边 `SettingsTab` 的同步区和手动序列区结构雷同。
- 方案：
  - 新建 `shared/charts/`，放 `EChart`、`TimeSeriesChart`、`Sparkline` 和调色板；
  - 新建 `shared/utils/date.ts`、`shared/utils/format.ts`；
  - 抽出通用组件 `<SyncPanel api=…>`、`<ManualSeriesEditor api=…>`、`<IndicatorCard>`（统一两边卡片样式和交互）；
  - 抽出统一的 `useSyncWatcher()` hook，替代两边各写一套的 `wasRunning/lastRunSize` 状态机。

### C3 🟠 同步完成提示不可靠
- 证据：两边 toast 都用 `lastLogs.slice(0, lastRunSize)` 推断本次结果（`LiquidityModule.tsx:52-68`、`MarketValuationModule.tsx:72-82`）。定时任务或其他标签页触发的同步，会把上一轮的日志混进来。
- 方案：后端同步时生成 `runId`，fetch-log 记录 `runId`，`/sync/status` 直接返回本轮汇总。

### C4 🟠 数据新鲜度表达不统一、不显眼
- 证据：
  - 流动性模块的"数据截至"取所有卡片中最新的日期（`LiquidityDashboardService.java:79-84`），一条新鲜的日频序列就能掩盖 FRED 一周没更新；
  - 估值模块的卡片只有黄色日期和 tooltip"数据滞后"。
- 方案：
  - 每张卡片统一显示"滞后 N 天（正常 ≤ M 天）"，过期卡片加角标 ⚠；
  - 每个源统计**连续失败次数**，达到 2 次就在模块顶部横幅提示，附失败原因摘要和"重试该源"按钮；
  - 设置页增加"序列新鲜度表"：每条序列的最新日期、预期频率和状态。

### C5 🟠 ↻ 按钮含义不清
- 证据：两边的 ↻ 都只是重新读取缓存（`LiquidityModule.tsx:101`、`MarketValuationModule.tsx:166`），真正的同步只能去设置页触发。
- 方案：拆成两个操作："重新加载"（图标 + tooltip）和"立即同步"（显示进度 pill）。

### C6 🟠 响应式布局与 Header 拥挤
- 方案：
  - Tab 栏改为横向滚动，不换行；
  - 分位窗口切换、AI 导出和同步移到 Header 第二行；
  - 宽度小于 480px 时卡片网格改为单列；
  - 表格支持横向滚动；
  - "复制给 AI"和"下载 .md"合并为一个 split button。

### C7 🟠 Tab 状态没有写进 URL
- 证据：Tab 状态只存在 `useState<TabId>` 里，刷新或返回就丢失；首页红点也无法直接跳到"提醒"子页。
- 方案：改用查询参数，例如 `?tab=qe&view=alerts`、`?tab=valuation&panel=cape`。

### C8 🟠 趋势页一次挂载全部图表
- 证据：
  - 流动性趋势页的 8 个以上面板、估值趋势页的 8 个面板同时渲染，每个面板单独请求 `/series`；
  - 点击卡片会**新建一个只含该指标的自定义面板**放在最上面，和下方的预设面板重复（`TrendsTab.tsx:117`、`ValuationTab.tsx:26`）。
- 方案：
  - 面板加目录并可折叠；
  - 进入视口才发请求（IntersectionObserver）；
  - 点击卡片时**滚动到并高亮对应的预设面板**，没有预设面板时才放进自定义面板；
  - 区间超过 10 年时，后端按周或按月降采样。

### C9 🟠 指标缺少解释
- 证据：
  - 流动性总览的卡片没有传 `description`，只有雷达页有 tooltip；
  - 估值卡片只有名称、数值和分位；catalog 里的 `description` 只在自定义面板的选择器里出现；
  - 只靠 hover 显示的 `title` 在触屏上无法使用。
- 方案：卡片加 ⓘ 弹层，统一四段内容：**是什么 / 为什么重要 / 方向（高是好还是坏）/ 阈值、数据源和发布滞后**。

### C10 🟡 涨跌箭头不分好坏，变化口径标注错误
- 证据：
  - 只有 ▲/▼，颜色相同；但利差上升是坏事，准备金上升是好事（`IndicatorCard.tsx:25,38`）；
  - 流动性模块用 `asOf(latest−7d)` 计算"较上周"，月频序列会和自己比（例如"萨姆规则 0.00 较上周"）；
  - 估值模块盈利卡片写"较 1 个月前"，实际比的是上一个观测值（`MvDashboardService.java:148`）。
- 方案：
  - 根据阈值的 `direction` 给变化着色，区分"恶化"与"改善"；
  - 后端返回 `changeBasis`（较上周 / 较上月 / 较上季），前端如实显示。

### C11 🟡 单位显示混乱
- 实测：
  - 同一页同时出现"2.96 万亿美元""923.6 bn""0.35 bn"；
  - 准备金"▼ −16.0 较上周"没有单位；
  - 趋势页标题写"(bn)"，坐标轴却显示"7.0万亿"。
- 方案：统一用一个格式化函数，按量级自动选择单位（十亿 / 万亿美元），变化量也带单位。

### C12 🟡 查询缓存策略粗糙
- 证据：
  - catalog、series、episodes 等查询都用默认的 `staleTime: 0`，每次切 Tab 或窗口重新聚焦都会重新请求；
  - 估值模块编辑任何手动序列，都会让全部 MV 查询失效；
  - 只为显示 20 行，却拉取 50 年的数据。
- 方案：
  - catalog、episodes 设为 `staleTime: Infinity`，series 设为 5 分钟；
  - 较重的查询关闭 `refetchOnWindowFocus`；
  - 只让受影响的查询失效；
  - 新增 `/observations?limit=` 接口。

### C13 🟡 时区不统一
- 证据：`LocalDate.now()` 使用系统时区（Asia/Shanghai），而数据用的是美国日期；`MvMarketService.java:76` 没有使用注入的 Clock。
- 方案：数据窗口统一使用 `America/New_York` 日期，并注入 Clock。

---

## 4. 美元流动性监测（Liquidity Monitor）

### 4.1 体验（UX）

#### L-U1 🔴 首页红点含义不清、噪音大
- 证据：
  - 升级可能性在 LOW 和 MEDIUM 之间任意切换都会生成提醒（`QeRadarAlertService.java:70-73`），没有去抖；
  - VIX 或 HY 单日变黄就可能触发（`QeLikelihood.java:37-39`）；
  - tooltip 只写"N 条未读放水雷达提醒"。
- 方案：
  - 新档位需持续至少 2 次同步或至少 1 周，才生成提醒；
  - 红点按严重度着色（阶段上升为红，可能性下降为灰）；
  - tooltip 显示最新一条提醒的标题；
  - 允许静音"可能性变化"类提醒；
  - 点击红点直达提醒子页（依赖 C7）。

#### L-U2 🔴 部分源同步失败后仍评估提醒，导致误报
- 证据：`publishFinished` 在 `finally` 里无条件发布（`LiquiditySyncService.java:236-241`）。FRED 失败时信号变为 NONE、可能性下降、生成提醒；下一次同步成功又翻回来。
- 方案：`LiquiditySyncFinishedEvent` 携带各源的成功状态；任一输入源失败就跳过评估。

#### L-U3 🟠 两套结论、两套信号用词
- 实测：
  - 总览顶部是"🔴 回购市场梗阻"，紧接着是"放水雷达：L1 中性｜升级可能性：高"，用户要自己把两个结论合起来看；
  - 总览用"红/黄/绿"，雷达用"强信号/弱信号/无信号"，同一个 SOFR−IORB 在两处叫法不同。
- 方案：总览顶部合并为**一个结论区**，例如：
  ```
  当前判断：资金面偏紧（回购梗阻） · 放水阶段 L1 中性（自 09-09） · 升级可能性 高
  主要驱动：SOFR−IORB +5bp（红）、SOFR99−IORB +13bp（红）、准备金比例 11.36%（黄）
  本周变化：SRF 用量 0 → 23.1bn；TGA +31bn；……
  ```
  信号用词统一为"红/黄/绿"，并在图例里说明含义。

#### L-U4 🟠 Tab 太多、指标重复
- 证据：
  - 6 个主 Tab（总览 / 放水雷达 / 趋势图 / 准备金散点 / 周报 / 设置），雷达下还有 4 个子 Tab；
  - 雷达页共 20 张卡片（压力层 8、意图层 4、行动层 8），其中 SOFR−IORB、准备金比例、SRF、HY OAS 在总览已经出现过。
- 方案：
  - "准备金散点"并入"趋势图"，作为其中一个面板；"设置"移到 Header 的齿轮抽屉里；
  - 雷达页每层默认只展开**有信号的卡片**，其余折叠为"其余 N 项无信号"；
  - 总览不再重复展示雷达页已有的卡片，改为链接过去。

#### L-U5 🟡 自定义面板只支持两种单位，选了第三种才报错
- 证据：`TrendsTab.tsx:80,123`。
- 方案：会引入第三个坐标轴的选项直接置灰；另外提供"标准化（z-score / 变化率）"模式。

#### L-U6 🟡 加载和错误状态
- 证据：雷达请求失败时，摘要直接消失（`OverviewTab.tsx:50`）；总览加载时只显示"加载中…"。
- 方案：内联错误提示加重试按钮；加载时显示骨架卡片。

#### L-U7 🟡 卡片日期早于源日期（待确认）
- 实测：纽约联储源的日期是 2026-11-27，但 SOFR−IORB 等利差卡片的日期是 2026-11-25。
- 需排查：是 IORB（来自 FRED）滞后，导致对齐到较早日期；还是 `asOf` 取值有问题。如果是前者，应在卡片上注明"受 IORB 日期限制"。

### 4.2 数据正确性

#### L-D1 🔴 `changeOver` 不检查数据是否过旧，13 周 / 4 周变化可能被放大
- 证据：`floorEntry(t−days)` 会取任意更早的点（`LiquidityCalcService.java:177-185`）。遇到缺周或历史起点时，算出的变化会虚高，而这些变化直接决定 L2/L4 阶段。
- 方案：要求起点落在窗口 ± 容差内（周频 7 天），参照已有的 `asOfWithin`（`:225-228`）。

#### L-D2 🔴 雷达信号使用"历史上最后一个值"，不判断是否过期
- 证据：`signal()` 使用不限期的 `floorEntry(t)`（`QeRadarService.java:181-185`），阶段引擎也一样（`QeStageEngine.java:127-130`）。一条停更几个月的 FRED 序列仍会被算作红或黄。
- 方案：按频率设置最大数据年龄（日频 7 天、周频 14 天、月频 45 天）。超过即视为 NONE，并在原因里写明"数据过旧"。

#### L-D3 🟠 "升级可能性"重复计算相关指标
- 证据：
  - STLFSI4、NFCI、VIX、HY OAS 都是金融压力指标，有 2 个为红就判定 HIGH（`QeLikelihood.java:37`）；
  - 准备金比例、SOFR−IORB、SOFR99−IORB 三者高度相关。
- 方案：按组（金融压力 / 资金面 / 宏观 / 意图）计数，而不是按单个指标计数；用 `QeEpisodes` 里的 7 段历史做回测，并在回放页展示命中率。

#### L-D4 🟠 净流动性混用不同频率
- 证据：净流动性 = 周三 H.4.1 总资产 − 日度 TGA（±5 天）− 日度 RRP（不设容差，缺失按 0 处理）（`LiquidityCalcService.java:212-223`）。
- 方案：统一使用 H.4.1 周三口径（`WTREGEN`、`WLRRAL`）或周均值；在 UI 中写明公式和口径。

#### L-D5 🟠 SOMA 长债 + MBS 只在两者都有数据的日期求和
- 证据：`sumOnSharedDates`（`:230-238`）只要任一序列缺一周，整周就被丢弃；再叠加 L-D1，变化计算会跨过缺口。
- 方案：改用带容差的 as-of join。

#### L-D6 🟠 联储文本分类器容易误报
- 证据：
  - `EMERGENCY` 只要出现单词 `\bfacility\b` 就命中（`FedTextClassifier.java:83`），而常规声明里大量出现"Standing Repo Facility"；
  - 排除词按子串匹配，例如 `"reduc"`（`:65`）。
- 方案：
  - `EMERGENCY` 收紧为"new facility / establish / 13(3)"等表述；
  - 补充常规 SRF/FIMA 措辞的反例测试；
  - 提醒中展示命中的句子。

#### L-D7 🟡 IORB 同步失败时，利差会悄悄出错
- 证据：`spreadBpAsOf` 会取任意更早的 IORB 值（`:263-271`）。
- 方案：与 `FFTR_HIGH` 的变动日期交叉校验；如果最新 IORB 早于最近一次利率调整，就发出告警。

#### L-D8 🟡 其它
- 雷达回放只取最新 500 条文本，再按日期过滤，回看早期日期会漏掉文本（`QeRadarService.java:363-364`）。改为按日期区间查询。
- QT/L4 阈值、20 天回看期、SRF 2 天都是硬编码常量（`QeStageEngine.java:22-29`）。纳入阈值表，至少在 UI 上展示出来。
- FULL 重建不会清理已删除或改名的观测值（`LiquiditySyncService.java:297-302`）。FULL 模式下按源先删后插。

### 4.3 后端架构与性能

| 编号 | 严重度 | 问题 | 证据 | 方案 |
|------|------|------|------|------|
| L-B1 | 🔴 | 雷达每次请求都从 2007 年起重新加载约 19 条序列，并重算整段阶段历史；打开总览和雷达页会触发多次全量计算 | `QeRadarService.java:155-160, 262-268, 353-366` | 按"同步批次"缓存 `Data` 和阶段历史，收到 `LiquiditySyncFinishedEvent` 或阈值变更时失效；或者落表 |
| L-B2 | 🟠 | Dashboard 存在 N+1 查询：每个源 3 次查询；每张手动卡片调用一次 `manual.list()`；每张卡片单独做一次区间查询 | `LiquiditySyncService.java:191-202`、`LiquidityDashboardService.java:98-102, 140-145` | 用分组聚合 SQL；用 `IN (...)` 批量加载 |
| L-B3 | 🟠 | 源级失败不重试，最长要等约 12 小时；每个源的全部历史在一个事务里写入 | `LiquiditySyncService.java:255-257, 282-284` | 失败后延迟重试一次；按序列分块写入 |
| L-B4 | 🟠 | `SOMA_TOTAL` 缺失时，每小时触发一次**所有源**的 FULL 重建 | `:221-223` | 只对缺失的源做 FULL；设每日次数上限 |
| L-B5 | 🟡 | 告警状态和告警记录不在同一个事务里写入 | `QeRadarAlertService.java:61-87` | 给 `evaluate()` 加 `@Transactional` |
| L-B6 | 🟡 | `QeRadarService` 有 394 行，职责过多 | — | 拆为 Assessment、Replay、FedTextQuery 三部分 |

### 4.4 前端架构

- L-F1 🟡 同步状态机写在页面组件里（`LiquidityModule.tsx:46-62`）。抽成 `useSyncWatcher`（见 C2）。
- L-F2 🟡 `key={trendFocus}` 会强制重新挂载 `TrendsTab`，丢失已选的时间范围（`LiquidityModule.tsx:119`）。把范围放进 URL，focus 改为受控 prop。
- L-F3 🟡 `Liquidity.module.css` 有 385 行，`.notice`、`.chip`、`.panel` 等通用样式与其它模块重复。改用共享 UI 组件。

### 4.5 功能补充（设计文档以外的高价值项）

- "自上次访问以来的变化"摘要（放在结论区第三行即可）；
- 只在阶段变化时发送浏览器或桌面通知；
- 周报中嵌入雷达阶段和历史阶梯图；
- 回放页展示每段历史的回测得分（配合 L-D3）。

---

## 5. 美股估值监测（Market Valuation）

### 5.1 体验（UX）

#### V-U1 🔴 首屏信息层级：应先结论、后表格
- 证据：首屏是温度条加一张密集的分量表（`OverviewTab.tsx:48-110`），没有"关键要点"。
- 方案：
  1. 温度横幅（含有效分量 x/5，见 X3）；
  2. 3~5 条要点：贡献最大的分量、与 1 个月前相比的变化、新鲜度警告；
  3. 指标卡片。
  
  分量表折叠进横幅的"展开计算明细"。

#### V-U2 🔴 看不到温度是怎么算的
- 方案：在 `TemperatureBar` 旁加"温度如何计算"展开说明，包括：分量列表、各分量的分位窗口和样本起点、等权方式、缺失处理规则。

#### V-U3 🟠 没有温度历史
- 方案：新增月度温度序列（按需计算并缓存），在横幅下方画一张小图。后续可以加"历史上处于该分位时，未来 10 年的平均回报"。

#### V-U4 🟠 多市场对比 Tab 不跟随 Header 的分位窗口
- 证据：`MarketsTab.tsx:36` 只在首次打开时读取一次窗口；后端忽略 `/markets?window` 参数（`MarketValuationController.java:103-106`）。
- 方案：二选一：跟随 Header 窗口；或者明确标注"该页使用独立窗口"，并删除无用参数。

#### V-U5 🟠 手动录入数据不方便
- 证据：只显示最近 20 行；不能直接在表格里改；批量粘贴只支持 `date,value`；手动序列不能出现在总览（`ManualSection.tsx:22, 84-88`）。
- 方案：
  - 表格支持分页和直接编辑；
  - 粘贴支持 Tab 和分号分隔，可直接从 Excel 复制；
  - 手动序列可以"钉到总览"；
  - 列表头显示最新值。

#### V-U6 🟠 FactSet 解析失败时没有手动兜底
- 证据：`FactsetSection.tsx:37-55`；设计文档 §7 承诺的"手动录入远期 PE"没有实现。
- 方案：
  - 解析失败的行提供"手动录入"，写入 `FS_FWD_PE`；
  - 支持按状态筛选；
  - 回补显示进度条和预计剩余时间。

#### V-U7 🟡 图表缺少上下文
- 证据：
  - 均值线和 p90 线横跨整个区间，即使分位窗口只覆盖其中一段（`mvPanels.ts:117-129`）；
  - 只有 CAPE 和巴菲特指标有 σ 带；
  - 代码里没有 `dataZoom`。
- 方案：
  - 均值线和 σ 带只画在 `[sampleStart, end]` 范围内；
  - 远期 PE 和 ERP 也加上 μ±σ 带；
  - 显示末值标签；
  - 加上 `dataZoom`。

#### V-U8 🟡 象限结论过于粗糙
- 证据：只看温度档位和盈利增速的 0% / 10% 两个阈值（`MvDashboardService.java:157-165`）。
- 方案：追加几条规则化的信号要点，例如盈利修正转负、ERP < 0、RSP/SPY 走弱。

#### V-U9 🟡 其它
- 错误状态只写"加载失败"，没有错误信息，也没有重试按钮（`SeriesPanel.tsx:49` 等）。
- 同步 pill 显示原始源名（如 `FACTSET 12/60`），应通过 `sourceName` 映射为中文名。

### 5.2 数据正确性

#### V-D1 🔴 温度把不同样本期的分位等权平均
- 证据：远期 PE 从 2017 年开始（实测 n=68，从 2019 年起），ERP 从 2003 年开始。在"全部"或"1990 至今"窗口下，各分量的排序区间不同，却仍然等权平均（`MvStatsService.java:79-84, 160-178`）。
- 方案：
  - 各分量样本起点差异大时给出警告；
  - 提供"共同样本期"模式；
  - 在文档里写清楚权重规则。
  
  与 X3 一起做。

#### V-D2 🟠 巴菲特指标历史存在前视偏差
- 证据：Z.1 权益市值被挪到季末，GDP 记在季初（`MvFredClient.java:71-78`、`MvCalcService.java:279-291`）。历史点因此用到了当时还要再过 1~3 个月才发布的数据，影响分位。
- 方案：回算历史时按发布滞后平移（GDP 约 +30 天，Z.1 约 +70 天），或者使用 FRED 的历史版本数据（`realtime_start`）。

#### V-D3 🟠 抓取数据缺少完整性校验
- 证据：
  - EPS、SPS、BVPS 的合法范围是 `MIN_VALUE..MAX_VALUE`，等于没有校验；
  - 没有最少行数检查，页面被截断时也会写入不完整的历史；
  - 被丢弃的行没有计数（`MultplClient.java:52-54, 101-110`）。
- 方案：
  - 每张表设最少行数（例如不少于已存行数的 90%）；
  - 设合理的取值范围；
  - 相邻值跳变过大时标记为 PARTIAL。

#### V-D4 🟠 FactSet 解析脆弱
- 证据（`FactsetClient.java:41-59, 111-128`）：
  - 只有远期 PE 是必需字段，报告措辞一变，可选字段会悄悄丢失；
  - 每份报告最多读 30 页；
  - 每个缺失的周要试 4 个文件名，每次间隔 1.5 秒。
- 方案：
  - 按字段统计命中率，连续 N 周没命中就告警；
  - 只解析前 5 页左右；
  - 按年份保存正则的测试样本；
  - 配合 X4 的跳过和退避逻辑。

#### V-D5 🟠 worldperatio 无法回补历史
- 证据：只抓当前值和站点自带的滚动均值/σ。本地历史从安装那天才开始积累，漏抓一天就永久缺失（`WorldPeClient.java:47-48, 82-93`）。
- 方案：缺日时告警；评估设计文档 §12 中的官方 PE 备用源。

#### V-D6 🟡 三种 ERP 口径共用一张图
- 证据（`MvCalcService.java:146-148`）：
  - 实际 ERP 用 CAPE 盈利收益率；
  - 名义 ERP 用 TTM EPS − 10 年期收益率；
  - 远期 ERP 用 FactSet 远期 EPS。
- 方案：在图例或 tooltip 里写明各自公式；可选增加 Shiller ECY 口径。

#### V-D7 🟡 其它
- 日度 CAPE、PE、PS 都是外推估算值。在分位旁标注"(估算)"，并在 tooltip 中给出锚点日期。
- 10 天内找不到收益率或价格时，远期 ERP 会悄悄丢点。应统计丢点数并记日志。
- 收益分解混用了 FactSet 远期 PE 和指数价格，而且没有画合计线（`MvDecompositionService.java:62-68`）。加合计标记和说明。
- 陈旧判定用的是固定的 `typicalLagDays × 1.5`（`MvDashboardService.java:142-144`）。改为按实际发布节奏设定，并显示"预计下次更新"。

### 5.3 后端架构与性能

| 编号 | 严重度 | 问题 | 证据 | 方案 |
|------|------|------|------|------|
| V-B1 | 🟠 | `MvSyncService` 有 453 行，同时负责触发、加锁、FactSet 回补计划、日志、upsert 和启动恢复 | 全文件 | 拆为 Scheduler、FactsetBackfillPlanner、FetchLogger、ObservationWriter（与 C1 的 `SyncRunner` 一起做） |
| V-B2 | 🟠 | 每次请求 `/dashboard` 都重算全部派生序列，包括一次 `obsRepo.count()` 和每个源 3 次查询 | `MvDashboardService.java:94-109`、`MvSyncService.java:212-219` | 按窗口缓存，同步完成事件到来时失效；用分组 SQL；用 `EXISTS` 替代 `count()` |
| V-B3 | 🟡 | 增量模式下，multpl 也全部重新下载并重写约 1800 行 × 8 张表 | `MultplClient.java:74-75` | 增量模式只 upsert 近 2 年（已有 `SLOW_LOOKBACK_YEARS` 常量） |
| V-B4 | 🟡 | 源级失败没有退避重试；FactSet 网络错误会中止整轮同步 | `MvHttp.java:93-103`、`FactsetClient.java:85-86` | catch-up 只重试 FAILED 的源，并做指数退避（见 C1） |
| V-B5 | 🟡 | 有无用或误导的 API：`/markets?window` 参数被忽略，`MvCalcService.getSeries` 未被使用 | `MarketValuationController.java:104`、`MvCalcService.java:57` | 删除，或者实现 |
| V-B6 | 🟡 | 手动观测值的输入校验太弱：日期不限范围，数组不限条数 | `MarketValuationController.java:160-170` | 日期限制在 1800 年到今天，单次最多 5000 条 |

### 5.4 前端架构

- V-F1 🟠 跨 feature 引用流动性模块的内部代码（见 C2）。
- V-F2 🟡 状态变量 `window` 遮蔽了全局的 `window`（`MarketValuationModule.tsx:47`、`SeriesPanel.tsx:43`、`ValuationTab.tsx:79`）。重命名为 `pctWindow`。
- V-F3 🟡 `mvUtils.ts`（314 行）混杂了格式化、窗口、预设和 AI 摘要。拆成 `mvFormat.ts` 和 `mvAiSummary.ts`。
- V-F4 🟡 源名和状态都是裸字符串，序列点是 `[string, number]`。改用联合类型，并定义 `Point` 类型。

### 5.5 功能补充

- 设计文档 §12 的待办：
  - 沪深 300 官方 PE；
  - Shiller xls 备用源（见 X2）；
  - FINRA 融资余额；
  - 前十大权重集中度；
  - FactSet 行业远期 PE；
  - 温度跨档提醒。
- 基于 CAPE 的隐含 10 年回报。
- 阈值提醒（如 ERP < 0、温度越过 80）。可以复用流动性模块的提醒机制，首页估值卡片也可以显示红点。
- 序列导出为 CSV。

---

## 6. 分阶段优化路线图

> 原则：**先让数据可信，再让结论清晰，最后收敛架构、增加功能**。每个阶段结束都可以单独交付。

### 阶段 1：止血——数据可用、结论可信（建议优先）
| 项 | 内容 |
|----|------|
| X1 | 价格回退链（FRED `SP500` / Stooq）、月度值回退、VIX 回退到 FRED |
| X2 | Shiller xls 作为 CAPE/EPS 备用源 |
| X3 + V-D1 | 温度显示有效分量数，分量不足时不下结论；样本期差异警告 |
| X4 | FactSet 误标 NOT_FOUND 的周按退避策略重试 |
| L-D1 + L-D2 | 变化量和雷达信号增加过期检查 |
| L-U1 + L-U2 | 提醒去抖；部分源失败时不评估提醒 |

> **阶段 1 实施结果（2026-11-28）**：修复后同步 FRED + Shiller，估值温度从"23 · 偏便宜（仅 1/5 分量）"变为"83 · 昂贵（5/5 分量）"；CAPE、巴菲特指标、PE、PS、股息率、ERP、VIX 恢复显示。
>
> 实施中发现、留待后续处理：
> - ~~**RSP/SPY**、**ERP 历史偏短**~~：已解决。新增"网络代理"统一管理（首页 ⚙ → 网络代理），可按数据源选择是否经代理访问，保存后即时生效，并提供连通性测试。Yahoo 经 127.0.0.1:7890 同步成功（1990 年起 69,614 行），实际 ERP 的样本恢复到 20 年（n=240）。
> - **multpl**：直连被拒绝；经代理（mihomo 全局模式，东京节点）时 TLS 握手被对方切断，说明对方屏蔽了该节点的机房 IP，与本地规则无关。目前由 Shiller 数据兜底 CAPE/PE/股息率/EPS；只有 multpl 提供的 PB/PS/每股销售额/每股净资产会逐渐过期。可以换一个代理节点（如美国住宅 IP）后，在代理设置里点"测试连通性"复测。
> - **远期 PE 偏低**：FactSet 远期 PE 为 17.1x，而 TTM PE 为 24.5x，两者之比偏低，需核对 PDF 解析是否取错数字（并入 V-D4）。
> - **NOT_FOUND 存量周**：误标的周在上次尝试满 7 天后（约 11-29 起）自动重试；也可以在设置页手动触发一次 FactSet FULL 同步，立即补齐。

### 阶段 2：信息架构——一眼看懂
| 项 | 内容 |
|----|------|
| L-U3 + V-U1 | 两个模块都改为"结论区 → 要点 → 卡片"的结构 |
| C9 + V-U2 | 指标 ⓘ 说明；温度计算说明 |
| C4 + C10 + C11 | 新鲜度提示、涨跌好坏着色、变化口径、单位统一 |
| L-U4 + C8 | 精简 Tab；雷达只展开有信号的卡片；趋势面板折叠、懒加载、点击定位 |
| C5 + C7 | 拆分"重新加载"和"立即同步"；Tab 写进 URL，红点直达提醒页 |
| X5 + C6 | 响应式布局与 Header 整理 |

> **阶段 2B 实施结果（2026-11-28，导航与布局）**：
> - **共用层**：`shared/hooks/useQueryParams`（Tab / 子页 / 面板写入 URL；切 Tab 用 push，定位面板用 replace）、`useInViewOnce`；`shared/ui/macro/` 下的 `MacroHeader`（两行 Header）、`MacroTabBar`、`CollapsiblePanel` + `PanelToc` + `usePanelLayout`（折叠状态存 localStorage，`?panel=` 自动展开、滚动、闪烁高亮）、`SettingsDrawer`、`SplitButton`、`InlineError`、`Skeleton*`；`features/liquidity/charts/CustomSeriesPanel` 由两个模块共用。
> - **URL**：流动性 `?tab=overview|qe|trends|weekly&view=radar|replay|texts|alerts&panel=…&custom=A,B`；估值 `?tab=overview|valuation|markets|profitability&panel=…&custom=…`。旧链接 `?tab=scatter` 会落到趋势页的散点面板。
> - **后端**：两个 `/series` 接口按点的实际跨度降采样（>10 年每周取最后一点，>30 年每月取最后一点；分位统计仍用完整序列）；新增 `GET/PUT /qe-radar/alerts/prefs`（静音"可能性变化"：不再生成，并把现有未读的此类提醒标为已读；去抖状态照常更新）；删除 `/markets` 无用的 `window` 参数。
> - **注意**：总览卡片区会等雷达返回后才渲染（雷达接口当前需要 1–3 秒，L-B1 缓存后会变快），否则去重时卡片会跳动；降采样对柱状流量（如 SRF 日度用量）取周末值，长区间可能看不到个别尖峰。

> **阶段 2A 实施结果（2026-11-28，结论与指标表达）**：
> - **共用层**：后端 `service/common` 新增 `ChangeBasis`（较上周 / 较上月 / 较上季；与原生频率相同的序列取上一个观测值，更快的序列取"一期前"且有容差，绝不和自己比）、`Freshness`（滞后天数 / 正常上限 / 是否过期，以及新鲜度表的行）、`SourceHealth`（从 fetch log 倒序数连续 FAILED，跳过进行中的一轮）。前端 `shared/utils/macroFormat`（`formatUsdBn` 按量级选十亿 / 万亿美元、坐标轴按整轴最大值统一单位、`changeTone` 区分恶化 / 改善、`formatLag`），`shared/ui/macro/` 新增 `MetricCard`（两个模块的卡片外壳：整卡可点开趋势，ⓘ 在其上层）、`InfoPopover`（点击 / 轻触打开，portal + fixed 定位，不出视口、不被相邻卡片遮挡；Esc / 点外部 / 滚动关闭）、`SourceHealthBanner`、`FreshnessTable`。`IndicatorCard` 与 `ValuationCard` 改为它的薄适配层。
> - **接口变化**：两个 `/dashboard` 的卡片新增 `prev`（流动性原 `prevWeek` 改名）、`changeBasis`、`freshness`、`frequency`、`sources`、`description`；流动性卡片另有 `rule`（生效中的阈值）和 `prevStatus`；`SourceStatus` 新增 `consecutiveFailures`、`lastError`；估值 `/dashboard` 新增 `temperaturePrev`（同窗口 1 个月前的温度及各分量分位）和 `signals`（V-U8）。新增 `GET /liquidity/freshness`、`GET /market-valuation/freshness`。"重试该源"复用 `POST /sync?source=`。
> - **新鲜度上限**：流动性按频率日 5 / 周 14 / 月 70 天，银行总资产与准备金比例 18 天（H.8 周五才发布上上周三的数据）；不定期序列（操作、手动）不判过期。估值沿用 `典型滞后 × 1.5`（动态节奏仍属 V-D7）。
> - **L-U7 结论**：不是 IORB 滞后。IORB 有到当天的数据且利差用 as-of 对齐；SOFR / TGCR / EFFR 在次一工作日 8:00（纽约）发布，而纽约联储源的日期取自当天就公布的逆回购、SRF 操作数据，所以利差卡片通常晚 1~2 个工作日（感恩节前后更明显）。已写进利差卡片的 ⓘ "发布"一栏。
> - **V-U8 规则**：远期 EPS 4 周修正 ≤ −0.6%（否则 13 周 < 0）记为"盈利修正转负"；任一 ERP < 0；TTM EPS 同比 < 0；RSP/SPY 3 个月变化 ≤ −3%（≥ +3% 记为改善）；VIX ≥ 30（≤ 14 记为"情绪偏乐观"）。警告排在前面。
> - **L-B1**：`QeRadarService.current()` 按"日期 + 生效阈值 + 是否配置 FRED"缓存，`LiquiditySyncFinishedEvent` 时失效；未读提醒数每次实时查询。实测首次约 2.8 秒，之后约 60 毫秒。
> - **实测发现**：FactSet 远期 PE 只有 11-13、11-20 两个近期点（中间各周 NOT_FOUND），所以远期 PE / 远期 ERP / FactSet 增速卡显示"暂无可比数据"；一个月前远期 PE 不计入温度、本月计入，是温度从约 100 降到 84 的主因（要点里会写"本月新计入"）。`FS_FWD_EPS_CHG_13W` 最新点停在 2024-09-27，卡片已标 ⚠。均与 X4 / V-D4 相关，留待阶段 4。

### 阶段 3：架构收敛
| 项 | 内容 |
|----|------|
| C1 | 后端 `service/common`：ThrottledHttp、FredApi、SyncRunner；顺带完成 L-B3、L-B4、V-B1、V-B4 |
| C2 + C3 | 前端 `shared/charts`、`shared/utils`、SyncPanel、ManualSeriesEditor、useSyncWatcher；同步 runId |
| L-B1 + L-B2 + V-B2 | 计算结果按同步批次缓存；消除 N+1 查询 |
| C12 + C13 | 查询缓存策略；时区统一 |

> **阶段 3A 实施结果（2026-11-28，后端）**：
> - **共用层 `service/common`**：
>   - `SeriesPoint`、`MissingApiKeyException` 从 liquidity 包移入 common。
>   - `ThrottledHttp`：按 host 限流；429、5xx、I/O 错误按 2s → 4s 指数退避重试，429 带 Retry-After（≤ 30s）时按它等待；其它 4xx 立即失败；对 api_key 脱敏。`LiquidityHttp`、`MvHttp` 只剩构造参数（各自的 RestTemplate、UA 和限流间隔）。
>   - `FredApi`：唯一的 FRED 客户端，两个模块共用 Key、单位缓存和 0.5 秒 / 次的限流。`FredClient`、`MvFredClient` 只保留各自的序列表。
>   - `SyncRunner`：负责锁（同步进行中返回 409）、runId、执行器、进度、单源 15 分钟超时、SUCCESS / PARTIAL / SKIPPED / FAILED 判定、启动恢复，结束后回调本轮汇总。
>   - `FetchLogStore`：fetch-log 读写，两张表通过 `@MappedSuperclass FetchLogBase` 共用；源状态改用分组 SQL 查询。
>   - `ObservationWriter`：每 5000 行一个事务分块写入。
>   - 另有 `MarketDates`（纽约日期）、`ObservationInput`（手动观测值校验）。`SourceHealth` 新增按连续失败次数计算下次重试时间。
> - **同步状态机**：空闲 → 运行中（runId）→ 逐个源执行 → 发布完成事件 → 空闲。
>   - 每个源只写一行 fetch-log，记最终结果；重试成功时 message 写"首次失败后重试成功：…"，所以"连续失败"计数仍然准确。
>   - 源失败后等 30 秒在本轮内重试一次（L-B3）；超时、缺 Key 不重试；catch-up 触发的运行本身就是退避重试，所以也不再在本轮内重试。
>   - 每个源的区间和 FactSet 计划都在开始执行时才计算，重试时 FactSet 能从簿记续跑（V-B4 的"网络错误中止整轮"不再丢进度）。
> - **catch-up（每小时）**：每个源单独决定是否同步、用哪种模式，然后合并成一轮执行。
>   - 某个源完全没有数据，或 NYFED 缺 SOMA_TOTAL：只对该源做 FULL，每个源每天最多 2 次（L-B4）。
>   - 距最近一次成功超过 12 小时：全部源做 INCREMENTAL。
>   - 否则只重试最近一次 FAILED 且退避已到期的源，第 n 次连续失败后等 min(2^(n−1) 小时, 12 小时)（V-B4）。
>   - FactSet 回补规则不变。估值库为空时仍然全部做 FULL。
> - **V-B1**：`MvSyncService` 只保留入口、任务组装和 catch-up 计划；拆出 `FactsetBackfillPlanner`（周计划、进度）、`MvSyncScheduler`（两个定时器），fetch-log 读写交给 `FetchLogStore`，写库交给 `ObservationWriter`。
> - **C3 runId**：
>   - 迁移 `V7__sync_run_id.sql`：两张 fetch_log 表各加 `run_id VARCHAR(36)` 和 `(run_id)`、`(source, id)` 两个索引；旧行的 run_id 为 NULL。
>   - `POST /sync` 和 FactSet 重试接口的返回新增 `runId`；`lastLogs` 每行新增 `runId`。
>   - `/sync/status` 新增 `run` 字段：`{runId, mode, trigger(MANUAL/SCHEDULED/CATCH_UP), startedAt, finishedAt, running, sources:[{source, mode, status, rows, message, startedAt, finishedAt}], counts}`。进行中时返回当前这一轮，空闲时返回上一轮；重启后从数据库中最新的 run_id 重建（此时 trigger 为空）。
>   - `LiquiditySyncFinishedEvent` 增加 runId；新增 `MvSyncFinishedEvent`。
>   - 旧字段保留，前端未改。
> - **L-B2**：
>   - `LiquidityCalcService.prefetch` 用一条 `IN (...)` 查询预取所有卡片的原始输入，再在内存中切片；`/series` 和雷达加载也走这条路径。
>   - 源状态原来每个源要查 3 次，现在固定为 3 条分组 SQL（`ROW_NUMBER() OVER (PARTITION BY source)` 取每个源最近 10 行、各源最近一次成功、按源分组的 max(obs_date)）。
>   - `observationCount` 改用 EXISTS，值只会是 0 或 1；前端只判断它是否为 0。
> - **V-B2**：
>   - 估值 `/dashboard` 按（窗口, 纽约日期, 是否配置 FRED）缓存派生序列、分位、两个温度、卡片和要点；同步状态、源健康、hasData 每次实时读取。
>   - 失效时机：`MvSyncFinishedEvent`，以及手动序列 / 观测值的增删（`MvManualDataChangedEvent`，提交后才失效）。
>   - `count()` 改为 EXISTS。
>   - 实测：首次约 2.3 秒，命中缓存约 30–150 毫秒；单源同步 WPR 后的第一次请求重新计算（2.4 秒），之后约 66 毫秒。
> - **C13**：
>   - 新增 `Clock` bean。数据窗口一律用 `MarketDates.today(clock)`（America/New_York），涉及：两个 dashboard 及其新鲜度、同步区间的 `to`、雷达 / 提醒 / 联储文本、`MvMarketService`、`MvDecompositionService`、multpl / Shiller 丢弃未来日期，以及两个 controller 的默认 `to`。
>   - fetch-log 时间戳、cron、12 小时判断仍用服务器墙钟；周报的"周五 22:30"截止时间本来就是北京时间，所以继续用北京时区，但 Clock 改为注入。
> - **小项**：
>   - **L-B5**：`QeRadarAlertService.evaluate()` 先在事务外计算 assessment，再在 `TransactionTemplate` 中一次写入状态和提醒（自调用时 `@Transactional` 不生效，所以没有用注解）。
>   - **L-B6**：`QeRadarService` 拆出 `QeRadarData`（加载）、`QeAssessmentService`（阶段、可能性、文本信号、阶段历史）、`QeReplayService`、`FedTextQueryService`。`QeRadarService` 只保留带缓存的 `current()` 和对外门面，接口不变。
>   - **V-B3**：multpl 增量模式只返回 `from`（最新日期往前 2 年）之后的点，不再每张表重写约 1800 行。
>   - **V-B6**：两个模块的手动观测值接口都改用 `ObservationInput` 校验：日期在 1800-01-01 到今天（服务器日期，不会早于纽约日期）之间、格式非法返回 400、单次最多 5000 条、数值必须有限。
>   - **C12 后端**：两个模块各新增 `GET /observations?code=&limit=`（默认 20，上限 500，最新的在前，格式为 `[date, value]`）。只支持原始序列和手动序列，派生序列返回 400。
> - **测试**：新增 `SyncRunnerTest`（11 个用例：状态判定、runId 汇总、懒解析纽约日期、单次重试、超时 / 缺 Key 不重试、catch-up 不重试、409 与运行中汇总、Error 传播、脱敏截断、监听器异常、重启恢复）、`ThrottledHttpTest`、`ObservationInputTest`；退避计算测试加在 `SourceHealthTest`，批量预取测试加在 `LiquidityCalcServiceTest`，dashboard 缓存失效测试加在 `MvDashboardServiceTest`；两个 SyncService 测试补了 catch-up 计划和运行汇总的用例，multpl 补了增量裁剪的用例。`mvn -o test` 全部通过。
> - **浏览器验证**：两个模块的总览、设置抽屉（同步面板、日志、新鲜度、FactSet 簿记）正常。在流动性设置页对 TREASURY 做单源增量同步：POST 返回的 runId 与 `/sync/status.run.runId`、fetch-log 的 runId 一致，汇总为 `SUCCESS 1`、8 行。
> - **注意**：
>   - multpl 仍然不可达，现在会按 1 → 2 → 4 → 8 → 12 小时的间隔由 catch-up 重试。每次重试最多占用同步锁约几分钟；这段时间手动点"立即同步"会返回 409。
>   - 开发时 devtools 热重启会把进行中的同步标为"同步被中断"，这些也计入 multpl 的连续失败次数。

> **阶段 3B 实施结果（2026-11-28，前端）**：
> - **C3 + L-F1：同步跟踪**
>   - `shared/utils/syncRun.ts` 是一个纯函数状态机（`stepSyncWatch`），按 runId 跟踪 `/sync/status.run`，每一轮只在第一次看到它结束时报告一次。
>   - `shared/hooks/useSyncWatcher` 取代了两个模块各自的 `wasRunning/lastRunSize`：任意一轮结束都刷新本模块的查询；只有本页发起的轮次（POST 返回的 runId，FactSet 单周重试也一样）或本页看到过运行中的轮次才弹 toast，后者提示"后台同步完成"。
>   - 打开页面时已经结束的那一轮不再误报。toast 文案来自本轮汇总：失败源和第一条原因、写入行数、部分失败的源、跳过的源。
> - **C2 + V-F1：共享代码**
>   - 图表组件（`EChart`、`echartsCore`、`chartPalette`、`TimeSeriesChart`、`Sparkline`、`customSeries`、`CustomSeriesPanel`）移到 `shared/charts/`。
>   - 日期、下载、数值格式化（`formatValue/formatChange/formatAxisValue` 并入 `macroFormat`）、同步进度文案、手动录入解析，分别移到 `shared/utils/` 下的 `date`、`download`、`macroFormat`、`syncRun`、`observations`。`liquidityUtils` 只做 re-export，所以流动性模块内部的 import 不用改。
>   - 估值模块已不再 import `features/liquidity` 下的任何文件。
>   - 新增通用组件 `shared/ui/macro/SyncPanel`（数据源选择、增量 / 全量按钮、实时进度、"上一轮（手动 · 11-28 14:15）：成功 1 · 写入 8 行"汇总行、本轮日志左侧高亮）和 `ManualSeriesCard`（单条 / 批量录入、最近 20 条），两个设置抽屉共用。
> - **C12：查询缓存**
>   - catalog、episodes 设为 `staleTime: Infinity`（同步结束或增删序列时会显式失效）；series、事件、散点、阶段历史、回放设为 5–10 分钟。`refetchOnWindowFocus` 已在全局关闭。
>   - 手动序列编辑器改用 `/observations?code=&limit=20`，不再拉 5 年 / 50 年历史。
>   - 编辑手动序列后只让受影响的查询失效（`shared/utils/queryInvalidation.affectsSeries`）：该序列自己的 observations、包含它的 `/series`，以及会显示它的页面（流动性：总览、新鲜度、周报；估值：新鲜度）。增删序列时另外刷新 catalog 和序列列表。
>   - 实测：录入一条后只重新请求了 `observations?code=…` 和 `freshness`。
> - **L-F2**：`key={trendFocus}` 强制重挂载的问题已在 2B 消失。这次把趋势页的区间写进 URL：流动性用 `?range=3M`，自定义区间写成 `?range=2025-01-01~2026-06-30`；估值的估值趋势和盈利能力两个 Tab 用 `?range=5Y`。切换 Tab 时清掉。
> - **L-F3**：新增 `shared/ui/macro/Settings.module.css`（设置区的表格、表单、日志状态色、手动卡片）。两个模块的设置相关组件都改用它。两份模块 CSS 中不再被引用的规则（包括 2B 遗留的 `.picker`、`.customBar` 等）已删除。
> - **V-F2 / V-F3 / V-F4**：
>   - V-F2（`pctWindow`）在 2A/2B 已完成。
>   - V-F3：`mvUtils.ts` 拆成 `mvFormat.ts`（数值格式化、分位 / z 着色）、`mvUtils.ts`（窗口、区间、源名、预设）和 `mvAiSummary.ts`（AI 摘要）。
>   - V-F4：`api.ts` 新增 `Point = [date, value]`，所有 `[string, number][]` 都改用它；fetch-log、进度、源状态的 `source` 改为联合类型 `SyncSource` / `MvSyncSource`。新增 `SyncRunSummary`、`SyncStarted`、`ObservationRow` 类型。
> - **测试**：新增 `syncRun.test.ts`（状态机 4 例、toast 文案 2 例、汇总行 1 例）和 `queryInvalidation.test.ts`；`liquidityUtils.test.ts` 补了 URL 区间的用例。tsc、eslint、vitest（29 个文件、205 个用例）均通过。
> - **浏览器验证**：
>   - 两个模块的总览、趋势、设置正常。
>   - 流动性设置里对 TREASURY 做单源增量同步：toast 为"同步完成（写入 8 行）"，汇总行为"上一轮（手动 · 11-28 14:15）：成功 1 · 写入 8 行"。
>   - 估值设置里用临时序列 M_TEST3B 走了一遍录入、刷新最近 20 条，以及未来日期被后端拒绝（"date 必须在 1800-01-01 到 2026-11-28 之间"）。之后已删除该序列。
>   - `?range=` 读写和切 Tab 清除都正常。

### 阶段 4：提升数据正确性与测试
| 项 | 内容 |
|----|------|
| L-D3 ~ L-D8 | 可能性按组计数并做历史回测、统一净流动性口径、收紧分类器等 |
| V-D2 ~ V-D7 | 修正前视偏差、抓取完整性校验、FactSet 字段命中率监控等 |
| 测试 | 见下方测试清单 |

测试清单：
- 雷达阶段和升级可能性对 7 段历史的回测测试；
- `MvDashboardService`、`LiquidityDashboardService`、`MvHttp` 的单元测试；
- `@WebMvcTest` 输入校验测试；
- 前端 `buildPanel` 测试；
- 可选：`@Tag("live")` 的抓取金丝雀测试。

> **阶段 4A 实施结果（2026-11-28，估值模块数据正确性 + 测试）**：
> - **V-D4 诊断**（用真实 PDF 和入库数据核对）：
>   - **远期 PE 17.1x 没有取错**。2026-11-20 报告原文就是 "forward 12-month P/E ratio for the S&P 500 is 17.1"，FactSet 自己的 TTM PE 为 22.9，CY2026 EPS 增速 +33.7%。总览上的 ~24.9x 是 multpl 报告口径的日度估算，两者口径不同。
>   - **2024-10 ~ 2026-11-06 约 108 周的 NOT_FOUND 是误判**。它们都在 11-22 14:03 那一轮写入，每周约 6 秒，即 4 个候选文件名全部 404。事后这些文件都返回 200，说明当时服务器对所有请求返回 404。`FS_FWD_EPS_CHG_13W` 停在 2024-09-27，原因就是这段空洞：往前 91 天找不到点。
>   - **PARSE_FAILED 的真实原因**：
>     - 2017 年的报告：句子里有 "(2270.44)" 括号，均值写作 "average of 15.1"，有的报告根本没有均值；
>     - 2022-06-17："(based on the June 15 close)"；
>     - 2021-06-25、2022-01-07、2023-07-14、2024-06-21 四周的报告本身没有估值数据。
>   - **系统性缺字段**：财报季以外的周写的是 "estimated earnings growth"，正则只认 "blended"，所以约 1/3 的周缺 EPS/营收增速。
>   - **漏找文件**：7 月 4 日所在周的文件名用周三日期（如 `070324`），不在候选列表里。
> - **V-D4 修复**：
>   - **404 防护**：同一轮中连续 2 周 NOT_FOUND 时，重新拉取最近一份已解析的报告。如果它也返回 404，就中止本轮、不记簿记，下次重试。
>   - **候选文件名**：加上周三（及 A 后缀），每周最多探测 6 个。
>   - **正则**：
>     - 远期 PE 取第一句，均值从其后文字中找（截到 trailing 句为止，排除 "%"）；均值改为可选。
>     - 增速先找 blended，再找 estimated。estimated 的点标为估算。
>     - 超预期占比兼容 2017 年的 "beat the mean EPS estimate"。
>     - 报告没有远期 PE 但有 ≥ 3 个其它字段时，仍算已解析。
>   - **测试样本**：按年份保存真实摘录（2017-01、2017-03、2022-06、2024-06、2024-09、2026-11）。
>   - **迁移 `V8__factset_field_stats.sql`**：簿记新增 `missing_fields`（从旧的 "missing:" 消息回填）和 `parser_version`。版本较旧、且为 PARSE_FAILED 或有缺失字段的周，排在计划最后自动重读，每个版本只重读一次。已解析的周重读时如果遇到 NOT_FOUND 或失败，保留旧数据。
>   - **字段命中率**：`/factset/reports` 新增 `fieldStats`，统计最近 26 份已解析报告中各字段的命中数、最近命中日期、连续缺失周数。告警阈值：远期 PE ≥ 2 周；其它字段 ≥ 4 周；季节性字段（超预期占比、下一年增速）≥ 10 周。设置页簿记上方显示这张表，每周的缺失字段用中文名列出。
>   - **单轮时间上限**：FactSet 每轮最多 12 分钟，之后不再开始新的周，摘要写"达到本轮 12 分钟上限，其余下次继续"。原因是 FactSet 当前直连很慢（11 秒 / 份，走 7890 代理约 1 秒），60 周一批会撞上 15 分钟的单源超时。超时后整轮被记为 FAILED、写入 0 行，可实际上已逐周提交。
>   - **未做**：V-D4 原方案中的"只解析前 5 页"。trailing PE、目标价和 CY 增速都在第 8–12 页左右，所以保留 30 页。
>   - **实测**：设置页触发 FactSet 增量和全量各一次，另外通过 API 再跑一次全量。
>     - 第一轮 4 分钟处理 60 周（解析 53，未找到 7），第二轮写入 452 行；
>     - `FS_FWD_PE` 自 2024-08 起连续；13 周修正更新到 2026-11-20（+8.86%）；
>     - `FS_EPS_G_Q` 的命中率从 18/26 升到 26/26；
>     - 剩下的 NOT_FOUND 都是感恩节、圣诞和 8 月这类真实休刊周。更早的 v1 周会由后续的 catch-up 和全量继续处理。
> - **V-D3**：新增 `MvIntegrityCheck`。除 FactSet 外，每个源写入前先和已存数据比对，命中以下任一项就记 PARTIAL 并写明原因：
>   - 同一日期的新值与已存值相差超过 25%（基数 ≥ 1 才判断，估算点不判断）：丢弃该点，保留旧值；
>   - 区间内行数少于已存的 90%（已存 ≥ 10 行才判断）；
>   - 近 10 年内出现日期断档，包括已存最新日期和新数据之间的空档。阈值：日频 > 8 天、周频 > 15 天、月频 > 70 天、季频 > 200 天。
>
>   multpl 的 EPS / SPS / BVPS 设了合理范围（0.01–2000 / 1–20000 / 1–20000），被丢弃的行（数值缺失或越界）计数后写入警告。
> - **V-D5**：worldperatio 新抓的日期和已存最新日期之间缺了 ≥ 2 个工作日时，每轮告警一次并列出这些日期（单个工作日视为假日）。官方 PE 备用源未做。
> - **V-D2**：`buffettDaily` 改为只用当天已发布的数据：Z.1 按季末 +70 天、GDP（日期为季初）按 +120 天（即季末 +30 天）视为发布；最新一天使用全部已存数据。`BUFFETT_Q` 保持官方口径。FRED 的数据修订（vintage）没有处理。
> - **V-D6**：ERP 面板图例直接写公式（"实际 ERP = 1/CAPE − 10 年 TIPS"等）；面板说明和 ⓘ 写明三种口径的盈利、利率差异，以及为什么不能直接比较水平。
> - **V-D7**：
>   - 估算类卡片新增 `anchorDate`。分位后标"（估算）"，tooltip 写"以 YYYY-MM-DD 的基本面为锚点外推"。
>   - 远期 ERP 在报告日 10 天内没有国债收益率时，统计丢点数并记 warn 日志。
>   - 远期口径的回报拆解：原来用报告日的远期 PE 配当日价格，现在改用最近一期报告的隐含远期 EPS，估值项 = 当日价格 ÷ 该 EPS。图下说明 ◆ 为总回报，以及柱高之和与 ◆ 相差一个交叉项的原因。
>   - 动态滞后未做。
> - **V-D1 共同样本期**：
>   - 新增 `GET /temperature?window=&sample=own|common`，与 dashboard 共用失效时机，单独缓存。
>   - 总览"温度如何计算"中可以勾选"共同样本期"，勾选后温度条和计算明细切换为共同样本期的结果，并隐藏按默认口径生成的象限结论和要点。
>   - 实测（20Y 窗口）：共同样本期从 2017-01-31 开始，温度 84 → 82。
> - **测试**：
>   - 新增：`FactsetClientTest`（历年摘录 6 例、候选文件名、404 防护 2 例、时间上限）、`FactsetFieldStatsTest`、`MvIntegrityCheckTest`（7 例）、`MvHttpTest`（FactSet 独立限流、404 / 5xx）、`MarketValuationControllerTest`（`@WebMvcTest`：series / factset limit / temperature / sync / 手动观测值 / 手动序列的输入校验）。
>   - 补充：`MvDashboardServiceTest`（象限规则、真实计算下的锚点日期 / 陈旧 / 分位、共同样本期缓存）、`MvStatsServiceTest`（共同样本期）、`MvSyncServiceTest`（重读计划、重读不降级、完整性检查导致 PARTIAL）、`MvCalcServiceTest`（巴菲特指标按发布时点）、`MvDecompositionServiceTest`（远期拆解）、`MultplClientTest`（丢弃计数）、前端 `mvPanels.test.ts`（`buildPanel` 新增 3 例）。
>   - 结果：`mvn -o test` 369 个用例全部通过；tsc、eslint 通过；vitest 29 个文件、208 个用例通过（机器负载高时 fork worker 会启动超时，需加 `--maxWorkers=2`）。
> - **浏览器验证**：
>   - 总览：估算标注和锚点 tooltip 正常，共同样本期切换正常，FactSet 失败横幅消失。
>   - 估值趋势：ERP 图例显示公式。
>   - 设置：字段命中率表显示"目前没有异常"；FactSet 增量和全量同步都正常。
> - **注意**：
>   - FactSet 目前走直连，速度时快时慢。需要的话，可以在"网络代理"里把 FactSet 改为走代理。
>   - 开发时 devtools 热重启仍会中断正在进行的 FactSet 回补（这期间 catch-up 被中断了 4 次），这些也计入连续失败次数。

> **阶段 4B 实施结果（2026-11-28，流动性模块数据正确性 + 测试）**：
> - **实施前实测**（已入库数据 2007-01 ~ 2026-11-27，默认阈值，均未自定义）：
>   - L-D3：旧规则（按指标计数）在 7 段事件窗口以外的 744 周里有 22.7% 为"高"、79.0% 为"中"及以上，今天为"高"。主要原因是 ZIRP 期间 FFTR ≤ 1% 一直为红，被当成"意图红"。
>   - L-D4：用 FRED 的 WTREGEN / WLRRAOL 重算 1039 周净流动性，水平差中位数 −1.1bn（p5 / p95 = −44 / +60bn），最大 216bn，出现在缴税日和季末（如 2025-04-16：6033.6 → 6249.4）；13 周变化有 74 周跨档（黄 100 / 红 300）。
>   - L-D5：现有数据中 SOMA 长债与 MBS 的日期完全对齐，改用容差 join 不改变现有数值，只防未来缺周。
>   - L-D6：库内 40 篇文本中 EMERGENCY 命中都来自 BTFP / TALF / 定期回购，收紧后分类不变。
>   - L-D7：历史上每次 FFTR 调整当天 IORB 都同步变动，目前没有不一致。
> - **L-D3 按组计数 + 回测**：
>   - 分组：金融压力（STLFSI4、NFCI、VIX、HY OAS）、资金面（SOFR−IORB、SOFR99−IORB、准备金比例）、宏观（萨姆规则）三个压力组各取组内最差；意图组（降息定价、FFTR、半年利率变化、联储文本）≥ 1 红且 ≥ 2 黄以上为红，≥ 1 红或 ≥ 2 黄为黄。
>   - 高 = ≥ 2 个压力组红 / 1 个压力组红 + 意图组红 / 文本宣布购买长债或 MBS；中 = ≥ 1 个压力组红 / ≥ 2 个压力组黄以上 / 意图组红。
>   - `QeEpisodes` 每段新增预期：QE 类应在首个关键日期前 180 天内到"高"、事后到 L4；2019 回购、SVB 到"中"、L3 且不到 L4；2025 RMP 到"中"、L2 及以上且不到 L4。
>   - 新增 `QeBacktest` 与 `GET /qe-radar/backtest`（按日期 + 阈值 + FRED 配置缓存，同步完成失效）；`/replay/{id}` 新增 `backtest` 字段；雷达的 `likelihood` 新增 `groups`。
>   - 结果（实施后）：可能性 6/7 命中（只漏 QE3：2012 年没有压力，是因为失业率而加码），阶段 7/7；窗口外"高" 22.7% → **6.6%**，"中"及以上 79.0% → **33.3%**（FRED 全量重建刷新修订数据前为 33.6%）；疫情前提前 17 天到"高"；今天 高 → **中**。
>   - 回放页：选中事件的阶梯条下显示本段结果；页底"回测命中率"表列出 7 段（当前事件高亮）、命中率、误报率和规则原文。雷达页的升级可能性显示 4 个分组的状态点，理由按组合并。
> - **L-D4 净流动性**：新增 FRED 原始序列 `TGA_WED`（WTREGEN）、`RRP_WED`（WLRRAOL，不含外国官方）。净流动性 = WALCL − WTREGEN − WLRRAOL，三项同一周三精确对齐，任一项缺失则该周不计算（不再把缺失的 RRP 当 0）。catch-up 发现 FRED 缺这两条序列时自动对 FRED 做一次 FULL。雷达净流动性图、趋势页面板说明和 ⓘ 写明公式与口径。最新（2026-11-25）：水平 5808.2 → 5829.7，4 周 78.4 → 84.0，13 周 37.4 → 50.2（与实施前的离线测算一致）。
> - **L-D5**：`sumAsOf` 在两条序列日期的并集上各自 as-of 取值，容差 7 天（只桥接一侧缺一次周度数据，更旧则该日不计算）。
> - **L-D6 分类器**：
>   - `EMERGENCY` 改为"设立 / 推出 / 扩大 … facility"、"new … facility"（排除 New York）、13(3)、"设立 / 扩大 / 下调定价 … swap lines / arrangements"、BTFP、定期回购等；排除 standing repo / Standing Repo Facility / SRF / FIMA / foreign and international monetary authorities 的句子。
>   - 所有排除词改为整词匹配（`\b…\b`），如 `reduc(e|es|ed|ing|tions?)`。
>   - `FedTextClassifier.VERSION = 2`：启动时若版本不同，用新规则重分类已存文本（不发提醒），版本记在 `qe_radar_state`。dev 库 40 篇的分类无变化。
>   - 雷达的文本信号理由和文本卡 ⓘ 引用触发颜色的那句原文（取窗口内含该类别的最新文档）；文本命中提醒原本就列出命中句。
> - **L-D7**：IORB 利差（SOFR / TGCR / SOFR99 / EFFR − IORB）在 FFTR 调整日之后、IORB 尚未有新观测时不再计算。`iorbWarning` 交叉校验：IORB 最新日期早于最近一次 FFTR 调整、调整前后 ±3 天 IORB 没有变化、或比 FFTR 落后 > 7 天时告警。总览顶部显示告警，相关利差卡片（总览与雷达）显示 ⚠ 和原因；dashboard 新增 `warnings`，卡片新增 `warning`。
> - **L-D8**：
>   - 雷达文本按日期区间全量查询（不再是"最新 500 条再过滤"）。
>   - 阶段引擎与可能性的固定参数（QT −25bn、L3 回看 20 天、SRF 2 天、SRF 起算 2009 年、输入最大年龄 21 天、信号最大年龄 10 / 21 / 75 天、文本窗口 60 天、"已宣布"提示期 45 / 14 天、准备金比例起算 2018 年）由 `GET /qe-radar/engine-params` 提供，设置页阈值表下方"放水雷达固定参数（只读）"展示，连同可能性分组和规则。
>   - FULL 同步写入后删除该源未被本轮覆盖的旧行，效果等同先删后插但没有空窗：返回的序列只删它自己返回区间内没再出现的日期；完全没返回的序列只在目录里已不属于该源（改名 / 删除）时才删；本轮 0 行时不删。日志写"全量重建：删除 N 行…"。
>   - 注意：第一版按"整个源 + 全区间"删除，catch-up 的 FRED FULL 因此删掉了 HY OAS 最早 5 天（FRED 的 ICE BofA 只提供滚动 3 年）。已改为上述按序列区间的规则，并从实施前的导出数据恢复了这 5 行。
> - **性能**：回测需要约 2000 次评估。Spring Data 投影代理的 getter 很慢，加载时改为复制成普通 record（`TextRow`）；雷达、回测、阶段历史、回放共用按日缓存的一次加载（同步完成失效），回测在数据已加载时约 1.4 秒，阶段历史约 0.3 秒。提醒评估仍单独加载，避免与缓存失效的顺序相关。
> - **测试**：
>   - 新增 `QeBacktestTest`：用 7 段事件窗口的真实雷达输入（`liquidity/qe/episodes-series.csv`，1.4 万行，从 dev 库导出）和文本分类（`episodes-texts.csv`）回放，断言每段的最高可能性、提前天数和最高阶段。
>   - 新增 `LiquidityDashboardServiceTest`（5 例：综合状态只看五个核心指标、asOf 不受 RMP 卡影响、IORB 告警传到利差卡和总览、缺 FRED Key 的卡片、新鲜度）。
>   - 新增 `LiquidityLiveCanaryTest`（`@Tag("live")`，真实请求 NY Fed / Treasury）。pom 中 surefire 默认排除 `live`；手动运行：`mvn -o test -Dsurefire.excludedGroups= -Dgroups=live`（实测 2 例通过，约 17 秒）。
>   - 补充：`QeLikelihoodTest`（按组计数、相关指标只算一次、单个意图红只是黄、触发句）、`FedTextClassifierTest`（8 条 SRF/FIMA 常规措辞反例、6 条新设工具 / 互换正例、整词排除）、`FedTextServiceTest`（重分类一次且不发提醒）、`LiquidityCalcServiceTest`（H.4.1 口径、SOMA 容差 join、IORB 暂停与告警）、`LiquiditySyncServiceTest`（FRED 缺 H.4.1 序列时 FULL、FULL 清理规则、空结果不删）、`QeRadarServiceTest`（共用加载、回测缓存、引擎参数）；前端 `qeRadarUtils.test.ts` 新增回测文案用例。
>   - 结果：`mvn -o test` 398 个用例全部通过；tsc、eslint 通过；vitest 29 个文件、210 个用例通过（机器负载高时有两个文件 worker 启动超时，单独重跑通过）。
> - **浏览器验证**：
>   - 总览、雷达（分组状态点、按组理由、净流动性公式）、回放（本段回测 + 回测命中率表）、设置（固定参数表、分组规则）均正常。
>   - 设置里对 FRED 做单源增量同步：成功 1 · 写入 48 行；净流动性最新值与离线测算一致。
> - **注意**：
>   - 内置浏览器的页面处于隐藏状态时，React Query 会暂停轮询，同步进度会停在"进行中"，刷新即可看到结果；这不是功能问题。
>   - 回测与误报率随阈值变化：设置里改阈值后会重新计算。

### 阶段 5：增强功能（按兴趣挑选）
- 温度历史，以及各分位对应的历史远期回报（V-U3）
- "自上次访问以来的变化"；阶段变化时发桌面通知
- 估值阈值提醒、手动序列钉到总览、FactSet 手动兜底（V-U5、V-U6）
- 周报嵌入雷达阶段；回放页显示回测得分
- CSV 导出；隐含 10 年回报

> **阶段 5 实施结果（2026-11-28）**：
> - **实施前实测**（dev 库，20Y 窗口）：
>   - 温度能回算到 1990 年。但 2004-08 以前只有 CAPE 和巴菲特指标两个分量，按 X3 规则不下结论；2004-09 起 3 个，2006 起 4 个，2020 起 5 个。有结论的月份共 267 个。
>   - 几个时点：1999-12 为 100（参考值）、2009-03 为 8.7、2020-03 为 39.9、2024-12 为 98.2，今天 83.2。
>   - 温度分档后的远期回报：有结论的月份基本都在 2004–2016 这一轮牛市内起步，各档回报不单调。"昂贵"档的 10 年回报只有 5 个样本，"历史极端"档没有 3 年及以上的样本，统计意义很弱。
>   - 为此另做了一张长历史对照表：只看 CAPE，按 20 年滚动分位分档，1891 年起，看随后 10 年的实际全收益。分位 0–20 / 20–40 / 40–60 / 60–80 / 80–100 分别为 8.0 / 8.4 / 8.2 / 6.9 / **4.5%**（每档 n = 171~461）。
>   - **发现**：multpl 的 `SPX_EPS` 是按 CPI 折算成今天美元的实际值（1900 年为 20.98）。所以 PE × EPS 得到的是实际价格，正好用来算实际回报。但这也意味着 `SPX_EPS_YOY` 是**实际同比**，比名义同比约低一个通胀率；它是象限结论在缺少 FactSet 数据时的后备，净利率 / ROE 可能也受影响。本阶段只记录，未修改。
>   - 提醒噪音：`ERP_REAL_D` 当前为 −0.09%，2024 年以来 723 天中有 55 天 < 0；温度按月计在 80 上下穿越 25 次，加 3 分回差后剩 11 次。所以估值提醒必须同时有回差和跨日确认。
> - **V-U3 温度历史**：
>   - 新增 `MvHistoryService` 和 `GET /temperature/history?window=`：
>     - 1990 年起每个月末用当前数据重算温度，分位窗口按该月末向前滚动；
>     - 远期回报用实际全收益指数（multpl PE × 实际 EPS 得到实际价格，加上股息率的 1/12 再投资），统计 1 / 3 / 5 / 10 年年化回报，按温度分档汇总（只统计有结论的月份）；
>     - 另附 CAPE 长历史分档表；
>     - 结果按窗口 + 日期缓存，同步完成或手动数据变更时失效。首次计算约 8–13 秒。
>   - 总览温度横幅新增"温度历史与随后的回报"折叠区，展开后才请求：
>     - 一张月度温度图：有结论的点为实线；分量不足的为灰色虚线，标为"参考值"；
>     - 背景色带对应 6 个档位，并标出 80 和 20 两条线；
>     - 两张回报表：当前所在档高亮，括号内为样本月数，tooltip 显示中位数和最高 / 最低值；
>     - 样本说明，以及导出 CSV。
> - **隐含 10 年回报**：新增 `GET /implied-return`，总览"相对估值"下方加一个面板。
>   - 盈利收益率法：1 / CAPE = **2.6% 实际**，加上盈亏平衡通胀 2.12%，约为 4.7% 名义；
>   - 回归法：用 1871–2016 年每个月的 ln(CAPE) 拟合随后 10 年的实际全收益，得到 **0.6%**，±1σ 区间为 −3.7% ~ +4.9%，R² 0.28，n = 1747；
>   - 对照：样本期 10 年实际回报均值 7.0%；
>   - ⓘ 中写明公式和局限。
>   - 离线用 Python 独立复算，结果一致（1881 年起为 0.75%，R² 0.26）。1990 年以后单独拟合的 R² 为 0.77，但只覆盖约 3 段独立行情，不采用。
> - **流动性"自上次访问以来"**（纯前端）：
>   - localStorage 保存最近一次看到的状态：信号灯、综合状态、关键金额、放水阶段和可能性；sessionStorage 把上一次会话的状态固定为本次会话的对比基线，所以刷新不会把摘要清空。
>   - 结论区新增第 4 行，按以下顺序列出变化：阶段 → 可能性 → 综合状态 → 信号灯 → ≥ 100 亿美元的金额变化（准备金 / TGA / RRP / SRF / RMP），最多 6 条；
>   - 提供"标为已读"；首次访问时只给出说明。
>   - 修正：雷达尚未算完时，也照常保存这次访问的状态，雷达部分沿用上一次的值。
> - **桌面通知**（`shared/notifications`）：
>   - 在雷达"提醒"页勾选"阶段变化时发桌面通知"，或在估值设置里勾选"新提醒时发桌面通知"。勾选时申请浏览器通知权限，偏好只保存在本机。
>   - App 根组件挂载 `DesktopNotifier`：开启后每 5 分钟（后台标签页也会）检查未读提醒。雷达只通知 `STAGE_CHANGE`，估值通知全部类型。每条提醒只通知一次，点击通知跳转到对应提醒页。
>   - 刚开启时不补发积压的旧提醒，只通知之后新产生的。
> - **周报嵌入雷达**：
>   - `WeeklyReport` 新增 `radar` 字段：周末当天的阶段、起始日期、可能性和分组状态，以及近 52 周的阶段分段，全部只用该周可得的数据计算。`QeRadarService.weekly` 在雷达出错时返回 null，不影响周报本身。
>   - 保存快照时 `radar` 一并冻结；旧快照没有这个字段，照常显示。
>   - 周报页新增阶梯色带（纯 CSS，打印也正常）和分组状态点；"观察要点"中的雷达句加上"（自 YYYY-MM-DD）"；Markdown 导出新增"放水阶段（近一年）"一节。
> - **估值阈值提醒**：
>   - 迁移 `V9__stage5_alerts_pinned.sql` 新增 `mv_alert_rule` 和 `mv_alert` 两张表，预置三条内置规则：温度跨档（回差 2 分）、温度 ≥ 80（回差 3）、实际 ERP < 0（回差 0.25）。
>   - `MvAlertService` 在每次同步完成后评估。温度固定按 20 年窗口计算，结论无效时跳过。状态逻辑在 `MvAlertRules`：
>     - 越过阈值即触发，要回到阈值另一侧超过回差才解除；跨档同理，要超出原档位边界 2 分才算换档；
>     - 新状态需在两个不同日期的同步中都出现才确认；
>     - 首次评估只记录状态，不产生提醒；修改阈值或重新启用规则后，从头评估。
>   - 用户可以对任意目录序列或手动序列添加"高于 / 低于"规则。
>   - REST 接口：`/alerts`、`/alerts/unread-count`、`/alerts/{id}/ack`、`/alerts/ack-all`、`/alert-rules`（GET / POST / PUT / DELETE；内置规则不能删除，可以停用）。
>   - 前端：
>     - 设置抽屉最上方新增"估值提醒"：规则表（阈值可直接修改，显示当前值和状态，包括"待确认"）、新增规则表单、提醒记录；
>     - 有未读提醒时总览顶部显示提示条；
>     - 首页"美股估值"显示红点，点击打开 `?drawer=settings`。
>   - 上线后首次评估：温度"昂贵 / 已触发"，ERP"已触发"，按设计没有产生提醒。
> - **V-U5 手动序列**：
>   - `mv_manual_series.pinned`，新增 `PUT /manual-series/{code}/pinned`。钉住的序列会以 `group=MANUAL` 出现在 dashboard 的 `pinned` 字段：变化口径按序列自身的节奏推断（季度序列比较上季），带 sparkline，在总览"手动序列（已钉到总览）"一节显示。
>   - 共用的 `ManualSeriesCard`（两个模块都用）：
>     - 读取最近 500 条，每页 20 条；
>     - 行内编辑：改日期时先写入新日期再删除旧行，新日期已有数据时先确认是否覆盖；
>     - 标题旁显示最新值；
>     - 有 `setPinned` 时显示"钉到总览"。
>   - 粘贴解析：
>     - Tab 或分号分隔的行只按分隔符切分，所以千分位逗号会保留；
>     - 支持 `2026/1/5`、`2026.01.05` 这类日期，以及千分位和 `%`；
>     - 首行是表头时自动跳过；
>     - 逐个校验日期是否真实存在。
> - **V-U6 FactSet 手动兜底**：
>   - 新增 `PUT /factset/reports/{weekFriday}/manual {forwardPe, reportDate?}`：远期 PE 合理范围 5–60，写入 `FS_FWD_PE`（日期取已簿记的报告日，否则取 reportDate，再否则取周五），然后发 `MvManualDataChangedEvent` 让缓存失效。
>   - 簿记状态：
>     - 未解析的周标为 `MANUAL`，FULL / INCREMENTAL 计划都会跳过；
>     - 已解析但只缺远期 PE 的周仍为 `PARSED`，从缺失字段中移除 `FS_FWD_PE`；
>     - 已解析出远期 PE 的周再手动录入返回 409。
>   - "重试"仍然可用，解析成功后覆盖手动值。
>   - 簿记表：
>     - 支持按状态筛选：全部 / 有问题 / 各状态。选了"全部"以外的筛选时，查找范围扩大到最近 200 周；
>     - 缺远期 PE 的行提供"手动录入"。实测发现，除了未找到和解析失败的周，还有若干份已解析的报告缺远期 PE（如 2024-10-11、2024-12-20、2025-06-06、2026-06-19）；
>     - FactSet 回补时显示进度条和预计剩余时间：用已完成周的平均耗时估算；进度在一周开始时上报，所以已完成 = 进度 − 1。
> - **CSV 导出**：
>   - 两个模块都新增 `GET /series.csv?codes=&from=&to=`：宽表、不降采样、最多 6 位小数，带 UTF-8 BOM，以附件形式下载。共用 `SeriesCsv`。
>   - `CollapsiblePanel` 新增 `action` 插槽，估值趋势、盈利能力、流动性趋势的每个预设面板和自定义面板标题栏都有"导出 CSV"。
>   - 温度历史在前端直接导出 CSV（`shared/utils/csv.ts`）。
> - **遗留项**：
>   - `LiquidityControllerTest` 和 `QeRadarControllerTest`（`@WebMvcTest`）：覆盖 series / series.csv、周报与快照、同步、阈值、手动观测值，以及雷达的日期、limit、id、prefs 参数校验。
>   - **V-D7 动态滞后暂缓**：要按实际发布节奏判断数据是否过期，需要知道每个点第一次入库的时间，但 `fetched_at` 每次 upsert 都会被覆盖。建议以后新增 `first_seen_at` 再做。
> - **测试**：
>   - 新增：
>     - 后端：`MvHistoryServiceTest`（7）、`MvAlertRulesTest`（3）、`MvAlertServiceTest`（3）、`SeriesCsvTest`、`LiquidityControllerTest`（5）、`QeRadarControllerTest`（2）；
>     - 前端：`mvHistory.test.ts`、`mvAlerts.test.ts`、`mvFactset.test.ts`、`sinceVisit.test.ts`、`desktopNotify.test.ts`、`csv.test.ts`。
>   - 补充：`MvSyncServiceTest`（手动远期 PE）、`LiquidityWeeklyServiceTest`（雷达部分冻结、出错降级）、`MvDashboardServiceTest`（钉住的手动卡片）、`MarketValuationControllerTest`（阶段 5 接口校验、series.csv）、`qeRadarUtils.test.ts`（阶梯色带）、`liquidityUtils.test.ts`（Excel 粘贴、周报 Markdown 雷达节）。
>   - 结果：
>     - `mvn -o test` 423 个用例全部通过；
>     - tsc、eslint 通过；
>     - vitest 35 个文件、226 个用例通过。负载高时 fork worker 会启动超时，所以用 `--maxWorkers=1 --no-file-parallelism` 串行跑；其中 `editor/paste/fixtures.test.tsx` 有一例超过默认 5 秒超时，单独加 `--testTimeout=30000` 重跑通过。这个文件与本阶段无关。
> - **浏览器验证**：
>   - 估值总览：温度历史图、两张回报表（当前档高亮）、隐含回报面板；
>   - 设置：估值提醒规则与状态、FactSet"有问题"筛选与手动录入按钮、手动序列（临时建一条序列验证了钉到总览、总览卡片"较上季"、行内编辑，验证后已删除）；
>   - 流动性：周报的雷达色带和观察句，"上次访问以来"（模拟一次旧访问后列出 5 条变化，"标为已读"后清空）；
>   - CSV 接口返回正常。
>   - 内置浏览器拒绝了通知权限，开关显示"已被浏览器阻止"，属预期。真实的桌面通知需要在普通浏览器里授权后才能看到。

---

## 7. 进度追踪表

| 编号 | 标题 | 严重度 | 阶段 | 状态 |
|------|------|------|------|------|
| X1 | 估值日度序列价格回退（Yahoo 403） | 🔴 | 1 | ✅ 完成（FRED SP500/VIXCLS 补尾；Wilshire 断档改用标普外推） |
| X2 | multpl 失败时用 Shiller xls 回退 | 🔴 | 1 | ✅ 完成（新数据源 SHILLER，补齐 CAPE/PE/股息率/EPS） |
| X3 | 有效分量不足时温度不下结论 | 🔴 | 1 | ✅ 完成 |
| X4 | FactSet 误标 NOT_FOUND 的周按 7 天退避重试 | 🟠 | 1 | ✅ 完成 |
| X5 | 窄屏布局 | 🟠 | 2 | ✅ 完成（680px 下 Tab 横向滚动、Header 两行、表格横向滚动；<480px 卡片单列） |
| C1 | 后端公共 HTTP/FRED/同步框架 | 🟠 | 3 | ✅ 完成（3A：ThrottledHttp、FredApi、SyncRunner、FetchLogStore、ObservationWriter） |
| C2 | 前端共享图表/工具/通用组件 | 🟠 | 3 | ✅ 完成（`shared/charts`、`shared/utils`；SyncPanel、ManualSeriesCard、useSyncWatcher） |
| C3 | 同步 runId，toast 准确 | 🟠 | 3 | ✅ 完成（3A 后端 runId 汇总；3B 按 runId 跟踪，只报告本页发起或看到过的轮次，每轮一次） |
| C4 | 统一新鲜度与源健康度的显示 | 🟠 | 2 | ✅ 完成（卡片"滞后 N 天（正常 ≤ M 天）"，过期标 ⚠；连续失败 ≥ 2 次顶部横幅 + 重试该源；设置抽屉"序列新鲜度"表） |
| C5 | 拆分"重新加载"和"立即同步" | 🟠 | 2 | ✅ 完成（⟳ 只重读缓存；"立即同步"为全源增量，pill 显示中文源名与进度） |
| C6 | 响应式 Header 与 Tab | 🟠 | 2 | ✅ 完成（共用 MacroHeader / MacroTabBar；复制给 AI + 下载 .md 合并为 split button） |
| C7 | Tab 状态写进 URL | 🟠 | 2 | ✅ 完成（tab / view / panel / custom 查询参数，刷新与返回保留） |
| C8 | 趋势面板折叠/懒加载/点击定位 | 🟠 | 2 | ✅ 完成（目录 + 折叠 + IntersectionObserver；卡片定位预设面板；后端 >10 年按周、>30 年按月降采样） |
| C9 | 指标 ⓘ 说明 | 🟠 | 2 | ✅ 完成（共用 InfoPopover：是什么 / 为什么重要 / 方向 / 阈值·数据源·发布滞后；点击 / 轻触可用） |
| C10 | 涨跌好坏着色、变化口径 | 🟡 | 2 | ✅ 完成（按阈值方向 / 估值方向着色恶化 / 改善；后端返回 changeBasis，月频不再和自己比，盈利卡按上月 / 上季取点） |
| C11 | 单位统一 | 🟡 | 2 | ✅ 完成（formatUsdBn 自动十亿 / 万亿美元，变化量带单位；坐标轴整轴统一单位，标题改"（美元）"） |
| C12 | 查询缓存策略 | 🟡 | 3 | ✅ 完成（catalog / episodes 不自动过期、series 5 分钟；手动序列只让相关查询失效；编辑器改用 `/observations`） |
| C13 | 时区统一 | 🟡 | 3 | ✅ 完成（Clock bean + `MarketDates.today`，数据窗口用纽约日期；周报截止仍按北京时间） |
| L-U1 | 红点去抖与分级 | 🔴 | 1 | ✅ 完成（可能性跨日去抖、按类型着色、tooltip 显示最新提醒；提醒页可静音"可能性变化"；点红点直达 `?tab=qe&view=alerts`） |
| L-U2 | 部分源失败时不评估提醒 | 🔴 | 1 | ✅ 完成 |
| L-U3 | 合并结论区、统一信号用词 | 🟠 | 2 | ✅ 完成（当前判断 / 主要驱动 / 本周变化一个结论区，含放水阶段与升级可能性；总览与雷达统一红 / 黄 / 绿 + 图例） |
| L-U4 | 精简 Tab、雷达卡片折叠 | 🟠 | 2 | ✅ 完成（4 个 Tab；散点并入趋势图；设置进 ⚙ 抽屉；雷达每层只展开红/黄卡；总览重复卡改为链接） |
| L-U5 | 自定义面板单位限制与标准化 | 🟡 | 2 | ✅ 完成（原值模式第三种单位置灰；新增 z-score / 变化率模式，两个模块共用） |
| L-U6 | 加载/错误状态 | 🟡 | 2 | ✅ 完成（骨架卡片 / 骨架图；错误显示原因 + 重试） |
| L-U7 | 利差卡日期早于源日期（待确认） | 🟡 | 2 | ✅ 完成（不是 IORB 滞后：SOFR 等次一工作日发布，源日期来自当天公布的操作数据；已在 ⓘ 注明） |
| L-D1 | changeOver 过期检查 | 🔴 | 1 | ✅ 完成（起点容差 10 天） |
| L-D2 | 雷达信号过期判定 | 🔴 | 1 | ✅ 完成（日 10 / 周 21 / 月 75 天；阶段引擎 21 天） |
| L-D3 | 可能性按组计数 + 回测 | 🟠 | 4 | ✅ 完成（4B：金融压力 / 资金面 / 宏观 / 意图四组；7 段回测可能性 6/7、阶段 7/7，窗口外"高" 22.7% → 6.6%、"中"及以上 79% → 33%；回放页展示命中率，`/qe-radar/backtest`） |
| L-D4 | 净流动性统一口径 | 🟠 | 4 | ✅ 完成（4B：WALCL − WTREGEN − WLRRAOL，H.4.1 周三精确对齐，缺项不计算；新增 TGA_WED / RRP_WED，FRED 缺时自动 FULL；UI 写明公式） |
| L-D5 | SOMA 求和改用容差 join | 🟠 | 4 | ✅ 完成（4B：两序列并集日期 as-of，容差 7 天） |
| L-D6 | 收紧联储文本分类器 | 🟠 | 4 | ✅ 完成（4B：EMERGENCY 需"设立 / 扩大 / new … facility"等，排除 SRF / FIMA；排除词整词匹配；版本号触发重分类；文本信号引用触发句） |
| L-D7 | IORB 与 FFTR 交叉校验 | 🟡 | 4 | ✅ 完成（4B：FFTR 调整后 IORB 未更新时暂停 IORB 利差；总览与卡片告警） |
| L-D8 | 回放文本按区间查询、硬编码阈值、FULL 清理 | 🟡 | 4 | ✅ 完成（4B：文本按日期区间；固定参数只读展示于设置页；FULL 按序列返回区间清理未覆盖的旧行） |
| L-B1 | 雷达计算缓存 | 🔴 | 3 | ✅ 完成（随 2A 提前：按日期 + 阈值 + FRED 配置缓存，同步完成失效；约 2.8 秒 → 60 毫秒） |
| L-B2 | Dashboard N+1 查询 | 🟠 | 3 | ✅ 完成（原始输入一次 IN 预取；源状态 3 条分组 SQL；EXISTS） |
| L-B3 | 源级重试、分块写入 | 🟠 | 3 | ✅ 完成（失败 30 秒后本轮重试一次，catch-up 除外；每 5000 行一个事务） |
| L-B4 | FULL 重建只针对缺失的源 | 🟠 | 3 | ✅ 完成（只对缺数据的源做 FULL，每源每天最多 2 次） |
| L-B5 | 告警评估加事务 | 🟡 | 3 | ✅ 完成（TransactionTemplate 包住状态与提醒写入） |
| L-B6 | 拆分 QeRadarService | 🟡 | 3 | ✅ 完成（QeRadarData / QeAssessmentService / QeReplayService / FedTextQueryService） |
| L-F1~F3 | 前端状态机/重新挂载/CSS | 🟡 | 3 | ✅ 完成（useSyncWatcher；区间写进 `?range=`；共享 Settings.module.css，删除失效规则） |
| L-F4 | 自上次访问以来的变化、阶段变化桌面通知 | 🟡 | 5 | ✅ 完成（5：结论区新增"上次访问以来"，对比基线在一次浏览器会话内固定；`DesktopNotifier` 每 5 分钟检查一次，只通知阶段变化） |
| L-F5 | 周报嵌入雷达阶段与阶梯图 | 🟡 | 5 | ✅ 完成（5：`WeeklyReport.radar` 随快照冻结；近 52 周阶梯色带；Markdown 导出包含近一年阶段） |
| L-T1 | 流动性两个 controller 的 `@WebMvcTest` | 🟡 | 5 | ✅ 完成（5：`LiquidityControllerTest`、`QeRadarControllerTest`） |
| V-F5 | 估值阈值提醒 | 🟡 | 5 | ✅ 完成（5：V9 规则表与提醒表；内置温度跨档、温度 ≥ 80、实际 ERP < 0 三条规则，带回差和跨日确认；支持自定义规则；首页红点；可选桌面通知） |
| C14 | CSV 导出 | 🟡 | 5 | ✅ 完成（5：两个模块都有 `/series.csv`（不降采样、带 BOM），每个面板标题栏可导出，温度历史也可导出） |
| V-U1 | 首屏结论 + 要点 | 🔴 | 2 | ✅ 完成（温度横幅下 3~5 条要点：最贵 / 最便宜分量、较 1 个月前变化及主因、数据滞后；分量表折叠进"展开计算明细"） |
| V-U2 | 温度计算说明 | 🔴 | 2 | ✅ 完成（温度条旁"温度如何计算"：窗口与样本起点、各分量排序基准、等权、缺失处理、档位） |
| V-U3 | 温度历史 | 🟠 | 5 | ✅ 完成（5：1990 年起月度温度图，按温度分档统计 1/3/5/10 年实际全收益，附 1891 年起 CAPE 分档对照；`/temperature/history`；另加 CAPE 隐含 10 年回报 `/implied-return`） |
| V-U4 | 多市场 Tab 跟随窗口 | 🟠 | 2 | ✅ 完成（区间图默认跟随 Header 窗口，可临时切换；删除后端无用 `window` 参数） |
| V-U5 | 手动录入体验 | 🟠 | 5 | ✅ 完成（5：钉到总览（V9 `pinned`），可分页（500 条）和直接编辑，Excel 粘贴（Tab、斜杠日期、千分位、%、表头），标题旁显示最新值；手动序列可设阈值提醒） |
| V-U6 | FactSet 手动兜底 | 🟠 | 5 | ✅ 完成（5：缺远期 PE 的周可手动录入并记为 `MANUAL`，回补计划会跳过；簿记按状态筛选；回补进度条和预计剩余时间） |
| V-U7 | 图表区间、σ 带、dataZoom | 🟡 | 2 | ✅ 完成（均值 / p90 / σ 带只画样本期；远期 PE、实际 ERP 加 μ±σ；末值标签；dataZoom 原已存在） |
| V-U8 | 象限结论规则化要点 | 🟡 | 2 | ✅ 完成（盈利修正转负、ERP < 0、EPS 同比为负、RSP/SPY 3 个月走弱 / 改善、VIX 极值） |
| V-U9 | 错误状态与源名映射 | 🟡 | 2 | ✅ 完成（错误显示原因 + 重试；同步 pill 与 toast 用中文源名） |
| V-D1 | 温度样本期一致性 | 🔴 | 1 | ✅ 完成（1：样本起点相差 >5 年时警告；4A："温度如何计算"中可切换"共同样本期"，`GET /temperature?sample=common`） |
| V-D2 | 巴菲特指标前视偏差 | 🟠 | 4 | ✅ 完成（4A：日度值只用当日已发布的数据，Z.1 季末 +70 天、GDP 季末 +30 天；季度官方口径不变） |
| V-D3 | 抓取完整性校验 | 🟠 | 4 | ✅ 完成（4A：同日值偏差 >25% 丢弃并保留旧值、行数 <90% 已存、日期断档 → PARTIAL；multpl EPS/SPS/BVPS 设范围并统计丢弃行） |
| V-D4 | FactSet 字段命中率监控 | 🟠 | 4 | ✅ 完成（4A：404 误判防护、周三文件名、2017/2022/季前措辞、无估值周仍取其它字段；V8 簿记加缺失字段与解析版本，旧周自动重读；设置页字段命中率表；单轮 12 分钟上限） |
| V-D5 | worldperatio 缺日告警 | 🟠 | 4 | ✅ 完成（4A：漏抓 ≥ 2 个工作日时 PARTIAL 并列出日期；官方备用源未做） |
| V-D6 | ERP 口径说明 | 🟡 | 4 | ✅ 完成（4A：图例写公式，ⓘ 与面板说明三种口径的差异） |
| V-D7 | 估算标注、丢点计数、分解合计线、动态滞后 | 🟡 | 4 | 🟦 部分完成（4A：分位"（估算）"+ 锚点日期、远期 ERP 丢点记日志、远期分解改用隐含 EPS 并说明交叉项；动态滞后在阶段 5 暂缓：需要先记录每个点首次入库的时间 `first_seen_at`） |
| V-B1 | 拆分 MvSyncService | 🟠 | 3 | ✅ 完成（FactsetBackfillPlanner、MvSyncScheduler、FetchLogStore、ObservationWriter） |
| V-B2 | Dashboard 缓存与查询合并 | 🟠 | 3 | ✅ 完成（按窗口缓存，同步完成 / 手动数据变更时失效；约 2.3 秒 → 30–150 毫秒） |
| V-B3~B6 | multpl 增量、退避、无用 API、输入校验 | 🟡 | 3 | ✅ 完成（B3 增量只写近 2 年；B4 catch-up 只重试 FAILED 源并指数退避；B5 已在 2B 删除 `window` 参数；B6 日期 1800 年至今、≤ 5000 条） |
| V-F1~F4 | 跨 feature 引用、变量遮蔽、拆分文件、类型 | 🟡 | 3 | ✅ 完成（估值模块不再引用 liquidity 内部代码；pctWindow；mvFormat / mvUtils / mvAiSummary；`Point` 与源名联合类型） |

状态图例：⬜ 待办　🟦 进行中　✅ 完成　⏸ 搁置

> 阶段 5 之后还剩的问题和新发现（`SPX_EPS` 口径、multpl 失败、动态滞后、新数据源等）见 [follow-up-backlog.md](./follow-up-backlog.md)。
