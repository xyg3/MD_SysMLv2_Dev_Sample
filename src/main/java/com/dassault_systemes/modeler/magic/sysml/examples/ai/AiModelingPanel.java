package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.Elements;
import com.dassault_systemes.modeler.kerml.model.kerml.Element;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.SessionManager;
import com.nomagic.magicdraw.ui.browser.Browser;
import com.nomagic.magicdraw.ui.browser.BrowserTabTree;
import com.nomagic.magicdraw.ui.browser.Node;

import javax.annotation.CheckForNull;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class AiModelingPanel extends JPanel {

    private static final int MAX_SELF_HEALING_RETRIES = 2; // 最大自愈重试次数

    // 独立服务与配置组件
    private final SysmlGroundingEngine groundingEngine = new SysmlGroundingEngine();
    private final LlmClient llmClient = new LlmClient();
    private final AiSettingsManager settingsManager = new AiSettingsManager();

    private final JLabel contextLabel = new JLabel("<html>当前上下文：<font color='gray'>未选择 Namespace</font></html>");
    private final JButton syncBtn = new JButton("🔄 同步选中包");
    private final JButton settingsBtn = new JButton("⚙ 设置");
    private final JTextArea promptInput = new JTextArea(3, 0);
    private final JButton generateBtn = new JButton("AI 生成并自愈校验");
    private final JButton applyBtn = new JButton("更新到 Textual Editor");
    private final JButton newTopicBtn = new JButton("+ 新建话题");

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
        syncBtn.setMargin(new Insets(2, 6, 2, 6));
        settingsBtn.setMargin(new Insets(2, 6, 2, 6));
        headerRightBtns.add(syncBtn);
        headerRightBtns.add(settingsBtn);
        contextHeaderPanel.add(headerRightBtns, BorderLayout.EAST);

        JPanel topPanel = new JPanel(new BorderLayout(6, 6));
        topPanel.add(contextHeaderPanel, BorderLayout.NORTH);

        JScrollPane promptScroll = new JScrollPane(promptInput);
        promptScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        topPanel.add(promptScroll, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        btnPanel.add(generateBtn);
        btnPanel.add(applyBtn);
        btnPanel.add(newTopicBtn);
        topPanel.add(btnPanel, BorderLayout.SOUTH);

        add(topPanel, BorderLayout.NORTH);

        // 中间区域：话题 TabbedPane
        topicTabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(topicTabbedPane, BorderLayout.CENTER);

        refreshContextLabel();
        createNewTopicTab(); // 默认初始化第一个话题 Tab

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
        TopicTabPanel tab = new TopicTabPanel(this, topicCounter);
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

    public void syncTargetNamespaceFromSelection() {
        try {
            Browser browser = Application.getInstance().getMainFrame().getBrowser();
            if (browser == null) return;
            BrowserTabTree activeTree = browser.getActiveTree();
            if (activeTree == null) return;

            Node[] nodes = activeTree.getSelectedNodes();
            if (nodes == null || nodes.length == 0) return;

            Node selectedNode = nodes[0];
            Object userObject = selectedNode.getUserObject();

            if (userObject instanceof Namespace) {
                setTargetNamespace((Namespace) userObject);
            } else if (userObject instanceof Element) {
                Element ownerNs = Elements.findOwner((Element) userObject, e -> e instanceof Namespace);
                if (ownerNs instanceof Namespace) {
                    setTargetNamespace((Namespace) ownerNs);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public void setTargetNamespace(@CheckForNull Namespace namespace) {
        if (namespace == null) return;
        this.targetNamespace = namespace;

        String rawName = namespace.getName();
        if (rawName == null || rawName.isBlank()) {
            this.targetNamespaceName = "RootNamespace";
        } else {
            this.targetNamespaceName = rawName.replaceAll("[\\r\\n]", " ").trim();
        }

        try {
            this.currentContextText = SysMLTextualNotationUtils.exportTextual(namespace);
        } catch (Exception ex) {
            this.currentContextText = "";
        }
        if (this.currentContextText == null) this.currentContextText = "";

        existingSymbols.clear();
        try {
            if (namespace.getOwnedElement() != null) {
                for (Element el : namespace.getOwnedElement()) {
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

        TopicTabPanel activeTab = getCurrentTopicTab();
        List<GenerationRoundPanel> priorRounds = activeTab.getCompletedRoundsSnapshot();

        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);
        newTopicBtn.setEnabled(false);

        GenerationRoundPanel currentRound = activeTab.addNewRound(userPrompt);

        CompletableFuture.runAsync(() -> {
            try {
                String targetPkg = this.targetNamespaceName.isEmpty() ? "RootNamespace" : this.targetNamespaceName;
                String kbPath = settingsManager.getKbDir();

                List<String> loadedKbFiles = new ArrayList<>();
                String groundingKnowledge = groundingEngine.assembleGroundingKnowledge(kbPath, userPrompt, loadedKbFiles);

                String systemPrompt = "你是 CATIA Magic 2026R2 的 SysML v2 资深系统架构师。\n"
                        + "【严格封闭知识原则 (Strict Grounding)】：\n"
                        + "1. 你的思考与生成必须【完全限定】在下面提供的【本地知识库参考资料】与【当前项目已有模型】之内，严禁超纲臆造不存在的语法或未解析类型。\n"
                        + "2. 【必须包含关系建模】：参考知识库范例，严禁只输出孤立部件，必须产出完整的系统拓扑网络：\n"
                        + "   - 必须通过 port 与 connect 建立子部件之间的端口拓扑连接（如 connect p1.out to p2.in;）；\n"
                        + "   - 必须通过 satisfy 语句建立需求对具体部件的追溯实现；\n"
                        + "3. 语法约束：\n"
                        + "   - 顶层由宿主工具提供，严禁输出 package 声明头和最外层大括号，直接输出包内元素定义；\n"
                        + "   - 必须在顶部显式声明引入标量库：private import ScalarValues::*;\n"
                        + "   - 标量属性（attribute）严格限制使用 ScalarValues 中的基础类型（Real, Integer, Boolean, String）；\n"
                        + "   - 当在 part usage 中引用某个 part def 时，已自动继承所有属性，严禁在其大括号内重复声明已有属性；\n"
                        + "   - 如果存在前几轮对话历史，请基于前几轮已生成的 SysML v2 代码进行增量补充或修改，并输出本轮完整可编译的包内代码；\n"
                        + "   - 严禁输出任何中文说明文字或 ```sysml 标记。";

                List<String[]> messages = new ArrayList<>();
                messages.add(new String[]{"system", systemPrompt});

                String baseContext = groundingKnowledge + "\n"
                        + (!existingSymbols.isEmpty() ? "【当前包已存在的元素与类型】：\n" + String.join(", ", existingSymbols) + "\n\n" : "")
                        + (!currentContextText.isEmpty() ? "【当前包已有 SysML v2 代码】：\n" + currentContextText + "\n\n" : "");

                if (priorRounds.isEmpty()) {
                    messages.add(new String[]{"user", baseContext + "【本次架构建模需求】：\n" + userPrompt});
                } else {
                    GenerationRoundPanel first = priorRounds.get(0);
                    messages.add(new String[]{"user", baseContext + "【第 1 轮架构建模需求】：\n" + first.getUserPrompt()});
                    messages.add(new String[]{"assistant", first.getCode()});

                    for (int i = 1; i < priorRounds.size(); i++) {
                        GenerationRoundPanel r = priorRounds.get(i);
                        messages.add(new String[]{"user", "【第 " + r.getRoundNumber() + " 轮架构建模需求】：\n" + r.getUserPrompt()});
                        messages.add(new String[]{"assistant", r.getCode()});
                    }

                    messages.add(new String[]{"user", "【第 " + currentRound.getRoundNumber() + " 轮增量/修改需求】：\n" + userPrompt});
                }

                currentRound.setDebugInfo(userPrompt, targetPkg, systemPrompt, priorRounds.size(), loadedKbFiles);

                String apiUrl = settingsManager.getApiUrl();
                String apiKey = settingsManager.getApiKey();
                String modelName = settingsManager.getModelName();

                String candidateSysml = llmClient.chat(apiUrl, apiKey, modelName, messages);
                String lastError = null;

                for (int attempt = 0; attempt <= MAX_SELF_HEALING_RETRIES; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);
                    final int step = attempt + 1;

                    SwingUtilities.invokeLater(() -> {
                        currentRound.updateContent("// 正在通过 CATIA Magic 编译器预检语法 (轮次 " + step + ")...\n\n" + toValidate);
                        activeTab.refreshLayout();
                    });

                    lastError = dryRunValidate(project, toValidate);

                    if (lastError == null) {
                        final String finalCode = toValidate;
                        SwingUtilities.invokeLater(() -> {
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
                        candidateSysml = llmClient.heal(apiUrl, apiKey, modelName, groundingKnowledge, toValidate, lastError);
                    }
                }

                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                SwingUtilities.invokeLater(() -> {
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

    private void enableActionButtons() {
        generateBtn.setEnabled(true);
        applyBtn.setEnabled(true);
        newTopicBtn.setEnabled(true);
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
        if (this.targetNamespace == null) {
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

        final String fullEditorText;
        if (!"RootNamespace".equals(this.targetNamespaceName) && !this.targetNamespaceName.isBlank()) {
            String pkgIdentifier = this.targetNamespaceName.matches("[a-zA-Z_][a-zA-Z0-9_]*")
                    ? this.targetNamespaceName
                    : "'" + this.targetNamespaceName.replace("'", "\\'") + "'";
            fullEditorText = "package " + pkgIdentifier + " {\n" + bodyText + "\n}";
        } else {
            fullEditorText = bodyText;
        }

        try {
            SysMLTextualNotationUtils.openTextualEditor(this.targetNamespace);

            String currentContent = SysMLTextualNotationUtils.getEditorContent(this.targetNamespace);
            if (currentContent == null) {
                JOptionPane.showMessageDialog(this,
                        "已为您打开 [" + this.targetNamespaceName + "] 的 Textual Editor，但编辑器内容尚未就绪。\n"
                                + "请待编辑器窗口显示后，再次点击“更新到 Textual Editor”。",
                        "请重试", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            SysMLTextualNotationUtils.setEditorContent(this.targetNamespace, fullEditorText);

            JOptionPane.showMessageDialog(this,
                    "已将勾选内容更新至 [" + this.targetNamespaceName + "] 的 Textual Editor。\n"
                            + "请在编辑器中确认语法高亮无误后点击保存/应用以持久化到模型。");
        } catch (Exception ex) {
            Application.getInstance().getGUILog().showError("更新 Textual Editor 失败：" + ex.getMessage());
        }
    }

    private String sanitizeSysMLText(String code) {
        String clean = LlmClient.stripMarkdownFences(code).trim();
        clean = clean.replaceAll("(?m)^\\s*//.*$", "").trim();

        if (clean.startsWith("package ")) {
            int firstBrace = clean.indexOf('{');
            int lastBrace = clean.lastIndexOf('}');
            if (firstBrace != -1 && lastBrace != -1 && lastBrace > firstBrace) {
                clean = clean.substring(firstBrace + 1, lastBrace).trim();
            }
        }
        return clean;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}