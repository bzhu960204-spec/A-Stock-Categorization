# 估值比较 — 数据录入与 JSON 导入

估值比较模块（`/valuation`）的快照有两种录入方式：手动新增 / 编辑，或批量导入 JSON。应用本身不联网拉取估值数据；需要批量生成 JSON 时，用 `scripts/` 下的抓取脚本（见 [scripts/README.md](../../scripts/README.md)），再把输出粘贴到导入框。

## 导入方式

点击页头的 **「↑ 导入 JSON」**，粘贴 JSON 后选择模式：

- **＋ 新增模式**：每条都新建一个快照；`ticker`、`companyName`、`snapshotDate` 必填。
- **↻ 更新模式**：按 `ticker` 匹配该公司**最近一条**快照并覆盖；`snapshotDate` 缺失时填今天；JSON 中为 `null` 或缺失的字段保留原值；找不到的 ticker 自动新增。

实现见 `frontend/src/features/valuation/valuationUtils.ts`（`parseImportJson`、`mergeImportIntoExisting`）。

## 格式（数组，支持多条）

```json
[
  {
    "ticker": "AAPL",
    "companyName": "Apple Inc.",
    "snapshotDate": "2026-05-16",
    "pe": 28.5,
    "ps": 7.2,
    "ntmPe": 25.0,
    "ntmPs": 6.8,
    "fcfMultiple": 32.0,
    "fwdFcfMultiple": 28.5,
    "grossMargin": 0.462,
    "grossMarginQ1": 0.465,
    "grossMarginQ2": 0.461,
    "grossMarginQ3": 0.458,
    "grossMarginQ4": 0.464,
    "netMargin": 0.241,
    "nonGaapNetMargin": 0.263,
    "netMarginQ1": 0.251,
    "netMarginQ2": 0.248,
    "netMarginQ3": 0.259,
    "netMarginQ4": 0.206,
    "ttmRoicY1": 0.28,
    "ttmRoicY2": 0.31,
    "ttmRoicY3": 0.35,
    "ttmRoicY4": 0.38,
    "notes": "可选备注，如数据来源、市场环境等"
  },
  {
    "ticker": "MSFT",
    "companyName": "Microsoft Corp.",
    "snapshotDate": "2026-05-16",
    "pe": 35.0,
    "ps": 12.5,
    "fcfMultiple": 40.0,
    "fwdFcfMultiple": 35.0,
    "grossMargin": 0.698,
    "grossMarginQ1": 0.701,
    "grossMarginQ2": 0.695,
    "grossMarginQ3": 0.698,
    "grossMarginQ4": 0.700,
    "netMargin": 0.352,
    "nonGaapNetMargin": 0.381,
    "netMarginQ1": 0.362,
    "netMarginQ2": 0.345,
    "netMarginQ3": 0.350,
    "netMarginQ4": 0.351,
    "ttmRoicY1": 0.22,
    "ttmRoicY2": 0.25,
    "ttmRoicY3": 0.27,
    "ttmRoicY4": 0.30
  }
]
```

> 单条记录也可以直接粘贴对象（不带外层数组）。

## 字段说明

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `ticker` | string | ✅ | 股票代码，自动转大写 |
| `companyName` | string | ✅ | 公司名称 |
| `snapshotDate` | string | ✅ | 快照日期，格式 `YYYY-MM-DD` |
| `pe` | number | | 市盈率（TTM） |
| `ps` | number | | 市销率（TTM） |
| `ntmPe` | number | | 前瞻市盈率（NTM） |
| `ntmPs` | number | | 前瞻市销率（NTM） |
| `fcfMultiple` | number | | FCF 倍数（FCF Multiple） |
| `fwdFcfMultiple` | number | | 前瞻 FCF 倍数（Forward FCF Multiple，页面简写 Fwd FCF Mul） |
| `grossMargin` | number | | 毛利率，填**小数**形式（如 `0.462` 表示 46.2%），为兼容旧数据保留 |
| `grossMarginQ1` | number | | 最早季度毛利率（小数），Q1–Q4 平均值显示为「毛利率(季均)」，悬停可查看四季明细 |
| `grossMarginQ2` | number | | 季度毛利率（小数） |
| `grossMarginQ3` | number | | 季度毛利率（小数） |
| `grossMarginQ4` | number | | 最新季度毛利率（小数） |
| `netMargin` | number | | 净利率，小数形式 |
| `nonGaapNetMargin` | number | | 扣非净利率（Non-GAAP Net Margin TTM），小数形式，页面简写「NG 净利率」 |
| `netMarginQ1` | number | | 最早季度净利率（小数），Q1–Q4 平均值显示为「净利率(季均)」 |
| `netMarginQ2` | number | | 季度净利率（小数） |
| `netMarginQ3` | number | | 季度净利率（小数） |
| `netMarginQ4` | number | | 最新季度净利率（小数） |
| `ttmRoicY1` | number | | 最早年 TTM ROIC（小数，如 `0.28` 表示 28%） |
| `ttmRoicY2` | number | | 次早年 TTM ROIC（小数） |
| `ttmRoicY3` | number | | 次新年 TTM ROIC（小数） |
| `ttmRoicY4` | number | | **最新年** TTM ROIC（小数），表格中直接显示此值，悬停可查看 Y1–Y4 全部历史 |
| `notes` | string | | 备注 |
