# A Stock Stock Card

个人投资研究工作台：在一个本地网页应用里整理个股档案、行业研报、投资想法与交易复盘，并监测美元流动性和美股估值的冷热。数据保存在本机 H2 数据库中，单人使用、无需登录。

## 功能模块

| 分组 | 模块 | 说明 |
|------|------|------|
| 研究 | 个股信息 `/stocks` | 公司档案（业务、客户、竞争、优劣势…）、分类标签、研究价值评级、研究文档、财报分析、产业链、操作时间线 |
| | 行业研报 `/research` | 按行业整理研报，富文本编辑、评分、分类筛选、归档 |
| | 技术周期 `/techcycle` | 记录技术 / 板块的发展阶段时间轴 |
| 宏观 | 美元流动性监测 `/liquidity` | SOFR、准备金、ON RRP、TGA 等指标的状态灯、趋势图、周报与 QE 雷达（见下文） |
| | 美股估值监测 `/market-valuation` | CAPE、巴菲特指标、ERP、远期 PE 等汇总为估值温度计（见下文） |
| 记录 | 赚钱 Idea `/ideas` | 想法与投资逻辑，文件夹分类、评分、附件、评论、全文搜索 |
| | 交易记录 `/trades` | 交易复盘与经验总结 |
| | 估值比较 `/valuation` | 各公司不同时点的估值快照（PE / PS / 利润率 / ROIC…）横向对比 |
| 时间线 | 市场日历 `/calendar` | 影响市场的重要事件，按月浏览、JSON 批量导入；事件会标注在宏观图表上 |
| | 财报日历 `/earnings-calendar` | 拉取美股大盘股财报日程，按板块筛选、记录财报笔记 |
| 系统 | 归档中心 `/archive` | 集中查看与恢复已归档的股票、研报、Idea |

## 快速开始

需要 JDK 17、Maven、Node.js（Windows 下用仓库根目录的 `.cmd` / `.ps1` 脚本）。

```powershell
copy .env.example .env   # 按需填写 API Key，见下文「配置与启动」
.\start-dev.cmd          # 开发模式：后端 8085 + Vite 5173，浏览器打开 http://localhost:5173（端口被占用时自动顺延并提示）；在该窗口按 Ctrl+C 停止
.\stop-dev.ps1           # 从另一个窗口停止开发服务（后端正常关闭数据库；端口不是 8085 / 5173 时用 -BackendPort / -FrontendPort）

.\build-prod.cmd         # 生产构建（前端 dist + 后端 JAR）
.\start-prod.cmd         # 生产模式：单端口 http://localhost:8080；在该窗口按 Ctrl+C 停止
```

停止时请用上面的方式：后端会先关闭 Spring 与连接池，让 H2 正常写完并关闭数据库文件。不要在任务管理器中结束 `java.exe`，也不要用 `Stop-Process -Force`：强制结束可能丢失最近几秒到几十秒内已经提交的修改（见改进计划 D2c）。`stop-dev.ps1` 通过 `POST /api/admin/shutdown`（只接受本机请求）关闭后端，最多等待 30 秒，超时才强制结束；端口上的程序如果不响应这个请求（不是本应用），会保持运行。

## 技术栈

- **后端**: Java 17 + Spring Boot 4.2 + JPA/H2 + Flyway + REST API
- **前端**: React 19 + TypeScript + Vite，react-router（每个模块一个 URL，按需懒加载）、TanStack Query（数据请求）
- **富文本编辑器**: Tiptap (Notion 级别的所见即所得编辑器)，实现说明见 [docs/editor/README.md](docs/editor/README.md)；Markdown 统一用 marked + DOMPurify 渲染

## 前端开发约定

- 路由：`/stocks`、`/research`、`/techcycle`、`/ideas`、`/trades`、`/valuation`、`/liquidity`、`/market-valuation`、`/calendar`、`/earnings-calendar`、`/archive`（及 `/archive/stocks|reports|ideas`），浏览器前进/后退、刷新、直接打开链接均可用；prod 模式下后端会把未知路径回退到 `index.html`。
- 目录按功能逐步迁移：`src/features/<模块>/`（如 `stocks`、`valuation`、`ideas`、`trades`、`research`、`calendar`、`techcycle`、`earnings`）、`src/shared/`（通用组件、hooks、Markdown、图片上传）、`src/app/`（Provider、路由辅助）。
- 样式：每个模块用自己的 CSS Modules（`*.module.css`，类名用 camelCase，如 `styles.sidebar`）。全局样式只有 `src/styles/` 下三个文件：`theme.css`（各主题的 CSS 变量）、`base.css`（重置与元素默认样式）、`shared.css`（跨模块共用的类，包括宏观模块直接使用的 `app-container`、`glass-header`、`modal-overlay`、`glass-modal`、`cancel-btn`、`confirm-btn` 等，改动前需检查 `/liquidity`、`/market-valuation`）。只被一个模块使用的样式不要再放进全局文件；`active`、`filled` 这类状态类在模块里写成 `:global(.active)`。
- 交互反馈：统一使用 `useToast()` / `useConfirm()`（`src/shared/ui/feedback`），不要再用 `window.alert` / `window.confirm`；后端错误用 `api.ts` 的 `getErrorMessage` 显示（后端返回 `{message}`）。
- 数据请求：新代码优先用 TanStack Query（`useQuery` + `queryKey`），写操作后 `invalidateQueries`；参考 `src/features/stocks/useStockData.ts`。「文件夹 + 文档列表」类模块（Idea、交易）共用 `src/features/docs/`：模块只需提供一个 `DocSource`（API 适配），列表 / 搜索 / 弹窗 / 写操作由共用 hooks 处理。

## 配置与启动

1. 复制 `.env.example` 为 `.env`，按需填入 `TWELVEDATA_API_KEY`、`EASTMONEY_TOKEN`、`FRED_API_KEY` 等（`.env` 已被 git 忽略，**切勿提交密钥**）。后端启动时会自动读取根目录 `.env`。`TWELVEDATA_API_KEY` / `FRED_API_KEY` 也可以在首页「⚙ 设置」里保存，界面保存的值优先于 `.env`。
2. 开发模式：`start-dev.cmd`（启用 `dev` profile，H2 Console 位于 `/h2-console`）。
3. 生产模式：`build-prod.cmd` 构建后运行 `start-prod.cmd`（单端口，H2 Console 关闭）。
4. 默认只监听本机 `127.0.0.1`。应用没有登录认证，如确需让局域网其他设备访问，可给启动脚本加 `-Lan` 参数。

## 测试

```bash
cd backend && mvn test        # 后端（JUnit 5，使用内存 H2，不会影响 ./data）
cd frontend && npm test       # 前端（Vitest）
cd frontend && npm run lint   # ESLint
```

推送或提 PR 时 GitHub Actions（`.github/workflows/ci.yml`）会自动运行以上检查，以及下面的格式检查。

## 代码风格

```bash
cd backend && mvn spotless:apply     # 格式化 Java（palantir-java-format）；mvn verify 会检查
cd frontend && npm run format        # 格式化前端（Prettier，见 .prettierrc.json）；npm run format:check 只检查
```

- 编辑器基础设置见根目录 `.editorconfig`。`frontend/src/shared/ui/macro/` 与编辑器粘贴测试的 `__fixtures__` 不参与 Prettier（见 `frontend/.prettierignore`）。
- 全量格式化的提交记录在 `.git-blame-ignore-revs` 中，GitHub 的 blame 会自动跳过；本地执行一次 `git config blame.ignoreRevsFile .git-blame-ignore-revs` 即可同样生效。

## API 文档与生成类型

- dev profile（`start-dev`）下可打开 `http://127.0.0.1:8085/swagger-ui.html`，OpenAPI 描述在 `/v3/api-docs`；默认 / 生产环境关闭。
- 技术周期（`/api/tech-cycles`）的前端类型由 OpenAPI 生成（试点，见 `frontend/src/shared/api/`），其余模块仍为 `api.ts` 中的手写类型。改了相关后端接口后：

```bash
cd backend && mvn test -Dtest=OpenApiContractTest -Dopenapi.update=true   # 更新 frontend/src/shared/api/openapi.json
cd frontend && npm run gen:api                                          # 重新生成 schema.d.ts
```

  不更新时后端 `OpenApiContractTest` 会失败，CI 也会检查 `schema.d.ts` 是否与之一致。
- 后端模型的可空约定：类加 `@NullMarked`（JSpecify）表示响应里每个属性都会出现，只有标 `@Nullable` 的字段可能为 `null`（见 `config/OpenApiConfig`）。

## 数据备份与恢复

数据由两部分组成：H2 数据库 `backend/data/stockdb.mv.db`，以及文件目录 `backend/data/files/`（`app.files.dir`：Idea 附件在 `idea-attachments/`，编辑器图片在 `images/`；库中只保存文件的相对路径）。备份 zip 同时包含这两部分，文件在 `files/` 下；数据库部分有两种形式：

- **在线备份**（自动备份，以及应用运行中执行 `backup-db.cmd`）：`stockdb.sql`，是整个库在同一时刻的 SQL 导出（H2 `SCRIPT`，在一个快照事务中完成，导出期间不阻塞写入），另附 `backup-info.properties`（H2 版本、库结构版本）。没有使用 H2 `BACKUP TO`：它直接拷贝正在使用的库文件，在大库上得到的副本可能停留在几十秒前的状态（见改进计划 D2b）。
- **离线备份**（应用停止时执行 `backup-db.cmd`）：直接打包 `stockdb.mv.db`。应用正常关闭后库文件是完整的。

- **自动备份**：应用运行时每小时检查一次，若最近一次备份已超过 24 小时，则自动生成在线备份 `backend/data/backups/stockdb-<时间>.zip`，保留最近 14 份（见 `application.properties` 中的 `app.backup.*`）。
- **手动备份**：运行 `backup-db.cmd`。应用运行中会调用 `POST /api/admin/backups` 在线备份；应用未运行时离线打包数据库文件和 `files/`。
- **恢复**：先停止应用，运行 `restore-db.cmd <zip 文件名或路径>`（不带参数时列出最近的备份）。脚本会先把当前的库和 `files/` 移到 `backend/data/pre-restore-<时间>/`，再恢复数据库和 `files/`；恢复失败时会把原来的库和文件放回去。在线备份由 H2 `RunScript` 重建数据库，使用备份中记录的 H2 版本（从 `~/.m2` 或 `backend/target/*.jar` 中查找，需要 Java）；数据库用户名与密码取自 `DB_USERNAME` / `DB_PASSWORD`（环境变量或 `.env`，默认 `sa` / 空）。离线备份和 D2b 之前的备份直接解压 `stockdb.mv.db`。附件改为文件存储（D3）之前的旧备份没有 `files/`，附件仍在库中，启动时会由 Flyway V11 自动移出。

## 数据导出

首页 ⚙ 设置 →「数据」→「导出全部数据」（即 `GET /api/admin/export`），下载 `stockcard-export-<时间>.zip`，内含你录入的全部内容，可以脱离本应用阅读或迁移到其他工具：

- `manifest.json`：格式版本、库结构版本、各表条数，以及各目录的说明；
- `data/<表名>.json`：每张表一个文件，每行一个对象，键为数据库列名，表之间通过 id 关联；
- `files/`：Idea 附件；`images/`：编辑器中粘贴的图片（正文中以 `/api/images/<id>` 引用）；
- `readable/`：便于阅读的副本，入口为 `readable/index.html`。股票档案、文档、产业链、财报是 Markdown（`.md`），Idea、交易、研报是 HTML；图片与附件链接都指向 zip 内的文件。

不导出：可以重新同步的行情与宏观数据（只导出手动序列的观测值、阈值、周报快照、告警规则与手动录入的 FactSet 远期 PE）、同步日志与雷达状态、财报日历条目，以及 API Key（代理设置会导出）。导出不能代替备份，导出文件也不能导回本应用（导入功能尚未实现）；恢复请用上面的 `restore-db.cmd`。新增数据表时，需要在 `DataExportService` 中归类（全部导出、部分导出或不导出），否则 `DataExportServiceTest` 会失败。

## 数据库结构变更（Flyway）

表结构由 Flyway 管理（`backend/src/main/resources/db/migration`），Hibernate 只做校验（`ddl-auto=validate`）。

- **修改实体（新增/修改字段或表）时**，必须新增一个迁移脚本，例如 `V5__add_stock_tags.sql`，否则启动会因 schema 校验失败而退出。
- **已发布的迁移脚本不要修改**，有问题就再加一个新版本修正。
- 引入 Flyway 之前创建的旧库，首次启动时会自动标记为 V1（不会重新执行 `V1__baseline.sql`），然后继续执行后续迁移。
- 数据迁移也可以写成 Java 迁移（`backend/src/main/java/db/migration/V<n>__*.java`），例如 `V3__Extract_inline_images` 把旧内容里内嵌的 base64 图片转存到 `stock_images`，`V11` / `V12` 分别把附件和图片从数据库搬到 `data/files/`。
- **子表要加外键**：引用其他表的列（`*_id`）需在迁移里加外键，通常带 `ON DELETE CASCADE`（见 `V10__cascade_child_rows.sql`），删除父记录时由数据库清理子记录，Service 里不再手工逐表删除。`SchemaForeignKeysTest` 会检查这一点；确实不需要外键的列（如审计用的 `stock_timeline.stock_id`）要在该测试的白名单里写明原因。
- **列名规则**：字段名到列名沿用 Boot 3 的规则（`LegacySnakeCaseNamingStrategy`）——只在「小写-大写-小写」之间加下划线，所以 `stockId` → `stock_id`，但 `grossMarginQ1` → `gross_marginq1`、`ntmPE` → `ntmpe`。写迁移脚本时按这个规则命名列。

## 请求大小限制

- 编辑器粘贴/拖入的图片会立即上传到 `/api/images`，正文只保存 `/api/images/{id}`，因此 JSON 请求体只含文本：超过 `app.request.max-body-size`（默认 10MB）的非 multipart 请求返回 413。
- 文件上传（图片、Idea 附件）单个文件上限 20MB（`spring.servlet.multipart.max-file-size`），超出返回 413「上传文件过大」。

---

## 美元流动性监测（`/liquidity`）

追踪 SOFR、TGCR、EFFR、IORB、准备金、ON RRP、TGA、SRF、美联储购买短债（RMP）、高收益债利差等美元流动性指标：总览状态灯、趋势图、复刻高盛 Exhibit 5 的准备金散点图、周报（可保存快照、导出 Markdown）。设计与口径详见 [docs/liquidity-monitor/design.md](docs/liquidity-monitor/design.md)。

**外部数据源**（后端定时同步，每天 09:30 / 22:30 北京时间增量同步；首次启动观测表为空时约 2 分钟后自动全量回填 2018 年至今）：

| 数据源 | 内容 | API Key |
|---|---|---|
| 纽约联储 Markets API | SOFR / TGCR / BGCR / EFFR、回购与逆回购、美联储购买国债 | 不需要 |
| 美国财政部 Fiscal Data | TGA 余额（DTS） | 不需要 |
| FRED | IORB/IOER、准备金、银行总资产、美联储总资产、高收益债利差 | 需要（免费申请：<https://fredaccount.stlouisfed.org/apikeys>） |

- FRED Key 通过 `.env` 的 `FRED_API_KEY` 或首页「⚙ 设置」配置；**没有 Key 时 FRED 数据源会被跳过**，其余数据源照常工作，依赖 IORB / 准备金的指标会提示「需要 FRED API Key」。
- 在模块的「设置」页可以手动增量同步 / 全量重建、查看同步日志、修改状态灯阈值，并录入手动序列（如甲骨文 5Y CDS）。
- 配置项见 `application.properties` 中的 `app.liquidity.*`；`app.liquidity.enabled=false` 会关闭定时同步与启动补偿（手动同步不受影响）。
- 图表使用 ECharts，只在打开本模块时按需加载。

---

## 美股估值监测（`/market-valuation`）

监测美股整体估值冷热：席勒 CAPE、巴菲特指标、TTM / 远期 PE、PS、股息率、实际股权风险溢价（1/CAPE − TIPS）、盈利能力（EPS 同比、净利率、ROE、FactSet 每周增速与远期 EPS 修正）、多市场 PE 对比（标普 / 纳指 / 道指 / 罗素 / 中国 / 香港 / 日本）、回报拆解（估值扩张 vs 盈利增长）、PB–ROE 散点，并汇总为 0–100 的估值温度计。支持「复制给 AI」导出 Markdown 摘要。设计与口径详见 [docs/market-valuation/design.md](docs/market-valuation/design.md)。

**外部数据源**（每天 06:30 北京时间增量同步；首次启动约 2 分钟后自动全量回填；打开模块时若距上次成功同步超过 6 小时会自动刷新；FactSet 历史每次最多回填 60 周，由每小时的补偿任务逐步补齐）：

| 数据源 | 内容 | API Key |
|---|---|---|
| multpl.com | 标普 500 的 CAPE / PE / 股息率 / PB / PS / EPS / 每股销售额 / 每股净资产 | 不需要 |
| Yahoo Finance（非官方接口） | 指数与 ETF 日线（标普、纳指、道指、罗素、Wilshire 5000、VIX、SPY、RSP） | 不需要 |
| worldperatio.com | 7 个市场的当前 PE 与 1/5/10/20 年均值、标准差 | 不需要 |
| FactSet Earnings Insight（每周 PDF） | 远期 PE、EPS / 营收增速、超预期比例、目标价 | 不需要 |
| FRED | GDP、Z.1 股权市值、企业利润、10 年国债与 TIPS 收益率 | 需要（与流动性模块共用） |

- 没有 FRED Key 时 FRED 数据源被跳过，巴菲特指标、实际 ERP 等依赖它的指标会提示「需要 FRED API Key」。
- 日度估值是「价格 ÷ 隐含基本面」的估算（界面标注「估算」）；各数据源口径不同，不要互相比较数值。
- 配置项见 `application.properties` 中的 `app.market-valuation.*`；`app.market-valuation.enabled=false` 会关闭定时同步与启动补偿（手动同步与打开页面时的刷新不受影响）。

---

## 文档

| 文档 | 内容 |
|------|------|
| [docs/editor/README.md](docs/editor/README.md) | 富文本编辑器：代码结构、图片上传、粘贴模式与 ⋯ 菜单 |
| [docs/market-calendar/import-format.md](docs/market-calendar/import-format.md) | 市场日历 JSON 批量导入格式 |
| [docs/valuation-snapshot/import-format.md](docs/valuation-snapshot/import-format.md) | 估值比较：录入方式、JSON 导入格式与新增 / 更新模式 |
| [scripts/README.md](scripts/README.md) | 两个估值数据抓取脚本（FMP / stockanalysis.com）的区别与用法 |
| [docs/liquidity-monitor/design.md](docs/liquidity-monitor/design.md) | 美元流动性监测的设计与指标口径 |
| [docs/market-valuation/design.md](docs/market-valuation/design.md) | 美股估值监测的设计与指标口径 |
| [docs/project-improvement/project-improvement-plan.md](docs/project-improvement/project-improvement-plan.md) | 工程改进计划、进度与变更记录 |
