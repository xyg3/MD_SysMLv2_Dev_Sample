package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.Elements;
import com.dassault_systemes.modeler.kerml.model.kerml.Element;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.kerml.model.kerml.Package;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.SessionManager;
import com.nomagic.magicdraw.ui.browser.Browser;
import com.nomagic.magicdraw.ui.browser.BrowserTabTree;
import com.nomagic.magicdraw.ui.browser.ContainmentTree;
import com.nomagic.magicdraw.ui.browser.Node;

import javax.annotation.CheckForNull;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class AiModelingPanel extends JPanel {

    private static final int MAX_SELF_HEALING_RETRIES = 2; // 最大自愈重试次数

    // 独立服务与配置组件
    private final SysmlGroundingEngine groundingEngine = new SysmlGroundingEngine();
    private final LlmClient llmClient = new LlmClient();
    private final AiSettingsManager settingsManager = new AiSettingsManager();

    private final JLabel contextLabel = new JLabel("<html>当前上下文：<font color='gray'>未选择 Namespace</font></html>");
    private final JButton importFileBtn = new JButton("📂 导入文件");
    private final JButton syncBtn = new JButton("🔄 同步选中包");
    private final JButton settingsBtn = new JButton("⚙ 设置");
    private final JPanel attachmentBar = new JPanel(new BorderLayout(6, 0));
    private final JLabel attachmentLabel = new JLabel();
    private final JButton clearAttachmentBtn = new JButton("✕");
    private final JTextArea promptInput = new JTextArea(3, 0);
    private final JComboBox<String> viewModeBox = new JComboBox<>(new String[]{
            AiSettingsManager.VIEW_MODE_DECLARATIVE,
            AiSettingsManager.VIEW_MODE_NONE
    });
    private final JButton generateBtn = new JButton("AI 生成并自愈校验");
    private final JButton applyBtn = new JButton("更新到 Textual Editor");
    private final JButton newTopicBtn = new JButton("+ 新建话题");

    @CheckForNull
    private ExternalSysmlFileReader.ReadResult attachedExternalFile = null;
    @CheckForNull
    private File lastImportDir = null;

    // 话题 Tab 容器：1 个 Tab = 1 个独立多轮对话话题
    private final JTabbedPane topicTabbedPane = new JTabbedPane(JTabbedPane.TOP);
    private final List<TopicTabPanel> topicTabs = new ArrayList<>();
    private int topicCounter = 0;

    @CheckForNull
    private Namespace targetNamespace = null;
    private String targetNamespaceName = "";
    private String currentContextText = "";
    private final List<String> existingSymbols = new ArrayList<>();

    public AiModelingPanel() {
        setLayout(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        promptInput.setLineWrap(true);
        promptInput.setWrapStyleWord(true);
        promptInput.setText("在当前包中新增一个电池热管理子系统（part def ThermalManager），包含温度传感器与冷却液泵，并添加一条温控需求。");

        // 顶部操作区
        JPanel contextHeaderPanel = new JPanel(new BorderLayout(6, 0));
        contextHeaderPanel.add(contextLabel, BorderLayout.CENTER);

        JPanel headerRightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        importFileBtn.setMargin(new Insets(2, 6, 2, 6));
        importFileBtn.setToolTipText("读取外部 PDF / .sysml / .txt / .md 文件，支持直接提取预检写回或作为 AI 参考附件");
        syncBtn.setMargin(new Insets(2, 6, 2, 6));
        settingsBtn.setMargin(new Insets(2, 6, 2, 6));
        headerRightBtns.add(importFileBtn);
        headerRightBtns.add(syncBtn);
        headerRightBtns.add(settingsBtn);
        contextHeaderPanel.add(headerRightBtns, BorderLayout.EAST);

        // 外部参考文件附件状态条（仅附加参考文件时显示）
        attachmentBar.setBackground(new Color(235, 245, 255));
        attachmentBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(180, 210, 240), 1, true),
                BorderFactory.createEmptyBorder(3, 8, 3, 6)
        ));
        clearAttachmentBtn.setMargin(new Insets(0, 5, 0, 5));
        clearAttachmentBtn.setFocusPainted(false);
        clearAttachmentBtn.setToolTipText("清除已附加的外部参考文件");
        attachmentBar.add(attachmentLabel, BorderLayout.CENTER);
        attachmentBar.add(clearAttachmentBtn, BorderLayout.EAST);
        attachmentBar.setVisible(false);

        JPanel topHeaderGroup = new JPanel(new BorderLayout(0, 4));
        topHeaderGroup.add(contextHeaderPanel, BorderLayout.NORTH);
        topHeaderGroup.add(attachmentBar, BorderLayout.SOUTH);

        JPanel topPanel = new JPanel(new BorderLayout(6, 6));
        topPanel.add(topHeaderGroup, BorderLayout.NORTH);

        JScrollPane promptScroll = new JScrollPane(promptInput);
        promptScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        topPanel.add(promptScroll, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        btnPanel.add(generateBtn);
        btnPanel.add(applyBtn);
        btnPanel.add(newTopicBtn);

        // 视图 (Diagram) 生成模式选择条：支持声明式视图 / 不生成视图随时切换
        viewModeBox.setSelectedItem(settingsManager.getViewMode());
        viewModeBox.setToolTipText("选择是否随模型一并生成 CATIA Magic 2026R2 声明式视图 (View / Diagram)");
        JPanel viewModePanel = new JPanel(new BorderLayout(6, 0));
        viewModePanel.add(new JLabel("视图(Diagram)模式:"), BorderLayout.WEST);
        viewModePanel.add(viewModeBox, BorderLayout.CENTER);

        JPanel southActionsPanel = new JPanel(new BorderLayout(0, 6));
        southActionsPanel.add(viewModePanel, BorderLayout.NORTH);
        southActionsPanel.add(btnPanel, BorderLayout.SOUTH);
        topPanel.add(southActionsPanel, BorderLayout.SOUTH);

        add(topPanel, BorderLayout.NORTH);

        // 中间区域：话题 TabbedPane
        topicTabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(topicTabbedPane, BorderLayout.CENTER);

        refreshContextLabel();
        createNewTopicTab(); // 默认初始化第一个话题 Tab

        viewModeBox.addActionListener(e -> {
            Object sel = viewModeBox.getSelectedItem();
            if (sel != null) {
                settingsManager.setViewMode(sel.toString());
            }
        });
        importFileBtn.addActionListener(e -> handleImportExternalFile());
        clearAttachmentBtn.addActionListener(e -> clearAttachedExternalFile());
        syncBtn.addActionListener(e -> syncTargetNamespaceFromSelection());
        settingsBtn.addActionListener(e -> settingsManager.openSettingsDialog(this, () -> {
            enforceHistoryLimit();
            refreshContextLabel();
        }));
        generateBtn.addActionListener(e -> triggerGenerationWithSelfHealing());
        applyBtn.addActionListener(e -> applySelectedSysmlToModel());
        newTopicBtn.addActionListener(e -> createNewTopicTab());
    }

    private TopicTabPanel createNewTopicTab() {
        topicCounter++;
        String title = "话题 #" + topicCounter;
        TopicTabPanel tab = new TopicTabPanel(this );
        topicTabs.add(tab);
        topicTabbedPane.addTab(title, tab);
        topicTabbedPane.setSelectedComponent(tab);
        enforceHistoryLimit();
        return tab;
    }

    private TopicTabPanel getCurrentTopicTab() {
        Component selected = topicTabbedPane.getSelectedComponent();
        if (selected instanceof TopicTabPanel) {
            return (TopicTabPanel) selected;
        }
        return createNewTopicTab();
    }

    private void refreshContextLabel() {
        String kbPath = settingsManager.getKbDir();
        String kbStatusHtml;
        if (!kbPath.isEmpty() && new File(kbPath).isDirectory()) {
            File f = new File(kbPath);
            kbStatusHtml = " <font color='#008800'>[📚 KB: " + escapeHtml(f.getName()) + "]</font>";
        } else {
            kbStatusHtml = " <font color='gray'>[📚 KB: 内置规范]</font>";
        }

        if (targetNamespaceName.isEmpty()) {
            contextLabel.setText("<html>当前上下文：<font color='gray'>未选择 Namespace</font>" + kbStatusHtml + "</html>");
        } else {
            contextLabel.setText("<html>当前上下文：<b>" + escapeHtml(targetNamespaceName) + "</b> "
                    + "<font color='gray'>(" + currentContextText.length() + " 字符, " + existingSymbols.size() + " 符号)</font>"
                    + kbStatusHtml + "</html>");
        }
    }

    // -------------------------------------------------------------
    // 第 1 步：主动同步选中节点 + 上下文与可用符号提取
    // -------------------------------------------------------------

    /**
     * 将任意模型树节点对象解析为可承载 Textual Editor 的目标 Package（若无外层 Package 则回退到最顶层 Namespace）。
     * 避免在 KerML 元模型中将 PartDefinition / PartUsage / Requirement 等子元素误当作目标 Namespace。
     */
    @CheckForNull
    public static Namespace resolveEnclosingPackageOrRoot(@CheckForNull Object userObject) {
        if (userObject instanceof Package) {
            return (Namespace) userObject;
        }
        if (userObject instanceof Element) {
            Element el = (Element) userObject;
            Element ownerPkg = Elements.findOwner(el, e -> e instanceof Package);
            if (ownerPkg instanceof Namespace) {
                return (Namespace) ownerPkg;
            }
            // 若直接位于无名根 Namespace 下，向上追溯至最顶层 Namespace
            Namespace topNs = (el instanceof Namespace) ? (Namespace) el : null;
            Element cursor = el.getOwner();
            while (cursor != null) {
                if (cursor instanceof Package) {
                    return (Namespace) cursor;
                }
                if (cursor instanceof Namespace) {
                    topNs = (Namespace) cursor;
                }
                cursor = cursor.getOwner();
            }
            return topNs;
        }
        return null;
    }

    /**
     * 检查目标 Namespace 是否仍然存活于当前 Project（防止 Textual Editor 同步/保存后持有落入 FreeObjectStore 的失效引用）
     */
    private static boolean isNamespaceAlive(@CheckForNull Namespace ns, @CheckForNull Project project) {
        if (ns == null || project == null) return false;
        try {
            if (ns.eIsProxy()) return false;
            if (ns.eResource() == null) return false;
            Project ownerProject = Project.getProject(ns);
            return ownerProject == project;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 确保 this.targetNamespace 为当前 Project 下的存活有效对象；
     * 若因保存/同步已游离失效（FreeObjectStore），则自动按包名从 Containment 树重新定位最新对象。
     */
    @CheckForNull
    private Namespace ensureLiveTargetNamespace(Project project) {
        if (isNamespaceAlive(this.targetNamespace, project)) {
            return this.targetNamespace;
        }

        try {
            Browser browser = Application.getInstance().getMainFrame().getBrowser();
            if (browser == null) return null;
            ContainmentTree tree = browser.getContainmentTree();
            if (tree == null || tree.getRootNode() == null) return null;

            String expectedName = this.targetNamespaceName;
            Namespace firstLivePkg = null;
            Namespace firstLiveRootNs = null;

            Queue<Node> queue = new ArrayDeque<>();
            Queue<Integer> depths = new ArrayDeque<>();
            queue.add(tree.getRootNode());
            depths.add(0);

            while (!queue.isEmpty()) {
                Node node = queue.poll();
                int depth = depths.poll();
                if (node == null) continue;

                Object obj = node.getUserObject();
                if (obj instanceof Namespace && isNamespaceAlive((Namespace) obj, project)) {
                    Namespace ns = (Namespace) obj;
                    if (ns instanceof Package) {
                        if (firstLivePkg == null) firstLivePkg = ns;
                        if (expectedName != null && !expectedName.isBlank() && expectedName.equals(ns.getName())) {
                            setTargetNamespace(ns);
                            return this.targetNamespace;
                        }
                    } else if (firstLiveRootNs == null) {
                        firstLiveRootNs = ns;
                    }
                }

                if (depth < 4) {
                    int count = node.getChildCount();
                    for (int i = 0; i < count; i++) {
                        Object child = node.getChildAt(i);
                        if (child instanceof Node) {
                            queue.add((Node) child);
                            depths.add(depth + 1);
                        }
                    }
                }
            }

            Namespace fallback = firstLivePkg != null ? firstLivePkg : firstLiveRootNs;
            if (fallback != null) {
                setTargetNamespace(fallback);
                return this.targetNamespace;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 将包内代码按当前目标包名包装为与 Textual Editor 完全一致的完整文本格式
     */
    private String wrapForTargetPackage(String bodyText) {
        if (!"RootNamespace".equals(this.targetNamespaceName) && !this.targetNamespaceName.isBlank()) {
            String pkgIdentifier = this.targetNamespaceName.matches("[a-zA-Z_][a-zA-Z0-9_]*")
                    ? this.targetNamespaceName
                    : "'" + this.targetNamespaceName.replace("'", "\\'") + "'";
            return "package " + pkgIdentifier + " {\n" + bodyText + "\n}";
        }
        return bodyText;
    }

    public void syncTargetNamespaceFromSelection() {
        try {
            Browser browser = Application.getInstance().getMainFrame().getBrowser();
            if (browser == null) return;
            BrowserTabTree activeTree = browser.getActiveTree();
            if (activeTree == null) return;

            Node[] nodes = activeTree.getSelectedNodes();
            if (nodes == null || nodes.length == 0) return;

            Node selectedNode = nodes[0];
            Namespace resolved = resolveEnclosingPackageOrRoot(selectedNode.getUserObject());
            if (resolved != null) {
                setTargetNamespace(resolved);
            }
        } catch (Exception ignored) {
        }
    }

    public void setTargetNamespace(@CheckForNull Namespace namespace) {
        if (namespace == null) return;
        Namespace resolved = resolveEnclosingPackageOrRoot(namespace);
        this.targetNamespace = resolved != null ? resolved : namespace;

        String rawName = this.targetNamespace.getName();
        if (rawName == null || rawName.isBlank()) {
            this.targetNamespaceName = "RootNamespace";
        } else {
            this.targetNamespaceName = rawName.replaceAll("[\\r\\n]", " ").trim();
        }

        try {
            this.currentContextText = SysMLTextualNotationUtils.exportTextual(this.targetNamespace);
        } catch (Exception ex) {
            this.currentContextText = "";
        }
        if (this.currentContextText == null) this.currentContextText = "";

        existingSymbols.clear();
        try {
            if (this.targetNamespace.getOwnedElement() != null) {
                for (Element el : this.targetNamespace.getOwnedElement()) {
                    if (el.getName() != null && !el.getName().isBlank()) {
                        existingSymbols.add(el.eClass().getName() + " " + el.getName());
                    }
                }
            }
        } catch (Exception ignored) {}

        SwingUtilities.invokeLater(this::refreshContextLabel);
    }

    // -------------------------------------------------------------
    // 第 2 步：在当前话题 Tab 内进行多轮生成 + 自愈校验
    // -------------------------------------------------------------

    private void triggerGenerationWithSelfHealing() {
        String userPrompt = promptInput.getText().trim();
        if (userPrompt.isEmpty()) return;

        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先在 CATIA Magic 中打开 SysML v2 项目。");
            return;
        }

        syncTargetNamespaceFromSelection();
        ensureLiveTargetNamespace(project);

        TopicTabPanel activeTab = getCurrentTopicTab();
        List<GenerationRoundPanel> priorRounds = activeTab.getCompletedRoundsSnapshot();

        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);
        newTopicBtn.setEnabled(false);
        importFileBtn.setEnabled(false);

        final String selectedViewMode = viewModeBox.getSelectedItem() != null
                ? viewModeBox.getSelectedItem().toString()
                : AiSettingsManager.VIEW_MODE_DECLARATIVE;
        final ExternalSysmlFileReader.ReadResult roundAttachment = this.attachedExternalFile;
        if (roundAttachment != null) {
            clearAttachedExternalFile();
        }

        GenerationRoundPanel currentRound = activeTab.addNewRound(
                roundAttachment != null ? ("[附:" + roundAttachment.fileName + "] " + userPrompt) : userPrompt
        );

        CompletableFuture.runAsync(() -> {
            try {
                String targetPkg = this.targetNamespaceName.isEmpty() ? "RootNamespace" : this.targetNamespaceName;
                String kbPath = settingsManager.getKbDir();
                int kbCharBudget = settingsManager.getKbCharBudget();

                // 1. 基于本话题已读知识库集合，只增量检索本轮尚未读过的新文件（开启视图模式时自动补充视图相关检索词）
                Set<String> alreadyLearnedKb = activeTab.getLearnedKbFilesSnapshot();
                List<String> newlyLoadedKbFiles = new ArrayList<>();
                String kbQueryPrompt = AiSettingsManager.VIEW_MODE_NONE.equals(selectedViewMode)
                        ? userPrompt
                        : (userPrompt + " view diagram render expose standardviewdefinitions");
                String incrementalKb = groundingEngine.assembleIncrementalKnowledge(
                        kbPath, kbQueryPrompt, alreadyLearnedKb, kbCharBudget, newlyLoadedKbFiles
                );

                // 2. 话题内固定 System Prompt，确保前序消息前缀一字不变（最大化命中 DeepSeek Context Caching）
                String defaultSystemPrompt = "你是 CATIA Magic 2026R2 的 SysML v2 资深系统架构师。\n"
                        + "【严格封闭知识原则 (Strict Grounding)】：\n"
                        + "1. 你的思考与生成必须【完全限定】在本次会话已提供的【本地知识库参考资料】与【当前项目已有模型】之内，严禁超纲臆造不存在的语法或未解析类型。\n"
                        + "2. 【必须包含关系建模】：参考知识库范例，严禁只输出孤立部件，必须产出完整的系统拓扑网络：\n"
                        + "   - 必须通过 port 与 connect 建立子部件之间的端口拓扑连接（如 connect p1.out to p2.in;）；\n"
                        + "   - 必须通过 satisfy 语句建立需求对具体部件的追溯实现；\n"
                        + "3. 语法约束：\n"
                        + "   - 顶层由宿主工具提供，严禁输出 package 声明头和最外层大括号，直接输出包内元素定义；\n"
                        + "   - 必须在顶部显式声明引入标量库：private import ScalarValues::*;\n"
                        + "   - 标量属性（attribute）严格限制使用 ScalarValues 中的基础类型（Real, Integer, Boolean, String）；\n"
                        + "   - 当在 part usage 中引用某个 part def 时，已自动继承所有属性，严禁在其大括号内重复声明已有属性；\n"
                        + "   - 状态机（state）的初始入口迁移必须写作 entry; then <初始状态>;（entry 后必须有分号），严禁省略分号写作 entry then <初始状态>;；\n"
                        + "   - 如果存在前几轮对话历史，请基于前几轮已学习的知识库规范与已生成的 SysML v2 代码进行增量补充或修改，并输出本轮完整可编译的包内代码；\n"
                        + "   - 严禁输出任何中文说明文字或 ```sysml 标记。";
                String systemPrompt = activeTab.getOrInitSystemPrompt(defaultSystemPrompt);

                List<String[]> messages = new ArrayList<>();
                messages.add(new String[]{"system", systemPrompt});

                // 3. 原样回放本话题前序已完成轮次，绝不修改历史消息，保护前缀缓存
                for (GenerationRoundPanel r : priorRounds) {
                    String histUserMsg = r.getSentUserMessage();
                    if (histUserMsg.isEmpty()) {
                        histUserMsg = "【第 " + r.getRoundNumber() + " 轮架构建模需求】：\n" + r.getUserPrompt();
                    }
                    messages.add(new String[]{"user", histUserMsg});
                    messages.add(new String[]{"assistant", r.getCode()});
                }

                // 4. 构造本轮增量 user 消息（仅附带本轮新增知识库 + 变更后的模型上下文 + 本轮需求）
                String contextSignature = targetPkg + "#" + currentContextText.hashCode() + "#" + existingSymbols.hashCode();
                boolean includeModelContext = priorRounds.isEmpty() || activeTab.hasContextChanged(contextSignature);

                StringBuilder currentUserMsgBuilder = new StringBuilder();
                if (!incrementalKb.isEmpty()) {
                    currentUserMsgBuilder.append(incrementalKb).append("\n");
                }
                if (includeModelContext) {
                    if (!existingSymbols.isEmpty()) {
                        currentUserMsgBuilder.append("【当前包(").append(targetPkg).append(")已存在的元素与类型】：\n")
                                .append(String.join(", ", existingSymbols)).append("\n\n");
                    }
                    if (!currentContextText.isEmpty()) {
                        currentUserMsgBuilder.append("【当前包(").append(targetPkg).append(")已有 SysML v2 代码】：\n")
                                .append(currentContextText).append("\n\n");
                    }
                }
                if (roundAttachment != null) {
                    currentUserMsgBuilder.append("【外部参考文件内容 (")
                            .append(roundAttachment.fileName)
                            .append(" / ")
                            .append(roundAttachment.fileType)
                            .append(")】：\n")
                            .append(roundAttachment.rawText)
                            .append("\n\n");
                }
                if (priorRounds.isEmpty()) {
                    currentUserMsgBuilder.append("【第 1 轮架构建模需求】：\n").append(userPrompt);
                } else {
                    currentUserMsgBuilder.append("【第 ").append(currentRound.getRoundNumber())
                            .append(" 轮增量/修改需求】：\n").append(userPrompt);
                }

                String viewInstruction = buildViewModeInstruction(selectedViewMode);
                if (!viewInstruction.isEmpty()) {
                    currentUserMsgBuilder.append("\n\n").append(viewInstruction);
                }

                String currentUserMessage = currentUserMsgBuilder.toString();
                currentRound.setSentUserMessage(currentUserMessage);
                messages.add(new String[]{"user", currentUserMessage});

                // 预览阶段先写入本轮调试信息
                List<String> previewTotalLearned = new ArrayList<>(alreadyLearnedKb);
                for (String f : newlyLoadedKbFiles) {
                    if (!previewTotalLearned.contains(f)) previewTotalLearned.add(f);
                }
                currentRound.setDebugInfo(userPrompt, targetPkg, systemPrompt, priorRounds.size(),
                        newlyLoadedKbFiles, previewTotalLearned, null);

                String apiUrl = settingsManager.getApiUrl();
                String apiKey = settingsManager.getApiKey();
                String modelName = settingsManager.getModelName();

                LlmClient.ChatResult chatResult = llmClient.chatWithUsage(apiUrl, apiKey, modelName, messages);
                String candidateSysml = chatResult.content;
                String lastError = null;

                // 请求成功返回后，正式记录本轮已学习的知识库文件与上下文签名
                activeTab.recordLearnedKbFiles(newlyLoadedKbFiles);
                if (includeModelContext) {
                    activeTab.updateContextSignature(contextSignature);
                }

                List<String> allNewlyLoadedThisRound = new ArrayList<>(newlyLoadedKbFiles);

                for (int attempt = 0; attempt <= MAX_SELF_HEALING_RETRIES; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);
                    final int step = attempt + 1;

                    SwingUtilities.invokeLater(() -> {
                        currentRound.updateContent("// 正在通过 CATIA Magic 编译器预检语法 (轮次 " + step + ")...\n\n" + toValidate);
                        activeTab.refreshLayout();
                    });

                    lastError = dryRunValidate(project, wrapForTargetPackage(toValidate));

                    if (lastError == null) {
                        final String finalCode = toValidate;
                        final LlmClient.ChatResult finalUsage = chatResult;
                        final List<String> finalTotalLearned = activeTab.getLearnedKbFilesListSnapshot();
                        SwingUtilities.invokeLater(() -> {
                            currentRound.setDebugInfo(userPrompt, targetPkg, systemPrompt, priorRounds.size(),
                                    allNewlyLoadedThisRound, finalTotalLearned, finalUsage);
                            currentRound.markSuccess(finalCode);
                            activeTab.selectOnlyThisRoundForApply(currentRound);
                            activeTab.refreshLayout();
                            enableActionButtons();
                        });
                        return;
                    }

                    if (attempt < MAX_SELF_HEALING_RETRIES) {
                        final String err = lastError;
                        SwingUtilities.invokeLater(() -> {
                            currentRound.updateContent("// ⚠️ 发现语法错误: " + err + "\n// 正在自动触发 AI 自愈修复 (第 " + step + " 次)...");
                            activeTab.refreshLayout();
                        });

                        // 自愈阶段结合报错定向补读未读知识库，并保留原 messages 前缀最大化命中缓存
                        Set<String> learnedSoFar = new LinkedHashSet<>(activeTab.getLearnedKbFilesSnapshot());
                        List<String> healingKbFiles = new ArrayList<>();
                        String healingSupplement = groundingEngine.assembleHealingSupplement(
                                kbPath, lastError, learnedSoFar, SysmlGroundingEngine.DEFAULT_HEALING_CHAR_BUDGET, healingKbFiles
                        );

                        chatResult = llmClient.healWithHistory(
                                apiUrl, apiKey, modelName, messages, toValidate, lastError, healingSupplement
                        );
                        candidateSysml = chatResult.content;

                        // 自愈补读的文件仅作用于本次修复（未写入固化历史前缀），不计入话题持久化已读集合，避免后续轮次误判已学
                        if (!healingKbFiles.isEmpty()) {
                            for (String hf : healingKbFiles) {
                                allNewlyLoadedThisRound.add(hf + " (自愈补读)");
                            }
                        }
                    }
                }

                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                final LlmClient.ChatResult finalUsage = chatResult;
                final List<String> finalTotalLearned = activeTab.getLearnedKbFilesListSnapshot();
                SwingUtilities.invokeLater(() -> {
                    currentRound.setDebugInfo(userPrompt, targetPkg, systemPrompt, priorRounds.size(),
                            allNewlyLoadedThisRound, finalTotalLearned, finalUsage);
                    currentRound.markFailed(finalFailedCode, finalErrorMsg);
                    activeTab.refreshLayout();
                    enableActionButtons();
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    currentRound.markFailed("// 调用过程异常：" + ex.getMessage(), ex.getMessage());
                    activeTab.refreshLayout();
                    enableActionButtons();
                });
            }
        });
    }

    /**
     * 按用户选择的视图模式生成对应的 CATIA Magic 2026R2 视图输出指令（放在当前轮 user 消息末尾，不破坏前序前缀缓存）
     */
    private static String buildViewModeInstruction(String viewMode) {
        if (AiSettingsManager.VIEW_MODE_NONE.equals(viewMode)) {
            return "【本轮视图(Diagram)要求】：本轮仅输出模型元素定义，严禁生成任何 view（视图/图表）块。";
        }
        // 默认：轻量声明式视图（使用达索内置过滤视图 DS_Views::SymbolicViewsByExpression，自动过滤标准库继承特征与 doc 注释）
        return "【本轮视图(Diagram)要求 - 轻量声明式视图】：\n"
                + "请在包内末尾为本次建模内容配套生成 1~2 个简洁的 CATIA Magic 2026R2 过滤视图（view），必须使用 `DS_Views::SymbolicViewsByExpression` 中的视图定义（严禁使用未过滤的 `StandardViewDefinitions::gv`，否则会把标准库继承的 `doc` 和 `Occurrence/Part` 底层特征全部铺满画布）：\n"
                + "1. 部件与端口互联视图（首选）：\n"
                + "   view 'System Overview' : DS_Views::SymbolicViewsByExpression::'Parts&PortsNestedView' {\n"
                + "       expose <顶层part实例名>;\n"
                + "       expose <顶层part实例名>::*;\n"
                + "   }\n"
                + "2. 部件分解树视图：`DS_Views::SymbolicViewsByExpression::PartsTreeView`；\n"
                + "3. 状态机视图：`DS_Views::SymbolicViewsByExpression::StatesNestedView`（仅 `expose <顶层元素>::<状态机名>::**;`）；\n"
                + "4. 动作流视图：`DS_Views::SymbolicViewsByExpression::ActionsNestedView`；\n"
                + "5. 需求树视图：`DS_Views::SymbolicViewsByExpression::RequirementsTreeView`；\n"
                + "6. 【严格约束】：\n"
                + "   - 每个 `view` 最多只写 1~2 行 `expose`（仅暴露顶层主系统或主状态机），严禁逐个枚举子部件/端口/属性；\n"
                + "   - 严禁生成 `DiagramInterchange`、`NodeView`、`EdgeView` 或 `x/y/width/height` 坐标属性；\n"
                + "   - `expose` 只能引用当前包内已真实声明的元素名，严禁引用外层 package 自身名称或不存在的路径。";
    }

    // -------------------------------------------------------------
    // 外部 PDF / 文本文件导入（支持直接提取预检写回 & 作为 AI 参考附件）
    // -------------------------------------------------------------

    private void handleImportExternalFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择包含 SysML v2 脚本的 PDF 或文本文件");
        if (lastImportDir != null && lastImportDir.isDirectory()) {
            chooser.setCurrentDirectory(lastImportDir);
        }
        FileNameExtensionFilter filter = new FileNameExtensionFilter(
                "SysML v2 / 文本 / PDF (*.sysml, *.txt, *.md, *.pdf)",
                "sysml", "txt", "md", "pdf"
        );
        chooser.setFileFilter(filter);

        int ret = chooser.showOpenDialog(this);
        if (ret != JFileChooser.APPROVE_OPTION) return;

        File selectedFile = chooser.getSelectedFile();
        if (selectedFile == null) return;
        lastImportDir = selectedFile.getParentFile();

        ExternalSysmlFileReader.ReadResult readResult;
        try {
            readResult = ExternalSysmlFileReader.readFile(selectedFile);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "读取文件失败：" + ex.getMessage(),
                    "导入失败", JOptionPane.ERROR_MESSAGE);
            return;
        }

        String preview = readResult.extractedSysml;
        if (preview.length() > 600) {
            preview = preview.substring(0, 600) + "\n... (共 " + readResult.extractedSysml.length() + " 字符)";
        }

        JTextArea previewArea = new JTextArea(preview, 12, 52);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);

        JPanel msgPanel = new JPanel(new BorderLayout(6, 6));
        msgPanel.add(new JLabel("<html>已读取 <b>" + escapeHtml(readResult.fileName) + "</b> ("
                + readResult.fileType + "，原文 " + readResult.rawText.length()
                + " 字符，提取脚本 " + readResult.extractedSysml.length() + " 字符)。请选择使用方式：</html>"),
                BorderLayout.NORTH);
        msgPanel.add(new JScrollPane(previewArea), BorderLayout.CENTER);

        Object[] options = {"直接提取并预检写回", "作为参考附件喂给 AI", "取消"};
        int choice = JOptionPane.showOptionDialog(
                this,
                msgPanel,
                "外部文件导入方式",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                options,
                options[0]
        );

        if (choice == 0) {
            importExternalSysmlDirectly(readResult);
        } else if (choice == 1) {
            attachExternalFileForAi(readResult);
        }
    }

    private void attachExternalFileForAi(ExternalSysmlFileReader.ReadResult result) {
        this.attachedExternalFile = result;
        attachmentLabel.setText("<html>📎 已附加参考文件：<b>" + escapeHtml(result.fileName)
                + "</b> <font color='#555555'>(" + result.fileType + ", " + result.rawText.length() + " 字符)</font></html>");
        attachmentBar.setVisible(true);
        revalidate();
        repaint();
    }

    private void clearAttachedExternalFile() {
        this.attachedExternalFile = null;
        attachmentLabel.setText("");
        attachmentBar.setVisible(false);
        revalidate();
        repaint();
    }

    /**
     * 模式 1：直接将外部文件提取的 SysML v2 脚本作为新轮次载入面板，执行编译器预检；
     * 若存在语法错误且已配置 API Key，则自动触发 AI 自愈修复，通过后可直接一键写回 Textual Editor。
     */
    private void importExternalSysmlDirectly(ExternalSysmlFileReader.ReadResult readResult) {
        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先在 CATIA Magic 中打开 SysML v2 项目。");
            return;
        }

        syncTargetNamespaceFromSelection();
        ensureLiveTargetNamespace(project);

        TopicTabPanel activeTab = getCurrentTopicTab();
        String roundTitlePrompt = "[外部导入] " + readResult.fileName + " (" + readResult.fileType + ")";
        GenerationRoundPanel currentRound = activeTab.addNewRound(roundTitlePrompt);

        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);
        newTopicBtn.setEnabled(false);
        importFileBtn.setEnabled(false);

        CompletableFuture.runAsync(() -> {
            try {
                String targetPkg = this.targetNamespaceName.isEmpty() ? "RootNamespace" : this.targetNamespaceName;
                String candidateSysml = sanitizeSysMLText(readResult.extractedSysml);
                currentRound.setSentUserMessage("【外部导入的 SysML v2 脚本 (" + readResult.fileName + ")】：\n" + candidateSysml);

                String apiUrl = settingsManager.getApiUrl();
                String apiKey = settingsManager.getApiKey();
                String modelName = settingsManager.getModelName();
                String kbPath = settingsManager.getKbDir();

                String lastError = null;
                LlmClient.ChatResult healUsage = null;
                List<String> healingKbFilesTotal = new ArrayList<>();

                int maxAttempts = (apiKey != null && !apiKey.isBlank()) ? MAX_SELF_HEALING_RETRIES : 0;

                for (int attempt = 0; attempt <= maxAttempts; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);
                    final int step = attempt + 1;

                    SwingUtilities.invokeLater(() -> {
                        currentRound.updateContent("// 正在对外部脚本执行 CATIA Magic 编译器预检 (轮次 " + step + ")...\n\n" + toValidate);
                        activeTab.refreshLayout();
                    });

                    lastError = dryRunValidate(project, wrapForTargetPackage(toValidate));
                    if (lastError == null) {
                        final String finalCode = toValidate;
                        final LlmClient.ChatResult finalUsage = healUsage;
                        final List<String> finalTotalLearned = activeTab.getLearnedKbFilesListSnapshot();
                        SwingUtilities.invokeLater(() -> {
                            currentRound.setDebugInfo(roundTitlePrompt, targetPkg, "(外部文件直接导入预检)", 0,
                                    healingKbFilesTotal, finalTotalLearned, finalUsage);
                            currentRound.markSuccess(finalCode);
                            activeTab.selectOnlyThisRoundForApply(currentRound);
                            activeTab.refreshLayout();
                            enableActionButtons();
                        });
                        return;
                    }

                    if (attempt < maxAttempts) {
                        final String err = lastError;
                        SwingUtilities.invokeLater(() -> {
                            currentRound.updateContent("// ⚠️ 外部脚本存在语法错误: " + err + "\n// 正在自动触发 AI 自愈修复 (第 " + step + " 次)...");
                            activeTab.refreshLayout();
                        });

                        Set<String> learnedSoFar = new LinkedHashSet<>(activeTab.getLearnedKbFilesSnapshot());
                        List<String> stepKbFiles = new ArrayList<>();
                        String healingSupplement = groundingEngine.assembleHealingSupplement(
                                kbPath, lastError, learnedSoFar, SysmlGroundingEngine.DEFAULT_HEALING_CHAR_BUDGET, stepKbFiles
                        );

                        List<String[]> baseMsgs = new ArrayList<>();
                        baseMsgs.add(new String[]{"system", "你是 CATIA Magic 2026R2 的 SysML v2 编译器自愈专家。请修复外部导入的 SysML v2 脚本中的语法或引用错误，严禁输出 package 外层声明头和中文解释，仅输出修复后的完整纯 SysML v2 包内代码。"});
                        baseMsgs.add(new String[]{"user", "请校验并修复以下外部导入的 SysML v2 脚本：\n" + toValidate});

                        healUsage = llmClient.healWithHistory(
                                apiUrl, apiKey, modelName, baseMsgs, toValidate, lastError, healingSupplement
                        );
                        candidateSysml = healUsage.content;
                        for (String hf : stepKbFiles) {
                            healingKbFilesTotal.add(hf + " (自愈补读)");
                        }
                    }
                }

                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                final LlmClient.ChatResult finalUsage = healUsage;
                final List<String> finalTotalLearned = activeTab.getLearnedKbFilesListSnapshot();
                SwingUtilities.invokeLater(() -> {
                    currentRound.setDebugInfo(roundTitlePrompt, targetPkg, "(外部文件直接导入预检)", 0,
                            healingKbFilesTotal, finalTotalLearned, finalUsage);
                    currentRound.markFailed(finalFailedCode, finalErrorMsg);
                    activeTab.refreshLayout();
                    enableActionButtons();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    currentRound.markFailed("// 外部导入校验异常：" + ex.getMessage(), ex.getMessage());
                    activeTab.refreshLayout();
                    enableActionButtons();
                });
            }
        });
    }

    private void enableActionButtons() {
        generateBtn.setEnabled(true);
        applyBtn.setEnabled(true);
        newTopicBtn.setEnabled(true);
        importFileBtn.setEnabled(true);
    }

    private void enforceHistoryLimit() {
        int max = settingsManager.getMaxHistoryLimit();
        if (max <= 0) return;

        while (topicTabs.size() > max && topicTabs.size() > 1) {
            TopicTabPanel oldest = topicTabs.remove(0);
            topicTabbedPane.remove(oldest);
        }
    }

    private String dryRunValidate(Project project, String sysmlText) {
        SessionManager sm = SessionManager.getInstance();
        try {
            sm.createSession(project, "SysMLv2_Validation_DryRun");
            try {
                SysMLTextualNotationUtils.importTextual(project, sysmlText);
                return null;
            } finally {
                if (sm.isSessionCreated(project)) {
                    sm.cancelSession(project);
                }
            }
        } catch (Throwable ex) {
            return ex.getMessage() != null ? ex.getMessage() : ex.toString();
        }
    }

    // -------------------------------------------------------------
    // 方式 B：打开并更新目标包的 Textual Editor 内容（增量覆盖）
    // -------------------------------------------------------------

    private void applySelectedSysmlToModel() {
        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先打开 SysML v2 项目并生成代码。");
            return;
        }

        syncTargetNamespaceFromSelection();
        final Namespace targetNs = ensureLiveTargetNamespace(project);
        if (targetNs == null) {
            JOptionPane.showMessageDialog(this, "请先在模型树（Containment）中选中目标包或命名空间！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        TopicTabPanel activeTab = getCurrentTopicTab();
        List<String> selectedCodes = activeTab.getSelectedCodes();

        if (selectedCodes.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请在当前话题页中至少勾选一轮需要写回的文本！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        StringBuilder merged = new StringBuilder();
        for (String code : selectedCodes) {
            merged.append(code).append("\n\n");
        }

        final String bodyText = sanitizeSysMLText(merged.toString());
        final String fullEditorText = wrapForTargetPackage(bodyText);
        final String targetName = this.targetNamespaceName;

        try {
            // 1. 若目标包的 Textual Editor 已打开，直接写入，避免重复触发打开导致短暂未就绪
            String existingContent = SysMLTextualNotationUtils.getEditorContent(targetNs);
            if (existingContent != null) {
                SysMLTextualNotationUtils.setEditorContent(targetNs, fullEditorText);
                JOptionPane.showMessageDialog(this,
                        "已将勾选内容更新至 [" + targetName + "] 的 Textual Editor。\n"
                                + "请在编辑器中确认语法高亮无误后点击保存/应用以持久化到模型。");
                return;
            }

            // 2. 若尚未打开，则打开编辑器并异步轮询等待其挂载就绪（最多等待约 2.5 秒），就绪后自动写回
            SysMLTextualNotationUtils.openTextualEditor(targetNs);
            applyBtn.setEnabled(false);

            final int[] retries = {0};
            Timer waitTimer = new Timer(250, null);
            waitTimer.addActionListener(evt -> {
                retries[0]++;
                try {
                    String readyContent = SysMLTextualNotationUtils.getEditorContent(targetNs);
                    if (readyContent != null) {
                        waitTimer.stop();
                        applyBtn.setEnabled(true);
                        SysMLTextualNotationUtils.setEditorContent(targetNs, fullEditorText);
                        JOptionPane.showMessageDialog(AiModelingPanel.this,
                                "已将勾选内容更新至 [" + targetName + "] 的 Textual Editor。\n"
                                        + "请在编辑器中确认语法高亮无误后点击保存/应用以持久化到模型。");
                    } else if (retries[0] >= 10) {
                        waitTimer.stop();
                        applyBtn.setEnabled(true);
                        JOptionPane.showMessageDialog(AiModelingPanel.this,
                                "已为您打开 [" + targetName + "] 的 Textual Editor，但编辑器内容仍未就绪。\n"
                                        + "请待编辑器窗口完全显示后，再次点击“更新到 Textual Editor”。",
                                "请重试", JOptionPane.INFORMATION_MESSAGE);
                    }
                } catch (Exception ex) {
                    waitTimer.stop();
                    applyBtn.setEnabled(true);
                    Application.getInstance().getGUILog().showError("更新 Textual Editor 失败：" + ex.getMessage());
                }
            });
            waitTimer.setInitialDelay(200);
            waitTimer.start();
        } catch (Exception ex) {
            applyBtn.setEnabled(true);
            Application.getInstance().getGUILog().showError("更新 Textual Editor 失败：" + ex.getMessage());
        }
    }

    private String sanitizeSysMLText(String code) {
        String clean = LlmClient.stripMarkdownFences(code).trim();
        clean = clean.replaceAll("(?m)^\\s*//.*$", "").trim();
        // 自动修正 SysML v2 状态机常见语法漏分号错误：entry then <state>; -> entry; then <state>;
        clean = clean.replaceAll("(\\bentry)\\s+(then\\b)", "$1; $2");

        // 仅当整个文本被单个最外层 package { ... } 完整包裹时才剥离外层大括号，避免误拆多个并列子包
        if (clean.startsWith("package ")) {
            int firstBrace = clean.indexOf('{');
            if (firstBrace != -1) {
                int depth = 0;
                int matchingClose = -1;
                for (int i = firstBrace; i < clean.length(); i++) {
                    char c = clean.charAt(i);
                    if (c == '{') depth++;
                    else if (c == '}') {
                        depth--;
                        if (depth == 0) {
                            matchingClose = i;
                            break;
                        }
                    }
                }
                if (matchingClose == clean.length() - 1) {
                    clean = clean.substring(firstBrace + 1, matchingClose).trim();
                }
            }
        }
        return clean;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}