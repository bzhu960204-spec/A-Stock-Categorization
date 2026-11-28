# scripts — 估值数据抓取脚本

应用本身不联网拉取估值比较（`/valuation`）的快照数据。这两个脚本在命令行批量抓取美股估值数据，输出可直接粘贴到估值比较页「↑ 导入 JSON」的文件（格式见 [docs/valuation-snapshot/import-format.md](../docs/valuation-snapshot/import-format.md)）。

两者输出格式相同，数据源与覆盖字段不同，可按需选用或组合（先用一个脚本「新增」，再用另一个的输出走「更新模式」补字段——更新模式下为 `null` 的字段会保留原值）。

| | `fetch-valuations.mjs` | `fetch_valuations.py` |
|---|---|---|
| 运行环境 | Node.js（无额外依赖） | Python 3 + `pip install -r scripts/requirements.txt`（requests、BeautifulSoup） |
| 数据源 | [Financial Modeling Prep](https://financialmodelingprep.com/developer/docs/) API | 抓取 stockanalysis.com 网页 |
| API Key | 需要 `FMP_API_KEY`（免费 250 次/天） | 不需要 |
| PE / PS（TTM） | ✅ | — |
| NTM PE / PS | 视 FMP 套餐 | — |
| FCF 倍数 | ✅ | ✅（EV/FCF TTM） |
| 季度毛利率 / 净利率 | ✅ | ✅ |
| 4 年 ROIC | ✅ | ✅ |
| 速度 | 快 | 慢（每页间隔约 1.5 秒，遇限流自动等待重试） |
| 适合 | 有 FMP Key，要估值倍数 | 没有 Key，主要要利润率与 ROIC |

两者都不抓 Fwd FCF 倍数（输出为 `null`）；A 股请在页面手动录入。

## 用法

```bash
# FMP（Key 优先级：--key 参数 > 环境变量 FMP_API_KEY > 根目录 .env 中的 FMP_API_KEY）
node scripts/fetch-valuations.mjs AAPL MSFT GOOGL
node scripts/fetch-valuations.mjs --tickers AAPL,MSFT --key YOUR_FMP_KEY

# stockanalysis.com
pip install -r scripts/requirements.txt
python scripts/fetch_valuations.py AAPL MSFT NVDA
python scripts/fetch_valuations.py AAPL --output my-output.json
```

默认输出到仓库根目录的 `valuation-import-YYYY-MM-DD.json`（已在 `.gitignore` 中忽略），`notes` 字段会标注拉取日期与来源。打开文件，复制全部内容，粘贴到估值比较页的导入框即可。

> 两个脚本都依赖第三方接口 / 网页结构，对方改版时可能失效，届时请以脚本控制台输出为准排查。
