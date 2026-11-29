# 富文本编辑器

各模块（研报、Idea、交易、日志中心、财报笔记等）共用的 Tiptap 编辑器。下文路径均相对于 `frontend/`。

## 背景

项目需要一个像 Notion 一样强大的日志编辑器，支持：
- 所见即所得编辑（WYSIWYG）
- 图片粘贴/拖入即上传
- 格式化工具栏（加粗、标题、列表等）
- 兼容旧的 Markdown 内容

## 技术选择

选择了 **Tiptap** 作为富文本编辑器核心：
- 基于 ProseMirror（Google Docs、Notion 底层）
- 高度可扩展，支持自定义扩展
- 轻量级，性能优秀
- React 集成良好

## 代码结构

| 位置 | 说明 |
|------|------|
| `src/DocEditor.tsx` | 编辑器组件：扩展配置、粘贴 / 拖入分流（图片上传、Markdown / 富文本）、外部 `value` 同步 |
| `src/editor/EditorToolbar.tsx`、`MoreMenu.tsx` | 工具栏（含表格行列按钮）、粘贴模式切换、粘贴后「重新解析」提示条、⋯ 菜单 |
| `src/editor/usePasteOffers.ts`、`moreMenuActions.ts` | 粘贴后两类提示（重新解析、渲染 Copilot 代码块）的状态；⋯ 菜单的一键修复操作 |
| `src/editor/extensions/` | 自定义 Tiptap 扩展：`ResizableImage`（可拖动调整大小的图片）、`math.ts`（行内 / 块级 KaTeX 公式） |
| `src/editor/paste/` | 粘贴处理纯函数（Markdown 识别与渲染、Copilot 回答清洗、Markdown 卡片截图、⋯ 菜单的文档操作），均带单测 |
| `src/editor/pasteMode.ts` | 粘贴模式（自动 / 富文本 / Markdown）的全局状态 |
| `src/shared/imageUpload.ts` | 图片上传与 base64 兜底替换 |

启用的扩展：StarterKit、Placeholder、表格（Table / TableRow / TableHeader / TableCell）、`ResizableImage`、`FixedInlineMath` / `FixedBlockMath`。

## 使用方式

```tsx
// 编辑模式
<DocEditor
  ref={editorRef}
  value={content}
  onChange={setContent}
/>

// 阅读模式
<DocEditor
  value={content}
  onChange={() => {}}
  readonly
/>
```

## 图片处理

### 粘贴 / 拖入即上传
- 粘贴截图或拖入图片文件 → 立即 `POST /api/images` → 编辑器插入 `/api/images/{id}`（`DocEditor.tsx` 的 `handlePaste` / `handleDrop`）
- 粘贴的富文本（如 Word、网页）里若带 base64 图片，先逐张上传再插入
- 上传失败时弹出 Toast 提示，不会再把 base64 写进正文

## 粘贴处理（移植自 AI Knowledge Vault）

工具栏右侧的 **粘贴为：自动 / 富文本 / Markdown** 决定粘贴内容怎么解析（全局记忆在 localStorage `stock-card-paste-mode`，所有编辑器同步）：
- **自动**：剪贴板纯文本里有代码块（`` ``` ``）（或只有纯文本 Markdown 源码）时按 Markdown 渲染，否则保留粘贴的富文本格式；粘贴后右下角提示可一键 **重新解析为 Markdown / 富文本**
- **富文本**：原样保留剪贴板 HTML；**Markdown**：总是按纯文本 Markdown 渲染（不会带进来源网页多余的空行）
- Copilot 回答里的 KaTeX 公式粘贴时直接变成公式节点；文本里的 `$…$` 不会在粘贴时自动转换

工具栏 **⋯** 菜单（每项都是一步可撤销）：
- **渲染代码块**：把刚粘贴的 Copilot 回答里的伪代码块（一行一个 `<div>`）变成真正的代码块
- **渲染公式**：把文中字面的 `$…$` / `$$…$$` 变成公式，跳过 `$5`、`$5 to $10` 这类价格
- **修复损坏的代码块**：修复 Copilot「Plain Text」卡片粘贴后变成一行乱码的代码块
- **图片转为 Markdown**：AI 回答里的 Markdown 卡片截图（粘贴时已记下其源码，存于 `data-markdown-source`）换成 Markdown 代码块

实现位于 `src/editor/paste/`（纯函数，带单测），`src/editor/paste/__fixtures__/` 是真实剪贴板样本的回归用例（`npx vitest run src/editor/paste/fixtures`，新增样本时加 `-u` 生成 `expected.html` 并人工检查）。

### 保存前兜底
`src/shared/imageUpload.ts` 的 `replaceDataImages` 会把仍残留的 `data:image/...` 上传并替换（日志中心保存时调用）。历史数据中的 base64 图片由 Flyway 迁移 `V3__Extract_inline_images` 一次性转存。

### 后端存储
图片文件存于 `data/files/images/`（`app.files.dir`），`stock_images` 表（`StockImage` 实体）只保存类型与相对路径（D3b，迁移 V12）。`POST /api/images`（multipart，单文件上限 20MB）返回 `{ id, url }`，`GET /api/images/{id}` 按 ID 返回图片（`ImageController`）。

## 兼容性

- **新内容**: 存储为 HTML
- **旧内容**: Markdown 格式，读取时用 `marked.parse()` 转 HTML
- **编辑旧内容**: 自动转 HTML 后加载到 Tiptap

## 样式

编辑器样式在 `src/editor/Editor.module.css`（容器、工具栏、编辑区、粘贴提示、⋯ 菜单、可调大小图片）。编辑区内容由 Tiptap 生成，对应的 `.ProseMirror` 及 KaTeX 相关类在模块里以 `:global(...)` 引用；`tiptap-mathematics-render*` 两个类由扩展动态添加，放在全局的 `src/styles/shared.css`。

## 优势

1. **用户体验**: 所见即所得，像 Notion 一样
2. **图片处理**: 粘贴/拖入即上传，正文只保存图片 URL
3. **性能**: 轻量级，响应迅速
4. **扩展性**: 支持自定义扩展和插件
5. **兼容性**: 向后兼容旧的 Markdown 内容

## 其他项目复用

复制 `DocEditor.tsx`、`src/editor/`（含 `Editor.module.css`）、`src/shared/imageUpload.ts`，以及 `src/styles/shared.css` 中的 `tiptap-mathematics-render*` 两条规则到新项目，并提供图片上传 API。编辑器样式依赖主题 CSS 变量（`src/styles/theme.css`）。
