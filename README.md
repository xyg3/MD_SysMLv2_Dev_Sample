# SysMLv2ExamplePlugin（CATIA Magic SysML v2 AI 建模助手插件）

基于 CATIA Magic (MagicDraw) SysML v2 Open API 开发的 AI 辅助建模插件，支持结合本地 SysML v2 知识库进行多轮对话生成、编译器语法预检与自动自愈修复，并将生成结果写回目标包的 Textual Editor。

---

## 一、工程结构

当前工程仅保留 AI 建模核心模块（共 **9 个 Java 类**）：

```text
SysMLv2ExamplePlugin
├── build.gradle / gradle.properties / gradlew*    # Gradle 编译、打包、一键部署 (deployPlugin) 与运行配置
├── AGENTS.md / WORKFLOW.md                        # 项目级维护规则与每日 Git 推送工作流
├── README.md                                      # 工程结构与核心类说明文档
├── src/main/resources/plugin.xml                  # CATIA Magic 插件清单与入口声明
└── src/main/java/com/dassault_systemes/modeler/magic/sysml/examples/
    ├── SysMLv2ExamplePlugin.java                  # [入口层] 插件生命周期、主菜单与右键菜单注册
    └── ai/
        ├── OpenAiModelingMainMenuAction.java      # [主菜单入口] 主菜单“AI建模助手 -> SysMLv2”，含工程类型校验
        ├── OpenAiModelingAction.java              # [右键入口] Containment 树右键菜单动作及停靠面板唤起
        ├── AiModelingPanel.java                   # [核心主控] 主界面布局、包上下文同步、自愈生成编排、写回 Textual Editor
        ├── TopicTabPanel.java                     # [UI 容器] 单个话题 Tab，管理多轮生成记录与滚动布局
        ├── GenerationRoundPanel.java              # [UI 卡片] 单轮生成结果卡片与 Debug 检视弹窗
        ├── AiSettingsManager.java                 # [配置层] API/模型/知识库路径/历史上限持久化与设置弹窗
        ├── LlmClient.java                         # [通信层] OpenAI 兼容 HTTP 客户端（多轮对话与自愈修复）
        └── SysmlGroundingEngine.java              # [知识层] 本地 SysML v2 知识库切片检索与 Prompt 装配引擎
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
- `syncTargetNamespaceFromSelection()`：从 Containment 浏览器当前选中节点提取所属 `Namespace`。
- `setTargetNamespace(Namespace)`：导出目标包的现有 SysML v2 文本、收集包内已有元素符号，并刷新顶部状态栏。
- `triggerGenerationWithSelfHealing()`：核心异步生成流程——装配知识库与多轮历史消息 → 调用 `LlmClient.chat()` → 循环执行语法预检与 `LlmClient.heal()` 自愈修复（最多 2 次）→ 更新轮次卡片状态。
- `dryRunValidate(Project, String)`：开启临时 `Session` 试跑 `SysMLTextualNotationUtils.importTextual()` 校验语法，随后 `cancelSession()` 回滚，不污染模型。
- `applySelectedSysmlToModel()`：合并当前话题中勾选的轮次代码，包装 `package` 头并写入目标包的 `Textual Editor`。
- `createNewTopicTab()` / `getCurrentTopicTab()` / `enforceHistoryLimit()`：多话题 Tab 的创建、获取与上限淘汰。
- `sanitizeSysMLText(String)` / `refreshContextLabel()`：清洗 Markdown 围栏、注释与外层 `package` 声明；刷新上下文与知识库状态标签。

### 5. `TopicTabPanel.java`（话题 Tab 容器）
- `addNewRound(String)`：自动折叠历史轮次，在当前话题下追加一个新的 `GenerationRoundPanel` 并滚动到底部。
- `getCompletedRoundsSnapshot()`：返回本话题中已有有效代码的历史轮次列表，用于构建多轮对话上下文。
- `selectOnlyThisRoundForApply(GenerationRoundPanel)`：将写回勾选框设为仅选中最新成功轮次。
- `getSelectedCodes()`：收集当前话题内所有被勾选“写回”的代码文本。
- `refreshLayout()` / `scrollToBottom()`：随侧边栏宽度变化重新布局与滚动到底部（配合内部类 `ScrollablePanel` 实现等宽自适应折行）。

### 6. `GenerationRoundPanel.java`（单轮生成卡片）
- `updateContent(String)`：实时更新卡片中的状态提示或生成代码。
- `markSuccess(String)` / `markFailed(String, String)`：标记预检通过（自动勾选写回、绿色高亮）或存在错误（取消勾选、红色高亮）。
- `setExpanded(boolean)`：展开/折叠代码展示区。
- `setDebugInfo(...)` / `showDebugDialog(Component)`：记录并弹窗展示本轮的 System Prompt 骨架、历史上下文轮数与实际加载的知识库文件清单。
- `isCompletedWithCode()` / `isSelected()` / `setSelected(boolean)` / `getCode()`：供 `TopicTabPanel` 读取状态与代码。

### 7. `AiSettingsManager.java`（配置持久化与弹窗）
- `getApiUrl()` / `getApiKey()` / `getModelName()` / `getKbDir()` / `getMaxHistoryLimit()`：基于 Java `Preferences` 读取持久化配置（默认 DeepSeek 接口、保留 10 个话题）。
- `openSettingsDialog(Component, Runnable)`：弹出模态配置窗口，支持选择本地知识库目录并在保存后触发回调刷新界面。

### 8. `LlmClient.java`（大模型 HTTP 客户端）
- `chat(String, String, String, List<String[]>)`：向 OpenAI 兼容接口发送多轮 `messages`（`temperature=0.0`），解析并清洗响应内容。
- `heal(String, String, String, String, String, String)`：构造“编译器自愈专家”Prompt，将报错代码、知识库和 CATIA Magic 编译器报错发回模型修复。
- `stripMarkdownFences(String)` / `extractContentFallback(String)` / `escapeJson(String)`：去除代码围栏、轻量级提取 JSON `content` 字段与转义。

### 9. `SysmlGroundingEngine.java`（本地知识库装配引擎）
- `assembleGroundingKnowledge(String, String, List<String>)`：常驻加载 `05_Tool_Constraints`、`02_Standard_Lib`、`03_3DS_SysMLv2_Customization`，再根据用户 Prompt 关键词（端口/连接、需求/满足、流/动作）动态匹配 `01_Language_Overview` 与 `04_Samples` 拼装成 Grounding 上下文，并记录加载文件清单。
- `loadDirectoryFiles(...)` / `loadMatchingSysmlFiles(...)` / `appendSingleFile(...)`：按目录上限或文件名关键词筛选并读取 `.sysml`/`.txt`/`.md` 切片文件。

---

## 三、构建与维护

- 编译并部署插件到 CATIA Magic：
  ```powershell
  .\gradlew.bat clean deployPlugin
  ```
- 完整开发与 Git 推送规范见 [WORKFLOW.md](./WORKFLOW.md)。
