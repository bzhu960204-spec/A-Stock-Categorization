# 项目改进评估与优化路线图

> 评估日期：2026-11-01
> 评估范围：`backend/`（Spring Boot）、`frontend/`（React + Vite）、`scripts/`、启动/构建脚本、文档与工程化
> 使用方式：每一项都有编号（如 `D1`、`F3`），后续我们按 [第 9 节路线图](#9-分阶段优化路线图) 逐项推进，并在 [第 10 节追踪表](#10-进度追踪表) 中更新状态。
>
> **定位（2026-11-28 调整）**：本项目是个人单机使用的工具，**不考虑安全加固与多人/多设备访问**。相关事项已从计划中移除或关闭，只保留对稳定性、可维护性和个人使用体验有价值的内容。
>
> **宏观监测模块**：美元流动性监测（`/liquidity`）与美股估值监测（`/market-valuation`）在本计划评估之后新增，其设计与优化由 `docs/liquidity-monitor/`、`docs/market-valuation/`、`docs/macro-optimization/` 管理。本计划的工作**可以**影响它们（如带来正面收益），但**不能改坏它们**，防护要求见 [1.1 节](#11-对宏观监测模块的影响与防护)。

---

## 1. 现状快照

| 维度 | 现状 |
|------|------|
| 后端 | Spring Boot 3.2.5 / Java 17 / JPA + H2 文件库，约 70 个 Java 文件、14 个 Controller、11 个 Service |
| 前端 | React 19 + TypeScript 6 + Vite 8，约 45 个源文件，无路由库，无状态管理库 |
| 最大文件 | `ValuationModule.tsx` 1363 行、`DocumentCenterModal.tsx` 680 行、`IdeaModule.tsx` 654 行、`App.css` **7033 行** |
| 类型检查 | `tsc -b` ✅ 通过 |
| ESLint | ❌ **46 个问题（44 error / 2 warning）**，主要是 `react-hooks/set-state-in-effect`(21)、`react-hooks/refs`(12) |
| 构建产物 | 单个 JS chunk **1.34 MB（gzip 400 KB）**，Vite 报大 chunk 警告 |
| 自动化测试 | ❌ 前后端均为 **0 个测试** |
| CI | ❌ 无 `.github/workflows` |
| 部署形态 | 个人单机使用；prod 模式单端口（Spring 托管前端 dist） |

**总体评价**：功能丰富、模块划分直观、Service 层已有一定抽象（如 `StockService` 的时间线审计、`GlobalExceptionHandler` 统一错误格式、`@EntityGraph` 防 N+1），说明已经做过一轮重构。主要短板集中在 **测试/CI 缺失、前端大组件与打包体积、数据库演进与备份、配置管理** 四个方面。

> 注：上表为 2026-11-01 评估时的快照，之后的变化见第 10、11 节。

### 1.1 对宏观监测模块的影响与防护

**两个模块的现状（2026-11-28）**：代码集中在 `frontend/src/features/liquidity/`、`features/market-valuation/` 与后端 `service/liquidity/`、`service/marketvaluation/`、`service/common/`；前端已使用 TanStack Query + CSS Modules，迁移脚本为 V4–V9。

**安全网与盲区**：

| 层面 | 覆盖 | 能发现 |
|------|------|--------|
| 后端 | 约 330 个测试（计算、同步、各数据源客户端、Controller） | 接口、算法、同步逻辑被改坏 |
| 前端逻辑 | 约 100 个纯函数测试（含共享工具） | 数据转换、筛选、格式化被改坏 |
| 前端界面 | **无组件测试、无 E2E** | **样式 / 布局 / 按钮 / 图表配色变坏无法自动发现** |

**两个模块依赖的共享代码（改动时必须回归两个模块）**：

| 共享点 | 依赖方式 |
|--------|----------|
| 全局类（`src/styles/shared.css`，原 `App.css`） | 直接使用 `app-container`、`glass-header`、`header-left`、`app-title`、`header-right`、`icon-btn`、`modal-overlay`、`glass-modal`、`modal-actions`、`cancel-btn`、`confirm-btn`（2026-11-29 拆分 `App.css` 时逐个核对源码得出，比原先记录的 6 个多 5 个） |
| 主题 CSS 变量（`src/styles/theme.css`） | `shared/charts/chartPalette.ts` 读取 `--accent`、`--accent-2`、`--accent-3`、`--danger`、`--text-primary`、`--text-muted`、`--border`、`--border-mid`、`--panel-bg`、`--panel-bg-2` 给图表配色；变量缺失时**静默**退回默认色 |
| `app/queryClient.ts` 全局默认值 | 两个模块各自设置 `staleTime`，但继承 `refetchOnWindowFocus: false`、`retry: 1` |
| `api.ts` | Liquidity / Mv 的全部类型与请求函数 |
| `shared/ui/feedback`、`shared/hooks/useQueryParams`、`useSyncWatcher`、`shared/utils/*` | 直接调用 |
| `shared/ui/macro/`、`shared/charts/` | 仅这两个模块使用，视为模块自身代码，由宏观优化计划负责 |
| 后端 `HttpClientConfig`（`liquidityRestClient`、`marketValuationRestClient`，含代理设置；B11 前为 `*RestTemplate`）、`AppConfigService`（FRED Key）、`GlobalExceptionHandler`、Flyway | 直接依赖 |

**逐项风险判断**：

| 本计划事项 | 对宏观模块 | 风险 / 防护 |
|------------|------------|-------------|
| F4 / F2 其他模块收尾、B2 收尾、B3、B10、D3、F10、E1、E7 | 无影响 | — |
| F2 拆分 `App.css` | ⚠ 可能改坏界面（测试发现不了） | 上述全局类与主题变量视为公共 API，保留原名或两边同步迁移；拆分前后对两个模块各 Tab 截图对比（2026-11-29：✅ 已完成，公共类原名保留在 `styles/shared.css`，两个模块各 Tab 与设置面板截图逐像素一致） |
| 修改全局 `queryClient` 默认值 | ⚠ 行为变化（如切回窗口即重拉大量数据） | 不改全局默认值，差异化需求在单个 query 上设置 |
| B9 升级 Spring Boot / Flyway | ⚠ 影响最大：HTTP 客户端默认实现、超时 API、代理、Flyway V4–V9 | 独立分支；全量 `mvn test` + `LiquidityLiveCanaryTest`；在数据库副本上两个模块各跑一次同步；手动打开两个页面检查（2026-11-29：✅ 已升到 3.5.16，再升到 4.2.0，两次均按此验收；新增 `HttpClientConfigTest` 用真实 socket 守住三个 `RestTemplate` 的超时与按主机走代理；B11 迁移到 `RestClient` 后同样按此验收） |
| F7 / E4 OpenAPI | ⚠ 生成类型与手写类型在可空 / 枚举 / Map 上可能不一致，修编译错误时可能改到逻辑 | 先只引入 Swagger 文档；类型生成先在其他模块试点，不替换 Liquidity / Mv 类型（2026-11-29：✅ 已按此完成——Swagger 仅 dev 开启，试点为技术周期，宏观模块接口响应对比无变化；Idea / 交易迁移同样按此验收，宏观接口与 schema 对比无变化；其余业务模块迁移时 `MarketEvent` 改为生成类型，宏观趋势图只读取其中非空的 `eventDate` / `title`，宏观代码未改，两个模块各 Tab 与 main 对比一致） |
| E5 Prettier / Spotless | 不改变逻辑，但全量格式化会与进行中的宏观开发冲突、破坏 `git blame` | 宏观模块无进行中改动时单独一次提交，并加入 `.git-blame-ignore-revs`（2026-11-29：✅ 已按此完成，`88d7742`） |
| 新增 Flyway 迁移（D4 等） | ⚠ 与宏观计划**版本号冲突会导致应用无法启动** | 新增前查看当前最大版本号（目前 V12：V10 为 D4，V11 为 D3 的 Java 迁移 `db/migration/V11__Move_idea_attachments_to_files`，V12 为 D3b 的 Java 迁移 `db/migration/V12__Move_stock_images_to_files`；宏观计划下一个迁移请用 V13 起） |
| 第 8 节数据导入导出 | 正面 | 应包含宏观模块中手动维护的数据（手动序列、阈值、周报快照、告警规则）（2026-11-29：✅ 导出已包含，另含手动录入的 FactSet 远期 PE；只读取这些表，不改宏观代码） |

**通用验收（凡触及上表共享点的改动）**：`mvn test`、`npm test`、`npm run lint`、`npm run build` 全部通过，并手动打开 `/liquidity`、`/market-valuation` 的每个 Tab 及设置面板，确认无控制台错误、样式与图表配色正常。

---

## 2. 安全（个人项目，不再单独跟进）

原评估中的 S1–S7 安全项按个人单机使用的定位处理如下，**不再作为独立工作项**：

| 原编号 | 处理 |
|--------|------|
| S1 Key 硬编码 | 已移到 `.env`，便于配置，并入 E2；不再要求轮换 Key 或清理 Git 历史 |
| S2 `/api/config` 明文 Key | 已完成，关闭 |
| S3 关闭 TLS 校验 | 已删除自定义 TrustManager，作为代码简化并入 B4 |
| S4 局域网暴露 / H2 Console | 已完成（默认仅本机监听；H2 Console 只在 dev 开启），并入 E3；不引入认证 |
| S5 CORS | 已完成（仅 dev profile），并入 E3 |
| S6 请求体上限 | 已完成，作为图片存储优化的配套，并入 F8 / D3 |
| S7 导出 HTML 净化 | 删除（仅多用户场景需要） |

---
## 3. 数据可靠性与数据库演进

### D1 🟠 依赖 `ddl-auto=update`，没有版本化迁移
- 位置：[application.properties](../../backend/src/main/resources/application.properties#L12)、[StockClassifierApplication.java](../../backend/src/main/java/com/stockcard/StockClassifierApplication.java#L15-L24)
- 问题：`update` 不会删除/重命名列，无法做数据迁移，历史遗留字段（如 `Stock.strengthsWeaknessesLegacy`）会一直存在；每次启动都 `findAll()` 跑一遍 `migrateMarket`。
- 建议：引入 **Flyway**，以当前库结构作为 `V1__baseline.sql`，之后 `ddl-auto=validate`；一次性迁移脚本写成 SQL 迁移而非启动钩子。
- ⚠ 宏观模块防护：宏观计划也在新增迁移（V4–V9），新增前先查看当前最大版本号，避免重复导致启动失败。

### D2 🟠 没有备份机制，且数据库文件位于 OneDrive 同步目录
- 位置：[.gitignore](../../.gitignore#L13-L15) 注释说明 `backend/data` 通过 Junction 链接到 OneDrive
- 问题：H2 运行中文件被同步软件读写，存在损坏/冲突副本风险；没有任何备份/导出脚本。投资研究笔记是核心资产。
- 建议：
  - 新增 `backup-db.ps1`：使用 H2 `BACKUP TO 'xxx.zip'` 或 `SCRIPT TO` 生成带时间戳的备份，保留最近 N 份；
  - 或在应用内加一个 `@Scheduled` 每日备份；
  - OneDrive 中只放备份文件，活动库放本地目录。

### D3 🟡 二进制内容全部存数据库
- 图片（`StockImage`）、附件（`IdeaAttachment`）以 BLOB 存于 H2，文档 HTML 里还有 base64 图片。
- 影响：库文件膨胀、备份变慢、`findAll` 类查询加载大字段。
- 建议：短期统一走 `/api/images`（F8）；中期可考虑把附件落到文件系统 `data/files/`，库里只存路径。
- 2026-11-29：✅ 附件已落盘（详见第 11 节「D3」）。附件存放在 `app.files.dir`（默认 `./data/files`，即 `backend/data/files/`），库中只保存相对路径 `storage_path`；V11 迁移存量数据；备份 zip 同时包含 `files/`，新增 `restore-db.cmd`。图片（`stock_images`）仍存于库中（按约定本次不做）。
- 2026-11-29：✅ 图片也已落盘（D3b，详见第 11 节「D3b：图片落盘」）：文件在 `data/files/images/`，`stock_images` 只保存类型与 `storage_path`；V12 迁移存量（21 张，7.6 MB，逐字节核对）；`/api/images` 接口不变，备份 / 恢复脚本无需改动。至此库中已无 BLOB 列（导出遇到新的二进制列会直接报错，提醒补导出规则）。

### D2b 🟠 在线备份可能缺少最近的修改（D3 冒烟时发现，main 上已存在）
- 现象：H2 `BACKUP TO`（自动备份与 `backup-db.cmd` 在线模式都用它）在大库上会得到**过时**的快照。在真实库（43 MB）的副本上测试：插入后约 1 秒备份，15 次中 7 次、另一轮 12 次中 11 次缺少最近的提交，最早丢失的提交在备份前 42.6 秒；先执行 `CHECKPOINT` / `CHECKPOINT SYNC` 无改善（6/15、5/15）。小库（几十 KB）不出现。推测原因：新数据写在文件中间的空闲空间里，而文件头只是定期更新，所以拷贝出来的文件只能打开到上次更新文件头时的状态。
- 影响：备份可能缺少备份前一段时间内的修改；D3 之后，在快照时间点之后删除的附件，其记录仍在备份中，但文件已经不在了（恢复后下载会返回 404 和「附件文件不存在」）。**离线备份（应用正常关闭后打包）不受影响**。
- 建议：在线备份改用 `SCRIPT TO`（基于 MVCC 的一致逻辑导出），`restore-db` 同时支持两种格式；修复前，重要节点（合并、升级前）先停止应用，再运行离线的 `backup-db.cmd`。
- 2026-11-29：✅ 已按建议完成（详见第 11 节「D2b」）。冒烟时发现实际情况比上面更严重：在应用实例上，`BACKUP TO` 得到的往往是**这个实例打开数据库时的状态**——6 次在线备份全部缺少刚创建的 Idea，备份停留在启动前的 V10，连启动时 V11 的改动都不在其中。因此 D3 合并前（在线模式）生成的历史备份，可能缺少对应 dev 实例启动之后的全部修改；离线备份不受影响。

### D2c 🟠 停止应用的方式会丢失最近的写入（D2b 时发现，未修）
- 现象：`stop-dev.ps1` 与 `start-dev.ps1 -StopExisting` 用 `Stop-Process -Force` 结束后端，H2 没有机会正常关闭。在真实库副本上模拟：每秒提交一次，共 20 次，空闲 20 秒后强制结束进程，重新打开后只剩 **13/20** 次提交（最后约 7 秒到 27 秒前的提交丢失）。断电、蓝屏、任务管理器结束进程同理。
- 另外，`stop-dev.ps1` 默认结束 5173 和 **8080** 端口上的进程，而 dev 后端在 8085；这台机器上的 8080 是另一个项目（AI Knowledge Vault），执行后会误杀它，dev 后端反而不会停止。
- 建议：后端增加仅本机可用的优雅关闭方式（如 `POST /api/admin/shutdown` 调用 `SpringApplication.exit`，或在启动脚本中改用能触发关闭钩子的方式），停止脚本先请求优雅关闭、超时后才强制结束；端口改为 8085。
- 2026-11-29：✅ 已完成（详见第 11 节「D2c」）。**更正**：D2b 记录中「在 dev 后端控制台按 Ctrl+C 可正常关闭」的说法不对——旧的 `start-dev.ps1` 在后台作业中运行后端，Ctrl+C 只结束日志输出，随后 `Stop-Job -Force` 强制结束作业，实测仍丢失 1 条已确认的写入。修复后，Ctrl+C 与 `stop-dev.ps1` 都会正常关闭后端。

### D4 ⚪ 删除级联靠手工维护
- 位置：[StockService.delete](../../backend/src/main/java/com/stockcard/service/StockService.java)
- 说明：新增关联表时容易漏删。可在 Flyway 迁移中加外键 `ON DELETE CASCADE`，或用测试覆盖（见 T1）。

---

## 4. 后端架构与代码质量

### B1 🟠 分层不一致
- `ConfigController` 被 `StockLookupService` 注入使用（Service 依赖 Controller，方向反了）→ 抽出 `AppConfigService`。
- `ValuationController`、`EarningsCalendarController`、`ConfigController` 直接操作 Repository，且 `ValuationController` 用字段 `@Autowired` → 统一为 Controller → Service → Repository + 构造器注入。

### B2 🟠 直接用 Entity 作为请求体，缺少输入校验
- 位置：[StockController.createStock](../../backend/src/main/java/com/stockcard/controller/StockController.java#L29-L31)、[ValuationController.update](../../backend/src/main/java/com/stockcard/controller/ValuationController.java#L39-L49)
- 问题：前端误传或漏传字段时会直接覆盖数据库中的值（如 `id`、`archived`、`categories`、`market` 被意外改写/重置）；`GlobalExceptionHandler` 处理了 `MethodArgumentNotValidException`，但 **pom 中没有 `spring-boot-starter-validation`**，各处靠手写 `isBlank` 判断。
- 建议：引入 `spring-boot-starter-validation`，为写操作定义 Request DTO（Java `record` + `@NotBlank`/`@Size`/`@Min/@Max`）；Idea/Trade 已有 DTO，可作为模板推广。

### B3 🟡 Idea / Trade / Research 模块高度重复
- `IdeaController`/`TradeController` 的 Category CRUD、Payload、Dto、搜索、评分逻辑几乎一致（Idea 多了归档/附件/评论）。
- 建议：抽取通用的"分类 + 条目 + 评分 + 搜索"基础 Service/Controller，或至少抽公共 DTO 映射工具，降低后续维护成本。
- 2026-11-29：✅ 完成（分支 `refactor/b3-idea-trade-common`，见第 11 节「B3」）。后端新增 `DocEntryService` / `DocEntryController` 泛型基类与共享 DTO，Idea 只保留归档 / 附件 / 评论；接口（URL、字段、状态码、错误响应）不变。研报不纳入：接口是 `/sectors/{id}/reports/...` 嵌套结构，阶段 4-2 已改为 DTO，与 Idea / Trade 的"文件夹 + 条目"模型差别较大，强行合并收益小。

### B4 🟡 外部 HTTP 调用缺少超时与统一封装
- 位置：[StockLookupService](../../backend/src/main/java/com/stockcard/service/StockLookupService.java#L37)（`new RestTemplate()` 无超时）、`fetchJsonSkipSsl` 每次新建 `HttpClient`
- 问题：外部 API 卡住会拖住 Tomcat 线程。
- 建议：统一使用 Spring 6.1 的 `RestClient`，配置连接/读取超时，作为 Bean 注入；`EarningsCalendarService` 已有超时设置，可以对齐。
- 顺带：删除 `fetchJsonSkipSsl` 中自定义的"信任所有证书"逻辑（原 S3），改用默认 TLS，减少重复的 `HttpClient` 构建代码。

### B5 🟡 SSE 线程池无界、无超时、无关闭
- 位置：[EarningsCalendarController](../../backend/src/main/java/com/stockcard/controller/EarningsCalendarController.java#L26-L36)
- 问题：`Executors.newCachedThreadPool()` 无上限；`new SseEmitter(0L)` 永不超时；应用关闭时不会 shutdown。
- 建议：使用 Spring 管理的 `ThreadPoolTaskExecutor`（限定大小）；为 Emitter 设置合理超时并注册 `onTimeout/onError` 回调。

### B6 🟡 错误处理与日志不一致
- `StockLookupService` 使用 `java.util.logging`，其余用 SLF4J → 统一 SLF4J。
- 多处 `catch (Exception e)` 后把 `e.getMessage()` 拼进响应（"查询失败: ..."），吞掉了堆栈、不利于排查问题 → 记录日志 + 返回友好消息。
- `LocalDate.parse` 解析失败抛 `DateTimeParseException`，目前落入通用 500 → 在 `GlobalExceptionHandler` 中归为 400。
- 409 等错误响应体为空，前端无法显示原因 → 抛业务异常，由全局处理器返回 `{message}`。
- 访问不存在的路径（如 prod 下的 `/h2-console`）时，`NoResourceFoundException` 被通用处理器捕获，返回 **500** 而非 404 → 增加对应处理。

### B7 🟡 搜索实现细节
- 位置：[StockRepository.searchByFieldsOrIds](../../backend/src/main/java/com/stockcard/repository/StockRepository.java#L36-L42)
- 问题：
  - 未包含 `industry_position` 字段（但它在编辑时会被记录到时间线）；
  - 用户输入中的 `%`、`_` 未转义，会被当作通配符；
  - 多个 CLOB 字段 `LOWER(...) LIKE` 全表扫描，数据量大时会变慢。
- 建议：补字段 + 转义；中长期可启用 H2 全文索引（`FT_INIT`）或 Lucene。

### B9 🟡 依赖版本
- Spring Boot 3.2.x 已结束 OSS 支持，建议升级到当前受支持版本（先升 3.5.x，再评估 4.x）。升级前需要先有测试兜底（T1）。
- 2026-11-29：已升到 3.5.16（分支 `upgrade/spring-boot-3.5`）。**注意 3.5.x 的 OSS 支持也已于 2026-06-30 结束**，当前 OSS 受支持的是 4.0.x（至 2026-12-31）、4.1.x（至 2027-07-31）、4.2.x（至 2027-12-31），因此 3.5 只是中间一步；4.x 评估见第 11 节「阶段 4-7」。
- 2026-11-29：已继续升到 **4.2.0**（分支 `upgrade/spring-boot-4.2`，见第 11 节「阶段 4-7b」）。

### B11 ⚪ `RestTemplate` 迁移到 `RestClient`（B9 升级后新增）
- Spring Framework 7.1 / Boot 4.2 已把 `RestTemplate`、`RestTemplateBuilder`、`MockRestServiceServer.bindTo(RestTemplate)` 标记为**待删除**（计划在 Framework 8.0 删除，时间未定），目前只产生编译警告。
- 涉及：`HttpClientConfig`、`ThrottledHttp`、`LiquidityHttp`、`MvHttp`、`FredApi`、`StockLookupService` 及 `ThrottledHttpTest` / `MvHttpTest` / `HttpClientConfigTest` / `LiquidityLiveCanaryTest`。`RoutingRequestFactory`（按主机走代理）可直接作为 `RestClient.Builder.requestFactory(...)` 复用。
- ⚠ 宏观模块防护：与 B9 相同——全量 `mvn test` + `LiquidityLiveCanaryTest` + `HttpClientConfigTest`，在数据库副本上两个模块各同步一次。
- ⚠ 宏观模块防护：影响面最大（HTTP 客户端 / 代理 / 超时、Flyway V4–V9），按 [1.1 节](#11-对宏观监测模块的影响与防护) 的 B9 要求验收。
- 2026-11-29：✅ 已完成（分支 `refactor/b11-restclient`，见第 11 节「阶段 4-7a」）。唯一的实际差异是 `RestClient` 不再按响应类型自动加 `Accept` 请求头，已在调用处显式保留原值。

### B10 ⚪ 列表接口返回完整大字段
- `GET /api/stocks` 返回每只股票的全部 CLOB（业务、客户、竞争对手……），而列表页只用到少数字段。
- `ValuationController.getCompanies` 加载全部快照后在内存去重。
- 建议：列表用投影/摘要 DTO，详情再取全量；`getCompanies` 改为 `SELECT DISTINCT` 查询。

---

## 5. 前端架构与代码质量

### F1 🟠 ESLint 44 个 error 未处理，Lint 未作为门禁
- 分布：`MarkdownEditor.tsx`(12)、`ResearchModule.tsx`(6)、`EarningsCalendarModule.tsx`(5)、`IdeaModule.tsx`(5)、`TradeModule.tsx`(4) 等。
- 主要规则：`set-state-in-effect`（在 effect 中同步 setState 导致级联渲染）、`refs`（渲染期间读写 ref）。
- 建议：逐文件修复；把 `npm run lint` 纳入 `build-prod` 与 CI。

### F2 🟠 巨型组件与巨型样式表
- `ValuationModule.tsx` 1363 行；`App.tsx` 内有约 40 个 `useState`，集中管理分类/筛选/弹窗/编辑等全部状态。
- `App.css` 7033 行全局样式，类名冲突与死样式难以排查。
- 建议：
  - 按"容器 + 展示组件 + 自定义 Hook"拆分（如 `useStockFilters`、`useCategoryManager`）；
  - 目录按功能组织：`src/features/stocks/`、`src/features/ideas/`、`src/shared/components/`……；
  - 样式逐步迁移到 CSS Modules（每个组件一个 `.module.css`），新代码先行。
- ⚠ 宏观模块防护：拆 `App.css` 时保留 `app-container`、`glass-header`、`header-right`、`icon-btn`、`cancel-btn`、`confirm-btn` 与主题变量（或两边同步迁移），拆分前后截图对比两个宏观模块。
- 2026-11-29：`App.css` 已拆完并删除，见第 11 节「阶段 4-6」。

### F3 🟠 无路由、无代码分割，首屏包 1.34 MB
- 位置：[Root.tsx](../../frontend/src/Root.tsx#L16-L49)
- 问题：模块切换靠 `localStorage` + `if` 判断，**浏览器后退/前进、链接分享、刷新定位到某条记录** 都不支持；所有模块（含 Tiptap、KaTeX）打进同一个 chunk。
- 建议：
  - 引入 `react-router`，每个模块一个路由（`/stocks`、`/ideas/:id` …）；
  - 路由级 `React.lazy` + `Suspense` 懒加载；
  - 在 Vite 构建配置中把 tiptap、katex、markdown 拆成独立 vendor chunk。
- 预期：首屏 JS 显著下降（目标 gzip < 200 KB）。

### F4 🟡 数据获取方式原始，存在竞态
- 例：[App.tsx](../../frontend/src/App.tsx#L111-L145) 的筛选 effect 没有取消机制，快速输入搜索时旧请求可能晚于新请求返回并覆盖结果。
- 建议：引入 **TanStack Query**（缓存、去重、取消、失效刷新、loading/error 状态一站式解决），可大幅删减各模块的手写 `loading`/`useEffect` 代码。
- ⚠ 宏观模块防护：迁移其余模块时不修改 `app/queryClient.ts` 的全局默认值，差异化配置写在各自的 query 上。

### F5 🟡 依赖冗余
- `@uiw/react-md-editor` 在源码中**未被引用**，可直接移除。
- Markdown 渲染同时使用 `marked`（转 HTML）与 `react-markdown`（组件渲染）两套方案 → 统一为一套，减少体积与行为差异。

### F6 🟡 交互反馈不统一
- 共 20+ 处 `window.confirm` / `alert`；不少错误只 `console.error`，用户无感知（如 `App.tsx` 的 `loadData`）。
- 建议：实现统一的 `ConfirmDialog` 与 `Toast` 组件，配合 `getErrorMessage` 展示后端返回的 `message`。

### F7 🟡 前后端类型手工同步
- [api.ts](../../frontend/src/api.ts) 手写全部接口类型（454 行），后端改字段时容易漏改。
- 建议：后端引入 `springdoc-openapi`，前端用 `openapi-typescript` 生成类型（同时获得 Swagger UI 文档）。
- ⚠ 宏观模块防护：先只引入 Swagger 文档；类型生成先在其他模块试点，不替换 Liquidity / Mv 的手写类型。
- 2026-11-29：🔄 试点完成（分支 `feat/e4-f7-openapi`，见第 11 节「阶段 4-9」）：技术周期的 4 个类型改为生成；其余模块待逐个迁移（下一个：Idea 与交易一起迁移——两者共用 `features/docs` 的泛型；B3 已先把后端 DTO 统一，注解只需加一次）。
- 2026-11-29：🔄 Idea 与交易已改用生成类型（分支 `feat/f7-idea-trade-types`，见第 11 节「F7：Idea / 交易」）：`/api/ideas`、`/api/trades`（含附件、评论）共 22 个路径进入契约快照；请求体改用 Bean Validation（400 / 409 带 JSON 消息）。仍为手写的：股票、分类、估值、研报、日历、财报、产业链等（宏观模块保持手写）。
- 2026-11-29：✅ 其余业务模块已改用生成类型（分支 `feat/f7-remaining-types`，见第 11 节「F7：其余模块改用生成类型」）：股票 / 分类 / 文档 / 时间线、个股财报、产业链、研报、市场日历、估值快照、财报日历。**有意保持手写的**：`/api/lookup`（外部数据源，返回的键不固定）、config / proxy / images / backup / export / admin 等基础设施接口、财报日历 SSE 事件，以及宏观模块（Liquidity / Mv）的全部类型。

### F8 🟡 粘贴图片以 base64 内嵌
- 位置：[DocEditor.tsx](../../frontend/src/DocEditor.tsx#L255)
- 问题：文档 HTML 体积暴增，搜索 `LIKE` 也会扫描这些 base64 内容；后端已提供 `/api/images` 上传接口，`DocumentCenterModal` 中也有把 data URL 转上传的逻辑，但未统一。
- 建议：编辑器粘贴/拖拽时直接上传，内容只保存 `/api/images/{id}`；写一次性迁移把存量 base64 转存。
- 配套（原 S6）：图片统一上传后，去掉 `max-swallow-size=-1` 等无上限配置，把请求体上限收紧到合理值（如 20MB），避免误操作提交超大内容。

### F10 🟡 编辑器升级（计划外，已完成）
- 背景：初版评估未列入，2026-11-21 随阶段 3 一起完成，详见 [变更记录](#2026-11-21--编辑器升级计划外)。
- 内容：表格、可调整大小的图片、KaTeX 公式；粘贴模式（自动 / 富文本 / Markdown）与 Copilot 回答粘贴清洗；⋯ 菜单的一键修复操作。粘贴逻辑抽到 `src/editor/paste/` 纯函数并带剪贴板样本回归测试。
- 后续：`DocEditor.tsx` 仍有约 570 行，可在 F2 中继续把工具栏、⋯ 菜单拆成独立组件。

---

## 6. 测试与质量保障

### T1 🔴 后端测试从零建立
- 优先覆盖有业务规则的地方：
  - `StockService`：更新时变更字段识别与时间线记录、交集/并集筛选、搜索（含文档/日志命中）、删除级联；
  - `IdeaService` / `TradeService`：分类有数据时禁止删除（409）；
  - Controller 层：用 `@WebMvcTest` 校验参数错误返回 400。
- H2 本身就是嵌入式库，`@DataJpaTest` 开箱即用，成本很低。

### T2 🟠 前端测试
- 引入 **Vitest + Testing Library**，从纯函数开始：[stockFilters.ts](../../frontend/src/stockFilters.ts)、[timelineUtils.ts](../../frontend/src/timelineUtils.ts)、[markdownUtils.ts](../../frontend/src/markdownUtils.ts)；
- 再对关键交互（新增股票、分类筛选）写组件测试；
- 可选：Playwright 冒烟测试，跑通 prod 单端口启动后的主流程。

### T3 🟠 CI 流水线
- 新增 GitHub Actions：
  - backend：`mvn -B verify`
  - frontend：`npm ci && npm run lint && npm run build && npm test`
- 可选：配合 Dependabot/Renovate 让依赖保持新版本。

---

## 7. 工程化与文档

### E1 🟡 README 过时且内容错位
- [README.md](../../README.md) 写的是 "React 18"（实际 19）；大量篇幅是 `DocEditor.tsx` 的旧版源码拷贝（已与当前实现不一致）；缺少：项目简介/截图、快速开始、目录结构、环境变量、dev/prod 启动方式、数据备份说明。
- 建议：README 聚焦"是什么 + 怎么跑"；JSON 导入格式、编辑器实现等迁移到 `docs/` 下独立文档。
- 进展（2026-11-28）：技术栈版本、配置与启动、测试、备份、Flyway 等章节已补齐；「富文本编辑器实现」中过时的 `DocEditor.tsx` / 后端 Java / CSS 源码拷贝已替换为代码结构说明。剩余：项目简介 / 截图，以及把长篇实现说明迁到 `docs/`。
- 完成（2026-11-29）：见 [变更记录](#2026-11-29--阶段-4-4readme-与脚本说明e1--e7)。截图未加（需要有代表性的真实数据，留待你按需补充）。

### E2 🟡 `.env.example` 不完整
- 目前只有 `FMP_API_KEY`，缺少 `TWELVEDATA_API_KEY`、`EASTMONEY_TOKEN`、`DB_USERNAME`/`DB_PASSWORD`、`BACKEND_PORT` 等。
- 同时把代码中写死的 `TWELVEDATA_API_KEY`、`EASTMONEY_TOKEN` 默认值移到 `.env`（原 S1），换 Key 时不用改代码。

### E3 🟡 配置分环境
- 使用 `application-dev.properties` / `application-prod.properties`，由启动脚本传 `--spring.profiles.active=prod`；把 H2 Console、DevTools、CORS、`server.address` 等差异收敛到 profile 中。
- 其中（原 S4 / S5）：H2 Console 只在 dev 开启；prod 同源访问，不注册 CORS；默认只监听本机。

### E4 ⚪ API 文档
- 引入 `springdoc-openapi`，自动生成 Swagger UI（与 F7 共用）。
- 2026-11-29：✅ 已完成（springdoc 3.2.1，仅 dev profile 开启，见第 11 节「阶段 4-9」）。

### E5 ⚪ 代码风格统一
- 前端加 Prettier；后端加 Spotless（google-java-format 或 palantir）；根目录加 `.editorconfig`。
- ⚠ 宏观模块防护：在宏观模块没有进行中改动时单独一次提交全量格式化，并把该提交加入 `.git-blame-ignore-revs`。
- 2026-11-29：✅ 已完成（分支 `style/e5-code-format`，见第 11 节「阶段 4-8」）。后端选 palantir（4 空格、120 列，改动约 14% 的行；google-java-format AOSP 风格约 23%）；`frontend/src/shared/ui/macro/` 暂不格式化，留给宏观优化计划。

### E7 ⚪ 脚本说明
- `scripts/` 下有两个估值抓取脚本：`fetch-valuations.mjs`（FMP API）与 `fetch_valuations.py`（stockanalysis.com 抓取），数据源不同但输出格式相同，建议在 `scripts/README.md` 中说明各自适用场景，或保留一个。

---

## 8. 产品功能层面的提升建议（可选）

以下不是缺陷，而是基于现有模块的增值方向，供后续讨论：

1. **全局搜索 / 命令面板**（`Ctrl+K`）：跨股票、研报、Idea、交易、日历统一搜索并跳转（依赖 F3 路由）。（2026-11-29：✅ 完成——`GET /api/search` + 任意页面 Ctrl+K 面板，结果直接打开对应条目，详见第 11 节）
2. **数据导入导出**：一键导出全部数据为 JSON/Markdown 压缩包，既是备份也便于迁移（配合 D2）。应包含宏观模块中手动维护的数据（手动序列、阈值、周报快照、告警规则）。（2026-11-29：✅ 导出已完成——JSON + 附件 + 图片 + Markdown / HTML 阅读副本，详见第 11 节；导入暂不做，等实际需要迁移时再定语义）
3. **行情数据联动**：在股票卡片上显示最新价格、估值分位，与 `ValuationModule` 打通。
4. **标签/分类统计看板**：按分类、研究价值星级、市场统计股票分布与近期活跃度（时间线数据已具备）。
5. **提醒能力**：财报日历、市场事件临近时在首页提醒。（2026-11-29：✅ 完成——首页「近期提醒」卡片：未来 7 天的市场事件与我的美股个股财报，可跳到对应日期，详见第 11 节）

---

## 9. 分阶段优化路线图

> 原则：**先建安全网（测试 / CI / 备份）→ 然后重构 → 最后做性能与体验**。每个阶段结束都应保持可运行、可回滚。

### 阶段 0：配置整理（已完成）
| 编号 | 事项 |
|------|------|
| E2 | Key 移到 `.env`，补全 `.env.example` |
| E3（部分） | 默认只监听本机，prod 关闭 H2 Console |

### 阶段 1：建立质量基线（约 1–2 天）
| 编号 | 事项 |
|------|------|
| T1 | 后端核心 Service 测试（StockService 优先） |
| T2 | 前端 Vitest + 纯函数测试 |
| F1 | 修复 44 个 ESLint error |
| T3 | GitHub Actions：lint + build + test |
| D2 | 数据库备份脚本 |

### 阶段 2：后端加固（约 2–3 天）
| 编号 | 事项 |
|------|------|
| E3 | 拆分 dev/prod Profile |
| B2 | Request DTO + Bean Validation |
| B1 | 分层规整（抽 `AppConfigService` 等） |
| B4 / B5 | `RestClient` + 超时；SSE 线程池治理 |
| B6 | 统一日志与异常处理 |
| D1 | 引入 Flyway，`ddl-auto=validate` |
| B7 | 搜索字段补全与通配符转义 |

### 阶段 3：前端重构（约 3–5 天）
| 编号 | 事项 |
|------|------|
| F5 | 移除未用依赖，统一 Markdown 方案 |
| F3 | 引入路由 + 懒加载 + 分包 |
| F4 | 引入 TanStack Query |
| F6 | 统一 Toast / ConfirmDialog |
| F2 | 拆分大组件、按功能组织目录、样式模块化 |
| F8 | 图片统一上传 + 存量迁移 |

### 阶段 4：收尾与持续演进（按顺序）

先做对宏观模块无影响的事项，⚠ 项放后面并按 [1.1 节](#11-对宏观监测模块的影响与防护) 的防护要求验收。

| 顺序 | 编号 | 事项 | 宏观模块 |
|------|------|------|----------|
| 1 | F4 / F2 | 其余模块（Idea / 交易 / 研报 / 日历等）改用 TanStack Query、拆分大组件；含 F10 后续的 `DocEditor.tsx` 拆分（2026-11-29：✅ 完成——全部模块已迁移，`DocEditor.tsx` 已拆分） | 无影响（不改全局 `queryClient`） |
| 2 | B2 | 研报 / 产业链 / 日历 / 技术周期写接口改用 DTO + 校验（2026-11-29：✅ 完成） | 无影响 |
| 3 | D4 | 删除级联（外键或测试兜底）（2026-11-29：✅ 完成，V10） | 无影响（注意迁移版本号） |
| 4 | E1 / E7 | README 补简介、长篇说明迁到 `docs/`；脚本说明（2026-11-29：✅ 完成） | 无影响 |
| 5 | B10 | 股票列表摘要 DTO（2026-11-29：✅ 完成） | 无影响 |
| 6 | F2 | `App.css` 拆分为 CSS Modules（2026-11-29：✅ 完成，`App.css` 已删除） | ⚠ |
| 7 | B9 | 升级 Spring Boot（2026-11-29：✅ 3.2.5 → 3.5.16 → 4.2.0） | ⚠ |
| 7a | B11 | `RestTemplate` → `RestClient`（2026-11-29：✅ 完成，编译不再有 removal 警告） | ⚠ |
| 8 | E5 | 代码风格工具（2026-11-29：✅ 完成，Spotless + Prettier，CI 检查格式） | ⚠ |
| 9 | F7 / E4 | OpenAPI 文档与类型生成（2026-11-29：✅ Swagger 文档；✅ 类型生成：除宏观模块与少数基础设施接口外，全部业务模块已改用生成类型） | ⚠ |
| 按需 | B3 / D3 / D2b / D2c / 第 8 节 | 重复模块抽象（2026-11-29：✅ B3 完成）、附件落盘（2026-11-29：✅ D3 完成，V11；✅ 图片落盘 D3b 完成，V12）、在线备份一致性（2026-11-29：✅ D2b 完成）、正常关闭应用（2026-11-29：✅ D2c 完成）、产品功能（2026-11-29：✅ 第 8 节第 2 项的导出部分完成；✅ 第 1 项全局搜索 Ctrl+K 完成；✅ 第 5 项提醒完成）、F7 其余模块改用生成类型（2026-11-29：✅ 完成）。确定的顺序：B3 → F7（Idea + 交易一起改用生成类型，2026-11-29：✅ 完成）→ D3 → D2b → D2c → 第 8 节 | 无影响（F7 改 `api.ts` 需按 1.1 节验收，已验收；D3 涉及 Flyway 与备份服务，已按 1.1 节验收；导入导出需包含宏观数据） |

---

## 10. 进度追踪表

状态：⬜ 未开始 ／ 🔄 进行中 ／ ✅ 完成 ／ ⏸ 暂缓

> 原 S1–S7 安全项、B8（HTTP 语义统一）、F9（可访问性）、E6（提交规范）已按个人项目定位移除，处理方式见 [第 2 节](#2-安全个人项目不再单独跟进)。

| 编号 | 标题 | 优先级 | 阶段 | 状态 |
|------|------|--------|------|------|
| D1 | Flyway 迁移 | 🟠 | 2 | ✅ V1 基线 + V2；已用真实库副本验证 |
| D2 | 数据库备份 | 🟠 | 1 | ✅（D3 起同时打包附件文件；新增 `restore-db.cmd`） |
| D2b | 在线备份一致性 | 🟠 | 4 | ✅ 在线备份改为一个 SERIALIZABLE 快照内的 `SCRIPT` 导出（`stockdb.sql` + `backup-info.properties` + `files/`）；`restore-db` 支持两种格式，失败时把原有数据放回 |
| D2c | 正常关闭应用 | 🟠 | 4 | ✅ `POST /api/admin/shutdown`（仅本机）；`stop-dev.ps1` / `start-dev.ps1`（含 Ctrl+C）先请求正常关闭，超时才强制结束；端口改为 8085 / 5173，不再误杀其他程序 |
| D3 | 二进制内容存储优化 | 🟡 | 4 | ✅ Idea 附件落盘到 `data/files/`（V11 迁移存量，逐字节核对）；图片落盘到 `data/files/images/`（D3b，V12）；接口不变，库中已无 BLOB 列 |
| D4 | 删除级联 | ⚪ | 2 | ✅ V10 外键 `ON DELETE CASCADE` + `SchemaForeignKeysTest` 防遗漏 |
| B1 | 分层规整 | 🟠 | 2 | ✅ |
| B2 | DTO + 校验 | 🟠 | 2 | ✅ 股票 / 分类 / 文档 / 财报 / 估值 / Idea / 交易 / 研报 / 产业链 / 日历 / 技术周期 |
| B3 | 重复模块抽象 | 🟡 | 4 | ✅ 前端 Idea / 交易共用 `features/docs`；后端共用 `DocEntryService` / `DocEntryController`（接口不变，研报不纳入） |
| B4 | HTTP 客户端超时 | 🟡 | 2 | ✅ |
| B5 | SSE 线程池治理 | 🟡 | 2 | ✅ |
| B6 | 日志与异常统一 | 🟡 | 2 | ✅ |
| B7 | 搜索修正 | 🟡 | 2 | ✅（全文索引留待数据量增大时） |
| B9 | 升级 Spring Boot | 🟡 | 4 | ✅ 4.2.0（Framework 7.1 / Hibernate 7.4 / Flyway 12.11 / H2 2.5.252 / Jackson 3.1）；经 3.5.16 两步升级 |
| B10 | 列表摘要 DTO | ⚪ | 4 | ✅ 列表 / 筛选 / 搜索 / 归档返回 `StockSummary`（投影查询，不读 CLOB）；`GET /api/stocks/{id}` 取全量；`/valuations/companies` 为数据库去重（阶段 2 已完成） |
| B11 | `RestTemplate` → `RestClient` | ⚪ | 4 | ✅ 三个外部客户端改为 `RestClient` Bean（实现 / 超时 / 按主机走代理 / UA 不变，显式保留原 `Accept`）；测试改绑 `RestClient.Builder` |
| F1 | 修复 ESLint | 🟠 | 1 | ✅ 0 问题，未使用 eslint-disable |
| F2 | 拆分大组件 / 样式模块化 | 🟠 | 3 | ✅ 组件拆分完成（全部业务模块 + `DocEditor`）；`App.css`（7597 行）拆为 15 个新的 CSS Modules（约 6230 行，其中 `Earnings.module.css` 来自财报日历原有的全局样式表）+ 3 个全局文件（`styles/theme.css` / `base.css` / `shared.css`，共约 670 行） |
| F3 | 路由 + 懒加载 + 分包 | 🟠 | 3 | ✅ 首屏 JS gzip 400KB → 约 93KB |
| F4 | TanStack Query | 🟡 | 3 | ✅ 股票列表、分类、时间线、估值、Idea（含附件 / 评论 / 归档）、交易、研报、市场日历、技术周期、财报日历（含笔记；SSE 拉取结果直接写入缓存）——全部模块完成 |
| F5 | 清理冗余依赖 | 🟡 | 3 | ✅ |
| F6 | Toast / ConfirmDialog | 🟡 | 3 | ✅ 已无 window.alert / confirm |
| F7 | OpenAPI 类型生成 | 🟡 | 4 | ✅ 管线（`OpenApiContractTest` → `openapi.json` → `npm run gen:api` → `schema.d.ts`，CI 检查）；技术周期、Idea（含附件 / 评论）、交易、全局搜索、股票 / 分类 / 文档 / 时间线、个股财报、产业链、研报、市场日历、估值快照、财报日历均已改用生成类型。保持手写：宏观模块、`/api/lookup`、基础设施接口、财报日历 SSE 事件 |
| F8 | 图片统一上传 + 收紧请求体上限 | 🟡 | 3 | ✅ 含存量迁移 V3；JSON 10MB / 上传 20MB |
| F10 | 编辑器升级（计划外） | 🟡 | 3 | ✅ 表格 / 公式 / 可调图片 / 粘贴模式与修复菜单 |
| T1 | 后端测试 | 🔴 | 1 | ✅ 507 个测试（含宏观模块；持续补充。2026-11-29 核对：B9 前 main 实为 444 个，B9 两步共新增 8 个，B11 新增 4 个，F7 / E4 新增 4 个，B3 新增 12 个，F7 Idea / 交易新增 1 个，D3 新增 12 个，D2b 新增 1 个（另有 1 个改写），D2c 新增 3 个，第 8 节导出新增 3 个，全局搜索新增 7 个，F7 其余模块新增 2 个，D3b 新增 6 个） |
| T2 | 前端测试 | 🟠 | 1 | ✅ 277 个测试（含 hook / 组件测试，jsdom；全局搜索新增 12 个，提醒新增 9 个） |
| T3 | CI | 🟠 | 1 | ✅ GitHub Actions + Dependabot |
| E1 | README 重写 | 🟡 | 4 | ✅ 简介 + 模块总览 + 快速开始；长篇说明迁到 `docs/`（428 → 约 140 行） |
| E2 | `.env.example` 补全，Key 移出代码 | 🟡 | 0 | ✅ |
| E3 | 分环境配置 | 🟡 | 2 | ✅ dev：H2 Console + CORS；默认仅本机监听 |
| E4 | API 文档 | ⚪ | 4 | ✅ springdoc 3.2.1：dev profile 下 `/swagger-ui.html`、`/v3/api-docs`（OAS 3.1）；默认关闭 |
| E5 | 代码风格工具 | ⚪ | 4 | ✅ 后端 Spotless + palantir-java-format（`mvn verify` 检查）；前端 Prettier（`npm run format:check`，CI 检查）；`.editorconfig`；全量格式化提交已加入 `.git-blame-ignore-revs` |
| E7 | 脚本说明 | ⚪ | 4 | ✅ `scripts/README.md`（两个脚本的数据源、字段覆盖与组合用法） |

---

## 11. 变更记录

> 以下为历史记录，保留当时的描述。2026-11-28 起项目按个人单机工具定位调整，记录中涉及安全 / 多人访问的待办（如轮换 Key、清理 Git 历史、处理 npm audit 提示）不再跟进。

### 2026-11-01 · 阶段 0：安全止血

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| S1 | 删除 `TWELVEDATA_API_KEY` / `EASTMONEY_TOKEN` 的硬编码默认值；后端通过 `spring.config.import` 自动读取根目录 `.env`（dev/prod/IDE 启动均生效），真实环境变量优先 | `application.properties`、`StockLookupService.java` |
| S2 | `GET /api/config` 只返回 `configured` / `masked` / `source`（DATABASE / ENVIRONMENT / NONE）；`PUT` 传空值表示清除界面保存的 Key；首页设置面板改为密码框 + 显示掩码与来源，输入为空时不允许保存，新增「清除已保存」按钮 | `ConfigController.java`、`AppConfigService.java`（新）、`api.ts`、`HomePage.tsx` |
| S3 | 删除"信任所有证书"的 `fetchJsonSkipSsl`，Twelve Data 请求改用默认 TLS（已实测可正常返回） | `StockLookupService.java` |
| S4 | `server.address` 默认 `127.0.0.1`（可用 `SERVER_ADDRESS` 覆盖）；H2 Console 默认关闭，仅 `dev` profile 开启；`start-dev` 中 Vite 改为只监听本机；两个启动脚本新增 `-Lan` 开关用于显式开放局域网；Vite 代理目标改为 `127.0.0.1` | `application.properties`、`application-dev.properties`（新）、`start-dev.ps1`、`start-prod.ps1`、`vite.config.ts` |
| B1（部分） | Key 解析逻辑从 `ConfigController` 移到 `AppConfigService`，`StockLookupService` 不再依赖 Controller | 同上 |
| E2 | `.env.example` 补全所有变量及说明；README 增加「配置与启动」 | `.env.example`、`README.md` |

**验证**：后端打包通过；以临时数据库启动验证——仅监听 `127.0.0.1`、局域网 IP 访问被拒；配置接口不再含明文；保存/清除 Key 流程正确；EastMoney 与 Twelve Data 查询正常；默认 profile 下 H2 Console 不可用，`dev` profile 下返回 200；`tsc -b` 与改动文件 ESLint 通过；首页设置面板界面检查正常。

### 2026-11-01 · 阶段 1：建立质量基线

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| T1 | 新增 40 个后端测试：`StockService`（时间线审计、字段变更识别、归档、并/交集筛选、跨文档/日志/财报搜索、级联删除、归属校验）、Idea/Trade（分类唯一、有数据禁止删除、评分截断、文件夹归档/恢复联动）、`AppConfigService`、`ConfigController`（防明文 Key 回归）、`StockController`（参数校验 400/404）、全量上下文冒烟测试。全部使用内存/临时 H2，不触碰 `./data` | `backend/src/test/**` |
| T1（配套） | 启动数据修正 `migrateMarket` 从应用主类移到独立组件 `StartupDataMigrations`，使 `@WebMvcTest` 切片测试可独立运行 | `StockClassifierApplication.java`、`config/StartupDataMigrations.java` |
| T2 | 引入 Vitest 5，新增 `npm test` / `npm run test:watch`；21 个测试覆盖 `stockFilters`、`timelineUtils`、`markdownUtils`、`themes` | `frontend/package.json`、`frontend/src/*.test.ts` |
| F1 | 修复全部 46 个 ESLint 问题（无 `eslint-disable`，并移除了原有的 1 处）。主要模式：effect 中的同步 setState 改为 promise 回调或"渲染期依据前值调整 state"；`MarkdownEditor` 的 `btn()` 抽成 `ToolbarButton` 组件；`any` 改为 `NodeViewProps` | 14 个前端文件 |
| F1（行为修复） | **行业研报编辑模式下按 Esc 不再关闭弹窗**：原代码本意如此，但 effect 依赖缺少 `modalMode` 导致判断失效，可能丢失未保存内容 | `ResearchModule.tsx` |
| T3 | GitHub Actions：后端 `mvn verify`；前端 `npm ci → lint → test → build`。Dependabot 每周检查 npm/maven（minor/patch 分组），每月检查 Actions | `.github/workflows/ci.yml`、`.github/dependabot.yml` |
| D2 | `DatabaseBackupService`：H2 `BACKUP TO` 在线一致性备份；运行中每小时检查，超过 24 小时未备份则自动备份，保留最近 14 份；`GET/POST /api/admin/backups`；`backup-db.cmd` 脚本（运行中调接口，停止时直接打包，库文件被占用时拒绝复制）；README 补充备份/恢复说明 | `service/DatabaseBackupService.java`、`controller/BackupController.java`、`config/SchedulingConfig.java`、`backup-db.ps1/.cmd`、`application.properties` |

**验证**：`mvn test` 40/40 通过；`npm test` 21/21、`eslint .` 0 问题、`tsc -b`、`vite build` 均通过；`npm ci --dry-run` 确认 lockfile 同步；对运行中的 dev 实例执行 `backup-db` 成功生成含 `stockdb.mv.db` 的 zip；离线分支在库文件被占用时正确拒绝；浏览器逐一加载 10 个模块，无控制台错误。

**建议你在界面上手动回归**：
1. 行业研报：打开研报 → 切到编辑 → 按 Esc，应不关闭（新行为）。
2. Idea / 交易记录：输入搜索词后清空，结果应立即清除；切换文件夹时子分类筛选重置。
3. 财报日历：点刷新后仍会自动选中当月最近的有数据日期。
4. 新增股票弹窗：打开时表单重置，输入代码/名称时联想建议正常（250ms 防抖）。

**备注**：`npm install` 时 npm audit 报告的既有依赖提示不单独处理，随阶段 4 依赖升级（B9）顺带更新。

### 2026-11-01 · 阶段 2：后端加固

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B6 | 全局异常处理补全：未知路径 404（原为 500）、请求体格式错误 / 日期解析失败 / 参数校验失败 400（附字段名）、405/415、`ResponseStatusException` 透传、唯一键冲突 409（如重复分类名或股票代码，原为 500）、其他约束失败 400；统一 SLF4J，外部查询失败不再把异常原文返回给前端 | `GlobalExceptionHandler.java`、`StockLookupService.java`、`EarningsCalendarService.java` |
| B4 | 共享 `RestTemplate`（连接 5s / 读取 15s 超时，可配置 `app.http.*`）；Twelve Data Key 改走 `Authorization` 请求头，不再出现在 URL / 异常日志中 | `config/HttpClientConfig.java`、`StockLookupService.java` |
| B4（顺带修复） | **A 股按中文名称查询（如"茅台"）此前总是返回空**：URL 被二次编码。改为 `URI` 请求后已正常返回 | `StockLookupService.java` |
| B5 | 财报 SSE：无界线程池 → 2 线程有界池（随应用关闭），任务过多返回 429；Emitter 15 分钟超时；客户端断开时中止剩余抓取 | `EarningsCalendarController.java` |
| B1 | 新增 `ValuationService`、`EarningsNoteService`，Controller 不再直接操作 Repository；`/valuations/companies` 改为数据库去重查询（语义不变） | `service/ValuationService.java`、`service/EarningsNoteService.java`、相关 Controller / Repository |
| B2 | 引入 `spring-boot-starter-validation`；股票、文档、财报、分类改用请求 DTO（`dto/*Request`），**客户端无法再通过创建接口写入 `id`/`archived`/`categories`**；估值快照、Idea/交易记录加长度/必填约束 | `dto/*`、`StockController.java`、`CategoryController.java`、`ValuationSnapshot.java`、`IdeaController.java`、`TradeController.java` |
| B2（行为修正） | 更新股票时未提供 `market` 不再被重置为 CN（保留原值）；创建时缺省值改由 Service 统一设置 | `StockRequest.java`、`StockService.java` |
| B7 | 股票搜索补上「行业地位」字段；用户输入中的 `%`、`_` 按字面匹配（股票 / Idea / 交易记录）；关键字处理从 Controller 移到 Service | `SearchPatterns.java`、`StockRepository.java`、相关 Service |
| S5 / E3 | CORS 仅在 `dev` profile 生效并读取 `app.cors.allowed-origins`；prod 同源无需 CORS | `CorsConfig.java`、`application.properties`、`start-dev.ps1` |
| D1 | 引入 Flyway：`V1__baseline.sql`（由当前实体生成）+ `V2__default_stock_market.sql`（替代每次启动全表扫描的 `StartupDataMigrations`）；`ddl-auto=validate`；旧库自动 baseline 为 V1 | `db/migration/*`、`pom.xml`、`application.properties` |
| 前端修复 | **个股档案编辑保存会清空「推荐人」**（既有数据丢失 bug，回放前端请求时发现）：保存时带上表单未编辑的字段 | `ProfileModal.tsx` |

**验证**：
- `mvn package` 61/61 测试通过：每个测试上下文都通过 Flyway V1+V2 建库并由 Hibernate 校验，证明基线与实体一致。新增测试覆盖批量赋值防护、校验错误信息、409、404、日期 400、估值/笔记服务、搜索转义、dev 与非 dev 的 CORS。
- **真实库迁移演练**：先对运行中的库做在线备份，解压到临时目录，在旧 schema 上插入代表性数据（含 market 为 NULL 和空字符串的股票），再用新版本启动。结果：baseline=V1、仅执行 V2、Hibernate 校验通过、24 张表行数完全一致、两条异常 market 被修正为 CN。
- prod 模式（jar + dist）在迁移后的副本上逐一加载 10 个模块，无控制台错误、无失败的 API 请求；按前端实际请求体回放新增 / 更新股票（包括 App.tsx 发送的完整对象），结果符合预期。
- `npm run lint`、`tsc -b`、`npm test`、`vite build` 均通过。

**注意事项**：
1. 你当前运行的 dev 后端是在新依赖（Flyway、Validation）加入之前启动的，**请用 `start-dev.cmd` 重启一次**。首次启动时 Flyway 会把现有库标记为 V1 并执行 V2；启动前已有今天的在线备份（`backend/data/backups/`）。
2. 今后修改实体必须同时新增迁移脚本（见 README「数据库结构变更」）。
3. Flyway 9.22 提示"H2 2.2.224 比其测试过的版本新"，属提示性警告，随阶段 4 升级 Spring Boot 一并解决。
4. 本机 `backend/data` 是普通目录（并非 OneDrive Junction），库中目前没有数据；若真实数据在其他机器上，首次用新版本启动前，请先运行一次 `backup-db.cmd`。

### 2026-11-21 · 阶段 3：前端重构

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F5 | 移除未使用的 `@uiw/react-md-editor` 及其样式；`react-markdown` + `remark-gfm` + `remark-breaks` 统一替换为 **marked + DOMPurify** 一套方案（`renderMarkdownSafe` 保持 GFM + 单换行即换行的原语义，且输出经过净化）；`markdownUtils.ts` 并入 `shared/markdown.ts` | `shared/markdown.ts`、`shared/MarkdownView.tsx`、`ProfileModal.tsx`、`IndustryChainModal.tsx`、`DocumentCenterModal.tsx`、`EarningsCalendarModule.tsx`、`DocEditor.tsx`、`printExport.ts`、`App.css` |
| F3 | 引入 `react-router`：每个模块一个 URL（`/stocks`、`/research`、`/techcycle`、`/ideas`、`/trades`、`/valuation`、`/calendar`、`/earnings-calendar`、`/archive`、`/archive/stocks\|reports\|ideas`），未知路径回首页；不再用 `localStorage.activeModule` 记录模块（启动时清理旧值）。所有模块 `React.lazy` 按需加载；Vite 分包 `vendor-react` / `vendor-tiptap` / `vendor-katex` / `vendor-markdown`；新版本发布后旧标签页加载失效 chunk 时自动刷新一次（`chunkReload.ts`） | `Root.tsx`、`main.tsx`、`app/*`、`ArchiveModule.tsx`、`HomePage.tsx`、`vite.config.ts` |
| F6 | 新增 `FeedbackProvider`（`useToast` / `useConfirm`，CSS Modules）。替换全部 28 处 `window.alert` / `window.confirm`；确认框为 `role="alertdialog"`，Esc / 点遮罩取消，Esc 不会同时关闭下层弹窗。原先只 `console.error` 的失败（股票页各操作、日志中心、档案保存、评分、拖拽移动研报、删除/归档等）改为 Toast 显示后端 `message`（`getErrorMessage`） | `shared/ui/feedback/*`、各模块 |
| F4 | 引入 TanStack Query。股票列表按筛选条件拆成独立 query key（全部 / 分类筛选 / 搜索 / 归档），**旧关键字的慢请求不会再覆盖新结果**，且被取代的请求会被 abort；写操作后统一更新缓存或失效重取。分类、时间线、估值数据同样改用 Query | `features/stocks/stockQueries.ts`、`features/stocks/useStockData.ts`、`api.ts`、`features/valuation/ValuationModule.tsx` |
| F2 | `App.tsx`（约 40 个 `useState`）迁移为 `features/stocks/StocksModule.tsx`，抽出 `useStockList` / `useStockCache` / `useCategories` / `useStockTimeline` / `useCategoryManager` / `useBasicInfoEditor` / `useDebouncedValue`。`ValuationModule.tsx` 1363 行 → 约 230 行容器 + 列表 / 对比 / 详情 / 表单 / 导入组件 + 纯函数 `valuationUtils.ts`（筛选、排序、导入校验与合并、模板）。新组件样式使用 CSS Modules；`App.css` 本阶段未做大改 | `features/stocks/*`、`features/valuation/*`、`shared/hooks/*` |
| F8 | 编辑器粘贴截图 / 拖入图片 → 立即上传 `/api/images`，正文只保存 `/api/images/{id}`；粘贴带 base64 图片的富文本（Word、网页）时先逐张上传再插入；上传失败 Toast 提示。Flyway Java 迁移 `V3__Extract_inline_images` 把存量 19 个富文本字段中的 base64 图片一次性转存到 `stock_images`（相同图片只存一份），日志中心保存前的兜底转换改用共享的 `replaceDataImages` | `DocEditor.tsx`、`shared/imageUpload.ts`、`DocumentCenterModal.tsx`、`backend/.../util/InlineImages.java`、`backend/.../db/migration/V3__Extract_inline_images.java` |
| S6 | 移除 `max-swallow-size=-1`、`max-http-form-post-size=-1`；新增 `RequestSizeLimitFilter`：非 multipart 请求体超过 `app.request.max-body-size`（10MB）返回 413 + 中文提示；multipart 单文件 20MB / 单请求 21MB（原 100MB） | `application.properties`、`config/RequestSizeLimitFilter.java` |
| 修复 | 直接打开没有主题选择器的模块（如 `/calendar`）时主题变量未生效、弹窗背景透明：启动时即应用已保存的主题 | `main.tsx` |
| 修复 | 编辑器连续粘贴两张图片时，第二次粘贴会替换掉刚插入的图片（插入后图片处于选中状态）：插入后光标移到图片之后 | `DocEditor.tsx` |

**体积**：首屏（首页）JS 由 1,339 KB / gzip 400 KB 降为 `index` 33 KB + `vendor-react` 261 KB（gzip 合计约 **93 KB**）；Tiptap（gzip 137 KB）、KaTeX（77 KB）、Markdown（24 KB）只在打开用到它们的模块时加载。

**行为变化（有意为之）**：
1. 每个模块都有独立 URL，浏览器前进/后退、刷新会停留在当前模块；归档中心的三个子视图也有各自 URL。
2. 股票页只对搜索关键字做 300ms 防抖，点选分类 / 切换并集交集立即生效（原先所有筛选都等 300ms）。
3. 删除 / 归档 / 放弃编辑的确认改为应用内对话框（危险操作按钮为红色），不再弹浏览器原生对话框。
4. 原先静默失败的操作现在会提示错误；新增股票时后端错误（如代码重复 409）直接显示在弹窗内。
5. 上传文件上限 100MB → 20MB（Idea 附件同样受限）；超过 10MB 的 JSON 请求返回 413。
6. 编辑器不再把图片以 base64 写入正文。

**验证**：
- 前端：`npm run lint` 0 问题（无 eslint-disable）、`tsc -b`、`npm test` **71/71**（新增 Feedback 组件、`useStockList` 竞态、`useDebouncedValue`、`stockQueries`、`valuationUtils`、`imageUpload` 等测试，jsdom 环境）、`npm run build` 通过。
- 后端：`mvn test` **66/66**（新增 `InlineImagesTest`、`V3ExtractInlineImagesTest`：在 V2 库中写入含 base64 的股票档案 / 日志后执行 V3，校验图片入库、正文改写、重复图片去重；`StockControllerTest` 新增 413 用例）。
- 隔离环境冒烟（独立端口 18085/15173 + 临时库，未触碰 dev 进程）：13 个路由（10 个模块 + 归档子视图）逐一打开，无控制台错误、无失败的 API 请求；验证了前进 / 后退 / 刷新 / 未知路径、股票搜索 / 分类并集 / 评分 / 时间线 / 归档与恢复 / 基本信息保存、交易记录删除确认（Esc 取消、409 Toast、确认删除）、日历弹窗上叠加确认框、估值排序 / 筛选 / 悬浮提示 / 对比高亮 / 编辑保存 / JSON 更新模式导入 / 删除、Idea 编辑器粘贴截图 ×2 + 粘贴含 base64 的 HTML + 拖入图片（保存后正文仅含 `/api/images/*`）、日志中心旧 Markdown 渲染；`curl` 验证 11MB JSON 与 21MB 文件均返回 413、小图片上传 200。

**注意事项**：
1. 本阶段新增 Flyway 迁移 V3，首次用新版本启动会扫描所有富文本字段并转存内嵌图片（数据量大时启动会稍慢一次）。启动前建议先运行一次 `backup-db.cmd`。
2. 依赖有变化，拉取后请在 `frontend/` 下执行 `npm ci`。
3. 仍待后续迁移：其余模块（Idea / 交易 / 研报 / 日历等）的数据请求改用 TanStack Query、大组件继续拆分、`App.css` 按组件拆为 CSS Modules。

### 2026-11-21 · 编辑器升级（计划外）

不在初版评估中，与阶段 3 同期完成，记为 F10。粘贴处理逻辑移植自 AI Knowledge Vault。

| 方面 | 改动 | 涉及文件 |
|------|------|----------|
| 新增内容类型 | 表格（Table / TableRow / TableHeader / TableCell）；`ResizableImage` 可拖动调整图片大小；`FixedInlineMath` / `FixedBlockMath` 行内与块级 KaTeX 公式 | `DocEditor.tsx`、`editor/extensions/*` |
| 粘贴模式 | 工具栏「粘贴为：自动 / 富文本 / Markdown」，全局记忆在 localStorage `stock-card-paste-mode`。自动模式下纯文本含代码块或为 Markdown 源码时按 Markdown 渲染，否则保留富文本；粘贴后可一键重新解析 | `editor/pasteMode.ts`、`editor/paste/markdown.ts` |
| Copilot 回答粘贴 | 清洗多余空行与噪声；KaTeX 公式直接转为公式节点；记录 Markdown 卡片截图的源码（`data-markdown-source`） | `editor/paste/copilot.ts`、`editor/paste/markdownCards.ts` |
| ⋯ 菜单（均可一步撤销） | 渲染代码块、渲染 `$…$` 公式（跳过价格）、修复损坏的代码块、图片转为 Markdown | `editor/paste/docOps.ts` |
| 测试 | 粘贴纯函数单测 + `editor/paste/__fixtures__/` 下 12 组真实剪贴板样本的回归测试（`npx vitest run src/editor/paste/fixtures`） | `editor/paste/*.test.ts(x)` |
| 文档 | README「粘贴处理」章节；2026-11-28 将 README 中过时的编辑器 / 后端 / CSS 源码拷贝替换为代码结构说明（E1 部分完成） | `README.md` |
### 2026-11-28 · 阶段 4-1：Idea / 交易模块迁移到 TanStack Query 并拆分

两个模块原本各自约 750 / 480 行，结构几乎一致（文件夹 + 列表 + 防抖搜索 + 子分类 / 星级筛选 + 读写弹窗），且都手写 `useEffect` 取数。本次抽出共用层 `features/docs/`，两个模块改为在其上组装。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F4 | 文件夹列表、每个搜索关键字、归档列表、分类各为独立 query（`[scope, 'items', …]` / `[scope, 'categories']`），**旧关键字的慢响应不会再覆盖新结果**，被取代的请求会被 abort；写操作后按需失效重取或直接改缓存（评分）。Idea 的附件 / 评论也改用 query，编辑弹窗与阅读弹窗共享同一份缓存。相关读接口新增 `signal` 参数 | `features/docs/useDocCollection.ts`、`features/ideas/ideaQueries.ts`、`features/trades/tradeSource.ts`、`api.ts` |
| F2 / B3（前端） | 新增 `features/docs/`：`docQueries.ts`（key、纯函数筛选、文件夹名解析）、`useDocBrowser`（文件夹 / 搜索 / 星级 / 子分类状态）、`useDocModal`（读写弹窗与表单）、`useDocActions`（分类增删改、评分、删除、拖拽移动、保存）、`DocListParts.tsx`（列表行、加载 / 空状态、编辑弹窗的分类字段）。`IdeaModule` 751 → 约 300 行、`TradeModule` 482 → 约 200 行；附件区拆为 `IdeaAttachmentsSection`。模块移到 `features/ideas/`、`features/trades/` | `features/docs/*`、`features/ideas/*`、`features/trades/*`、`Root.tsx` |

**行为变化（有意为之）**：
1. 输入搜索词后的防抖期间即显示「搜索中…」，不再短暂闪出「无匹配」或上一个关键字的结果。
2. 全局搜索不再被隐藏的子分类筛选影响（之前在某个子分类下搜索，会悄悄只在该子分类内过滤）。
3. 保存 / 删除后保留当前子分类；若该子分类已无条目，自动回到「全部」。
4. 重命名文件夹后，列表中条目的文件夹标签同步更新；拖拽移动、归档 / 恢复失败时会 Toast 提示（之前静默失败）。
5. 归档中心的 Idea 视图不再额外请求活跃 Idea 列表。

**验证**：`npm run lint` 0 问题、`tsc -b`、`npm test` 233/233（新增 `docQueries.test.ts`、`useDocCollection.test.tsx`：关键字竞态与 abort、搜索不受子分类影响、子分类消失后回退「全部」）、`npm run build` 通过（`IdeaModule` chunk gzip 4.8 KB、`TradeModule` 2.2 KB）。隔离环境冒烟（jar 18085 + 临时库、Vite 15173，未触碰 dev 进程）：交易——文件夹切换、子分类、评分、防抖期间「搜索中…」、全局搜索、新增（默认文件夹 / 子分类、标题校验、自动建文件夹）、保存后进入阅读态、Esc 关闭、拖拽移动、删除非空文件夹 409 Toast、确认删除；Idea——评论、上传附件、编辑后阅读弹窗显示附件与评论、从弹窗归档、归档中心查看与单条恢复、整个文件夹归档与恢复。

**下一步**：按同一模式迁移研报（`ResearchModule.tsx` 603 行，可复用 `features/docs` 的列表 / 弹窗部件），然后是日历 / 技术周期，最后拆 `DocEditor.tsx`。

### 2026-11-28 · 阶段 4-1（续）：研报模块迁移

研报与 Idea / 交易的差异较大（行业为必选且用下拉切换、表单含来源 / 报告日期 / 分类、无评分输入、搜索在前端过滤、接口路径带行业 id），因此不强行套用 `DocSource`，而是单独建 `features/research/researchQueries.ts`，沿用相同的 key 布局（`['research', 'items', …]` / `['research', 'categories']`）。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F4 | 行业列表、各行业 / 全部研报、归档研报改为 query；写操作统一放在 `useResearchApi`，按影响范围失效（行业改名 / 归档 / 恢复同时刷新研报列表，因为研报带行业名），评分直接改缓存。读接口新增 `signal` 参数 | `features/research/researchQueries.ts`、`api.ts` |
| F2 | `ResearchModule.tsx` 603 → 371 行，移到 `features/research/`；编辑弹窗的来源 / 日期 / 分类 / 行业字段拆为 `ReportMetaFields`；筛选逻辑抽为纯函数 `filterReports` / `reportCategoryOptions` | `features/research/*`、`Root.tsx` |
| 共用 | `useDocModal` 泛化为 `useEditableModal<T, F>(config)`（表单形状与「条目 → 表单」映射作为参数），`useDocModal` 保留为 Idea / 交易的封装；`editItem` 现在也可从列表直接打开编辑 | `features/docs/useDocModal.ts` |

**行为变化（有意为之）**：
1. 归档 / 恢复整个行业后，「全部研报」列表同步刷新（之前仍显示已归档行业的研报，需手动切换）。
2. 新增研报时不再显示无效的「所属行业」下拉（新研报总是建在当前行业；之前该下拉显示的是上一次编辑的值且被忽略）。
3. 单篇归档 / 恢复失败会 Toast 提示（之前静默失败）。
4. 保存 / 删除后保留当前分类筛选；若该分类已无研报，自动回到「全部」。

**验证**：`npm run lint` 0 问题、`tsc -b`、`npm test` 236/236（新增 `researchQueries.test.ts`）、`npm run build` 通过（`ResearchModule` chunk gzip 4.2 KB）。隔离环境冒烟：全部 / 单行业列表、分类筛选、本地搜索（来源）、评分、新增（标题校验、默认分类）、保存后阅读态、编辑中改行业即移动、行内 ✎ 直接编辑与取消回阅读态、拖拽到其他行业、删除非空行业 409 Toast、单篇归档、整个行业归档后侧栏与「全部」同步、归档中心按行业筛选与再次点击取消、单篇恢复后侧栏收起空行业；交易模块读 → 编辑 → 保存回归正常。

**下一步**：日历（`CalendarModule.tsx` 627 行）与技术周期（`TechCycleModule.tsx` 618 行）迁移到 Query 并拆分，然后拆 `DocEditor.tsx`。

### 2026-11-28 · 阶段 4-1（续）：市场日历、技术周期迁移

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F4 | 日历按月 query（`['market-events', year, month]`）；写操作后同时失效流动性 / 市场估值图表叠加的事件（key 为 `[<模块>, 'events', from, to]`，用 predicate 匹配，未修改宏观模块代码），宏观图表上的事件标记不再过期。技术周期的周期列表与各周期阶段改为 query。相关读接口新增 `signal` | `features/calendar/calendarQueries.ts`、`features/techcycle/techCycleQueries.ts`、`api.ts` |
| F2 | `CalendarModule.tsx` 627 → 172 行：`MonthGrid`、`DayEventsPanel`、`EventModal`、`ImportModal`，纯函数 `calendarUtils.ts`（月历网格、跨年翻月、按日分组、JSON 导入校验）。`TechCycleModule.tsx` 618 → 191 行：`Timeline`、`PhaseModal`、`CycleModal`，纯函数 `techCycleUtils.ts`（时间轴布局、阶段表单校验与转换）。两模块移到 `features/calendar/`、`features/techcycle/` | `features/calendar/*`、`features/techcycle/*`、`Root.tsx` |
| 共用 | 新增 `useConfirmDiscard`（「有未保存的内容，确定要放弃并关闭？」），日历 / 技术周期的 4 个弹窗共用，替代各自重复的常量与逻辑 | `shared/ui/feedback/useFeedback.ts` |

**行为变化（有意为之）**：
1. 日历从其他月份点「今天」时会选中今天并打开侧栏（之前因翻月重置逻辑，选中状态被立即清掉）。
2. 日历 / 技术周期的新增、编辑、删除失败时 Toast 提示并保持弹窗打开（之前未处理的异常会让弹窗无反应）。
3. 技术周期「删除阶段」增加确认对话框（之前点击即删除）。
4. 阶段表单在结束早于开始时显示提示，且同一年内结束季度早于开始季度也会拦截（之前只比较年份，且不提示原因）。

**验证**：`npm run lint` 0 问题、`tsc -b`、`npm test` 245/245（新增 `calendarUtils.test.ts`、`techCycleUtils.test.ts`）、`npm run build` 通过（日历 chunk gzip 4.7 KB、技术周期 4.2 KB）。隔离环境冒烟：日历——格子显示事件、选中日侧栏、侧栏添加（默认日期）、编辑、两步删除、翻月清除选中、跨月点「今天」保留选中、导入错误提示、「更新」模式替换当天事件并显示「导入 1 条，跳过 1 条」、遮罩点击放弃确认；技术周期——时间轴条位置 / 年份刻度 / 今天线 / 备注卡片、新增阶段的日期校验提示、编辑、删除阶段确认、周期新增 / 编辑 / 两步删除（不影响当前选中周期）。

**下一步**：财报日历（`EarningsCalendarModule.tsx` 496 行，手动取数 + SSE 刷新）迁移到 Query，再拆分 `DocEditor.tsx`（工具栏、⋯ 菜单独立为组件），完成阶段 4 第 1 项；之后进入第 2 项（研报 / 产业链 / 日历 / 技术周期写接口改用 DTO + 校验）。

### 2026-11-29 · 阶段 4-1 收尾：财报日历迁移、`DocEditor` 拆分

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F4 | 财报日历数据与笔记改为 query；「拉取本月数据」的 SSE 流封装为 `useEarningsRefresh`，完成消息里的完整日历直接写入 query 缓存；组件卸载时关闭 SSE 连接与定时器（之前离开页面后连接仍会继续）。笔记每次打开都取最新内容（`staleTime: 0`），保存后清除缓存。读接口新增 `signal` | `features/earnings/earningsQueries.ts`、`api.ts` |
| F2 | `EarningsCalendarModule.tsx` 496 → 150 行，移到 `features/earnings/`（含样式文件）：`EarningsGrid`、`EarningsDetailPanel`（含 EPS / 时间徽章）、`NoteModal`（加载与编辑拆成两层，编辑草稿只在加载完成后初始化一次）、`htmlPreview.ts`；纯函数 `earningsUtils.ts`（跨年翻月、当月板块、板块筛选、最近日期自动选中、EPS Beat/Miss 判定） | `features/earnings/*`、`Root.tsx` |
| F2 / F10 | `DocEditor.tsx` 568 → 250 行，只保留编辑器配置与粘贴分流：粘贴后的两类提示（重新解析、渲染 Copilot 代码块）的状态机抽为 `editor/usePasteOffers.ts`；⋯ 菜单的修复操作抽为 `editor/moreMenuActions.ts`（打开时扫描文档计数）；`EditorToolbar` / `PasteModeSwitch` / `PasteHintBar` / `MoreMenu` 独立为组件；剪贴板纯函数移到 `editor/paste/clipboard.ts`。DOM 结构、类名、`data-action` 均不变 | `DocEditor.tsx`、`editor/*` |

**行为变化（有意为之）**：
1. 财报日历点「↻ 刷新」时保留当前页面（月份、选中日期、板块筛选），后台重取数据，不再整页闪成「加载中…」并重置选中日期；自动选中最近日期只在首次加载时进行。
2. 离开财报日历页面时，进行中的「拉取本月数据」SSE 连接会被关闭（后端照常完成拉取，回到页面后点刷新即可看到结果）。

**验证**：`npm run lint` 0 问题（拆出的 hook 受更严格的 React Compiler 规则检查，已改为通过 setter 同步 ref、以渲染期调整代替 effect 内 setState，未使用 eslint-disable）、`tsc -b`、`npm test` 252/252（新增 `earningsUtils.test.ts`；编辑器 12 组真实剪贴板回归样本全部通过）、`npm run build` 通过。隔离环境冒烟（日历数据与 SSE 流用浏览器拦截模拟，笔记走真实后端）：首次加载自动选中最近日期、板块筛选、EPS Beat/Miss 徽章、SSE 进度 → 完成后网格出现新日期、2 秒后进度条消失、翻月；笔记弹窗中加粗、插入表格后出现行列按钮、⋯ 菜单打开 / 点外部关闭、粘贴 Markdown 出现「格式丢了？」提示、保存后重新打开内容一致。

**阶段 4 第 1 项完成。下一步**：第 2 项——研报 / 产业链 / 日历 / 技术周期写接口改用 Request DTO + Bean Validation（后端）。

### 2026-11-29 · 阶段 4-2：研报 / 产业链 / 日历 / 技术周期写接口 DTO + 校验

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B2 | 新增请求 DTO（Java record + Bean Validation）：`SectorRequest`、`SectorReportRequest`、`RatingRequest`、`MoveRequest`、`MarketEventRequest`、`TechCycleRequest`、`TechCyclePhaseRequest`、`IndustryChainRequest`，替换控制器里直接接收的实体与松散的 `@Data` 载荷类，以及手写的 `isBlank` 判断。长度上限与表结构一致；枚举字段（事件重要程度 `HIGH/MEDIUM/LOW`、阶段类型）用 `@Pattern` 校验；阶段的「结束不早于开始」按季度比较（缺省开始季度视为 Q1、结束季度视为 Q4，与前端一致）；`sortOrder` 缺省为 0 | `dto/*`、`ResearchController.java`、`MarketEventController.java`、`TechCycleController.java`、`IndustryChainController.java` |
| B2（批量赋值） | 市场事件、技术周期、阶段原先直接以实体接收请求体：客户端带上 `id` 时 `save()` 会**覆盖另一条记录**，`createdAt` 也可被改写。现在这些字段不在 DTO 中，一律由服务端决定 | 同上 |
| B6 | 研报「行业名重复」「行业下仍有研报无法删除」的 409 改为带 `message` 的统一 JSON（之前响应体为空）；所有校验失败返回 400 + 字段名 | `ResearchController.java` |
| 修复 | 技术周期：在不存在的周期下创建阶段返回 404（之前会写入孤儿行）；删除阶段校验其所属周期（之前忽略 URL 中的周期 id，任何阶段都能被删除），不匹配返回 404 | `TechCycleService.java`、`TechCycleController.java` |

**行为变化**：
1. 研报行业改名为空白时返回 400（之前静默忽略并返回 200）；更新研报时标题必填（之前为空时保留旧标题）。前端在这两处本就会先拦截，界面上无差别。
2. 超长字段由「数据库约束失败（字段缺失或超长）」变为指明字段名的 400。

**验证**：`mvn test` **437/437**（新增 `WriteRequestValidationTest` 12 个用例：客户端 `id` / `createdAt` / `stockId` 被忽略、标题去空格、枚举与季度范围、同年季度倒序、未知周期 404、跨周期删除 404、重复行业 409 带消息、行业下有研报 409 带消息、研报字段长度与评分范围、移动缺目标 400；`TechCycleServiceTest` 2 个用例走真实 H2）。隔离环境（源码运行后端于 18085 + 临时库，未改动 `target/` 下的 jar，未触碰 dev 进程）用前端真实请求走通：研报新增行业 / 新增 / 编辑中改行业 / 评分 / 拖拽移动；日历新建 / 编辑重要程度 / JSON 导入；技术周期新增阶段（带季度）/ 编辑描述 / 编辑周期；个股产业链新增。另用 `curl` 确认错误响应体：阶段倒序、未知周期 404、非法重要程度、重复行业 409、产业链标题超长。

**下一步**：阶段 4 第 3 项——D4 删除级联（外键 `ON DELETE CASCADE` 或测试兜底，注意 Flyway 版本号接在 V9 之后）。

### 2026-11-29 · 阶段 4-3：删除级联（D4）

两种方案都做：数据库外键负责「删得干净」，结构测试负责「以后不会漏加」。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| D4 | Flyway `V10__cascade_child_rows.sql`：为 6 个原本没有外键的子表加 `ON DELETE CASCADE` 外键——股票 → 文档 / 产业链 / 财报，Idea → 评论 / 附件，技术周期 → 阶段。加约束前先删除父记录已不存在的孤儿行（界面上本就看不到，且会导致加约束失败）。`stock_timeline` 刻意不加外键：它是审计日志，删除股票后仍需保留 | `db/migration/V10__cascade_child_rows.sql` |
| D4 | `StockService.delete`、`IdeaService.delete`、`TechCycleService.deleteCycle` 去掉手工逐表删除，改由数据库级联；随之删除不再使用的 6 个 `deleteBy…` 仓库方法与 `StockService` 中多余的 `IndustryChainRepository` 依赖 | 上述 Service、`repository/*` |
| D4 / T1 | `SchemaForeignKeysTest`：迁移到最新版本后扫描所有 `*_ID` 列，没有外键且不在白名单（附原因：`stock_timeline.stock_id` 审计日志、`mv_alert.rule_id` 告警历史、两张抓取日志的 `run_id` 是 UUID）的列会让测试失败，提示新增迁移。已验证：临时移走 V10 时该测试准确列出 6 个缺失的外键 | `src/test/java/db/migration/SchemaForeignKeysTest.java` |

**未改动**：`stock_categories` 的两个外键（Hibernate 维护多对多关联行，分类删除已先解除关联）；研报行业 / Idea、交易分类「有内容时禁止删除」（409）的规则；宏观模块表结构。

**验证**：
- `mvn test` **441/441**。新增 `V10CascadeChildRowsTest`（从 V9 库开始：写入 6 类有效子行与孤儿行 → 迁移后孤儿被清理、有效行保留 → 删除父记录后子行全部消失、时间线保留）、`SchemaForeignKeysTest`、Idea 删除连带评论 / 附件、技术周期删除连带阶段；原有「删除股票」测试改为先 flush 再断言（级联发生在数据库执行父记录 DELETE 时）。
- **真实数据演练**：解压 2026-11-28 的备份（118 只股票、192 条产业链、72 篇文档、697 条时间线，**无孤儿行**，迁移不会删除任何数据）到临时目录，用新代码启动：Flyway 执行 V10、Hibernate 校验通过，6 个外键均为 `CASCADE`；通过 API 删除一只带 4 条产业链 / 2 篇文档 / 3 个分类的股票后：产业链 192 → 188、文档 72 → 70、分类关联清空、时间线保留并新增 DELETE 记录。演练副本已删除，未触碰 `backend/data` 与 dev 进程。

**注意**：下次启动 dev / prod 时会执行 V10（毫秒级）。

**下一步**：阶段 4 第 4 项——E1 / E7：README 补项目简介、把长篇实现说明迁到 `docs/`；`scripts/` 两个估值抓取脚本的用途说明。

### 2026-11-29 · 阶段 4-4：README 与脚本说明（E1 / E7）

README 只保留「是什么 + 怎么跑 + 开发约定」，长篇参考资料迁到 `docs/` 并在 README 末尾建立文档索引。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| E1 | README 新增项目简介、功能模块总览（按首页分组列出 11 个模块与路由）、快速开始（开发 / 生产启动命令与默认端口）；合并原先含糊的「开发 / 部署」小节；技术栈补 Java 17、Flyway；「前端结构」改名「前端开发约定」。428 → 约 140 行 | `README.md` |
| E1 | 迁出：富文本编辑器实现 → `docs/editor/README.md`；市场日历 JSON 导入 → `docs/market-calendar/import-format.md`；估值快照 JSON 导入 → `docs/valuation-snapshot/import-format.md` | `docs/**` |
| E1（纠错） | 删除过时的「估值快照 — 自动拉取数据」章节：应用里已没有 FMP / Yahoo / 东方财富拉取与「⟲ 拉取数据」「↻」按钮（前后端均无相关代码，`.env.example` 也注明 FMP Key 仅供脚本使用），改为说明用 `scripts/` 生成 JSON 后导入。市场日历导入说明由「选择 .json 文件」更正为实际的「粘贴 JSON」，并补上新增 / 更新两种模式；估值导入补上新增 / 更新模式的规则 | `docs/market-calendar/import-format.md`、`docs/valuation-snapshot/import-format.md` |
| E7 | 新增 `scripts/README.md`：`fetch-valuations.mjs`（FMP API，需 Key，含 PE / PS）与 `fetch_valuations.py`（抓取 stockanalysis.com，免 Key，利润率 / EV/FCF / ROIC，无 PE / PS）的对比表、用法、输出位置，以及「先新增、再用更新模式补字段」的组合用法。两个脚本都保留（数据源与字段互补） | `scripts/README.md` |

**验证**：新文档中的相对链接全部可解析；仓库内没有指向已删除 README 锚点的链接；迁移内容与当前代码逐项核对（编辑器代码结构为上一轮更新后的版本，导入模式对照 `ImportModal` / `ValuationImportModal` 与 `parseImportEvents` / `parseImportJson`，脚本覆盖字段对照两个脚本的输出对象，端口对照启动脚本参数默认值）。文档改动，无需运行测试。

**未做**：README 截图（需要有代表性的真实数据，留待按需补充）。

**下一步**：阶段 4 第 5 项——B10：股票列表接口改为摘要 DTO（列表不再返回全部 CLOB 档案字段，详情再取全量）；`ValuationController.getCompanies` 改为 `SELECT DISTINCT`。

### 2026-11-29 · 阶段 4-5：股票列表摘要 DTO（B10）

先梳理了前端对列表数据的依赖：股票表格（代码 / 市场徽章 / 名称 / 分类标签 / 备注 / 星级）、市场与星级筛选、分类计数、分类分配弹窗的预选、归档视图的前端关键字过滤、时间线 / 日志中心 / 产业链 / 删除确认的标题都只用 `id、code、name、notes、market、researchValue、recommender、archived、archivedAt、categories`；**只有公司档案弹窗读取 9 个 CLOB 档案字段**。另发现「编辑基本信息」把列表里的整条记录作为 `PUT` 请求体发回（`PUT` 是全量替换），列表改为摘要后若不处理会**清空全部档案**——一并改掉。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B10 | 新增 `StockSummary`（上述 10 个字段，`notes` 为 1000 字符的普通列，保留在列表中显示）。`GET /api/stocks`、`/archived`、`/filter`、`/search` 改为返回摘要：JPQL 构造器投影**在数据库层面就不读取 CLOB 列**，分类用一次 `IN` 批量查询挂上；筛选（并集 / 交集）与搜索（原生 SQL）改为先查出 id 再取摘要。列表统一按 id 排序（原先依赖数据库默认顺序） | `dto/StockSummary.java`、`StockRepository.java`、`StockService.java`、`StockController.java` |
| B10 | 新增 `GET /api/stocks/{id}`：完整档案 + 分类（`@EntityGraph`），不存在返回 404。写接口（更新、评分、分类、归档）仍返回完整记录 | `StockController.java`、`StockRepository.java` |
| B10（前端） | `api.ts` 拆出 `StockSummary`，`Stock extends StockSummary` 只多出档案字段；列表、筛选、表格与各弹窗改用 `StockSummary`。写操作返回的完整记录写回列表缓存前先裁剪为摘要（`toStockSummary`） | `api.ts`、`StockTable.tsx`、`stockFilters.ts`、`features/stocks/*`、各弹窗 |
| B10（前端） | 公司档案弹窗拆为两层：外层用 `useStockDetail` 按需取全量（`['stock-detail', id]`，每次打开都取最新、关闭即丢弃），加载中 / 失败时显示同样的弹窗头部与提示（Esc 可关闭）；内层编辑器逻辑不变，保存后把返回结果写入详情缓存 | `ProfileModal.tsx`、`features/stocks/useStockData.ts`、`stockQueries.ts` |
| 修复（随改动） | 「编辑基本信息」保存前先取该股票全量，再把编辑的 4 个字段覆盖上去发送，档案字段原样保留 | `features/stocks/useBasicInfoEditor.ts` |
| B10（`getCompanies`） | 无需再改：阶段 2（B1）已改为数据库内去重——每个 ticker 取最早一条快照的公司名，由 `ValuationAndNoteServiceTest.companiesListsEachTickerOnceWithItsEarliestName` 覆盖。未改为字面的 `SELECT DISTINCT ticker, companyName`：同一 ticker 的公司名在不同快照里不一致时，那样会返回重复的 ticker | — |

**行为变化**：
1. 列表接口不再包含 `business`、`customers`、`competitors`、`strengths`、`structuralWeaknesses`、`future`、`strengthsWeaknessesLegacy`、`founderCeoHolding`、`industryPosition`。冒烟数据中 2 只股票的列表响应 524 字节，而其中一只的详情就有 17 KB——响应体积随档案长度不再增长。
2. 打开公司档案多一次请求，弹窗先显示「加载中…」再出内容（本机毫秒级）。
3. 列表顺序固定为按 id（即添加顺序）；分类标签按分类 id 排列（原先为 `HashSet` 的不确定顺序）。
4. 搜索仍在服务端匹配全部档案字段，结果不变。

**验证**：
- `mvn test` **446/446**：`StockServiceTest` 新增「列表 / 筛选 / 搜索返回摘要且带上各自全部分类、备注 / 推荐人 / 市场」「`findById` 返回完整档案与分类、未知 id 为空」；`StockControllerTest` 新增列表 JSON 不含 `business`、详情含档案、未知 id 404；原有列表 / 筛选 / 搜索断言改为摘要类型。
- 前端：`npm run lint` 0 问题、`tsc -b`、`npm test` **253/253**（新增 `useBasicInfoEditor.test.tsx`：保存基本信息时先取全量，请求体带上档案字段且不含 `categories`——旧实现下该测试失败）、`npm run build` 通过。
- 隔离环境冒烟（`mvn spring-boot:run` 于 18085 + 临时 H2，关闭宏观同步与自动备份；Vite 于 15173，`BACKEND_PORT=18085`；未触碰 dev 进程、`backend/data`、`target/` 下的 jar；结束后已停止服务并删除临时库）：`curl` 确认四个列表接口均为摘要（交集筛选、并集筛选、命中档案正文的搜索都带上完整分类）、详情含全部字段、404；浏览器走通——表格（市场徽章 / 分类标签 / 备注 / 星级）、打开档案（导航圆点与已填字段一致，长文正常渲染）→ 编辑「竞争对手」→ 保存、**编辑基本信息改推荐人后服务端档案全部保留、时间线只记录「推荐人」**、评分、全文搜索与清空、分类筛选与计数、分配分类（预选正确）、日志中心、添加股票、归档视图与前端过滤、归档股票打开档案、恢复归档、`/archive/stocks`；拦截详情请求返回 500 时弹窗显示后端错误信息且 Esc 可关闭。宏观模块：本项未改共享代码（`api.ts` 只改股票类型），打开 `/liquidity`、`/market-valuation` 各 Tab 正常、无控制台错误；未改全局 `queryClient`。

**阶段 4 第 5 项完成。下一步**：第 6 项——F2：`App.css` 拆分为 CSS Modules（⚠ 宏观模块共享全局类与主题变量，按 [1.1 节](#11-对宏观监测模块的影响与防护) 要求在拆分前后截图对比两个模块各 Tab）。

### 2026-11-29 · 阶段 4-6：`App.css` 拆分为 CSS Modules（F2）

`App.css`（7597 行）已删除。只被一个模块使用的样式移入该模块的 `*.module.css`；跨模块共用的、主题变量和元素默认样式留在 `src/styles/` 下三个全局文件。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F2 | 新增 15 个 CSS Modules：技术周期、市场日历、估值比较、Idea、首页 / 归档（`Home.module.css`）、主题选择器、研报 / Idea / 交易共用的列表与弹窗（`features/docs/DocList.module.css`）、编辑器（`editor/Editor.module.css`）、股票模块按组件拆成 6 个（`StockList` / `Profile` / `Timeline` / `IndustryChain` / `DocumentCenter` / `StocksShared`）、财报日历（原全局样式表 `EarningsCalendarModule.css` 改为 `Earnings.module.css`）。类名改为 camelCase（`styles.sidebar`）；`active`、`filled` 等状态类在模块中写成 `:global(.active)`，组件里的条件表达式不用改 | `features/**/*.module.css`、`editor/Editor.module.css`、`Home.module.css`、`ThemePicker.module.css` 及使用它们的约 60 个组件 |
| F2 | 全局样式只剩三个文件（共约 670 行），由 `main.tsx` 引入：`theme.css`（5 套主题变量 + 日历重要程度颜色；注释写明 `chartPalette.ts` 依赖的变量）、`base.css`（重置、滚动条、共享弹窗用的 `fadeIn` / `slideUp` 动画）、`shared.css`（跨模块共用的类，保持原有先后顺序；文件头列出宏观模块直接使用的 11 个公共类） | `styles/*`、`main.tsx` |
| 清理 | 删除死样式：90 条完全重复的规则（估值模块整段重复了两遍）、1 条被后面同名规则完全覆盖的规则、69 条引用了源码中不存在的类的规则（旧版文档列表 / 旧首页卡片 / 旧颜色选择器等；同一规则里仍在用的选择器保留）。没有删除 Tiptap、KaTeX 动态添加的类，也保留了 `market-badge-${market}` 动态拼出的 `market-badge-cn` / `-us` | — |
| 保持原样（3 处） | 拆分后加载顺序变了，3 条模块规则原本被后面的全局规则覆盖、从未生效，搬进模块后会突然生效：分类筛选弹窗宽度 420px（实际一直是 `.glass-modal` 的 440px）、新建 / 编辑分类弹窗宽度 400px（同上，类已从标记中移除）、日志编辑头部 `gap: 10px`（实际一直是 8px）。均已删除这些从未生效的声明，界面与拆分前一致 | `StockList.module.css`、`DocumentCenter.module.css`、`CategoryModals.tsx` |
| 保持原样 | 研报弹窗编辑器的内边距覆盖规则（原本靠写在编辑器规则之后取胜）移到 `Editor.module.css` 末尾，保持“在后者胜” | `Editor.module.css` |

**宏观模块（1.1 节）**：公共类全部原名保留在 `styles/shared.css`（核对源码后，宏观模块实际使用 11 个全局类，比 1.1 节原记录的 6 个多 `header-left`、`app-title`、`modal-overlay`、`glass-modal`、`modal-actions`，已更新 1.1 节）；主题变量原样保留在 `styles/theme.css`；未改动 `features/liquidity`、`features/market-valuation`、`shared/ui/macro`、`shared/charts` 及全局 `queryClient`。

**行为变化**：无（目标就是界面逐像素不变）。附带效果：每个页面首屏都要加载的全局 CSS 由 127.5 KB（gzip 20 KB）降为 13.4 KB（gzip 3.6 KB），其余样式随模块按需加载；CSS 总量基本不变（约 172 KB）。

**验证**：
- 截图对比（核心手段，测试发现不了样式问题）：用 Playwright 驱动本机 Edge，1440×900、固定时间、关闭动画，拦截宏观模块的同步请求以免外网访问和数据变化。数据用 2026-11-28 备份解压到临时目录（后端 `mvn spring-boot:run` 于 18085，关闭宏观同步与自动备份），另补了几条日历事件。覆盖 94 个界面状态 × 深色（nord）/ 浅色（pure）两套主题 = 188 张：首页与设置、归档、股票（列表、滚动、悬停、筛选、搜索、主题菜单、档案阅读 / 编辑 / JSON 导入、基本信息、⋯ 菜单、时间线、日志中心阅读 / 新建日志 / 新建财报、产业链列表与详情、分配分类、分类筛选 / 编辑、新增股票 / 分类、删除确认）、研报 / Idea / 交易（列表、阅读、滚到底部的评论区、编辑、新建）、日历（月视图、选中日期的事件面板、编辑 / 删除确认、导入）、财报日历（选中日期、板块筛选、笔记弹窗及全屏）、技术周期、估值（列表、排序、搜索、筛选、指标浮层、详情、表单、导入、对比表）、流动性与美股估值的各 Tab 和设置面板。
- 对比基准来自一份单独的参考副本（HEAD 加本轮之前未提交的改动，用临时 git worktree 跑在 15174 端口，与改后代码连同一个后端），之后补的场景也能随时生成“改前”截图。
- 结果：dev 模式和生产构建（`vite preview`）各 188 张，均只有 3 张与改前不同，都是已知噪声：新建分类弹窗每次随机选默认颜色；交易记录里一张手机截图有 30 个像素的缩放差异（该图片及 7 层父元素的计算样式和位置逐项比对完全相同，属于栅格化差异）。
- 辅助检查：①不变量检查——任何模块不得以 `:global(...)` 引用已被别的模块改名的类，全局 CSS 也不得引用已改名的类；②层叠顺序审计——从原始组件提取“同一元素上同时出现的类”，找出特异度相同、属性重叠且拆分后先后顺序可能变化的规则对（上表 3 处即由此发现，与截图差异一一对应）。
- `npm run lint` 0 问题、`npx tsc -b`、`npm test` 253/253、`npm run build` 通过；`mvn test` 446/446（后端无改动）。
- 测试完已停止所有临时服务（18085 / 15173 / 15174 / 15175）、删除临时数据库与参考副本，未触碰 dev 进程、`backend/data` 与 `target/` 下的 jar。

**注意**：
1. 今后新样式写进对应模块的 `*.module.css`；只有确实跨模块共用的才放 `styles/shared.css`，并放在它要覆盖的规则之后。README「前端开发约定」已更新。
2. 拆分时看到但未改的既有问题（改前截图中同样存在）：市场日历的星期标题行高度异常偏高；估值对比表中“最优”单元格在深色主题下文字对比度很低。

**阶段 4 第 6 项完成。下一步**：第 7 项——B9：升级 Spring Boot（⚠ 影响最大，按 1.1 节在独立分支进行，全量 `mvn test` + `LiquidityLiveCanaryTest`，并在数据库副本上让两个宏观模块各同步一次）。

### 2026-11-29 · 阶段 4-7：升级 Spring Boot 3.2.5 → 3.5.16（B9）

在独立分支 `upgrade/spring-boot-3.5` 上进行（未提交、未推送）。动手前查了 Spring 官方支持周期：**3.5.x 的 OSS 支持已于 2026-06-30 结束**，目前 OSS 受支持的是 4.0.x（至 2026-12-31）、4.1.x（至 2027-07-31）、4.2.x（至 2027-12-31）。按计划先升 3.5，把 3.x 线内的变化全部消化并验证；4.x 只做评估（见文末）。

**版本变化**（均由 Boot BOM 管理）：

| 组件 | 升级前 | 升级后 |
|------|--------|--------|
| Spring Boot | 3.2.5 | 3.5.16 |
| Spring Framework | 6.1.6 | 6.2.19 |
| Hibernate ORM | 6.4.4 | 6.6.53 |
| Flyway | 9.22.3 | 11.7.2 |
| H2 | 2.2.224 | 2.3.232 |
| Jackson | 2.15.4 | 2.21.4 |
| Tomcat | 10.1.20 | 10.1.55 |
| JUnit / Mockito | 5.10.2 / 5.7.0 | 5.12.2 / 5.17.0 |

PDFBox 3.0.5、POI 5.4.1 为自管版本，未动。前端无改动。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B9 | 父 POM 3.2.5 → 3.5.16 | `backend/pom.xml` |
| B9（配置） | 删除 `spring-boot-maven-plugin` 的 `<fork>true</fork>`（3.x 中已移除该参数，`spring-boot:run` 总是另起进程，原来只会打印 “Parameter 'fork' is unknown” 警告） | `backend/pom.xml` |
| B9（配置） | PDFBox 排除 `commons-logging`：Spring 6.2 发现类路径上同时有 `spring-jcl` 与 `commons-logging.jar` 时会在启动时打印冲突提示；`spring-jcl` 本身提供同一套 API 并转给 SLF4J，PDF 解析不受影响（`FactsetClientTest` 21 个用例 + 真实 FactSet 同步验证） | `backend/pom.xml` |
| B9（行为保持） | `server.shutdown=immediate`：Boot 3.4 起默认优雅停机（最多等 30 秒处理中的请求），财报日历的 SSE 长连接会拖慢 DevTools 热重启；保持 3.2 的立即停机 | `application.properties` |
| B9（废弃 API） | `HandlerMethodValidationException.getAllValidationResults()`（6.2 标记为待删除）改为同义的 `getParameterValidationResults()` | `GlobalExceptionHandler.java` |
| B9（测试） | `@MockBean`（Boot 3.4 废弃、4.0 删除）全部换成 Spring 6.2 的 `@MockitoBean`，6 个测试类 24 处 | `controller/*Test.java` |
| B9（防护） | 新增 `HttpClientConfigTest`：用真实 socket 验证 `externalRestTemplate` / `liquidityRestTemplate` / `marketValuationRestTemplate` 三者——①只连不回的服务端会在配置的读超时内失败；②`ProxySettingsService.proxyFor(host)` 返回的代理确实被使用（假代理收到绝对 URI 请求行），且两个宏观 Bean 的 `User-Agent` 保持不变。已做反向验证：去掉 `liquidityRestTemplate` 的 `.requestFactory(...)`（即交给 Boot 默认实现）后两个用例都失败 | `config/HttpClientConfigTest.java`（新） |

**逐项核对的影响点（无需改代码）**：
1. **HTTP 客户端默认实现**：Boot 3.4 起 `RestTemplateBuilder` 未指定实现时默认从 `SimpleClientHttpRequestFactory` 改为 JDK `HttpClient`，并会应用新的 `spring.http.client.*` 设置。三个 Bean 都显式 `.requestFactory(() -> new RoutingRequestFactory(...))`，项目也没有配置 `spring.http.client.*`，因此实现、超时、按主机走代理都不变（由上面的新测试守住）。`ProxyProbeService`、财报日历直接用 JDK API，不受影响。
2. **Flyway 9 → 11**：H2 支持仍在 `flyway-core` 中；V3 Java 迁移的 `BaseJavaMigration` API 未变；3 个迁移测试直接调用 `Flyway.configure()` 均通过；原先 Flyway 9 关于 “H2 2.2.224 比其测试过的版本新” 的提示（第 11 节阶段 2 注意事项 3）不再出现。
3. **H2 2.2 → 2.3**：两者存储格式均为 `format:3`。用 2.3.232 打开并写入过的库，再用 2.2.224 打开仍可正常读取（Flyway 历史、股票、宏观表都在）——**必要时可直接回退到旧版本，库文件不会卡住**。
4. **Hibernate 6.6**：6.6 对“带 id 去 merge 一个不存在的实体”改为抛异常；唯一的相关写法 `ValuationService.update` 先 `findById` 再保存，不受影响（冒烟中实测新增 / 修改 / 删除快照，`createdAt` 保留）。`ddl-auto=validate` 在真实库副本上通过。
5. Tomcat 10.1.42 起的 multipart 分段数上限（Boot 3.5 设为 50）、Jackson 2.21：对现有上传与宏观模块的 JSON 解析无影响（测试 + 同步实测）。

**行为变化**：无功能变化。日志层面：启动时不再出现 `fork` 和 commons-logging 两条警告；Hibernate 的 `H2Dialect 无需显式指定` 提示（升级前就有）保留未动。

**验证**：
- `mvn test` **446/446**（另用临时 git worktree 跑了升级前的 main：444/444；逐个测试类比对，除新增的 `HttpClientConfigTest` 外各类用例数一致；两次运行的 WARN 日志对比无新增告警）。编译开启 `-Xlint:deprecation`，除已处理的两类外无其他废弃 API。
- `LiquidityLiveCanaryTest`（`-Dgroups=live`）2/2：纽约联储与财政部真实接口正常。
- 前端：`npm run lint` 0 问题、`npx tsc -b`、`npm test` 253/253、`npm run build` 通过。（`npm test` 第一次在机器高负载时有一个 worker 启动超时，重跑全部通过，与本次改动无关。）
- **隔离环境冒烟**（未触碰 dev 进程 8085 / 5173、`backend/data`、`target/` 下的 jar）：
  - 数据库：`backend/data/backups/` 中最新的 `stockdb-20261129-062803.zip` 解压后只有 217 KB，**不是完整库**（疑似某个临时实例把备份写进了真实备份目录，未处理，请留意）；因此用上一份完整备份 `stockdb-20261128-055146.zip`（34 MB）解压到临时目录。
  - 后端 `mvn spring-boot:run` 于 18085（关闭定时同步与自动备份，手动同步仍可用）：Flyway 11 在 H2 2.3 上把副本从 V6 迁到 V10，Hibernate 校验通过。另用空内存库启动一次，V1–V10 全新迁移正常。
  - 代理：副本中原本未启用代理。用应用自身的「网络代理 → 测试」探测本机代理 `127.0.0.1:7890`：Yahoo 直连 403、经代理 200；multpl 直连与代理均不可达（本机网络原因）。在副本上启用代理并让 YAHOO、NYFED 走代理。
  - **流动性手动增量同步**：4/4 成功，写入 297 行，用时 23 秒；同步期间 Java 进程同时有到 `127.0.0.1:7890`（NYFED 经代理）与外网 443 的直连。
  - **美股估值手动增量同步**：YAHOO 成功 69,617 行（**直连 403，证明代理路由生效**）；SHILLER 7,358 行、FRED 35,581 行成功；FactSet 成功（60 周：解析 52、未找到 8、失败 0，PDF 解析正常）；WPR 部分成功（该站只提供当日值，缺 4 个工作日无法回补，与升级无关）；multpl 失败——站点不可达，日志为 `Connect timed out` / `Connection refused`，按重试策略放弃后继续下一个数据源，**超时按配置生效、没有挂住同步线程**。
  - 前端 Vite 于 15173（`BACKEND_PORT=18085`），浏览器检查：`/liquidity` 总览 / 放水雷达 / 趋势图（10 张图逐个滚入视口全部渲染）/ 周报，设置面板（同步记录显示本轮 4 个成功、序列新鲜度 38 正常 0 滞后、阈值、手动序列）；`/market-valuation` 总览 / 估值趋势（8 张图全部渲染）/ 多市场对比 / 盈利能力，设置面板（显示本轮成功 4 · 部分成功 1 · 失败 1）；其余模块 `/`、`/stocks`、`/research`、`/calendar`、`/earnings-calendar`、`/techcycle`（选中 CPO 时间线）、`/ideas`、`/trades`、`/valuation`（含对比分析）、`/archive`、`/archive/stocks` 逐一加载。全程无控制台错误、无失败的 API 请求、无错误边界。另在副本上通过 API 走写路径：估值快照新增 / 修改 / 删除、股票评分修改并恢复、股票详情、未知路径 404。
  - 结束后已停止 18085 / 15173（及 DevTools 的 35729），删除临时库与日志。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`。

**注意**：
1. 合并后首次用新版本启动 dev / prod 会用 H2 2.3.232 打开真实库（存储格式相同；如上所述仍可回退）。真实库 `backend/data/stockdb.mv.db` 在最近一份完整备份之后（11-28 22:49）还有改动，**合并前请先运行一次 `backup-db.cmd`**。
2. `target/` 下现有的 jar 仍是 3.2.5 构建的；`build-prod` 重新打包后才是新版本。

**4.x 评估**（未实施）：

| 方面 | 4.x 的变化 | 对本项目的影响 |
|------|-----------|----------------|
| Jackson 3 | 默认改用 Jackson 3（包名 `tools.jackson`，`ObjectMapper` → `JsonMapper` 为主，异常改为非受检） | **最大**：宏观模块的 `LiquidityHttp`、`MvHttp`、`FredApi` 及各数据源客户端大量使用 `ObjectMapper` / `JsonNode`。Boot 4 提供 Jackson 2 兼容模块，可先保留 Jackson 2 过渡 |
| 模块化 | 自动配置拆成独立模块：需显式引入 `spring-boot-starter-flyway`、H2 Console 模块；`spring-boot-starter-web` 改名 `spring-boot-starter-webmvc`；`RestTemplateBuilder` 移到 `spring-boot-restclient` 模块的新包 | `HttpClientConfig` 改 import；POM 增加 starter |
| 测试 | `@WebMvcTest` / `@DataJpaTest` / `@AutoConfigureMockMvc` 迁到独立的测试模块与新包；JUnit 6；`@MockBean` 已删除（本次已换成 `@MockitoBean`） | 21 个测试类改 import |
| Hibernate 7 / Jakarta EE 11 | Hibernate 7.x、Servlet 6.1、Tomcat 11 | 需在真实库副本上再验一次 `ddl-auto=validate` |
| Flyway 12 / H2 2.5 | — | 再做一次本次的 H2 回退检查（2.3 → 2.5 存储格式是否兼容） |

建议：下一步**直接升到 4.2.x**（4.0.x 的 OSS 支持只到 2026-12-31），在新分支上按「POM 与 import 调整 → Jackson 2 兼容模式跑通全部测试 → 冒烟（同本次）→ 再单独迁移到 Jackson 3」分步进行；本次新增的 `HttpClientConfigTest` 与 `LiquidityLiveCanaryTest` 可直接作为 HTTP 层的回归防护。

**阶段 4 第 7 项（3.5 部分）完成。下一步**：在本分支合并后，评估是否立即进行 4.2.x 升级；否则继续第 8 项——E5：代码风格工具（⚠ 宏观模块无进行中改动时单独一次提交）。

### 2026-11-29 · 阶段 4-7b：升级 Spring Boot 3.5.16 → 4.2.0（B9 第二步）

分支 `upgrade/spring-boot-4.2`，基于 `upgrade/spring-boot-3.5`（`c7b5e97`，3.5 升级的提交，尚未合并到 main）。不推送。按 4-7 的评估执行：代码迁移到 Jackson 3，并用 `use-jackson2-defaults` 保持前端收发的 JSON 不变；`RestTemplate` 本次保留（另立 B11）。

**版本变化**：

| 组件 | 3.5.16 | 4.2.0 |
|------|--------|-------|
| Spring Framework | 6.2.19 | 7.1.0 |
| Hibernate ORM | 6.6.53 | 7.4.15 |
| Flyway | 11.7.2 | 12.11.0 |
| H2 | 2.3.232 | 2.5.252 |
| Jackson | 2.21.4（`com.fasterxml.jackson`） | 3.1.8（`tools.jackson`；类路径上已无 Jackson 2） |
| Tomcat | 10.1.55 | 11.0.27（Servlet 6.1 / Jakarta EE 11） |
| JUnit / Mockito | 5.12.2 / 5.17.0 | 6.1.3 / 5.24.0 |

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B9（依赖） | Boot 4 拆分为更小的模块：`spring-boot-starter-web` → `starter-webmvc`；`flyway-core` → `starter-flyway`（**只有 `flyway-core` 时 Boot 4 不会执行迁移**）；新增 `starter-restclient`（`RestTemplateBuilder` 所在）和 `spring-boot-h2console`（dev profile 的 H2 Console）；测试改用 `starter-webmvc-test` + `starter-data-jpa-test` | `backend/pom.xml` |
| B9（**命名策略，关键**） | Boot 4 默认的物理命名策略改为 `PhysicalNamingStrategySnakeCaseImpl`，**Hibernate 7 中原来的 `CamelCaseToUnderscoresNamingStrategy` 也改成了同样的算法**：`grossMarginQ1` 由 `gross_marginq1` 变为 `gross_margin_q1`，而现有库结构（V1 起）是按旧规则建的，不处理就会启动失败（`ddl-auto=validate` 报列缺失）。新增 `LegacySnakeCaseNamingStrategy`：按旧规则（只在「小写-大写-小写」之间加下划线）命名，并配置为物理命名策略；`LegacySnakeCaseNamingStrategyTest` 固定几个边界用例 | `config/LegacySnakeCaseNamingStrategy.java`（新）、`application.properties`、`config/LegacySnakeCaseNamingStrategyTest.java`（新） |
| B9（Jackson 3） | 17 个 main + 11 个测试文件：`ObjectMapper` / `JsonNode` / `ArrayNode` 改用 `tools.jackson` 包；`JsonProcessingException` → `JacksonException`。逐个核对了 Jackson 调用所在 `try` 块的 `catch`：**Jackson 3 的异常不再继承 `IOException`**，这些位置都已显式捕获 `JacksonException` 或更宽的 `Exception`，没有会“漏出去”的解析异常 | `service/**`、`controller/**`、测试 |
| B9（Jackson 3 `JsonNode`） | `asText(...)` / `isTextual()`（3.x 废弃）改为 `asString(...)` / `isString()`。用一个小程序在 2.21 和 3.1 上实测了各类节点：3.x 中两组方法行为相同，与 2.x 的差别只在边界情况——`null` 节点调用无参版本返回 `""`（2.x 为 `"null"`），对象 / 数组节点调用无参版本会**抛异常**（2.x 为 `""`）。原先 6 处无参 `asText()` 中，`ObservationInput` 前面已检查过 `isString`，其余 4 处（`SeriesParsing.date`、NY Fed 的 `operationDirection` / `auctionStatus`、QE 雷达的 `category`）改为 `asString("")`，**保持遇到异常格式数据时原有的容错**（返回空串 → 跳过），不抛异常 | `ObservationInput`、`SeriesParsing`、`NyFedClient`、`QeAssessmentService` 等 |
| B9（Jackson 行为保持） | `spring.jackson.use-jackson2-defaults=true`：恢复 Jackson 2 的默认值（字段不按字母排序、基本类型收到 `null` 不报错、请求体末尾多余 JSON 不报错等），并保留 Boot 3 原有设置（日期为 ISO 字符串、忽略未知字段）。**已实测关闭它时，「boolean 收到 null」和「请求体末尾多余 JSON」两种请求都会由 200 变为 400** | `application.properties` |
| B9（废弃 API） | `HttpStatus.PAYLOAD_TOO_LARGE` / `isPayloadTooLarge()` → `CONTENT_TOO_LARGE` / `isContentTooLarge()`（RFC 9110 改名，仍是 413）；`ObservationWriter` 中废弃的分批 `batchUpdate(sql, list, 1000, setter)` 改为 `BatchPreparedStatementSetter`：仍用 `ps.setObject` 逐列设值、事务边界仍为每 5000 行一块，只是每块作为一个 JDBC 批次执行（原先拆成 5 个 1000 行的子批次） | `GlobalExceptionHandler`、`RequestSizeLimitFilter`、`StockControllerTest`、`service/common/ObservationWriter.java` |
| B9（测试） | 测试注解换包（`@DataJpaTest` → `org.springframework.boot.data.jpa.test.autoconfigure`，`TestEntityManager` → `...jpa.test.autoconfigure`，`@WebMvcTest` / `@AutoConfigureMockMvc` → `...webmvc.test.autoconfigure`，`HttpClientConfigTest` 用到的两个自动配置类同样换包）；`MvFixtures` 去掉已不会抛出的 `IOException`；周报测试的 mapper 改为 `JsonMapper.builder().build()`（Jackson 3 内置 `java.time`，默认就输出 ISO 日期） | 31 个测试文件 |

**行为变化**：
1. 对前端：无。82 个接口（76 个 GET + 6 个写请求）的响应与 3.5 逐个对比，状态码全部一致，内容全部一致，只有 `Map.of(...)` 构造的 3 类响应体字段顺序不同（`/api/config`、FactSet 报告列表、错误响应体）——`Map.of` 的遍历顺序每次 JVM 启动都是随机的，与升级无关，前端按字段名读取；用 DTO / record 返回的接口字段顺序与原来完全相同。另有 1 处 `consecutiveFailures` 3 → 2，已查明是录基线时浏览器打开美股估值页触发了「过期即刷新」、在基线库上多写了一条 YAHOO 失败记录，与升级无关。
2. 日志：新增 Flyway 12 提示「H2 2.5.252 比其验证过的版本新」（提示性，与当年 Flyway 9 对 H2 2.2 的提示同类）。编译时出现 `RestTemplate` 相关的 `[removal]` 警告（见 B11）。
3. DevTools LiveReload 默认关闭（前端用 Vite，无影响）。Logback 控制台字符集默认改为 UTF-8：已按生产方式（`java` 启动 + `Tee-Object` 写文件）实测，在本机（Java 默认编码 Cp1252）中文日志与 Boot 3 时一样显示为 `???`——升级前就存在，未变好也未变坏（见注意 3）。

**验证**：
- `mvn test` **452/452**（446 + `LegacySnakeCaseNamingStrategyTest` 6 个用例）。未加命名策略时 137 个需要完整上下文 / JPA 的测试全部失败——即它们就是这一问题的防护。`LiquidityLiveCanaryTest` 2/2。
- 前端：`npm run lint` 0 问题、`npx tsc -b`、`npm test` 253/253、`npm run build` 通过（`npm test` 与 Maven 并行跑时出现过 worker 启动超时，单独重跑全部通过；前端无改动）。
- **接口基线对比**：改代码前，先在同一份备份解压出的两个副本中的一个上用 3.5 启动，浏览器走遍所有页面、Tab 与设置面板，收集到前端实际调用的 67 个 GET 接口，加 9 个详情 / 错误 / 管理接口，保存响应；另录 6 个请求体解析用例（基本类型收到 `null` + 未知字段、未知字段、日期格式错误、末尾多余 JSON、字符串数字）。升级后在另一个副本上用 4.2 重放并逐个对比，结果见上「行为变化 1」。
- **隔离环境冒烟**（`stockdb-20261128-055146.zip` 解压的副本；后端 `mvn spring-boot:run` 于 18085，关闭定时同步与自动备份；Vite 于 15173，`BACKEND_PORT=18085`；未触碰 dev 进程、`backend/data`、`target/` 下的 jar）：
  - Flyway 12 在 H2 2.5 上把副本从 V6 迁到 V10，Hibernate 7 校验通过，Tomcat 11 启动。
  - 在副本上启用本机代理 `127.0.0.1:7890`，让 YAHOO、NYFED 走代理。**流动性手动增量同步** 4/4 成功，各源写入行数（216 / 12 / 68 / 1）与 3.5 那次完全相同；同步期间 Java 进程同时有到代理端口与外网 443 的直连。**美股估值手动增量同步**与 3.5 结果逐项相同：YAHOO 69,617 行（直连 403，经代理成功）、SHILLER 7,358、FRED 35,581、FactSet 60 周（解析 52 / 未找到 8 / 失败 0，528 行）、WPR 部分成功、multpl 不可达（`I/O error`，按超时与重试策略放弃后继续下一个源）。
  - 浏览器：`/liquidity` 4 个 Tab（趋势图 10 张、放水雷达等全部渲染）与设置面板（本轮成功 4 · 写入 297 行；新鲜度 38 正常 0 滞后），并**保存一个周报快照再打开**（Jackson 3 序列化入库 → 读回，表格 / 雷达 / 点评完整）；`/market-valuation` 4 个 Tab（估值趋势 8 张、多市场 2 张、盈利能力 7 张）与设置面板（本轮成功 4 · 部分成功 1 · 失败 1 · 写入 113,147 行；108 条序列全部正常）；其余 12 个页面逐一加载，打开股票详情、技术周期时间线、估值对比表（`gross_marginq1` 等列正常读取）。全程无控制台错误、无失败的 API 请求、无错误边界。
  - **H2 回退检查**：被 2.5.252 打开并写入过的库仍是 `format:3`，用 3.5 使用的 2.3.232 打开可正常读取（Flyway 历史到 V10、118 只股票、12 万 MV 观测、8.6 万流动性观测）——必要时可退回 3.5 分支。
  - **生产 jar**：把后端复制到临时目录执行 `mvn -DskipTests package`（不动 `target/`），jar 中不含 devtools / lombok，含 Flyway / H2 / H2 Console 模块；按 `start-prod` 的参数（`--app.web.dist`）启动后，首页、前端路由回退（`/liquidity` 等）、静态资源、API、404 JSON 均正常；默认 profile 下 `/h2-console` 为 404。
  - 结束后已停止 18085 / 18086 / 18087 / 15173，删除临时库、日志与临时打包目录。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`，前端代码无改动。

**注意**：
1. 合并顺序：先合并 `upgrade/spring-boot-3.5`，再合并本分支（本分支基于它）；也可以直接合并本分支（包含两步的提交）。合并后首次启动会用 H2 2.5.252 打开真实库（存储格式相同，可回退）。**合并前请先运行一次 `backup-db.cmd`**。
2. `target/` 下现有的 jar 仍是 3.2.5 构建的，运行 `build-prod` 重新打包后才是新版本。
3. 中文日志在控制台和 `logs/prod-*.log` 中显示为 `???` 是既有问题（Java 默认编码 Cp1252），与本次升级无关；如需修复，可另行统一 Java 输出编码（如 `-Dstdout.encoding=UTF-8`）与 PowerShell 的解码编码。
4. `LegacySnakeCaseNamingStrategy` 今后要一直保留（除非做一次全库改列名的迁移）；新增实体字段时，列名按旧规则生成（如 `fooQ2` → `fooq2`），写迁移脚本时注意。

**阶段 4 第 7 项（B9）完成。下一步**：第 7a 项——B11：`RestTemplate` 迁移到 `RestClient`（⚠ 影响宏观模块 HTTP 层，按 B9 同样的防护验收）；或先做第 8 项——E5：代码风格工具（⚠ 宏观模块无进行中改动时单独一次提交）。

### 2026-11-29 · 阶段 4-7a：`RestTemplate` 迁移到 `RestClient`（B11）

分支 `refactor/b11-restclient`，基于 main（`81e6512`，B9 已合并）。不推送。

**动手前的实测对比**：在临时目录里用 Boot 4.2 自动配置出的 `RestTemplateBuilder` 与 `RestClient.Builder`，接同一个 `SimpleClientHttpRequestFactory`，对着一个记录原始请求的 socket 服务端逐项比较（未改仓库）：

| 方面 | 结果 |
|------|------|
| `Accept` 请求头 | ⚠ **唯一的差异**：`RestTemplate` 按响应类型自动加（`byte[]` → `application/octet-stream, application/json, application/*+json, */*`；`Map` → `application/json, application/*+json`），`RestClient` 不加，会退回 HttpURLConnection 的默认值 `text/html, image/gif, image/jpeg, */*; q=0.2` |
| 4xx / 5xx | 异常类型相同（`HttpClientErrorException` / `HttpServerErrorException` 及 404、429、503 子类）；`getResponseHeaders()`（Retry-After）、`getResponseBodyAsString()`（含 UTF-8 中文）相同。只有异常自身的 `getMessage()` 少了 “on GET request for URL”——`ThrottledHttp` 不用它（自己拼 `HTTP 4xx from host/path`），`StockLookupService` 只写 WARN 日志 |
| I/O 错误 | 均为 `ResourceAccessException`，读超时 / 连接拒绝 / 未知主机三种消息逐字相同（同步记录里的错误文本不变） |
| 响应体 | `byte[]` 原样返回（BOM 保留，由 `ThrottledHttp` 去除）；空 body、204 都返回 `null`；`Map` 解析、缺 Content-Type 时的 `UnknownContentTypeException` 相同；未知状态码（600）、302 跟随相同 |
| URI | 已编码的 `URI`（`%E8…`、`%20`）不会二次编码；自定义请求头（SEC 的 UA / Accept、Twelve Data 的 Authorization）原样发送 |

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B11 | 三个 Bean 改为 `RestClient`，并改名为 `externalRestClient` / `liquidityRestClient` / `marketValuationRestClient`；用 Boot 自动配置的 `RestClient.Builder`（原型作用域，每个 Bean 一个实例，同样带 Boot 的消息转换器），仍显式 `.requestFactory(new RoutingRequestFactory(...))`——实现（HttpURLConnection）、连接 / 读超时、按主机走代理不变，`spring.http.client.*` 不生效；两个宏观 Bean 的 `User-Agent` 原值保留 | `config/HttpClientConfig.java` |
| B11 | `ThrottledHttp` 改用 `restClient.get().uri(uri).accept(...).retrieve().body(byte[].class)`，**显式发送原来的 `Accept`**；`catch` 结构未动（429 重试 + Retry-After、5xx / I/O 重试、其他 4xx 立即失败、404 → `null`、api_key 脱敏、按主机限速均不变） | `service/common/ThrottledHttp.java` |
| B11 | `LiquidityHttp` / `MvHttp` / `FredApi` 改注入对应的 `RestClient`（`@Qualifier` 改名） | 3 个文件 |
| B11 | `StockLookupService`：显式 `@Qualifier("externalRestClient")`（原来靠参数名匹配）；东方财富、Twelve Data 显式发送原来的 `Accept: application/json, application/*+json`；SEC 请求本来就自带 `Accept` / `User-Agent`，不变 | `service/StockLookupService.java` |
| B11（测试） | `ThrottledHttpTest` / `MvHttpTest`：`MockRestServiceServer.bindTo(RestClient.Builder)`，需要重新绑定的用例各自新建 builder 与客户端；`ThrottledHttpTest` 新增 `Accept` 断言；`HttpClientConfigTest` 改用 `RestClientAutoConfiguration` 与 `RestClient` Bean（三项保证不变）；`LiquidityLiveCanaryTest` 改用 `RestClient.builder().requestFactory(...)` | 4 个测试文件 |
| B11（测试） | 新增 `StockLookupServiceTest`（3 个用例）：东方财富的 `Accept` 与已编码关键词、SEC 的请求头、Twelve Data 的 `Authorization` 头 | `service/StockLookupServiceTest.java`（新） |
| B11（配置） | 仅更新注释：`spring-boot-starter-restclient` 同时提供 `RestClient.Builder` 的自动配置，依赖不变 | `backend/pom.xml` |

**行为变化**：无。对外请求的方法、URL、`User-Agent`、`Accept`、代理路由、超时与迁移前相同；错误处理与同步记录中的错误文本相同。只有 `StockLookupService` WARN 日志里的异常消息少了请求 URL。

**验证**：
- 为避免 dev 后端（DevTools 直接运行 `backend/target/classes`）被热重启，所有 Maven 构建 / 测试 / `spring-boot:run` 都在 `backend` 的临时副本中进行（不含 `target`、`data`）。
- `mvn test` **456/456**（452 + `ThrottledHttpTest` 1 + `StockLookupServiceTest` 3）。用 `-Xlint:deprecation,removal` 编译：本分支 **0 个警告**；同样参数编译 main 为 97 个 removal 警告（集中在上述 10 个文件）。`LiquidityLiveCanaryTest` 2/2。
- **反向验证**（只改临时副本，每次改一处，跑完即还原）：①去掉 `liquidityRestClient` 的 `.requestFactory(...)`（交给 Boot 默认实现）→ `HttpClientConfigTest` 两个用例都失败；②去掉 `RoutingRequestFactory` 的读超时 → 超时用例失败（10 秒仍未返回）；③忽略按主机选择的代理 → 代理用例失败；④去掉美股估值 Bean 的 `User-Agent` → 代理用例的 UA 断言失败；⑤去掉 `ThrottledHttp` 的 `.accept(...)` → 新增的 `Accept` 用例失败；⑥去掉东方财富请求的 `.accept(...)` → `StockLookupServiceTest` 失败。
- 前端（无改动）：`npm run lint` 0 问题、`npx tsc -b`、`npm test` 253/253、`npm run build` 通过。
- **隔离环境冒烟**（后端 `mvn spring-boot:run` 于 18085，关闭定时同步与自动备份；Vite 于 15173，`BACKEND_PORT=18085`；未触碰 dev 进程 8085 / 5173、`backend/data` 与 `target/` 下的 jar）：
  - 数据库：`backend/data/backups/` 中出现了新的完整备份 `stockdb-20261129-112909.zip`（解压后 43 MB），主要冒烟用它；另用 B9 用过的 `stockdb-20261128-055146.zip` 再跑一遍两个同步，以便与 B9 逐项对比。
  - 代理：应用自身的「网络代理 → 测试」结果与 B9 相同（Yahoo 直连 403、经代理 200；multpl 直连与代理均不可达）。两个副本上都启用 `127.0.0.1:7890` 并让 YAHOO、NYFED 走代理（11-29 副本中原本已启用、仅 YAHOO 走代理；11-28 副本中原本未启用）。
  - **11-28 副本（与 B9 对比）**：流动性 4/4 成功，**216 / 12 / 68 / 1** 行，与 B9 相同；美股估值 **YAHOO 69,617**（经代理）、SHILLER 7,358、FRED 35,581、FactSet 528 行（**60 周：解析 52 / 未找到 8 / 失败 0**）、WPR 部分成功 63 行（缺 4 个工作日，该站只提供当日值）、multpl 失败——共写入 113,147 行，与 B9 逐项相同。multpl 的 32 次尝试均以 `Connection refused`（26）/ `Connect timed out`（6）结束，按重试策略（含同步器的一次 30 秒重试）放弃后继续下一个源，没有挂住同步线程。同步期间 Java 进程有到 `127.0.0.1:7890` 的连接。
  - **11-29 副本**：流动性 4/4 成功（140 / 8 / 48 / 0，副本更新所以增量更少）；美股估值成功 4 · 部分成功 1 · 失败 1（YAHOO 73、SHILLER 7,358、FRED 2,472、FactSet 1 周未找到、WPR 63、multpl 同上）。
  - 浏览器（11-29 副本）：`/liquidity` 4 个 Tab（趋势图 10 张图逐个滚入视口全部渲染、放水雷达、周报）与设置面板（本轮成功 4 · 写入 196 行；41 条序列正常 38、滞后 0）；`/market-valuation` 4 个 Tab（估值趋势 8 张、多市场 2 张、盈利能力 7 张）与设置面板（成功 4 · 部分成功 1 · 失败 1 · 写入 9,966 行；108 条序列全部正常）；其余 11 个页面 `/`、`/stocks`、`/research`、`/calendar`、`/earnings-calendar`、`/techcycle`、`/ideas`、`/trades`、`/valuation`、`/archive`、`/archive/stocks` 逐一加载。全程无控制台错误、无失败的 API 请求、无错误边界。
  - **个股搜索**：经 Vite 代理调用 6 个查询接口——东方财富（宁德时代 → 300750、茅台 → 600519）、SEC（NVDA；apple 前缀建议，SEC 代码表缓存 10,400 条）、Twelve Data（日股 / 韩股，Key 走 `Authorization`）均正常；并在「添加股票」弹窗里输入「比亚迪」，下拉建议正常（002594 等）。
  - 结束后已停止 18085 / 15173，删除临时库、日志与构建副本。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`，前端代码无改动。

**注意**：
1. VS Code 的 Java 扩展会在保存时把源码自动编译进 `backend/target/classes`，正在运行的 dev 后端（DevTools）因此会热加载当前分支的代码（本次 11:38 发生过，之后 dev 后端健康检查正常）。切回 main 时同样会自动重新编译。
2. `docs/liquidity-monitor/design.md`、`docs/market-valuation/design.md` 中的 `liquidityRestTemplate` / `marketValuationRestTemplate` 是当时的设计记录，未改。
3. 今后新增外部请求时：`RestClient` 不会自动加 `Accept`，对内容协商敏感的站点请显式 `.accept(...)`；按主机走代理的前提是使用这三个 Bean（或 `RoutingRequestFactory`）。

**阶段 4 第 7a 项（B11）完成。下一步**：第 8 项——E5：代码风格工具（⚠ 宏观模块无进行中改动时单独一次提交）。

### 2026-11-29 · 阶段 4-8：代码风格工具（E5）

分支 `style/e5-code-format`，基于 `refactor/b11-restclient`（`62224a0`，B11 尚未合并到 main；基于它可避免两次改动在后端文件上冲突）。不推送。开始前确认：工作区无未提交改动，宏观优化计划无进行中的条目（V-D7 剩余部分为暂缓）。

为了不让 VS Code 的 Java 扩展把格式化后的代码自动编译进 `backend/target/classes`（dev 后端从这里热加载），全部工作在 `%TEMP%` 下的 `git worktree` 中进行，主工作区与 dev 进程不受影响。

**选型（实测改动量）**：

| 方案 | 改动行数 | 结论 |
|------|----------|------|
| 后端 palantir-java-format 2.103.0（4 空格、120 列） | 269 个文件，删除 3,649 行（全部 Java 共 26,580 行，约 14%） | ✅ 采用：与现有 4 空格缩进、长行风格最接近 |
| 后端 google-java-format AOSP（4 空格、100 列） | 277 个文件，删除 6,062 行（约 23%） | — |
| 前端 Prettier：120 列 / 单引号 / 尾逗号 all / 单参数箭头函数不加括号 | 删除约 3,760 行 | ✅ 采用（现有代码单引号、2 空格、单参数箭头函数 660 处不加括号 vs 26 处加括号；p99 行长 132） |
| 同上但 100 列 / 尾逗号 es5 / 箭头函数加括号 / 140 列 | 3,944 / 3,791 / 4,273 / 3,836 行 | — |

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| E5（后端） | Spotless 3.12.0 + palantir-java-format 2.103.0 + `removeUnusedImports`；`spotless:check` 绑定到 `verify`，CI 的 `mvn verify` 即检查格式；`mvn spotless:apply` 格式化 | `backend/pom.xml` |
| E5（前端） | Prettier 3.10.1（精确版本）；`npm run format` / `format:check`；CI 前端任务增加 `format:check`。`endOfLine: auto`：仓库以 LF 存储、Windows 上 `core.autocrlf=true` 检出为 CRLF，两边都不会产生换行符改动 | `frontend/.prettierrc.json`、`package.json`、`.github/workflows/ci.yml` |
| E5（排除） | `.prettierignore`：`src/shared/ui/macro/`（由宏观优化计划负责，留待其下次改动时一起格式化）、编辑器粘贴测试的 `__fixtures__`（剪贴板原文与期望输出，空白有意义）、Markdown、`dist`、锁文件 | `frontend/.prettierignore` |
| E5 | 根目录 `.editorconfig`（末尾换行、去行尾空白、Java/XML/Python 4 空格、前端 2 空格、源码 UTF-8；Markdown 保留行尾空白；未设置换行符与脚本编码，避免影响 `*.ps1` / `*.cmd`） | `.editorconfig`（新） |
| E5（顺带修复） | **在全新的 Windows 检出中，`fixtures.test.tsx` 的 `copilot-markdown-card-image` 用例会失败**：`core.autocrlf=true` 把期望输出文件检出为 CRLF，而测试按字节比较 LF 输出（主工作区里这些文件恰好是 LF，所以一直没暴露；CI 在 Linux 上也不受影响）。新增 `.gitattributes` 让粘贴测试的 fixtures 固定为 LF | `.gitattributes`（新） |
| E5 | 全量格式化单独一次提交 `88d7742`（496 个文件，仅格式），记入 `.git-blame-ignore-revs` | `.git-blame-ignore-revs`（新） |
| E5（文档） | README 新增「代码风格」一节 | `README.md` |

**行为变化**：无。格式化前后：
- **后端**：分别编译格式化前（HEAD 导出）与格式化后的代码，对全部 486 个 class（main + test）的 `javap -c -p -constants` 反汇编逐个比较，**完全相同**（反汇编不含行号，因此只比较实际代码；删除未使用的 import 不影响字节码）。
- **前端**：格式化前后各 `npm run build` 一次。产物中 CSS Module 的类名（如 `_body_1xkft_7`）含有按 CSS 源文本计算的哈希，CSS 空白一变哈希就变，进而所有 chunk 文件名的哈希连锁变化——两边按同样规则改名，不影响行为。把 chunk 哈希、类名哈希与行号归一化后，111 个产物文件中只有 3 个 JS 不同，原因是 Prettier 把 JSX 文本两端的空格拆成了单独的 `{' '}` 子节点（如 `` `/ `,n.total,` 段命中` `` → `` `,n.total,` `,`段命中` ``），React 渲染出的文本完全相同；再把相邻文本合并后，**全部 111 个文件一致**。

**验证**：
- `mvn verify`：456/456，`spotless:check` 通过（287 个 Java 文件）。
- 前端：`npm run format:check`、`npm run lint`（0 问题）、`npx tsc -b`、`npm test` 253/253、`npm run build` 通过。
- **隔离环境冒烟**（worktree 中的后端 `mvn spring-boot:run` 于 18085，`stockdb-20261129-112909.zip` 的临时副本，关闭定时同步与自动备份；Vite 于 15173，`BACKEND_PORT=18085`）：`/liquidity` 4 个 Tab（趋势图 10 张全部渲染）与设置面板（41 条序列：正常 38、滞后 0）；`/market-valuation` 4 个 Tab（估值趋势 8、多市场 2、盈利能力 7 张）与设置面板（108 条序列全部正常）；其余 11 个页面逐一加载。无控制台错误、无失败的 API 请求、无错误边界。结束后已停止服务并删除临时数据。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`。

**注意**：
1. **合并方式**：请用普通合并或快进合并，**不要 squash / rebase**，否则 `88d7742` 的哈希会改变，`.git-blame-ignore-revs` 将失效（届时需把新哈希写进去）。合并顺序：先 `refactor/b11-restclient`，再本分支（也可直接合并本分支，包含 B11 的提交）。
2. 合并后，主工作区的 IDE 会重新编译全部 Java 文件，dev 后端会热重启一次（无行为变化）。
3. 进行中的其他分支（如有）在合并本分支前，先在该分支上运行一次 `mvn spotless:apply` 与 `npm run format`，可大幅减少冲突。
4. 本地 `git blame` 想跳过格式化提交，需执行一次 `git config blame.ignoreRevsFile .git-blame-ignore-revs`（GitHub 网页会自动跳过）。

**阶段 4 第 8 项（E5）完成。下一步**：第 9 项——F7 / E4：OpenAPI 文档与类型生成（⚠ 先只引入 Swagger 文档；类型生成先在其他模块试点，不替换 Liquidity / Mv 的手写类型）。

### 2026-11-29 · 合并 B11 与 E5 到 main

合并前运行 `backup-db.cmd`（dev 后端在线备份 `stockdb-20261129-125403.zip`，17.9 MB）。`style/e5-code-format`（包含 `refactor/b11-restclient`）以快进方式合并到 main，提交哈希不变，`.git-blame-ignore-revs` 中的 `88d7742` 仍然有效。合并后 IDE 重新编译、dev 后端热重启一次，接口正常。main 未推送（领先 origin 6 个提交）。

### 2026-11-29 · 阶段 4-9：OpenAPI 文档与生成类型试点（E4 / F7）

分支 `feat/e4-f7-openapi`，基于合并后的 main（`a609ddc`）。不推送、不合并。仍在 `%TEMP%` 下的 git worktree 中进行，dev 进程不受影响。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| E4 | 引入 springdoc-openapi 3.2.1（支持 Boot 4；swagger-core 3.0 已基于 Jackson 3，**没有把 Jackson 2 带回类路径**）。`springdoc.api-docs.enabled` / `swagger-ui.enabled` 默认 `false`，仅 dev profile 打开（与 H2 Console 相同）；新增测试确认默认配置下 `/v3/api-docs`、`/swagger-ui.html` 为 404 | `pom.xml`、`application.properties`、`application-dev.properties`、`StockClassifierApplicationTest` |
| E4（**文档正确性**） | springdoc 按类的简单名命名 schema，而 API 中有 9 组嵌套类重名（`CategoryPayload`、`RatingPayload`、`ManualSeriesRequest`、`Dashboard`、`Card`、`Row`、`ScatterPoint`、`CatalogEntry`、`SourceStatus`），**同名的会互相覆盖**：例如流动性模块的 `Card` / `Dashboard` / `CatalogEntry` / `ScatterPoint` 在文档里显示的是美股估值的模型。新增 `NestedTypeNameResolver`：嵌套类以外部类名（去掉 `Controller` / `Service` 后缀）为前缀，如 `TradeCategoryPayload`、`LiquidityDashboardCard`；名称已带该前缀的不重复（`TradeDto`）。**只改文档中的名字，不改宏观模块代码**。核对：138 个路径在名称映射后完全相同，原有 99 个 1:1 的 schema 内容不变，schema 总数 109 → 120（多出的 11 个就是原先被覆盖掉的） | `config/OpenApiConfig.java`（新） |
| F7（可空约定） | Java 模型本身不带可空信息，springdoc 生成的属性全部是可选的（`id?: number`），直接替换手写类型会迫使组件代码到处加 `!` 或把 `null` / `undefined` 混用——即计划中提到的风险。新增 `NullMarkedProperties`：类加 JSpecify `@NullMarked` 时，**每个属性都是 required**（Jackson 会写出每个字段，包括 null），只有标 `@Nullable` 的字段为 `T \| null`（OAS 3.1 `type: [T, "null"]`）。只作用于本项目的类（Spring 7 自身的包也是 `@NullMarked`，最初误把 `SseEmitter.timeout` 标成了 required，已排除）。请求体（`TechCycleRequest` 等）不加 `@NullMarked`，沿用 springdoc 的规则（`@NotNull` / `@NotBlank` 才 required）。springdoc 自带的 `JavaNullablePropertyCustomizer` 在本项目中未生效，因此可空也由这个转换器处理 | `config/OpenApiConfig.java` |
| F7（试点模型） | `TechCycle`、`TechCyclePhase` 加 `@NullMarked`，可空字段加 `@Nullable`（逐个按实体约束与写入逻辑核对：`sortOrder` 由请求缺省为 0、`createdAt` 由 `@PrePersist` 设置，均非空）；`phaseType` 加 `@Schema(allowableValues = …)`，与请求上的 `@Pattern` 一致（副本库中现有数据只有 `GROWTH`、`DECLINE`）；`TechCyclePhaseRequest` 的校验方法 `isEndNotBeforeStart()` 被当成了请求字段，加 `@Schema(hidden = true)` 隐藏。均为注解，不改运行时行为 | `entity/TechCycle.java`、`entity/TechCyclePhase.java`、`dto/TechCyclePhaseRequest.java` |
| F7（管线） | `OpenApiContractTest`：以文档开启的配置启动，截取 `TYPED_PATHS`（目前只有 `/api/tech-cycles`）及其引用的全部 schema，与 `frontend/src/shared/api/openapi.json` 比较；`-Dopenapi.update=true` 时改为写入。另两个用例固定重名处理与可空约定。前端 `npm run gen:api`（openapi-typescript 7.13.0）由它生成 `schema.d.ts`；CI 前端任务重新生成并 `git diff --exit-code`。openapi-typescript 的 peer 依赖为 TypeScript 5，项目是 6：用 `overrides` 让它使用项目的 TypeScript（未使用 `legacy-peer-deps`），已确认 TS 5 与 TS 6 下生成结果逐字节相同、干净的 `npm ci` 可正常安装 | `config/OpenApiContractTest.java`（新）、`frontend/package.json`、`frontend/src/shared/api/*`（新）、`.github/workflows/ci.yml`、`frontend/.prettierignore` |
| F7（前端试点） | `api.ts` 中技术周期的 4 个类型改为生成类型（`TechCycle`、`TechCyclePhase`、`TechCycleRequest`、`TechCyclePhaseRequest`），创建 / 修改函数改收请求类型。由此暴露的差异：响应里可空字段实际一直是 `null`（手写类型写成了可选 `?:`），`TechCyclePhase` 缺 `createdAt`。处理方式只放宽参数类型（`phaseColor`、季度计算接受 `null`），这些位置原本就用 `??` / 真值判断处理 null，**运行时行为不变**；测试工厂补齐必填字段 | `api.ts`、`features/techcycle/*` |

**宏观模块**：未替换 Liquidity / Mv 的手写类型；宏观代码无改动（仅文档里 schema 名称更正）。`api.ts` 属于 1.1 节的共享点，已按通用验收走查两个模块。

**验证**：
- `mvn verify`：460/460（456 + `OpenApiContractTest` 3 + 文档默认关闭 1），Spotless 通过。开发中测试抓到一个**真问题**：最初的 `OpenApiConfig` 依赖 springdoc 的 Bean，而文档关闭时（默认 / 生产）这些 Bean 不存在，**应用会启动失败**；已改为仅在 `springdoc.api-docs.enabled=true` 时加载。
- 前端：`format:check`、`lint`、`tsc -b`、`npm test` 253/253、`build` 通过；干净的 `npm ci` + `gen:api` 无差异。
- **接口不变**：同一备份（`stockdb-20261129-125403.zip`）解压两份，main 与本分支各用一份、dev profile、关闭定时同步与自动备份，分别跑在 18086 / 18085。对 80 个接口（全部无路径参数的 GET、每个技术周期的阶段、5 个股票详情、2 个 404）逐个比较（JSON 按键排序）：状态码全部一致；内容只在 `timestamp` 字段和「启动时把中断的同步标为失败」的时间上不同，其余完全一致。
- **浏览器（本分支）**：技术周期——查看 CPO 时间线（含 / 不含季度的阶段）、新建周期、添加含季度 + 备注 / 不含季度两个阶段、编辑阶段季度、编辑周期简介、删除阶段、删除周期；所有写请求 200，请求体与生成的请求类型一致，响应中每个字段都出现、空值为 `null`，与生成的响应类型一致。`/liquidity` 4 个 Tab（趋势图 10 张）、`/market-valuation` 4 个 Tab（8 / 2 / 7 张）、其余 10 个页面；`/swagger-ui.html` 正常显示（OAS 3.1，按控制器分组，宏观模型名为新的 `LiquidityDashboardDashboard` 等）。全程无控制台错误、无失败的 API 请求。结束后已停止 18085 / 18086 / 15173 并删除临时数据。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`。

**注意**：
1. 合并后，在 dev 环境打开 `http://127.0.0.1:8085/swagger-ui.html` 即可查看文档。
2. 扩大试点时：给对应 Controller 的路径加进 `OpenApiContractTest.TYPED_PATHS`，给响应模型加 `@NullMarked` / `@Nullable`（逐字段按实体约束核对），然后更新 `openapi.json`、`npm run gen:api`，再替换 `api.ts` 的手写类型。交易记录的类型被 `features/docs` 的泛型（与 Idea 共用）引用，迁移时两个模块需一起处理。

**阶段 4 第 9 项完成（F7 为试点状态）。** 阶段 4 的固定顺序项已全部完成；后续按需：F7 逐模块迁移、B3（后端 Idea / Trade 抽象）、D3（附件落盘）、第 8 节产品功能。

### 2026-11-29 · 按需项顺序；B3：后端 Idea / Trade 抽公共层

**顺序**（与你确认）：B3 → F7（Idea + 交易一起改用生成类型）→ D3 → 第 8 节。理由：F7 要给响应模型加 `@NullMarked` / `@Nullable`、给请求体补约束，先做 B3 可避免注解落在随后会被合并掉的类上；交易与 Idea 共用 `features/docs` 的泛型，必须一起迁；D3 会改 `IdeaAttachment` 与附件接口，放在 B3 之后避免冲突，且需要 Flyway V11 与备份脚本同时打包 `data/files/`；第 8 节的数据导入导出依赖 D3 的附件存储方式。

分支 `refactor/b3-idea-trade-common`，基于 main（`bf8b782`）。不推送、不合并。在 `%TEMP%` 下的 git worktree 中进行，dev 进程与主工作区不受影响。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| B3（实体 / 仓库） | 实体只加接口：`Idea` / `Trade` 实现 `DocEntry<C>`，`IdeaCategory` / `TradeCategory` 实现 `DocCategory`（方法由 Lombok 生成，**未用 `@MappedSuperclass`，表结构与 Flyway 不变**）。仓库继承 `@NoRepositoryBean` 的 `DocCategoryRepository`（`existsByName`）/ `DocEntryRepository`（`countByCategoryId`、`searchByKeyword`，各模块仍用自己表上的原生查询） | `entity/DocCategory.java`、`entity/DocEntry.java`（新）、`repository/Doc*Repository.java`（新）、4 个实体与 4 个仓库 |
| B3（Service） | `DocEntryService<E, C>`：分类增删改（重名 → 空、有条目禁止删除）、条目增改（标题去空格、空标题不覆盖、评分截断 0–5、`categoryId` 为空即移出文件夹）、评分、搜索、删除。`TradeService` 只剩列表查询；`IdeaService` 只剩未归档列表、归档（单篇 / 文件夹联动）、附件、评论。删除结果枚举 `HAS_IDEAS` / `HAS_TRADES` 合并为 `HAS_ENTRIES`（仅内部使用）。`TradeService.delete` 随之带上 `@Transactional`（与 Idea 一致，无可观察差异） | `service/DocEntryService.java`（新）、`IdeaService.java`、`TradeService.java` |
| B3（Controller） | `DocEntryController<E, C, D>` 声明共用的 10 个端点（分类 4 个、列表、搜索、增、改、评分、删除），子类只提供 `@RequestMapping` 与 `toDto`；`TradeController` 174 → 22 行，`IdeaController` 362 → 约 220 行（归档 / 附件 / 评论）。**保留原有手写校验与错误响应**（空分类名 / 空标题 / 评分越界都是空 body 的 400，没有改成 Bean Validation，那会让 400 带上 JSON 消息）——收紧校验留给 F7 | `controller/DocEntryController.java`（新）、`IdeaController.java`、`TradeController.java` |
| B3（DTO） | 请求：`DocCategoryPayload`、`DocEntryPayload`、`DocRatingPayload`（record，原 6 个嵌套类）；响应：`IdeaDto`、`TradeDto` 移到 `dto/` 并改为 record，共用字段（分类扁平化、时间戳）由 `DocEntryFields` 计算。字段名与 JSON 输出不变 | `dto/Doc*.java`、`dto/IdeaDto.java`、`dto/TradeDto.java`（新） |
| B3（API 文档） | 继承来的方法名在两个 Controller 中相同，springdoc 会加与扫描顺序相关的后缀（`getAll_1`、`delete_2`），F7 把这些路径加入契约快照后会很脆弱。`OpenApiConfig` 新增 `OperationCustomizer`：`DocEntryController` 声明的端点以模块命名（`ideaGetAll`、`tradeUpdateRating`…）。仅影响 dev 下的文档 | `config/OpenApiConfig.java` |
| 测试 | 新增 `DocEntryControllerTest`（`@WebMvcTest`，对 `/api/ideas`、`/api/trades` 参数化，共 10 例：分类名必填 / 重名 409、删除分类的状态码映射、标题必填与评分越界为空 body 的 400、空搜索不查库、DTO 字段）；`OpenApiContractTest`：原用 Idea / Trade 的 `CategoryPayload` 作重名示例，这两个类已合并，改用宏观模块仍存在的重名组，"外部类前缀不重复"改为直接测解析器（新增 1 例），并新增 operationId 用例（1 例）；`IdeaAndTradeServiceTest` 改用新枚举 | `controller/DocEntryControllerTest.java`（新）、`config/OpenApiContractTest.java`、`service/IdeaAndTradeServiceTest.java` |

**行为变化**：无（接口层面）。仅 dev 下 OpenAPI 文档的变化：请求体 schema 由 `IdeaPayload` / `TradePayload` / `IdeaCategoryPayload` / `TradeCategoryPayload` / `IdeaRatingPayload` / `TradeRatingPayload` 合并为 `DocEntryPayload` / `DocCategoryPayload` / `DocRatingPayload`；上述 operationId 改名。宏观模块重名组由 9 组变为 7 组（被合并的两组正是 Idea / Trade 的）。

**宏观模块**：无改动，不涉及 1.1 节共享点（`api.ts`、`shared.css`、`HttpClientConfig`、`queryClient` 等均未改）；前端代码未改。

**验证**：
- `mvn verify`：472/472（460 + `DocEntryControllerTest` 10 + `OpenApiContractTest` 2），Spotless 通过；`openapi.json` 快照（技术周期）无变化，无需 `gen:api`。
- 前端（未改，仍全量跑）：`format:check`、`lint`、`tsc -b`、`npm test` 253/253、`build` 通过。
- **接口不变**：`stockdb-20261129-134504.zip` 解压两份，main（18086）与本分支（18085）各用一份，dev profile，关闭定时同步与自动备份。脚本对两边发送同样的请求并比较状态码与响应体（JSON 按键排序、时间戳归一化；下载另比较 `Content-Type` / `Content-Disposition` / `Content-Length`）：
  - 只读 206 个：两个模块的分类、全部 / 按分类列表（含不存在的分类）、7 个关键词搜索（含 `%`、`_`、空白、缺参数）、Idea 归档列表、每条 Idea（含归档）的评论与附件列表、每个附件的下载、不存在 Idea 的 404；
  - 写入序列 84 个（两边库状态相同，ID 一致）：分类新建 / 重名 409 / 空名与缺名 400 / 超长 400 / 改名 / 空名改名 / 不存在 404；条目新建（评分 9 截断、不存在的分类）/ 空标题与缺标题 400 / 超长标题 400 / 改（空标题保留、移出文件夹）/ 不存在 404；评分 5 / 6 与缺失 400 / 不存在 404；有条目时删除分类 409；Idea 单篇归档 / 文件夹归档 / 单篇恢复带出文件夹 / 文件夹恢复；评论增改删（跨 Idea 404）；附件上传（中文文件名）/ 下载 / 跨 Idea 404 / 删除；条目与分类的重复删除 404。
  - 结果 **290/290 完全一致**。OpenAPI 中 Idea / Trade 的 22 个路径展开 `$ref` 后与 main 完全一致（泛型类型参数被正确解析），只有 operationId 不同（见上）。
  - 中途重启过一次分支后端，自增 ID 与 main 错开（H2 重启后的序列位置不同，与代码无关），因此两边都换新副本重跑，结果如上。
- **浏览器（本分支，Vite 15173 → 18085）**：交易——新建分类、重名（409）、新建记录（分类 / 子分类 / 3 星 / 正文）、编辑标题、列表上改 5 星、搜索、删除有记录的分类（提示「无法删除…请先移除该分类下的所有交易记录」）、删除记录与分类，接口确认保存的内容正确。Idea——新建、发表评论、归档（80 → 79）、在 `/archive/ideas` 恢复（归档 4 → 3）、删除、删除分类。其余 11 个页面；`/liquidity` 4 个 Tab（趋势图 10 张）与设置面板，`/market-valuation` 4 个 Tab（估值趋势 8、多市场 2、盈利能力 7 张）与设置面板。全程无未预期的控制台错误、无失败的 API 请求、无错误边界。结束后已停止 18085 / 18086 / 15173 并删除临时数据与对比用 worktree。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`。

**发现的已有问题（未修，与 B3 无关）**：在 Idea / 交易侧栏新建分类时输入已存在的名字，后端按预期返回 409，但前端 `CategorySidebar.submitAdd` 没有捕获该异常，表现为未处理的 `AxiosError`（控制台报错，无用户提示）。main 上行为相同（前端代码与后端响应都一致）。可在 F7 迁移这两个模块时一并处理。

**注意**：
1. 没有新增 Maven / npm 依赖；合并后 IDE 会重新编译，dev 后端 DevTools 热重启即可加载。
2. F7 迁移 Idea / 交易时：两个模块的响应模型是 `IdeaDto` / `TradeDto`（record）与实体 `IdeaCategory` / `TradeCategory`，请求体是三个 `Doc*Payload`；若届时改用 Bean Validation，400 会带上 JSON 消息（行为变化，需记录）。

**B3 完成。下一步**：F7——Idea 与交易一起改用生成类型（⚠ 改 `api.ts`，按 1.1 节验收）。

### 2026-11-29 · 合并 B3 到 main

合并前运行 `backup-db.cmd`（dev 后端在线备份 `stockdb-20261129-143445.zip`，17.5 MB）。`refactor/b3-idea-trade-common` 以快进方式合并到 main（`1ba0198`），无新增依赖。合并后 IDE 重新编译、dev 后端热重启一次，Idea / 交易 / 宏观 / 股票接口正常。main 未推送。下一步：F7——Idea 与交易一起改用生成类型。

### 2026-11-29 · F7：Idea / 交易改用生成类型

分支 `feat/f7-idea-trade-types`，基于 main（`c57926b`）。不推送、不合并。在 `%TEMP%\wt-f7` 的 git worktree 中进行，dev 进程与主工作区不受影响。方案与 Bean Validation 事先与你确认。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F7（契约） | `OpenApiContractTest.TYPED_PATHS` 加入 `/api/ideas`、`/api/trades`（含附件、评论，共 22 个路径）；`openapi.json` / `schema.d.ts` 重新生成。原有技术周期部分逐字段不变 | `config/OpenApiContractTest.java`、`frontend/src/shared/api/*` |
| F7（响应模型） | `IdeaDto`、`TradeDto`、`IdeaCategory`、`TradeCategory`、`IdeaController` 内嵌的 `AttachmentDto` / `CommentDto` 加 `@NullMarked`。逐字段按实体约束核对后，只有这些字段标 `@Nullable`：`categoryId` / `categoryName`（可不在文件夹中）、`subCategory`、`content`（CLOB 列可空）、`archivedAt`；`id`、`title`、`rating`、`archived`、`createdAt` / `updatedAt`（`@PrePersist` 设置，列非空）以及附件 / 评论的全部字段均不为 null | `dto/IdeaDto.java`、`dto/TradeDto.java`、`entity/IdeaCategory.java`、`entity/TradeCategory.java`、`IdeaController.java` |
| F7（可空约定扩展） | `NullMarkedProperties`：没有 `@NullMarked` 的本项目类（请求体）中，标 `@Nullable` 的字段输出为 `T \| null`，但仍是可选字段。用于 `DocEntryPayload.categoryId`（`null` = 移出文件夹）。此前只有技术周期的两个实体用了 `@Nullable`，且它们本来就是 `@NullMarked`，因此其他 schema 不受影响（已对比完整 `/v3/api-docs`，见下文） | `config/OpenApiConfig.java` |
| B2 收尾（Bean Validation） | `DocCategoryPayload.name` 加 `@NotBlank`；`DocEntryPayload.title` 加 `@NotBlank`；`DocRatingPayload.rating` 加 `@NotNull @Min(0) @Max(5)`；评论 `content` 加 `@NotBlank`，去掉控制器中对应的手写判断。新建分类重名改为抛 `ResponseStatusException(409, "分类「x」已存在")`。生成的请求类型因此准确（`title` / `name` / `rating` 为必填） | `dto/Doc*Payload.java`、`DocEntryController.java`、`IdeaController.java` |
| F7（前端） | `api.ts`：`Idea`、`IdeaCategory`、`IdeaAttachment`、`IdeaComment`、`Trade`、`TradeCategory` 改为生成类型，增 / 改函数改收生成的 `DocEntryPayload` / `DocCategoryPayload`。`features/docs` 的 `DocItem` / `DocPayload` 中，`subCategory`、`content` 放宽为允许 `null`（实际响应一直是 `null`，手写类型写成了可选）；`DocReadModal.content`、`printDocument.contentHtml` 也接受 `null`——这些位置原本就用 `\|\|` 处理空值，**运行时行为不变** | `api.ts`、`features/docs/docQueries.ts`、`DocReadModal.tsx`、`printExport.ts`、两个测试工厂 |
| 修复（B3 记录中发现的问题） | `CategorySidebar` 的 `submitAdd` / `submitUpdate` 捕获失败：toast 显示后端消息，并保持输入框打开以便修改（之前是未处理的 `AxiosError`，没有任何提示）。侧栏由 Idea / 交易 / 研报共用，三处一起修好 | `CategorySidebar.tsx` |
| 测试 | `DocEntryControllerTest`：400 改为断言 JSON `message` 中的字段名，新增空白改名 / 空白标题更新为 400、重名 409 消息；新增 `ideaCommentNeedsContent`（1 例）。`OpenApiContractTest` 新增「请求体中的 `@Nullable` 可空但仍可选」断言。新增 `CategorySidebar.test.tsx`（3 例：新建失败显示消息并保持输入、新建成功关闭输入、改名失败保持输入） | `DocEntryControllerTest.java`、`OpenApiContractTest.java`、`CategorySidebar.test.tsx`（新） |

**行为变化**（前端本来就会先拦截这些情况，界面上没有差别）：
1. Idea / 交易的 400，以及新建分类重名的 409，现在都带统一 JSON（`message` 含字段名，例如 `title must not be blank`；重名为「分类「x」已存在」），之前响应体为空。
2. 分类改名为空白：由 200 静默忽略变为 400。
3. 更新条目时标题为空白：由保留旧标题变为 400。
4. 评论更新内容为空白：由静默忽略变为 400。
5. 资源不存在且请求体也非法时（如不存在的 Idea 上发空评论）：由 404 变为 400（校验先于查库）。
6. 前端：侧栏新建 / 改名分类失败时显示 toast，并保持输入框打开。

**宏观模块**：未替换 Liquidity / Mv 的手写类型，宏观代码无改动；`api.ts` 只改了 Idea / 交易两段；未改 `GlobalExceptionHandler`、`HttpClientConfig`、全局 `queryClient`、`shared.css`、`docs/macro-optimization/*`、`frontend/src/shared/ui/macro/*`。`CategorySidebar` 不被宏观模块使用。

**验证**：
- `mvn verify`：473/473（472 + 1），Spotless 通过。
- 前端：`format:check`、`lint`、`tsc -b`、`npm test` 256/256（253 + 3）、`build` 通过；重新运行 `gen:api` 无差异。
- **接口对比**：`stockdb-20261129-143445.zip` 解压两份，main（18086）与本分支（18085）各用一份，dev profile，关闭定时同步与自动备份，用脚本对两边发送相同请求（JSON 按键排序、时间戳归一化）：
  - 只读 242 个，**全部一致**：50 个无参数 GET（其中 33 个是宏观接口）、两个模块的分类列表 / 按分类列表 / 6 个关键词搜索，以及每条 Idea（含已归档）的评论与附件列表；
  - 写入序列 61 个：38 个一致；23 个不同，**全部属于上述行为变化 1–5**，其中两个评分响应的 `content` 不同，是前一步空白标题更新在 main 上生效、在分支上被拒绝的连带结果。自增 ID 两边一致。
  - 完整 `/v3/api-docs`：138 个路径完全相同；117 个 schema 中只有 Idea / 交易的 10 个有变化（3 个 `Doc*Payload`、`IdeaDto`、`TradeDto`、`IdeaCategory`、`TradeCategory`、附件 / 评论的 3 个），其余（包括宏观模块）不变。
- **浏览器（本分支，Vite 15173 → 18085）**：
  - 交易：侧栏新建重名分类（toast「分类「交易经验」已存在」，输入框保持打开）；新建记录（内联新建文件夹 + 子分类 + 3 星 + 正文）；编辑标题；文件夹改为重名（toast，输入框保持打开）再改为新名字；列表上改 5 星；搜索正文；删除非空文件夹（提示「无法删除…」）；删除记录与文件夹。请求体均与生成的请求类型一致。
  - Idea：新建（内联新建文件夹）；发表评论；上传附件（中文文件名）；归档（80 → 79，归档区 3 → 4）；在 `/archive/ideas` 恢复（4 → 3）；删除 Idea 与文件夹。
  - 研报：侧栏新建重名行业，提示「行业「半导体内存」已存在」（同一修复的附带收益）。
  - 归档中心；`/liquidity` 4 个 Tab（放水雷达 2 张图、趋势图 10 张）与设置面板；`/market-valuation` 4 个 Tab（估值趋势 8、多市场 2、盈利能力 7 张）与设置面板。
  - 全程无页面异常、无失败的宏观请求；控制台中的错误只有预期的 409（由 `api.ts` 拦截器打印）。
  - 结束后已停止 18085 / 18086 / 15173，并删除临时数据与对比用 worktree。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。

**注意**：没有新增 Maven / npm 依赖；合并后 IDE 会重新编译，dev 后端热重启即可加载。

**F7 的 Idea / 交易迁移完成。下一步**：D3——附件落盘（Flyway V11，备份脚本同时打包 `data/files/`）。F7 其余模块（股票、分类、估值、研报、日历、财报、产业链）可在需要时按同样方式逐个迁移。

### 2026-11-29 · 合并 F7 到 main

合并前运行 `backup-db.cmd`（dev 后端在线备份 `stockdb-20261129-153313.zip`，17.5 MB）。`feat/f7-idea-trade-types` 以快进方式合并到 main（`d13d6b6`），无新增依赖。合并后 dev 后端热重启一次，Idea / 交易 / 宏观 / 股票接口正常，`POST /api/ideas` 空请求体已返回带 `message` 的 400（F7 行为生效）。main 未推送。下一步：D3——附件落盘。

### 2026-11-29 · 阶段 4：D3——Idea 附件落盘

分支 `feat/d3-attachment-files`，基于 main（`9c61fd4`）。不推送、不合并。在 `%TEMP%\wt-d3` 的 git worktree 中进行，dev 进程与主工作区不受影响。方案事先与你确认：只做附件，图片保留在库中；不在启动时自动做迁移前备份；新增恢复脚本。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| D3（存储） | 新增 `AttachmentStorage`：附件写到 `app.files.dir`（默认 `./data/files`，dev / prod 都以 `backend/` 为工作目录，即 `backend/data/files/`），路径为 `idea-attachments/{ideaId}/{uuid}`，磁盘文件名不含原文件名。先写 `.tmp` 再原子改名；路径不能越出根目录。上传：先写文件再插入行，插入失败就删除文件。删除附件 / 删除 Idea：**事务提交后**才删除文件（回滚时文件保留），Idea 的目录变空后一并删除；删除文件失败只记 warn | `service/AttachmentStorage.java`（新）、`service/IdeaService.java`、`entity/IdeaAttachment.java`（`data` → `storagePath`） |
| D3（迁移 V11） | Java 迁移 `V11__Move_idea_attachments_to_files`，通过 Flyway 占位符 `filesdir`（= `app.files.dir`）获取目录。H2 的 DDL 不能回滚（Flyway 视 H2 为不支持事务性 DDL），所以**先把所有 BLOB 流式写成文件，并回读核对长度与 SHA-256，之后才改表结构**：新增 `storage_path`（`IF NOT EXISTS`）→ 回填 → 设为 NOT NULL → 删除 `data` 列。文件名由行 id 派生，重跑会覆盖而不会产生重复文件 | `db/migration/V11__Move_idea_attachments_to_files.java`（新）、`application.properties` |
| D3（下载） | 从文件读取；响应头的构造方式不变。文件缺失时返回 404，并带 JSON 消息「附件文件不存在」（同时记 error 日志） | `controller/IdeaController.java` |
| D3（备份） | `DatabaseBackupService.backupNow`：`BACKUP TO` 之后，把 `app.files.dir` 追加到同一个 zip 的 `files/` 下（跳过上传中的 `.tmp`）；追加失败就删除这个 zip，避免留下看似完整的备份。备份与删除文件共用 `AttachmentStorage` 的锁。`backup-db.ps1` 离线模式同样打包 `stockdb.mv.db` + `files/`（用 .NET ZipArchive 写入 `/` 分隔的条目名），并新增 `-DataDir` 参数 | `service/DatabaseBackupService.java`、`backup-db.ps1` |
| D3（恢复） | 新增 `restore-db.ps1/.cmd`：不带参数时列出最近的备份；数据库文件被占用（应用在运行）时拒绝执行；先把当前的 `stockdb.mv.db` 与 `files/` 移到 `data/pre-restore-<时间>/`，再解压 zip 中的库和 `files/`（防路径穿越；兼容 `\` 分隔的旧条目名）；旧备份没有 `files/` 时提示启动后会由 V11 迁移。README 的备份 / 恢复说明同步更新 | `restore-db.ps1`、`restore-db.cmd`（新）、`README.md` |
| 测试 | `V11MoveIdeaAttachmentsToFilesTest`（3 例：逐字节迁移并删除列、失败时表结构不变且 BLOB 保留 → `repair` 后重跑成功、空表不需要目录）；`IdeaAttachmentFilesTest`（5 例，不开测试事务以便提交后清理真正执行：上传 / 读取、文件缺失、删除附件只删除对应文件、删除 Idea 同时删除文件与目录、插入失败时删除已写入的文件）；`IdeaAttachmentControllerTest`（3 例：中文文件名的响应头与内容、文件缺失返回 404 和消息、附件不存在返回 404）；`DatabaseBackupServiceTest` 新增 1 例（zip 含 `files/`、不含 `.tmp`）。`V10CascadeChildRowsTest` 改为迁移到 V10 为止（它插入的附件行没有文件目录）；`IdeaAndTradeServiceTest` 使用临时的文件目录 | 见左 |

**行为变化**：
1. 附件内容不再存于库中，而是保存在 `backend/data/files/`。**备份 / 恢复都必须包含这个目录**（自动备份和 `backup-db.cmd` 已自动包含）。
2. 下载时附件文件缺失：返回 404，并带「附件文件不存在」消息（之前不可能出现这种情况）。
3. 备份 zip 多了 `files/` 目录；新增 `restore-db.cmd`。
4. 接口没有变化：`AttachmentDto` 与下载响应（内容、`Content-Type`、`Content-Disposition`、`Content-Length`）都不变，`openapi.json` / `schema.d.ts` 无变化（`OpenApiContractTest` 通过，`gen:api` 重新生成后无差异），前端未改。
5. 不新增 Maven / npm 依赖。

**宏观模块**：代码无改动。涉及的 1.1 节共享点：Flyway（V11）、备份服务（备份内容仍是整个库，含宏观表）。未改 `api.ts`、`GlobalExceptionHandler`、`HttpClientConfig`、全局 `queryClient`、`shared.css`、`docs/macro-optimization/*`、`frontend/src/shared/ui/macro/*`。

**验证**：
- `mvn verify`：485/485（473 + 12），Spotless 通过。
- 前端（未改，仍全量跑）：`format:check`、`lint`、`tsc -b`、`npm test` 256/256、`build` 通过；`gen:api` 重新生成后与已提交内容一致（工作区只有 CRLF / LF 换行差异，`git diff` 为空）。
- **隔离冒烟**：`stockdb-20261129-153313.zip`（合并 F7 前的备份）解压两份，main（18086）与本分支（18085）各用一份，dev profile，关闭定时同步与自动备份，附件目录与备份目录都指向临时目录。分支启动时 V11 迁移了 1 个存量附件（44,393 字节，0.7 秒）。
  - **只读对比 239 个请求，全部一致**：全部无参数 GET（含宏观接口）、82 条 Idea（含已归档）的评论与附件列表、不存在的 Idea 返回 404；**存量附件迁移前（main）与迁移后（分支）下载结果逐字节一致**（SHA-256 `4f2f86d9…`），`Content-Type` / `Content-Disposition` / `Content-Length` 相同。
  - **写入序列对比 19 个请求，全部一致**：新建 Idea；上传 300 KB 二进制文件（文件名「研报 2026（终版）.pdf」）、中文名文本文件、无 Content-Type 的文件；空文件返回 400；向不存在的 Idea 上传返回 404；列表；逐个下载（内容与源文件的 SHA-256 一致）；跨 Idea 下载 / 删除返回 404；删除附件及重复删除；删除 Idea 后列表返回 404。分支磁盘上：删除附件后只少了对应的文件，删除 Idea 后其目录消失。
  - **备份 / 恢复**：`backup-db.ps1 -Ports 18085`（在线）生成的 zip 含 `stockdb.mv.db` 与 `files/idea-attachments/91/…`；`restore-db` 在库被占用时拒绝执行，不带参数时列出备份，恢复到新目录时先把旧文件移到一边；用分支 jar 在恢复出的数据上启动（18087），附件下载与 main / 分支逐字节一致。停止后用 `backup-db.ps1`（离线，`-DataDir`）打包，条目名为 `/` 分隔，再用 `restore-db` 恢复到另一个目录，库文件哈希一致、附件 SHA-256 一致。D3 之前的旧备份恢复后，启动时由 V11 自动迁移（与上面分支的启动过程相同）。
  - **浏览器（Vite 15173 → 18085）**：Idea 编辑框上传「研报 2026（终版）.pdf」（50,000 字节）；下载链接带 `download` 属性，响应 SHA-256 与源文件一致，`filename*` 为中文原名；再传一份后，用 ✕ 确认删除，只删除了对应的文件；在编辑框中删除整个 Idea 后，其附件目录被删除，接口返回 404；存量附件在阅读视图中正常显示并可下载。归档中心（`/archive`、`/archive/ideas`、`/archive/stocks`）正常。`/liquidity` 4 个 Tab（放水雷达 2 张、趋势图 10 张）与设置面板，`/market-valuation` 4 个 Tab（估值趋势 8、多市场 2、盈利能力 7 张）与设置面板正常。无控制台错误、无失败的请求、无错误边界。
  - 结束后已停止 18085 / 18086 / 18087 / 15173，删除临时数据与对比用 worktree。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`。

**发现的已有问题（未修，记为 D2b，见第 3 节）**：冒烟时发现在线备份（H2 `BACKUP TO`）在大库上会得到过时的快照：一份备份中缺少约 40 秒前创建的 Idea；用真实库副本复现时，`CHECKPOINT` 无改善。main 上已存在这个问题。它会削弱 D3 的「备份中每一行都有对应文件」：在快照时间点之后删除的附件，其记录仍留在备份中，但文件已不在，恢复后下载会返回 404 和消息。**离线备份不受影响**。

**合并与回滚**：
1. **合并前请先停止 dev 后端，再运行 `backup-db.cmd`（离线模式）**，以这份备份作为回滚基准（因 D2b，在线备份不一定包含最近的修改）。合并后启动 dev 后端：V11 会把真实库中的附件移到 `backend/data/files/`（目前 1 个，44 KB）。不新增依赖，不需要额外操作。
2. V11 失败时（例如目录不可写）：应用启动失败，**表结构和 BLOB 都保持不变**，但 Flyway 会在历史表中记录 V11 失败（H2 不支持事务性 DDL）。处理方式二选一：① 修正原因后，在 H2 Console 中执行 `DELETE FROM "flyway_schema_history" WHERE "success" = FALSE`（即 `flyway repair`），再启动即可重跑；② 回滚。
3. 回滚：停止应用 → 把 main 重置到合并前的提交（`9c61fd4`）→ 运行 `restore-db.cmd <合并前的离线备份>` → 已生成的 `backend/data/files/idea-attachments` 可保留（旧代码不会读取），也可删除。
4. 恢复备份时请使用 `restore-db.cmd`，或同时解压 `stockdb.mv.db` 与 `files/`；只恢复库会导致附件下载返回 404。

**D3 完成。下一步（建议）**：D2b——在线备份改用一致的导出方式；然后做第 8 节（数据导入导出可复用 D3 的 `files/` 布局与 D2b 的导出方式）。

### 2026-11-29 · 合并 D3 到 main

按 D3 记录中的建议，合并前先由你停止 dev 后端（8085），再运行 `backup-db.cmd`。8080 上运行的是另一个项目（AI Knowledge Vault），其备份接口返回 401，脚本随后走离线模式，生成 `stockdb-20261129-161926.zip`（17.9 MB）。核对结果：解压出的库文件与当时的 `stockdb.mv.db` 逐字节一致，Flyway 版本为 V10，附件仍以 BLOB 保存（44,393 字节）。**这份备份就是 D3 的回滚基准**。

`feat/d3-attachment-files` 以快进方式合并到 main（`8dd1099`），无新增依赖。你重启 dev 后，V11 把 1 个附件移到 `backend/data/files/idea-attachments/91/`。`backend/data` 是指向 OneDrive 的 Junction，所以 `files/` 与库、备份一样位于 OneDrive 中。附件下载结果与合并前逐字节一致（SHA-256 `4f2f86d9…`），`Content-Type` / `Content-Disposition` / `Content-Length` 不变。Idea / 交易 / 股票 / 流动性与美股估值的仪表盘及同步状态、备份列表等接口均正常。main 未推送。下一步：D2b。

### 2026-11-29 · D2b：在线备份改为一致的 SQL 快照

分支 `fix/d2b-consistent-online-backup`，基于 main（`2c85ad2`）。不推送、不合并。在 `%TEMP%\wt-d2b` 的 git worktree 中进行，dev 进程与主工作区不受影响。

**方案选择**（在真实库副本上实测）：
- `SCRIPT`（逻辑导出）在默认的自动提交模式下，以及在 JDBC `REPEATABLE_READ` 事务中，**每张表各读各的**：另一个连接同时向两张表提交时，5 次中 5 次两表行数不一致。H2 的 `REPEATABLE READ` 只对单表做快照。
- **SNAPSHOT / SERIALIZABLE 事务中是整库一致的**：即使 `SCRIPT` 是事务里的第一条语句，10 次中 0 次不一致，写入方最多停顿 24 ms，没有报错。
- `SET EXCLUSIVE 1` 也一致，但会让其他连接暂停约 1 秒，并拒绝新连接，不采用。
- 恢复是否完整：真实库 `SCRIPT` → `RUNSCRIPT` 重建 → 再 `SCRIPT`，22 万行完全相同，只有用户 `SA` 的随机盐值不同。导出约 1.2–1.9 秒、41 MB（压缩后约 10.6 MB），重建约 5.6 秒。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| D2b（在线备份） | `backupNow`：从连接池取一个连接，用 JDBC 设为 SERIALIZABLE、关闭自动提交（用完恢复原设置，连接池也会重置），执行 `SCRIPT TO` 到系统临时目录（不写进 OneDrive 同步的备份目录），同一事务内读取 Flyway 版本。zip 内容：`stockdb.sql`、`backup-info.properties`（`format=script`、`h2Version`、`schemaVersion`、`createdAt`）、`files/`。先写成 `stockdb-<时间>.zip.partial`，完成后原子改名，因此备份列表与保留份数的计算不会看到写了一半的文件；失败时删除临时文件。不再使用 `BACKUP TO`。备份与删除附件文件仍共用 D3 的锁 | `service/DatabaseBackupService.java` |
| D2b（恢复） | `restore-db.ps1` 支持两种格式：`stockdb.sql` 用 H2 `RunScript` 重建，H2 jar 按 `backup-info.properties` 中的版本，先在 `~/.m2` 查找，再从 `backend/target/*.jar` 的 `BOOT-INF/lib` 中提取；用户名和密码取自 `DB_USERNAME` / `DB_PASSWORD`（环境变量或 `.env`，默认 `sa` / 空）。`stockdb.mv.db`（离线备份和旧备份）照旧直接解压。**在移动任何文件之前**先确认 Java 和 H2 jar 都能找到；恢复失败时删除已写入的内容，并把原来的库和 `files/` 放回去 | `restore-db.ps1` |
| 文档 | README「数据备份与恢复」说明两种格式与恢复方式；`application.properties`、`backup-db.ps1` 的注释同步更新 | `README.md`、`application.properties`、`backup-db.ps1` |
| 测试 | `DatabaseBackupServiceTest`：原「zip 中含 `.mv.db`」改为「zip 为 `stockdb.sql` + `backup-info.properties`，`RUNSCRIPT` 后数据完整，且没有残留 `.partial`」；新增「另一个连接持续向两张表同时提交时，3 次备份都是两表一致，且包含备份开始前的全部提交」（已确认：去掉 SERIALIZABLE 后此用例会失败）；修正 D3 测试中被误写成 `????` 的中文内容（D3 时补丁脚本经 PowerShell 管道传给 Python 时被转成了 ASCII；断言两边都是 `????`，所以测试仍通过，但没有起到测试非 ASCII 内容的作用） | `DatabaseBackupServiceTest.java` |

**行为变化**：
1. 在线备份（自动备份、应用运行中执行 `backup-db.cmd`）的 zip 中，数据库由 `stockdb.mv.db` 变为 `stockdb.sql` + `backup-info.properties`，体积由约 17.5 MB 降到约 10.6 MB，耗时约 2.5–3.7 秒（原来约 2 秒）。导出期间不阻塞写入。
2. 恢复在线备份需要 Java（项目本身已需要），由 `restore-db.cmd` 完成；不能再手动解压 `stockdb.mv.db`。离线备份不变。
3. `restore-db` 失败时会把原有数据放回去。
4. 接口与前端不变：`POST/GET /api/admin/backups` 的响应格式相同；`openapi.json` 未涉及。没有新增依赖。

**宏观模块**：代码无改动；备份内容仍是整个库（含宏观表）。不涉及 1.1 节的共享点（Flyway、`api.ts`、`GlobalExceptionHandler`、`HttpClientConfig`、全局 `queryClient` 等均未改动）。

**验证**：
- `mvn verify`：486/486，Spotless 通过。前端（未改，仍全量跑）：`format:check`、`lint`、`tsc -b`、`npm test` 256/256、`build` 通过。
- **隔离冒烟**（合并 D3 前的离线备份 `stockdb-20261129-161926.zip` 解压两份；main 于 18086、本分支于 18085，dev profile，关闭定时同步与自动备份，附件与备份目录都在临时目录中）：
  - **新鲜度**：每轮先新建一个带唯一标记的 Idea，等 1 秒或 3 秒后调用 `POST /api/admin/backups`，用本分支的 `restore-db` 恢复到新目录，再用 H2 查询标记。**main 6 次中 6 次缺失**：备份停留在实例启动前的 V10，`idea_attachments` 仍是 `data` 列，启动时 V11 的改动不在其中。**本分支 6 次中 0 次缺失**，备份的库结构为 V11，标记全部存在。
  - **恢复后完全一致**：在本分支上做一次在线备份，用 `restore-db` 恢复，再用本分支 jar 在恢复出的数据上启动（18087），与在线实例（18085）对比只读接口 251 个：250 个一致，唯一的差异是备份列表（恢复出的实例使用自己的空备份目录，属于预期）。比较范围包括全部无参数 GET（含宏观接口）、88 条 Idea 的评论与附件列表，以及附件下载（SHA-256 与 3 个响应头都一致）。
  - **失败回滚**：构造一个 SQL 有语法错误、并带新附件文件的备份，在已有库与文件的目录中执行恢复：`RunScript` 报错，原来的库与文件放回原位，新文件没有留下，`pre-restore` 目录已清除。
  - **旧格式**：离线备份（`stockdb.mv.db`）恢复后与 zip 内的文件逐字节一致；运行中的库被拒绝恢复（D3 已验证，逻辑未改）。
  - 结束后已停止 18085 / 18086 / 18087，删除临时数据与对比用 worktree，临时 SQL 与 H2 jar 副本均已清除。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 本项不涉及界面，未做浏览器检查；宏观接口已包含在上述接口对比中。

**发现的已有问题（未修，记为 D2c，见第 3 节）**：
1. 强制结束进程会丢失最近的写入：在真实库副本上每秒提交一次，共 20 次，空闲 20 秒后强制结束，重新打开后只剩 13 次。`stop-dev.ps1` 和 `start-dev.ps1 -StopExisting` 都用 `Stop-Process -Force`。
2. `stop-dev.ps1` 默认的端口是 5173 / **8080**，而 dev 后端在 8085；这台机器的 8080 是另一个项目（AI Knowledge Vault）。

**注意**：
1. **历史在线备份可能不完整**：D2b 合并前用在线模式生成的备份（每天的自动备份、合并 F7 / B3 / E5 等之前的 `backup-db.cmd`），可能停留在对应 dev 实例启动时的状态。离线备份（如合并 D3 前的 `stockdb-20261129-161926.zip`）是完整的。合并 D2b 后，dev 后端运行时就可以直接用 `backup-db.cmd` 做在线备份了。
2. 合并本分支不需要停止 dev：不新增依赖、没有迁移，DevTools 热重启即可加载。合并后可以手动执行一次 `backup-db.cmd`，确认生成新格式的备份。
3. 停止 dev 后端时，请在其控制台窗口按 Ctrl+C，不要用 `stop-dev.ps1`（见 D2c）。

**D2b 完成。下一步（建议）**：D2c——正常关闭应用（改动小，与数据安全直接相关）；然后做第 8 节。

### 2026-11-29 · 合并 D2b 到 main

合并前运行 `backup-db.cmd`（dev 在线备份，此时仍是旧的 `BACKUP TO` 方式，`stockdb-20261129-171945.zip`）。D2b 没有迁移、不改数据，不需要离线备份作为回滚基准。`fix/d2b-consistent-online-backup` 以快进方式合并到 main（`44ecb12`），无新增依赖；dev 后端热重启后，再次运行 `backup-db.cmd`，生成新格式的 `stockdb-20261129-172048.zip`（10.6 MB），内含 `stockdb.sql`、`backup-info.properties`（`schemaVersion=11`、`h2Version=2.5.252`）与 `files/`（1 个附件）。用 `restore-db` 把它恢复到临时目录：库结构版本、未归档 Idea（79 条，最大 id 579）、股票 118 只、流动性 / 估值的观测值（88,211 / 124,636 行）与最近的同步记录，都与在线状态一致。合并前那份旧格式备份这次同样完整：dev 在 D3 合并时重启过，此后没有新的写入。临时目录已删除。main 未推送。下一步：D2c。

### 2026-11-29 · D2c：正常关闭应用

分支 `fix/d2c-graceful-shutdown`，基于 main（`bdc40aa`）。不推送、不合并。在 `%TEMP%\wt-d2c` 的 git worktree 中进行，dev 进程与主工作区不受影响。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| D2c（后端） | `POST /api/admin/shutdown`：只接受本机请求（来源为回环地址且不带 `X-Forwarded-For`，否则返回 403 与 JSON 消息），返回 202 与进程号 `pid`；随后在单独线程中延迟 300 ms（让响应先发出），调用 `SpringApplication.exit` 关闭 Spring 上下文与连接池（H2 随之正常关闭数据库），再退出 JVM。重复请求返回「已在关闭中」，不会再次触发关闭 | `service/AppShutdown.java`、`controller/ShutdownController.java`（新） |
| D2c（`stop-dev.ps1`） | 默认端口改为 8085 / 5173（原为 5173 / **8080**），可用 `-BackendPort` / `-FrontendPort` 指定。后端：请求关闭，等待该 `pid` 退出（`-TimeoutSec`，默认 30 秒），超时才 `Stop-Process -Force` 并打印警告；端口上的程序不响应这个请求时（不是本应用），提示后保持运行。前端：只结束 `node` 进程，其他程序保持运行。也可以用来停止 prod（`-BackendPort 8080 -FrontendPort 0`） | `stop-dev.ps1` |
| D2c（`start-dev.ps1`） | `-StopExisting` 改为调用 `stop-dev.ps1`。窗口中按 Ctrl+C 后的 `finally`：先调用 `stop-dev.ps1` 正常关闭后端与 Vite，再清理后台作业（原来直接 `Stop-Job -Force`）。提示语改为「按 Ctrl+C 停止两个服务」 | `start-dev.ps1` |
| 文档 | README「快速开始」说明两种停止方式与不要强制结束进程的原因；第 3 节 D2c 更正 D2b 中关于 Ctrl+C 的错误说法 | `README.md`、本文档 |
| 测试 | `ShutdownControllerTest`（3 例：本机请求返回 202 与 pid、局域网地址或带 `X-Forwarded-For` 时返回 403 且不触发关闭、重复请求） | `ShutdownControllerTest.java`（新） |

**行为变化**：
1. 新接口 `POST /api/admin/shutdown`（各 profile 都有，只接受本机请求）。注意：`start-dev -Lan` 模式下，Vite 代理以 127.0.0.1 的身份转发 `/api`，所以局域网设备可以通过代理调用这个接口——与 `-Lan` 下其他接口（包括删除）对局域网开放的情况相同。
2. `stop-dev.ps1` 默认操作 8085 / 5173，不再结束 8080 上的程序，也不会结束端口上的非本应用程序。
3. dev 窗口中按 Ctrl+C 会正常关闭后端，并停止 Vite。
4. 没有新增依赖，没有迁移，前端未改。

**宏观模块**：无改动，不涉及 1.1 节的共享点。

**验证**：
- `mvn verify`：489/489（486 + 3），Spotless 通过。前端（未改，仍全量跑）：`format:check`、`lint`、`tsc -b`、`npm test` 256/256、`build` 通过。
- **端到端**（worktree 中真实运行 `start-dev.ps1`，后端 18085 / Vite 15173，使用 D2b 合并后的新格式备份 `stockdb-20261129-172048.zip` 经 `restore-db` 恢复出的数据，通过环境变量关闭定时同步与自动备份，在单独的控制台窗口中运行；写入方每 200 ms 新建一条 Idea，并记录 API 确认的条数；停止后用 H2 打开数据库计数）：

  | 场景 | 已确认 | 库中 | 进程 |
  |------|--------|------|------|
  | 旧 `start-dev.ps1`（main），写入中按 Ctrl+C（向该控制台发送真实的 CTRL_C_EVENT） | 88 | **87** | 后端结束，Vite 在窗口退出前一直在运行 |
  | 新脚本，另一个窗口运行 `stop-dev.ps1` | 45 | 45 | 后端约 7 秒内正常退出，Vite 结束，`start-dev` 窗口自行退出，无残留进程 |
  | 新脚本，写入中按 Ctrl+C | 42 | 42 | 同上 |
  | prod 方式（`java -jar` 在前台），写入中按 Ctrl+C | 37 | 37 | 正常退出（JVM 自身的关闭钩子；`start-prod.ps1` 未修改） |

  每个场景只跑了一次；旧脚本丢失的 1 条是单次观察结果。
- **不误杀**：8080 风格的「其他程序」用 Python HTTP 服务模拟，放在后端端口时返回 501，被识别为非本应用并保持运行；放在前端端口时因不是 `node` 进程，也保持运行；端口上没有程序时只给出提示。
- **超时兜底**：模拟一个接受关闭请求、但其 `pid` 对应进程不会退出的「后端」，`-TimeoutSec 3` 到期后打印警告并强制结束该进程。
- 所有测试进程、临时数据与模拟脚本均已清除。未触碰 dev 进程（8085 / 5173）、8080 上的其他项目、`backend/data` 与 `target/` 下的 jar。

**注意**：
1. 合并后，当前运行的 dev 后端会经 DevTools 热重启后加载新接口。**之后再停止 dev**：在 dev 窗口按 Ctrl+C，或运行 `.\stop-dev.ps1`。当前这个 dev 窗口是由旧的 `start-dev.ps1` 启动的，旧脚本已在内存中，按 Ctrl+C 仍会走旧的强制结束流程；这次请改用 `.\stop-dev.ps1`。
2. 合并前请运行 `backup-db.cmd`（已是 D2b 的新格式在线备份，可靠）。

**D2c 完成。下一步**：第 8 节——数据导入导出（动手前先给出范围与格式方案）。

### 2026-11-29 · 合并 D2c 到 main

合并前运行 `backup-db.cmd`（新格式在线备份 `stockdb-20261129-174249.zip`，10.6 MB）。`fix/d2c-graceful-shutdown` 以快进方式合并到 main（`c2430da`），无新增依赖。dev 热重启后：`/v3/api-docs` 中已有 `/api/admin/shutdown`，`GET` 该路径返回 405（没有真的调用，以免关掉 dev），Idea / 宏观仪表盘 / 备份列表等接口正常。main 未推送。当前 dev 窗口仍是旧的 `start-dev.ps1` 启动的，下次停止 dev 请用 `.\stop-dev.ps1`。下一步：第 8 节。

### 2026-11-29 · 第 8 节：数据导出

分支 `feat/s8-data-export`，基于 main（`822426b`）。不推送、不合并。在 `%TEMP%\wt-s8` 的 git worktree 中进行。**范围（与你确认）**：本次只做导出，导入以后再单独做；图片、代理设置导出；API Key 不导出。

**与备份的区别**：备份（D2b）完整，但只能由同一 H2 版本的本应用恢复；导出与数据库无关、可以直接阅读，便于迁移到其他工具。两者互不替代。

**方案调整（相对于事先给你的方案）**：原计划 JSON 的字段名与接口一致；实际改为**每张表一个 JSON，键为数据库列名**。原因：按接口导出需要为每个模块写映射，部分接口并不返回全部字段，新增的表也容易被遗漏；按表导出天然完整（新增的列自动包含），一套代码处理所有表，并且可以用测试保证每张表都已被归类（见下）。readable 副本原计划为 Markdown；实际**按内容原本的存储格式**输出：股票档案 / 文档 / 产业链 / 财报本来就是 Markdown，输出 `.md`；Idea / 交易 / 研报是 Tiptap 的 HTML，输出 `.html`。这样不需要格式转换，也不新增依赖（HTML 转 Markdown 会丢失表格、公式和图片尺寸）。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| 第 8 节（导出） | `DataExportService`：在一个 SERIALIZABLE 快照事务中读取，并持有 D3 的附件锁（与备份相同），表之间、表与文件之间保持一致。每张表归入三类之一：**全部导出**（26 张：股票及其分类 / 文档 / 产业链 / 财报 / 时间线、研报、Idea（含评论 / 附件）、交易、日历、技术周期、估值快照、财报笔记、图片，以及宏观的手动序列 / 阈值 / 周报快照 / 告警规则）；**部分导出**（手动序列的观测值；手动录入的 FactSet 远期 PE——它存为 FACTSET 观测值，通过 MANUAL 周找出；`mv_factset_report` 的手动周；`app_settings` 中只导出 `proxy.*`）；**不导出**（9 张：同步日志、雷达状态与提醒、美联储文本、财报日历条目与拉取记录、估值提醒、Flyway 历史）。未归类的表仍全部导出并记 warn。日期 / 时间统一输出为 ISO 字符串；二进制列只有 `stock_images.data` 有处理规则（写到 `images/<id>.<扩展名>`，JSON 中记录 `file`），遇到其他二进制列直接报错 | `service/export/DataExportService.java`（新） |
| 第 8 节（readable） | `readable/index.html` 按股票 / 研报 / Idea / 交易列出全部链接；所有文件都在 `readable/<类别>/` 下，便于统一改写相对路径：正文中的 `/api/images/<id>` 改为 `../../images/<id>.<扩展名>`；Idea 页附上附件链接（`download` 属性为原文件名）和评论；文件名中的非法字符替换为 `_`，并附 id 避免重名；标题与元信息做 HTML 转义 | `service/export/ReadableExport.java`（新） |
| 第 8 节（接口） | `GET /api/admin/export`：`application/zip`，`Content-Disposition: attachment; filename="stockcard-export-<时间>.zip"`。同步写入响应流（不走异步，所以 Tomcat 默认 30 秒的异步超时不适用） | `controller/ExportController.java`（新） |
| 第 8 节（前端） | 首页 ⚙ 设置面板新增「数据」一节，包含说明和「导出全部数据」按钮（直接下载的链接）；`api.ts` 在宏观部分之外新增常量 `DATA_EXPORT_URL` | `HomePage.tsx`、`api.ts` |
| 文档 | README 新增「数据导出」一节（目录结构、不导出的内容、新增数据表时需要归类） | `README.md` |
| 测试 | `DataExportServiceTest`（2 例）：① 用 Flyway 迁移出完整的表结构，**每张表都必须已归类，且三个列表中的表名都必须真实存在**——以后新增数据表而没有归类时，这个测试会失败；② 构造数据并导出，检查：用户数据、图片字节、附件字节；JSON 中不含图片二进制，时间为 ISO 格式；`app_settings` 只有代理设置、不含 Key；观测值只有手动的那几条与手动的 FactSet 远期 PE；不导出的表没有对应文件；readable 中的图片与附件链接已改写、标题已转义、索引链接已 URL 编码。`ExportControllerTest`（1 例）：响应头与内容 | 见左 |

**行为变化**：新增导出接口与首页按钮，其余不变。没有迁移，没有新增依赖（Maven / npm 均无）。

**宏观模块**：只读取其手动数据表，宏观代码无改动；`api.ts` 只在宏观部分之外新增一个常量，按 1.1 节验收（见下）。

**验证**：
- `mvn verify`：492/492（489 + 3），Spotless 通过。前端：`format:check`、`lint`、`tsc -b`、`npm test` 256/256、`build` 通过。
- **冒烟**（最新的新格式备份 `stockdb-20261129-174249.zip` 经 `restore-db` 恢复到临时目录；本分支后端在 18085，Vite 在 15173，关闭定时同步与自动备份）：
  - 经 Vite 代理导出约 1.1 秒，9.8 MB，响应头正确。`manifest` 中各表条数与库中**完全一致**（股票 118、分类关联 86、文档 72、产业链 192、时间线 697、研报 91、Idea 82、评论 2、附件 1、交易 7、日历 39、估值快照 16、告警规则 3、图片 21 等），库结构版本 11。
  - 与接口逐条比对：Idea（含已归档）82 条的标题 / 正文 / 评分 / 分类 / 归档状态、交易 7 条、股票（含已归档）118 只的代码 / 名称 / 市场，全部一致。
  - 没有 API Key：`app_settings.json` 中只有 3 个 `proxy.*`，任何 JSON / MD / HTML 文件中都没有 `api-key`。readable 中没有残留的 `/api/images/` 链接；被引用的 18 张图片都在 zip 中；附件与原文件逐字节一致（SHA-256 `4f2f86d9…`）。
  - readable 共 565 个文件：股票 384 个（档案 118 + 文档 72 + 产业链 192 + 财报 2）、研报 91、Idea 82、交易 7、索引 1。把导出解压后用本地 HTTP 服务打开（内置浏览器不允许直接打开 `file://`）：索引显示 4 个分组和全部链接；带图片的 Idea 中图片正常加载；带附件的 Idea 的附件链接可以下载完整的 44,393 字节；股票档案 `.md` 的结构正确。
  - **浏览器**：首页设置面板中「数据」一节显示正常（按钮样式与「代理设置…」一致），链接带 `download` 属性，经代理下载得到有效的 zip。1.1 节验收：`/liquidity` 4 个 Tab（放水雷达 2、趋势图 10 张）与设置面板，`/market-valuation` 4 个 Tab（估值趋势 8、多市场 2、盈利能力 7 张）与设置面板，懒加载的面板逐个滚动到可见后全部渲染完成；无控制台错误、无失败的请求、无错误边界。
  - 结束后已停止 18085 / 15173 / 18090，删除临时数据。未触碰 dev 进程（8085 / 5173）、`backend/data` 与 `target/` 下的 jar。
- 未改全局 `queryClient`，未改 `docs/macro-optimization/*` 与 `frontend/src/shared/ui/macro/*`，未替换 Liquidity / Mv 的手写类型。

**注意**：
1. 合并后 dev 后端经 DevTools 热重启即可加载（无新依赖），前端由 Vite 热更新。
2. 导出文件目前不能导回本应用。以后做导入时，`manifest.formatVersion` 与按表的 JSON 布局可以直接作为输入格式。

**第 8 节第 2 项（导出）完成。** 计划中的按需项已全部完成（导入除外）。第 8 节的其余建议（全局搜索、行情联动、统计看板、提醒）与 F7 其余模块的迁移，可按你的需要再选。

### 2026-11-29 · 合并第 8 节（数据导出）到 main

合并前运行 `backup-db.cmd`：dev 当时未运行（8085 / 5173 均无监听），脚本走离线模式，生成 `stockdb-20261129-183507.zip`（`stockdb.mv.db` 43.2 MB + `files/` 中 1 个附件），完整可靠。本项没有迁移、不改数据。`feat/s8-data-export` 以快进方式合并到 main（`a1b0377`），无新增 Maven / npm 依赖；已删除 worktree（`%TEMP%\wt-s8`）与分支。下次启动 dev 后即可在首页 ⚙ 设置面板的「数据」一节导出。main 未推送。

### 2026-11-29 · 第 8 节：全局搜索 / 命令面板（Ctrl+K）

分支 `feat/s8-global-search`，基于 main（`5d741db`）。不推送、不合并。在 `%TEMP%\wt-search` 的 git worktree 中进行。方案事先给你确认过（你让我按最佳判断执行）：搜索个股、研报、Idea、交易、市场日历，已归档条目也包含在内；不搜索技术周期、估值快照、财报笔记和宏观数据，宏观模块只提供页面跳转。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| 第 8 节（后端） | `GET /api/search?q=`：在 5 张主表（另加股票的文档 / 财报 / 产业链）上先用 `LIKE` 粗筛（沿用 `SearchPatterns` 的通配符转义，`50%` 按字面匹配），再在 Java 中去掉 HTML 标签、图片 / 链接地址、实体和 Markdown 粗体 / 标题等标记后复核。因此只在标签或链接里出现的词（如 `div`、`api` 出现在 `<img src="/api/images/…">` 中）不算命中，计数也准确。每组返回总数和最多 8 条结果，每条含约 70 字的纯文本片段。排序：股票按「代码 / 名称完全相同 → 代码 / 名称 → 档案 → 文档 → 财报 → 产业链」，其余按「标题命中 → 未归档 → 时间倒序」。搜索词超过 100 字返回 400；空搜索词返回空结果。只读，不加锁 | `service/GlobalSearchService.java`、`controller/GlobalSearchController.java`、`dto/GlobalSearch.java`（新） |
| 第 8 节（面板） | 在 `Root` 中挂载 `GlobalSearch`：任意页面按 Ctrl+K（⌘K）打开，首页标题栏新增 🔍 按钮。面板按需懒加载（单独一个 chunk，gzip 后约 2.4 KB JS + 0.9 KB CSS）。输入为空时列出所有模块；输入后最多显示 4 个匹配的模块，加上 5 组结果（200 ms 防抖，旧结果在新结果到达前保留）。支持 ↑ / ↓ / Enter / Esc，高亮按文本切分实现，不用 innerHTML；使用 combobox / listbox 的 ARIA 属性。**防止丢失编辑内容**：焦点在编辑器（contenteditable）或 textarea 中，或页面上有任何弹窗 / 抽屉（`.modal-overlay`、`aria-modal`，以及 CSS Modules 中名为 `…Overlay` 的遮罩）时，Ctrl+K 不响应 | `features/search/*`（新）、`Root.tsx`、`HomePage.tsx`、`app/moduleCatalog.ts`（从 `HomePage` 移出的模块列表，首页与面板共用） |
| 第 8 节（跳转） | 新增 `useOpenFromUrl` / `useConsumeParam`：模块读取 `?open=<id>`（个股另有 `&panel=docs`）或日历的 `?date=`，打开条目的阅读视图后，用 replace 从地址栏移除参数（后退 / 刷新不会重复打开）；条目不存在时提示「条目不存在或已删除」。个股用 `GET /api/stocks/{id}`；研报 / Idea / 交易在模块本来就会加载的列表缓存中查找（不新增接口）。已归档的条目跳到 `/archive/...`。**不带参数时模块行为不变** | `features/search/useOpenFromUrl.ts`，以及股票 / 研报 / Idea / 交易 / 日历各模块（每个只增加几行）、`ideaQueries.ts`、`researchQueries.ts` |
| 类型 | `/api/search` 加入 `OpenApiContractTest.TYPED_PATHS`，`openapi.json` 只有新增内容，`schema.d.ts` 重新生成；`api.ts` 在宏观部分之外新增 3 个生成类型别名和 `globalSearch()` | `OpenApiContractTest.java`、`openapi.json`、`schema.d.ts`、`api.ts` |
| 测试 | 后端 `GlobalSearchServiceTest`（7 例：股票各命中位置及排序、标题 / 归档 / 时间排序与只在标签中命中被排除、研报来源 / 交易文件夹 / 日历日期、总数与上限及 `%` 按字面匹配、空搜索词与超长搜索词、纯文本提取、片段不切断代理对）。前端 `searchUtils.test.ts`（6 例：跳转路径、高亮、模块匹配、快捷键）、`GlobalSearch.test.tsx`（6 例：Ctrl+K 后键盘选择并跳转、空搜索词列出模块与 Esc、编辑器 / 弹窗 / CSS Modules 遮罩下不响应、深链接打开后移除参数、条目不存在时的提示、StrictMode 下列表请求被取消时仍能找到条目） | 见左 |

**冒烟中发现并修复的问题**：
1. 深链接在 dev 模式下全部提示「条目不存在」：React StrictMode 挂载时会先卸载再挂载，导致模块自身列表查询与 `ensureQueryData` 共用的请求被取消。修复：遇到 `CancelledError` 时重试（最多 3 次）。已补充测试，确认去掉修复后该测试会失败。
2. Idea / 研报 / 交易的编辑框使用 CSS Modules 遮罩（如 `_modalOverlay_…`），不是全局的 `.modal-overlay`，所以最初在编辑框中 Ctrl+K 仍会打开面板。修复：增加匹配 `[class*="verlay"]`（生产构建也保留局部类名）。已补充测试。
3. 片段中保留了 Markdown 的 `**` 等标记：现已在提取纯文本时去掉。

**行为变化**：
1. 新接口 `GET /api/search`；任意页面可用 Ctrl+K（⌘K）打开搜索面板，首页有 🔍 按钮。注意：浏览器自身的 Ctrl+K（聚焦地址栏 / 搜索栏）在本应用页面上会被面板取代；编辑器中、弹窗打开时则仍交给浏览器处理。
2. 股票 / 研报 / Idea / 交易 / 日历（含归档视图）支持 `?open=` / `?date=` 深链接。
3. 不新增依赖，没有迁移，不新增数据表。

**宏观模块**：代码无改动。涉及 1.1 节的共享点：`api.ts`（只在宏观部分之外新增内容）、`Root`（新增一个全局组件）。按 1.1 节验收（见下）。不改全局 `queryClient`（面板查询自己设置 `staleTime: 0`）、`shared/ui/macro`、`docs/macro-optimization`，也不替换宏观模块的手写类型。

**备份 / 恢复 / 导出**：没有影响（不新增表，`DataExportServiceTest` 的归类检查不受影响）。

**验证**：
- `mvn verify`：499/499（492 + 7），Spotless 通过。前端：`format:check`、`lint`、`tsc -b`、`npm test` 268/268（256 + 12）、`build` 通过；`gen:api` 重新生成后无差异。说明：完整测试第一次运行时，机器负载高，有 7 个文件的 vitest worker 启动失败（不是测试失败）；以 `--maxWorkers=2` 重跑，45 个文件全部通过。
- **隔离冒烟**（合并导出前的离线备份 `stockdb-20261129-183507.zip` 经 `restore-db -DataDir` 解压两份；本分支后端 18085，main 后端 18086，均为 dev profile，关闭定时同步与自动备份，附件与备份目录都指向临时目录；Vite 15173 → 18085）：
  - **行为不变**：main 与分支对比 575 个只读请求，包括全部无参数 GET（含宏观接口）、各模块原有的搜索接口、日历按月查询、全部 Idea 的评论 / 附件，以及全部股票的详情 / 文档 / 财报。其中 573 个逐字节一致；另外 2 个（`/api/config`、`/api/valuations/companies`）只是 JSON 键顺序不同，内容相同（每个实例内部稳定，键顺序由 `HashMap` 决定）。
  - **搜索**：真实数据上 33–185 ms（「a」最慢，5 组都命中上限）。`div` / `api` 只在正文文字中命中（如 Dividend、Capital），不会因 HTML 标签或图片地址命中。
  - **浏览器**：Ctrl+K 打开面板，输入「芯片」后显示分组、总数、高亮和片段，Enter 打开个股档案。逐类验证深链接：研报、归档研报、Idea、归档 Idea、交易都打开了对应的阅读视图；归档个股打开档案；个股文档命中打开文档中心；日历跳到 2026 年 5 月并选中 21 日（2 个事件）；不存在的 id 显示提示；地址栏中的参数都已移除。在流动性 / 估值的设置抽屉中，以及 Idea 编辑框中按 Ctrl+K 不响应；按 Esc 关闭抽屉后可以打开面板。
  - **1.1 节验收**：`/liquidity` 4 个 Tab 与设置抽屉、`/market-valuation` 4 个 Tab 与设置抽屉，无控制台错误、无错误边界。分支与 main 的前端（main 另起一个 Vite，在 15174）对同一个后端逐个 Tab 滚动加载、统计图表数：总览、放水雷达、周报、估值总览、多市场对比一致。趋势图、估值趋势、盈利能力在两边都有个别面板仍在「加载中」，并且在两边之间来回变化。原因是打开估值页面会触发后端同步（「同步中 · multpl 6/8」），与本改动无关；全部加载完成的面板数一致。
  - 结束后已停止 18085 / 18086 / 15173 / 15174，删除临时数据和 main 的对比 worktree。未触碰 dev 进程（8085 / 5173）、8080 上的其他项目、`backend/data` 与 `target/` 下的 jar。

**合并与回滚**：没有迁移、不改数据、不新增依赖。合并前运行 `backup-db.cmd` 即可（在线备份可靠），不需要停止 dev。合并后，后端由 DevTools 热重启加载新接口，前端由 Vite 热更新。回滚：把 main 重置到合并前的提交（或 revert 这几个提交），不需要恢复备份。

**第 8 节第 1 项完成。** 第 8 节剩余：数据导入、行情联动、统计看板、提醒；另有 F7 其余模块的迁移和图片落盘。

### 2026-11-29 · 合并全局搜索到 main

合并前运行 `backup-db.cmd`（dev 在线备份 `stockdb-20261129-201537.zip`，10.6 MB；本项不涉及迁移或数据改动，在线备份即可作为回滚基准）。`feat/s8-global-search` 以快进方式合并到 main（`b795ac5`），无新增 Maven / npm 依赖；已删除 worktree（`%TEMP%\wt-search`）与分支。dev 后端经 DevTools 热重启（期间约半分钟接口返回 404 / 连接失败，属于重启过程），之后 `/api/search?q=AI`、`/api/stocks`、`/api/liquidity/dashboard`、`/api/admin/backups` 均返回 200。前端由 Vite 热更新，刷新页面后即可使用 Ctrl+K。main 未推送。

### 2026-11-29 · F7：其余模块改用生成类型

分支 `feat/f7-remaining-types`，基于 main（`4c311e1`）。不推送、不合并。在 `%TEMP%\wt-f7b` 的 git worktree 中进行。你让我自行选择这一项（理由：F7 是进度表中唯一处于进行中的项；数据导入的语义要等实际需要迁移时再定；图片落盘需要 V12，放在 F7 之后风险更低）。影响清单与方案事先给你确认过，估值快照新增请求 DTO 与财报日历纳入也按我的判断执行。按模块分 5 个提交。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| F7（日历 / 产业链 / 个股财报） | `MarketEvent`、`IndustryChain`、`EarningsReport` 加 `@NullMarked`，可空字段（日历的 `description` / `category` / `importance`，财报的 `fiscalPeriod` / `result` / `reportDate` / `content`）标 `@Nullable`；`importance` 在响应与请求上加 `@Schema(allowableValues = HIGH/MEDIUM/LOW)`，与请求上已有的 `@Pattern` 一致。财报 `result` 后端从未限制取值，因此生成为 `string`：`DocumentCenterModal` 中的表单状态由联合类型放宽为 `string`，去掉三处类型断言 | `entity/MarketEvent.java`、`entity/IndustryChain.java`、`entity/EarningsReport.java`、`dto/MarketEventRequest.java`、`DocumentCenterModal.tsx` |
| F7（研报） | `Sector`、`ResearchController.ReportDto`（文档中名为 `ResearchReportDto`）加 `@NullMarked`；`content` / `source` / `reportDate` / `category` / `archivedAt` 可空。`ResearchModule` 中的 `preview()` 参数改为接受 `null`（原本就按假值处理） | `entity/Sector.java`、`ResearchController.java`、`features/research/ResearchModule.tsx` |
| F7（股票） | `Stock`、`StockSummary`、`Category`、`StockDocument`、`StockTimeline` 加 `@NullMarked`。可空字段逐个核对：档案文本、`notes`、`recommender`、`archivedAt`、`researchValue`（**备份副本中有 4 行为 NULL**，且没有迁移兜底）、分类的 `color` / `description`、文档的 `category`、时间线的 `description`。`market` 不可空（V2 迁移已补齐、新建时默认 CN、更新时 null 表示保留原值；副本中 0 行为空）。前端更新股票时会把完整记录原样发回（含 null），所以 `StockRequest` 的可选字段标 `@Nullable`（生成为 `T \| null`，仍为可选），`createStock` / `updateStock` / `createCategory` 等改收生成的请求类型。`timelineUtils` 中对 `description` 的 `.replace` 加 `?? ''`（DOCUMENT 条目的描述总是由服务端写入，实际不会为空） | `entity/Stock.java` 等 5 个模型、`dto/StockRequest.java`、`timelineUtils.ts` |
| F7（估值快照） | 原来实体同时作为请求体；加 `@NullMarked` 会让请求中的 `id` / `createdAt` 变成必填，因此新增 `ValuationSnapshotRequest`（record，校验与实体相同，`toEntity()`）。语义不变：服务层原本就忽略客户端传入的 `id`，并保留原有 `createdAt`；未知属性照旧忽略。`/valuations/companies` 由 `List<Map>` 改为 `ValuationCompany` record，内容不变。前端 `SnapshotInput` 改为生成的请求类型 | `dto/ValuationSnapshotRequest.java`、`dto/ValuationCompany.java`（新）、`ValuationController.java`、`ValuationService.java`、`entity/ValuationSnapshot.java`、`features/valuation/valuationUtils.ts` |
| F7（财报日历） | `GET /calendar` 由 `Map<String, Object>` 改为 `EarningsCalendarResponse` record，`GET /notes` 由 `Map` 改为 `EarningsNoteContent` record。SSE 的 `done` 事件内嵌的 `result` 使用同一个 record，JSON 内容不变。`EarningsCalendarEntry` 加 `@NullMarked`，字段全部不可空：唯一的写入路径会给每个字段赋非空值，副本中 202 行 0 个空值。只把 `/calendar` 和 `/notes` 两个路径加入契约快照；`refresh-stream`（SSE）事件与 `POST /notes` 的手写校验保持不变 | `dto/EarningsCalendarResponse.java`、`dto/EarningsNoteContent.java`（新）、`EarningsCalendarController.java`、`EarningsCalendarService.java`、`entity/EarningsCalendarEntry.java` |
| 类型 | `OpenApiContractTest.TYPED_PATHS` 新增 `/api/market-events`、`/api/stocks`、`/api/categories`、`/api/research`、`/api/valuations`、`/api/earnings-calendar/calendar`、`/api/earnings-calendar/notes`；`openapi.json` / `schema.d.ts` 重新生成。`api.ts` 中上述手写类型全部换成生成类型的别名，对外导出的名称不变（`Stock`、`SectorReport`、`EarningsEntry`…），调用方不用改 import。`LookupResult` / `LookupSuggestion` 保持手写，并加注释说明原因 | `OpenApiContractTest.java`、`frontend/src/shared/api/*`、`api.ts` |
| 测试 | 后端新增 `ValuationSnapshotRequestTest`（用反射核对 `toEntity()` 拷贝了每个字段，漏掉任何一个就会失败）、`StockClassifierApplicationTest.earningsCalendarKeepsItsJsonShape`（`/calendar` 的结构与空笔记）；`ValuationAndNoteServiceTest` 改用 record。前端测试工厂补齐必填字段（股票、分类、研报、日历、估值、财报日历），两个辅助函数的参数类型由 `Stock[]` 改为 `StockSummary[]` | 见左 |

**行为变化**：
1. 接口层面没有可观察的变化（见下方对比）。`/calendar` 和 `/companies` 理论上可能从 HashMap 顺序变为声明顺序，实测原文与 main 逐字节一致。
2. 估值快照的请求体改为专用 DTO，校验规则与错误消息都相同（含缺少字段、备注超长时的 400）。
3. 仅 dev 下的 OpenAPI 文档：新增 5 个 schema（`ValuationSnapshotRequest`、`ValuationCompany`、`EarningsCalendarEntry`、`EarningsCalendarResponse`、`EarningsNoteContent`），上述模型的必填 / 可空信息变得准确。

**宏观模块**：宏观代码无改动；未替换 Liquidity / Mv 的手写类型；未改 `queryClient`、`shared/ui/macro`、`docs/macro-optimization`。它们唯一用到的被迁移类型是 `MarketEvent`（趋势图叠加事件，只读 `eventDate` / `title`，均不可空），类型检查通过即可证明不受影响。`api.ts` 属于 1.1 节的共享点，已按通用验收要求走查。

**备份 / 恢复 / 导出 / 全局搜索**：不新增表、不改表结构，**不需要 Flyway 迁移**（最大版本仍为 V11）；备份与恢复脚本不受影响；`DataExportService` 通过 JdbcTemplate 按表读取，不经过这些模型；全局搜索后端未改，深链接（`?open=` / `?date=`）只涉及类型变化，在浏览器中验证可用。

**验证**：
- `mvn verify`：501/501（499 + 2），Spotless 通过。
- 前端：`format:check`、`lint`、`tsc -b`、`npm test` 268/268、`build` 通过；重新运行 `gen:api` 无差异。说明：第一次全量运行时，`GlobalSearch.test.tsx` 中有 1 例在高负载下等待懒加载面板超时；单独连跑 3 次、全量以 `--maxWorkers=2` 重跑都通过（该测试文件本次未改）。
- **数据核对**（`stockdb-20261129-201537.zip` 用 `restore-db.ps1 -DataDir` 恢复到临时目录，H2 Shell 查询）：`stocks.research_value` 4/118 为 NULL，`market` 0；`categories.color` 0、`description` 24/26；财报日历条目 0/202 有空字段；`importance` 只有 HIGH / MEDIUM / LOW；`stock_timeline.description` 0。与上面的可空标注一致。
- **接口对比**（同一备份解压两份，main 跑在 18086、本分支跑在 18085，dev profile，关闭定时同步与自动备份，附件与备份目录都指向临时目录；数据库凭据通过环境变量设为一次性的冒烟用值，没有使用 `.env`）：
  - 只读 758 个请求：52 个无参数 GET（含全部宏观接口）、全部股票（含归档）的详情 / 文档 / 财报 / 产业链 / 时间线、筛选与 5 个关键词搜索、各行业研报、2025–2026 每月日历与区间查询、各公司估值快照、40 条财报笔记，以及 404 场景。其中 756 个逐字节一致；`/api/config` 只是 JSON 键顺序不同（已知的 HashMap 问题）；`/api/market-valuation/sync/status` 只在「启动时把中断的同步标为失败」的时间上不同。
  - 写入序列 54 个，两边结果全部一致（时间戳归一化），覆盖：分类增改与缺名 400；股票新建（含默认值）、发回含 null 的完整记录、研究价值评级（越界 400）、设置分类、归档 / 恢复；文档 / 财报 / 产业链增改删（空标题、空内容 400）；日历事件增改删（非法 importance 400）；行业新建 / 重名 409 / 有研报时删除 409；研报增改、评分、归档 / 恢复、删除；估值快照新建（带 `id` / `createdAt` / 未知属性）、缺字段与备注超长 400、更新、更新不存在的 404、删除；财报笔记保存 / 读取 / 缺 ticker 400 / 清空删除。
  - 完整 `/v3/api-docs`：141 个路径集合相同，路径定义只有估值 3 个、财报日历 2 个有变化（响应 / 请求改为新的 schema）；schema 120 → 125，有变化的只有上面列出的模型，宏观模块的 schema 没有变化。
- **浏览器**（本分支前端在 15173，main 前端在 15174，都连 18085）：本分支各页面均能正常渲染（个股、研报、日历、财报日历、技术周期、Idea、交易、估值、归档中心）。个股：用深链接打开 `researchValue` 为 null 的个股档案，编辑后保存，发出的请求中 `researchValue` / `recommender` 为 null，返回 200，值保持不变；在文档中心新建财报（结果选「超预期」），列表中显示「超预期」标记。日历：新建 HIGH 事件，出现在月视图中。估值：添加快照，列表从 16 条变为 17 条，未填的指标显示「—」。**1.1 节验收**：`/liquidity`、`/market-valuation` 各 4 个 Tab 以及两个设置抽屉，main 与本分支的图表数、「加载中」面板数和抽屉内容完全一致（个别面板在两边都一直「加载中」，与之前记录的原因相同）；在 3 个页面打开「叠加市场事件」，两边都加载到 40 个事件。全程无页面异常、无控制台错误。
- 结束后已停止 18085 / 18086 / 15173 / 15174，并删除临时数据和 main 的对比 worktree。未触碰 dev 进程（8085 / 5173）、8080 上的其他项目、`backend/data` 与 `target/` 下的 jar。

**合并与回滚**：不改数据、没有迁移、不新增依赖。合并前运行 `backup-db.cmd`（在线备份）即可，不需要停止 dev。合并后，后端由 DevTools 热重启，前端由 Vite 热更新。回滚：revert 这几个提交，或把 main 重置到合并前的提交，不需要恢复备份。

**F7 完成。** 第 8 节剩余：数据导入、行情联动、统计看板、提醒；另有图片落盘（`stock_images` 改为文件存储，需要 V12）。

### 2026-11-29 · 合并 F7（其余模块）到 main

合并前运行 `backup-db.cmd`（dev 在线备份 `stockdb-20261129-211838.zip`，10.3 MB；本项不涉及迁移或数据改动，在线备份即可作为回滚基准）。`feat/f7-remaining-types` 以快进方式合并到 main（`de19b6d`），无新增 Maven / npm 依赖；已删除 worktree（`%TEMP%\wt-f7b`）与分支。dev 后端经 DevTools 热重启，之后 `/api/stocks`、`/api/valuations/companies`、`/api/earnings-calendar/calendar`、`/api/market-events/range`、`/api/research/sectors`、`/api/liquidity/dashboard`、`/api/search` 均返回 200，`/v3/api-docs` 中已出现 `ValuationSnapshotRequest` 等新 schema。前端由 Vite 热更新。main 未推送。

### 2026-11-29 · D3b：图片落盘（`stock_images` 改为文件存储）

分支 `feat/d3b-images-to-files`，基于 main（`773a8e4`）。不推送、不合并。在 `%TEMP%\wt-img` 的 git worktree 中进行。影响清单与方案事先给你确认过。

**现状**（最新备份 `stockdb-20261129-211838.zip`）：`stock_images` 有 21 张图片（19 张 PNG、2 张 JPEG），共 7.6 MB，最大 1.6 MB；没有删除接口。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| D3b（存储） | `AttachmentStorage` 新增 `storeImage()`，文件写到 `app.files.dir/images/<uuid>`（与附件共用同一套写入：先写 `.tmp`，再原子改名）。`ImageService.save` 先写文件再插入行，插入失败时删除刚写的文件；`get` 从文件读字节，文件缺失时记录错误日志并返回空（接口返回 404，与附件一致）。`StockImage` 的 `data`（BLOB）改为 `storagePath` | `AttachmentStorage.java`、`ImageService.java`、`ImageController.java`、`entity/StockImage.java` |
| D3b（迁移 V12） | `V12__Move_stock_images_to_files`（Java 迁移，做法与 V11 相同）：先把每张图片写出去，并回读核对长度和 SHA-256，**全部通过后**才加列 `storage_path`、回填路径、设为 NOT NULL、删除 `data` 列。H2 的 DDL 会立即提交，所以任何一步失败时表结构都不变，BLOB 仍在库中。文件名由行 id 确定（`UUID.nameUUIDFromBytes("stock-image-<id>")`），重跑时覆盖，不会留下重复文件。表为空时不需要文件目录 | `db/migration/V12__Move_stock_images_to_files.java`（新） |
| 导出 | `stock_images` 的字节改为从文件读取，zip 中仍为 `images/<id>.<ext>`，阅读副本中的图片链接不变；`stock_images.json` 每行仍有 `file`，另外多一列 `storage_path`。文件缺失时跳过并记录警告（与附件相同）。现在库中已无 BLOB 列，遇到任何二进制列都会直接报错，提醒补导出规则 | `export/DataExportService.java` |
| 备份 / 恢复 | 代码与脚本逻辑不变：在线备份和 `backup-db.ps1` 原本就打包整个 `app.files.dir`，`restore-db` 会整个放回，图片自然包含在内。只更新了注释和说明（README、`docs/editor/README.md`、`application.properties`、两个脚本、`DatabaseBackupService` 文档注释） | 见左 |
| 测试 | 新增 `V12MoveStockImagesToFilesTest`（3 例：逐字节搬出并删除列、失败时表结构不变且 repair 后可重跑、空表不需要目录）、`ImageServiceTest`（3 例：上传后读回、文件缺失返回空、插入失败时删除文件）。`DataExportServiceTest` 改为先写图片文件再插行，并断言图片只出现在 `images/`；`V3ExtractInlineImagesTest` 的目标版本限定为 3（它只测 V3，而 V12 搬图片需要文件目录） | 见左 |

**行为变化**：
1. 图片字节不再存于数据库。实测数据库文件经备份重建后由 44.9 MB 降到 33.5 MB。
2. 图片行存在但文件缺失时返回 404（之前不会出现这种情况）。
3. 导出的 `data/stock_images.json` 多一列 `storage_path`；manifest 的 `schemaVersion` 变为 12。
4. 接口（`POST` / `GET /api/images`）、导出中的 `images/` 内容以及备份格式都不变。

**宏观模块**：代码无改动。涉及 1.1 节的共享点 Flyway：已更新 1.1 节，当前最大版本为 V12，**宏观计划的下一个迁移请从 V13 起**。

**全局搜索**：不受影响（只搜文本，图片地址本来就被排除）。

**验证**：
- `mvn verify`：507/507（501 + 6），Spotless 通过。前端没有改动。
- **迁移与对比**（`stockdb-20261129-211838.zip` 解压两份；数据库凭据通过环境变量设为一次性的冒烟用值；dev profile，关闭定时同步与自动备份，附件与备份目录指向临时目录；main 在 18086，本分支在 18085）：
  - 分支启动时执行 V12：日志「Moved 21 image(s) (7602837 bytes)」，耗时 0.48 秒；`files/images/` 下有 21 个文件，共 7,602,837 字节，与库中统计一致。
  - 图片 id 1–110 逐个请求：110/110 状态码、Content-Type、Cache-Control、字节（SHA-256）完全一致，其中 21 个存在。
  - 只读 177 个请求（全部无参数 GET，含宏观接口，以及全部股票的详情 / 文档 / 财报和研报、Idea、交易列表）：175 个逐字节一致，另外 2 个（`/api/config`、`/api/market-valuation/factset/reports`）只是 JSON 键顺序不同，排序后相同。
  - 上传序列：PNG、非图片（两边都是 400）、空 PNG；新 id 相同，读回字节相同（响应 `{id, url}` 的键顺序由 `Map.of` 决定，每次启动都可能不同，两边本来就会不一致）。
  - 导出：两边都是 620 个条目，`images/` 23 个文件逐字节相同；只有 `data/stock_images.json`（多出 `storage_path`；两张刚上传的图片 `created_at` 相差几毫秒）和 `manifest.json`（`exportedAt`，`schemaVersion` 11 → 12）不同。
  - **备份往返**：在分支上执行在线备份（9.9 MB），zip 中有 `files/images/` 23 个、`files/idea-attachments/` 1 个；用 `restore-db.ps1 -DataDir` 恢复到第三个目录后，23 行的 `storage_path` 都能找到对应文件，重建的库为 33.5 MB。
- **浏览器**（本分支前端 15173 → 18085，main 前端 15174 → 18086）：用深链接打开含图片的研报 9、研报 13、Idea 547，图片全部加载（`naturalWidth > 0`），没有非 200 的图片请求。在新建 Idea 的编辑器中粘贴 PNG：上传返回 `/api/images/137`，编辑器中显示该图片，保存后正文引用该地址。**1.1 节验收**：`/liquidity`、`/market-valuation` 各 4 个 Tab 与设置抽屉，两套前后端的图表数、「加载中」面板数和抽屉内容完全一致（个别面板在两边都一直「加载中」，原因与之前相同）。全程无页面异常、无控制台错误。
- 结束后已停止 18085 / 18086 / 15173 / 15174，并删除临时数据和 main 的对比 worktree。未触碰 dev 进程（8085 / 5173）、8080 上的其他项目、`backend/data` 与 `target/` 下的 jar。

**合并步骤与回滚**（涉及迁移）：
1. 合并前由你停止 dev（`.\stop-dev.ps1`，会正常关闭数据库），然后运行 `backup-db.cmd`。应用已停止时，它会做离线备份，直接打包 `stockdb.mv.db` 和 `files/`。
2. 快进合并后启动 dev，V12 在启动时执行（约 0.5 秒）。启动日志应出现「Moved 21 image(s)」。不新增依赖。
3. **V12 失败**：表结构不变，应用无法启动。处理：revert 合并，删除可能已写出的 `backend/data/files/images/`，再执行 `flyway repair` 或从离线备份恢复，然后照常启动。
4. **合并后要撤销**：`data` 列已删除，只回退代码不够。需要停止应用，用第 1 步的离线备份 `restore-db`，再 revert 代码；`files/images/` 中留下的文件不影响旧版本，可以手动删除。

**D3b 完成。** 第 8 节剩余：提醒、统计看板、行情联动、数据导入。

### 2026-11-29 · 合并 D3b（图片落盘）到 main

合并前你已停止 dev（8085 / 5173 未监听，数据库无锁文件），随后运行 `backup-db.cmd` 做离线备份 `stockdb-20261129-214602.zip`（25.4 MB，含 `stockdb.mv.db` 与 `files/`），作为回滚基准。`feat/d3b-images-to-files` 以快进方式合并到 main（`95b2cc1`），无新增 Maven / npm 依赖；已删除 worktree（`%TEMP%\wt-img`）与分支。V12 将在下次启动 dev 时执行。main 未推送。

### 2026-11-29 · 第 8 节：提醒（首页「近期提醒」）

分支 `feat/s8-reminders`，基于 main（`95b3967`）。不推送、不合并。在 `%TEMP%\wt-rem` 的 git worktree 中进行。方案事先给你确认过。

| 编号 | 改动 | 涉及文件 |
|------|------|----------|
| 第 8 节（卡片） | 首页模块列表上方新增「近期提醒」卡片，时间窗口为今天到今天 + 7 天（与财报日历现有的 watchlist 一致）。内容：(1) 窗口内的市场事件，按日期、重要程度排序，显示「今天 / 明天 / 后天 / 周三 12-02」、重要程度色点和标题，点击跳到 `/calendar?date=`；(2) 财报日历中 ticker 与我的美股个股代码相同的条目（不区分大小写，只匹配 `market = US`），显示盘前 / 盘后，点击跳到 `/earnings-calendar?date=`；(3) 底部显示「未来 7 天共 N 家大盘股发布财报」，以及窗口跨到但从未拉取过的月份（「12 月财报数据未拉取」），都链接到财报日历。都为空时显示一行说明；事件和财报日历两个请求都失败时不显示卡片 | `features/reminders/*`（新）、`HomePage.tsx`（挂载一行） |
| 第 8 节（数据） | 只改前端，复用现有接口：`/market-events/range`（卡片自己的 query，`staleTime` 60 秒，只设在这个 query 上）、财报日历（与财报日历模块共用缓存）、个股列表（与个股模块共用 `['stocks','all']` 缓存，增删改后会一起失效）。计算逻辑都在纯函数 `buildReminders` 中 | `features/reminders/reminderUtils.ts`、`useReminders.ts` |
| 财报日历深链接 | 财报日历支持 `?date=YYYY-MM-DD`：打开对应月份并选中那一天（不再自动选中最近日期），然后从地址栏移除参数，沿用 `useConsumeParam` | `features/earnings/EarningsCalendarModule.tsx` |
| 首屏体积 | 首页如果直接引用 `earningsQueries`，会因为笔记的 Markdown 转换把 `vendor-markdown`（69 KB）带进首页。因此把财报日历的 query 拆到 `earningsCalendarQuery.ts`（`earningsQueries` 重新导出，原有调用方不变）。构建后确认首页 chunk 不再引用 markdown | `features/earnings/earningsCalendarQuery.ts`（新）、`earningsQueries.ts` |
| 测试 | `reminderUtils.test.ts`（5 例：窗口与跨月、事件过滤与排序、只匹配美股且不区分大小写、同一天盘前排在盘后之前、未拉取的月份、日期标签），`RemindersCard.test.tsx`（4 例：列表内容与两个跳转、空状态、请求失败时不显示、财报日历 `?date=` 打开对应日期并移除参数）。已确认去掉深链接改动后，对应测试会失败 | 见左 |

**行为变化**：首页多了一张卡片；财报日历支持 `?date=`。不改后端，没有迁移，不新增依赖。

**宏观模块**：代码无改动；`api.ts`、`Root`、`queryClient`、`shared.css` 都不改。首页上宏观模块的未读角标不变（见下方对比）。

**备份 / 恢复 / 导出 / 全局搜索**：无影响。卡片不是弹窗，类名中也没有 `verlay`，不会让 Ctrl+K 误判为有弹窗打开。

**验证**：
- 前端：`format:check`、`lint`、`tsc -b`、`npm test` 277/277（268 + 9）、`build` 通过。后端未改，`mvn verify` 507/507 通过。
- **冒烟**（在线备份 `stockdb-20261129-211838.zip` 恢复到临时目录，数据库凭据通过环境变量设为一次性的冒烟用值；dev profile，关闭定时同步与自动备份；后端代码与 main 相同，所以只起一个后端（18085），分支前端 15173 与 main 前端 15174 都连它）：
  - 真实数据（今天 11-29）：窗口内没有市场事件，也没有我的个股财报，卡片显示空状态说明、「共 1 家大盘股」和「12 月财报数据未拉取」，符合实际（财报只拉取到 11 月）。
  - 在副本中加了一个 12-01 的 HIGH 事件，以及一只与 11-30 财报公司（RBRK）同代码的美股个股：卡片显示「后天 · 事件」和「明天 · 财报 RBRK … 盘后」。点击事件后，市场日历选中当天并显示该事件；点击财报后，财报日历打开 11 月并显示 11 月 30 日的详情；点击「未拉取」进入财报日历。三个跳转后地址栏中的参数都已移除。
  - **1.1 节验收**：两套前端首页的宏观角标（「2 条未读放水雷达提醒…」）相同；`/liquidity`、`/market-valuation` 各 4 个 Tab 的图表数、「加载中」面板数，以及两个设置抽屉，完全一致。全程无页面异常、无控制台错误。
- 结束后已停止 18085 / 15173 / 15174，并删除临时数据和 main 的对比 worktree。未触碰 dev 进程（8085 / 5173）、8080 上的其他项目、`backend/data` 与 `target/` 下的 jar。

**合并与回滚**：只改前端，不改数据。合并前运行 `backup-db.cmd`（在线备份）即可，不需要停止 dev；合并后 Vite 热更新，刷新首页即可看到卡片。回滚时 revert 提交即可。

**第 8 节第 5 项完成。** 第 8 节剩余：统计看板、行情联动、数据导入。

### 2026-11-29 · 合并第 8 节（提醒）到 main

合并前运行 `backup-db.cmd`（dev 在线备份 `stockdb-20261129-221556.zip`，9.4 MB；本项只改前端，不涉及数据）。`feat/s8-reminders` 以快进方式合并到 main（`18dfecc`），无新增依赖；已删除 worktree（`%TEMP%\wt-rem`）与分支。前端由 Vite 热更新，刷新首页即可看到「近期提醒」。main 未推送。下一步建议：第 8 节第 4 项统计看板。
