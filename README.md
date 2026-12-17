# SysMLv2ExamplePlugin（CATIA Magic SysML v2 AI 建模助手插件）

基于 CATIA Magic (MagicDraw) SysML v2 Open API 开发的 AI 辅助建模插件，支持结合本地 SysML v2 知识库进行多轮对话生成、编译器语法预检与自动自愈修复，并将生成结果写回目标包的 Textual Editor。

---

## 一、工程结构

当前工程仅保留 AI 建模核心模块（共 **10 个 Java 类**）：

```text
SysMLv2ExamplePlugin
├── build.gradle / gradle.properties / gradlew*    # Gradle 编译、打包、一键部署 (deployPlugin，含 PDFBox 运行时依赖) 与运行配置
├── AGENTS.md                                      # 项目级维护规则与安全删除规范
├── README.md                                      # 工程结构与核心类说明文档
├── src/main/resources/plugin.xml                  # CATIA Magic 插件清单、依赖声明与入口配置
└── src/main/java/com/dassault_systemes/modeler/magic/sysml/examples/
    ├── SysMLv2ExamplePlugin.java                  # [入口层] 插件生命周期、主菜单与右键菜单注册
    └── ai/
        ├── OpenAiModelingMainMenuAction.java      # [主菜单入口] 主菜单“AI建模助手 -> SysMLv2”，含工程类型校验
        ├── OpenAiModelingAction.java              # [右键入口] Containment 树右键菜单动作及停靠面板唤起
        ├── AiModelingPanel.java                   # [核心主控] 主界面布局、包上下文同步与活性校验、外部文件双模式导入、增量自愈编排、异步写回 Textual Editor
        ├── TopicTabPanel.java                     # [UI 容器] 单个话题 Tab，维护会话级已学习知识库记忆、固定 System 前缀与滚动布局
        ├── GenerationRoundPanel.java              # [UI 卡片] 单轮生成结果卡片（固化历史消息）与缓存命中/知识库记忆检视弹窗
        ├── AiSettingsManager.java                 # [配置层] API/模型/知识库路径/单轮字符预算/视图模式/历史上限持久化与设置弹窗
        ├── LlmClient.java                         # [通信层] OpenAI 兼容 HTTP 客户端（多轮对话、前缀保留自愈与 Token/缓存统计）
        ├── SysmlGroundingEngine.java              # [知识层] 本地 SysML v2 知识库增量记忆、相关性打分与字符预算装配引擎
        └── ExternalSysmlFileReader.java           # [文件读取层] 基于 Apache PDFBox 的外部 PDF / .sysml / .txt / .md 读取与 SysML v2 脚本提取器
```

---

## 二、各类的主要函数与简要说明

### 1. `SysMLv2ExamplePlugin.java`（插件主入口）
- `init()`：初始化单例 `AiModelingPanel`，分别注册主菜单（`AI建模助手 → SysMLv2`）和 Containment 浏览器右键菜单（`AI 建模`）。
- `close()` / `isSupported()`：MagicDraw 插件标准生命周期钩子。

### 2. `OpenAiModelingMainMenuAction.java`（主菜单入口与工程校验）
- `updateState()`：未打开任何工程时自动置灰禁用。
- `actionPerformed(ActionEvent)`：校验当前工程是否为 SysML v2 工程；非 SysML v2 工程时弹窗提示，若是则同步包上下文并调用 `OpenAiModelingAction.showAiSidebar()` 弹出侧边栏。
- `findSysMLv2RootNamespace(Project)` / `bfsFindNamespace(Node, int)`：通过 Containment 树浅层遍历及主模型识别 SysML v2 工程并定位根 `Namespace`。

### 3. `OpenAiModelingAction.java`（右键菜单与停靠窗唤醒）
- `actionPerformed(ActionEvent)`：获取当前选中的 `Namespace` 注入到 `AiModelingPanel`，并唤起右侧停靠栏。
- `showAiSidebar(AiModelingPanel)`：公共静态方法，通过 `DockingManager` 懒创建或激活停靠在右侧（`DOCK_SIDE_EAST`）的 `DockableFrame`（供主菜单与右键菜单共用）。
- `updateState()` / `getSelectedNamespace()`：根据模型树当前选中节点是否为 `Namespace` 控制菜单可用状态。

### 4. `AiModelingPanel.java`（主界面与核心编排器）
- `resolveEnclosingPackageOrRoot(Object)` / `syncTargetNamespaceFromSelection()`：将模型树任意选中节点安全归位到外层 `Package`（避免误选 `PartDefinition` 等子元素）。
- `isNamespaceAlive(Namespace, Project)` / `ensureLiveTargetNamespace(Project)`：在生成与写回前校验目标包活性，防止保存/同步后持有落入 `FreeObjectStore` 的游离引用，自动按包名从 Containment 树重定位。
- `setTargetNamespace(Namespace)`：导出目标包的现有 SysML v2 文本、收集包内已有元素符号，并刷新顶部状态栏。
- `triggerGenerationWithSelfHealing()` / `buildViewModeInstruction(String)`：核心异步生成流程——按话题增量检索未读知识库 → 原样回放历史轮次消息（保护前缀缓存） → 按视图模式下拉框（`声明式视图 (推荐)` / `不生成视图`）附带达索过滤视图指令（`DS_Views::SymbolicViewsByExpression`） → 调用 `LlmClient.chatWithUsage()` → 统一按目标包包装后预检语法并在报错时触发前缀保留自愈。
- `dryRunValidate(Project, String)` / `wrapForTargetPackage(String)`：开启临时 `Session` 试跑 `importTextual()` 校验与写回完全一致的文本，随后 `cancelSession()` 回滚。
- `applySelectedSysmlToModel()`：若 Textual Editor 已打开则直接写回；未打开时自动打开并通过 `Timer` 异步等待挂载就绪后写回。
- `handleImportExternalFile()` / `importExternalSysmlDirectly(...)` / `attachExternalFileForAi(...)`：通过“📂 导入文件”读取外部 PDF / 文本文件，支持“直接提取并预检/自愈写回”与“作为参考附件喂给 AI”两种模式。
- `sanitizeSysMLText(String)`：清洗 Markdown 围栏与注释、自动修正 `entry then` 漏分号为 `entry; then`，并通过括号深度校验安全剥离最外层 `package`。
- `createNewTopicTab()` / `getCurrentTopicTab()` / `enforceHistoryLimit()` / `refreshContextLabel()`：多话题管理与状态栏刷新。

### 5. `TopicTabPanel.java`（话题 Tab 容器）
- `getLearnedKbFilesSnapshot()` / `recordLearnedKbFiles(List<String>)` / `getLearnedKbFilesListSnapshot()`：维护本话题会话内已学习的知识库文件集合，实现跨轮次增量记忆、零重复读取。
- `getOrInitSystemPrompt(String)` / `hasContextChanged(String)` / `updateContextSignature(String)`：冻结本话题的 `system` 前缀并检测模型上下文变更，最大化命中 DeepSeek Context Caching。
- `addNewRound(String)` / `getCompletedRoundsSnapshot()` / `selectOnlyThisRoundForApply(...)` / `getSelectedCodes()`：管理话题内多轮生成卡片、上下文回放快照与写回勾选状态。
- `refreshLayout()` / `scrollToBottom()`：随侧边栏宽度变化重新布局与滚动到底部（配合内部类 `ScrollablePanel`）。

### 6. `GenerationRoundPanel.java`（单轮生成卡片）
- `setSentUserMessage(String)` / `getSentUserMessage()`：固化本轮实际发送的 `user` 消息，供后续轮次原样回放。
- `updateContent(String)` / `markSuccess(String)` / `markFailed(String, String)` / `setExpanded(boolean)`：更新卡片内容、预检状态与折叠状态。
- `setDebugInfo(...)` / `showDebugDialog(Component)`：弹窗展示本轮 Token 与缓存命中统计、System Prompt 骨架、以及“本轮新增读取 vs 本话题累计已记住”的知识库文件清单。
- `isCompletedWithCode()` / `isSelected()` / `setSelected(boolean)` / `getCode()`：供 `TopicTabPanel` 读取状态与代码。

### 7. `AiSettingsManager.java`（配置持久化与弹窗）
- `getApiUrl()` / `getApiKey()` / `getModelName()` / `getKbDir()` / `getKbCharBudget()` / `getViewMode()` / `setViewMode(String)` / `getMaxHistoryLimit()`：基于 Java `Preferences` 读取/保存持久化配置（默认 DeepSeek 接口、单轮知识库预算 16,000 字符、默认声明式视图、保留 10 个话题）。
- `openSettingsDialog(Component, Runnable)`：弹出模态配置窗口，支持配置知识库路径与单轮字符预算并在保存后回调刷新界面。

### 8. `LlmClient.java`（大模型 HTTP 客户端）
- `chatWithUsage(...)` / `chat(...)`：向 OpenAI 兼容接口发送多轮 `messages`（`temperature=0.0`），返回清洗后内容及 `ChatResult`（含 `prompt_tokens`、`completion_tokens` 与 `prompt_cache_hit_tokens` / `cached_tokens` 缓存命中统计）。
- `healWithHistory(...)` / `heal(...)`：前缀缓存友好的编译器自愈修复，在原对话 `messages` 末尾追加报错反馈与定向补读知识库，保留前序完整前缀。
- `stripMarkdownFences(String)` / `extractContentFallback(String)` / `escapeJson(String)`：响应清洗与轻量 JSON 处理。

### 9. `SysmlGroundingEngine.java`（本地知识库增量装配引擎）
- `assembleIncrementalKnowledge(...)`：跳过本话题已读文件；首轮优先加载核心约束目录（`05_Tool_Constraints`、`02_Standard_Lib`、`03_3DS_SysMLv2_Customization`），再基于 11 类 SysML v2 领域关键词（含视图/图表 `view/diagram/expose/render`）对 `01_Language_Overview` 与 `04_Samples` 未读文件按相关性打分排序，在字符预算内增量装配，并对超大范例文件按行截断切片。
- `assembleHealingSupplement(...)`：编译器报错自愈时提取报错关键词，从未读知识库中定向补读高相关参考文件。
- `extractDomainKeywords(String)` / `scoreRelevance(...)` / `listSupportedFilesSorted(File)`：关键词提取、文件名+首部内容加权评分与文件扫描。

### 10. `ExternalSysmlFileReader.java`（外部 PDF / 文本读取与脚本提取器）
- `readFile(File)`：统一读取外部 `.pdf` / `.sysml` / `.txt` / `.md` 文件（文本自动兼容 UTF-8 / GBK，PDF 基于 Apache PDFBox 2.0.32 高保真提取），返回 `ReadResult`。
- `extractPdfText(File)`：通过 `PDDocument` + `PDFTextStripper`（按坐标排序）高保真还原跨页代码、符号与缩进，并对加密/扫描版 PDF 给出清晰提示。
- `extractSysmlScript(String, String)`：自动识别 Markdown 代码块或按平衡大括号抽取 PDF/文本中的 SysML v2 声明块并过滤页码。

---

## 三、构建与维护

- 编译并部署插件到 CATIA Magic：
  ```powershell
  .\gradlew.bat clean deployPlugin
  ```
- 项目维护规范见 [AGENTS.md](./AGENTS.md)。
