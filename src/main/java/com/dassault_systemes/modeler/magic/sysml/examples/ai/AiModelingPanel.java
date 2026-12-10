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
import java.awt.datatransfer.StringSelection;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;

public class AiModelingPanel extends JPanel {

    private static final String PREF_API_URL = "ai_llm_api_url";
    private static final String PREF_API_KEY = "ai_llm_api_key";
    private static final String PREF_MODEL_NAME = "ai_llm_model_name";
    private static final String PREF_MAX_HISTORY = "ai_llm_max_history";
    private static final String PREF_KB_DIR = "ai_llm_kb_dir";

    private static final int MAX_SELF_HEALING_RETRIES = 2; // 最大自愈重试次数

    private final Preferences prefs = Preferences.userNodeForPackage(AiModelingPanel.class);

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

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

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
        settingsBtn.addActionListener(e -> openSettingsDialog());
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
        String kbPath = prefs.get(PREF_KB_DIR, "");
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

        // 生成前先同步模型树当前选中的目标包
        syncTargetNamespaceFromSelection();

        TopicTabPanel activeTab = getCurrentTopicTab();
        // 先抓取本话题下此前已完成的历史轮次，作为多轮上下文
        List<GenerationRoundPanel> priorRounds = activeTab.getCompletedRoundsSnapshot();

        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);
        newTopicBtn.setEnabled(false);

        GenerationRoundPanel currentRound = activeTab.addNewRound(userPrompt);

        CompletableFuture.runAsync(() -> {
            try {
                String targetPkg = this.targetNamespaceName.isEmpty() ? "RootNamespace" : this.targetNamespaceName;
                String kbPath = prefs.get(PREF_KB_DIR, "");

                List<String> loadedKbFiles = new ArrayList<>();
                String groundingKnowledge = assembleGroundingKnowledge(kbPath, userPrompt, loadedKbFiles);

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

                // 组装多轮对话消息列表
                List<String[]> messages = new ArrayList<>();
                messages.add(new String[]{"system", systemPrompt});

                String baseContext = groundingKnowledge + "\n"
                        + (!existingSymbols.isEmpty() ? "【当前包已存在的元素与类型】：\n" + String.join(", ", existingSymbols) + "\n\n" : "")
                        + (!currentContextText.isEmpty() ? "【当前包已有 SysML v2 代码】：\n" + currentContextText + "\n\n" : "");

                if (priorRounds.isEmpty()) {
                    messages.add(new String[]{"user", baseContext + "【本次架构建模需求】：\n" + userPrompt});
                } else {
                    // 第 1 轮附带完整知识库与模型上下文
                    GenerationRoundPanel first = priorRounds.get(0);
                    messages.add(new String[]{"user", baseContext + "【第 1 轮架构建模需求】：\n" + first.getUserPrompt()});
                    messages.add(new String[]{"assistant", first.getCode()});

                    // 中间历史轮次
                    for (int i = 1; i < priorRounds.size(); i++) {
                        GenerationRoundPanel r = priorRounds.get(i);
                        messages.add(new String[]{"user", "【第 " + r.getRoundNumber() + " 轮架构建模需求】：\n" + r.getUserPrompt()});
                        messages.add(new String[]{"assistant", r.getCode()});
                    }

                    // 当前最新轮次
                    messages.add(new String[]{"user", "【第 " + currentRound.getRoundNumber() + " 轮增量/修改需求】：\n" + userPrompt});
                }

                currentRound.setDebugInfo(userPrompt, targetPkg, systemPrompt, priorRounds.size(), loadedKbFiles);

                // 发起首次生成
                String candidateSysml = doHttpRequest(messages);
                String lastError = null;

                // 闭环自愈验证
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
                        candidateSysml = callLlmSelfHealing(toValidate, lastError);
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
        int max = getMaxHistoryLimit();
        if (max <= 0) return;

        while (topicTabs.size() > max && topicTabs.size() > 1) {
            TopicTabPanel oldest = topicTabs.remove(0);
            topicTabbedPane.remove(oldest);
        }
    }

    private int getMaxHistoryLimit() {
        String val = prefs.get(PREF_MAX_HISTORY, "10");
        if ("全部保留".equals(val) || "0".equals(val)) return 0;
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return 10;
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

        // 更新前再次同步当前选中的目标包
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

        // 若目标为具名包，包裹外层 package 声明以完整替换 Textual Editor 内容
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
            // 1. 打开目标元素的 Textual Editor
            SysMLTextualNotationUtils.openTextualEditor(this.targetNamespace);

            // 2. 检查编辑器是否已激活就绪
            String currentContent = SysMLTextualNotationUtils.getEditorContent(this.targetNamespace);
            if (currentContent == null) {
                JOptionPane.showMessageDialog(this,
                        "已为您打开 [" + this.targetNamespaceName + "] 的 Textual Editor，但编辑器内容尚未就绪。\n"
                                + "请待编辑器窗口显示后，再次点击“更新到 Textual Editor”。",
                        "请重试", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            // 3. 覆盖更新编辑器内容（注：需在编辑器中保存/应用才会持久化到模型）
            SysMLTextualNotationUtils.setEditorContent(this.targetNamespace, fullEditorText);

            JOptionPane.showMessageDialog(this,
                    "已将勾选内容更新至 [" + this.targetNamespaceName + "] 的 Textual Editor。\n"
                            + "请在编辑器中确认语法高亮无误后点击保存/应用以持久化到模型。");
        } catch (Exception ex) {
            Application.getInstance().getGUILog().showError("更新 Textual Editor 失败：" + ex.getMessage());
        }
    }

    private String sanitizeSysMLText(String code) {
        String clean = stripMarkdownFences(code).trim();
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

    // -------------------------------------------------------------
    // 话题 Tab 面板：内部容纳多轮生成记录，外层统一滚动
    // -------------------------------------------------------------

    private static class TopicTabPanel extends JPanel {
        private final AiModelingPanel parent;
        private final int topicIndex;
        private final JPanel roundsContainer = new ScrollablePanel();
        private final JScrollPane outerScrollPane;
        private final List<GenerationRoundPanel> rounds = new ArrayList<>();
        private final JLabel emptyTipLabel = new JLabel("<html><center><font color='#888888'>当前话题暂无生成记录<br>在上方输入需求并点击“AI 生成并自愈校验”<br>同一话题内的多次生成将依次追加在此页，并自动继承前序代码上下文</font></center></html>");

        public TopicTabPanel(AiModelingPanel parent, int topicIndex) {
            this.parent = parent;
            this.topicIndex = topicIndex;
            setLayout(new BorderLayout());

            roundsContainer.setLayout(new BoxLayout(roundsContainer, BoxLayout.Y_AXIS));
            roundsContainer.setBackground(Color.WHITE);
            roundsContainer.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

            emptyTipLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
            roundsContainer.add(Box.createVerticalGlue());
            roundsContainer.add(emptyTipLabel);
            roundsContainer.add(Box.createVerticalGlue());

            outerScrollPane = new JScrollPane(roundsContainer);
            outerScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            outerScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
            outerScrollPane.getVerticalScrollBar().setUnitIncrement(16);

            add(outerScrollPane, BorderLayout.CENTER);

            outerScrollPane.getViewport().addComponentListener(new ComponentAdapter() {
                private int lastWidth = -1;

                @Override
                public void componentResized(ComponentEvent e) {
                    int currentWidth = outerScrollPane.getViewport().getWidth();
                    if (currentWidth > 0 && currentWidth != lastWidth) {
                        lastWidth = currentWidth;
                        SwingUtilities.invokeLater(() -> refreshLayout());
                    }
                }
            });
        }

        public List<GenerationRoundPanel> getCompletedRoundsSnapshot() {
            List<GenerationRoundPanel> snapshot = new ArrayList<>();
            for (GenerationRoundPanel r : rounds) {
                if (r.isCompletedWithCode()) {
                    snapshot.add(r);
                }
            }
            return snapshot;
        }

        public GenerationRoundPanel addNewRound(String userPrompt) {
            if (rounds.isEmpty()) {
                roundsContainer.removeAll();
            } else {
                for (GenerationRoundPanel old : rounds) {
                    old.setExpanded(false);
                }
            }

            int roundNum = rounds.size() + 1;
            GenerationRoundPanel roundPanel = new GenerationRoundPanel(parent, this, roundNum, userPrompt);
            rounds.add(roundPanel);
            roundsContainer.add(roundPanel);
            roundsContainer.add(Box.createVerticalStrut(8));

            refreshLayout();
            scrollToBottom();
            return roundPanel;
        }

        public void selectOnlyThisRoundForApply(GenerationRoundPanel target) {
            for (GenerationRoundPanel r : rounds) {
                r.setSelected(r == target);
            }
        }

        public List<String> getSelectedCodes() {
            List<String> list = new ArrayList<>();
            for (GenerationRoundPanel r : rounds) {
                if (r.isSelected() && !r.getCode().isBlank()) {
                    list.add(r.getCode());
                }
            }
            return list;
        }

        public void refreshLayout() {
            roundsContainer.revalidate();
            roundsContainer.repaint();
        }

        private void scrollToBottom() {
            SwingUtilities.invokeLater(() -> {
                JScrollBar vBar = outerScrollPane.getVerticalScrollBar();
                vBar.setValue(vBar.getMaximum());
            });
        }
    }

    // -------------------------------------------------------------
    // 单轮生成区块：支持随面板宽度动态折行、高度自适应、折叠开关与 Debug 检视
    // -------------------------------------------------------------

    private static class GenerationRoundPanel extends JPanel {
        private final int roundNumber;
        private final String userPrompt;
        private final JButton toggleBtn = new JButton("▼");
        private final JCheckBox checkBox = new JCheckBox("写回");
        private final JLabel headerInfoLabel = new JLabel();
        private final JLabel statusLabel = new JLabel();
        private final JButton copyBtn = new JButton("📋 复制");
        private final JButton debugBtn = new JButton("🔍 检视");
        private final JTextArea codeArea = new JTextArea();
        private final JScrollPane codeScrollPane;

        private boolean expanded = true;
        private boolean completedWithCode = false;
        private String debugPromptSummary = "";
        private final List<String> loadedKbFileList = new ArrayList<>();

        public GenerationRoundPanel(AiModelingPanel root, TopicTabPanel parentTopic, int roundNumber, String userPrompt) {
            this.roundNumber = roundNumber;
            this.userPrompt = userPrompt;

            setLayout(new BorderLayout(0, 0));
            setBorder(BorderFactory.createLineBorder(new Color(205, 212, 220), 1, true));
            setBackground(Color.WHITE);

            JPanel headerBar = new JPanel(new BorderLayout(6, 0));
            headerBar.setBackground(new Color(240, 244, 248));
            headerBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(220, 225, 230)),
                    BorderFactory.createEmptyBorder(4, 6, 4, 6)
            ));

            toggleBtn.setMargin(new Insets(1, 5, 1, 5));
            toggleBtn.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            toggleBtn.setFocusPainted(false);
            toggleBtn.addActionListener(e -> {
                setExpanded(!expanded);
                parentTopic.refreshLayout();
            });

            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            String promptSnippet = userPrompt.replace("\n", " ");
            if (promptSnippet.length() > 26) {
                promptSnippet = promptSnippet.substring(0, 26) + "...";
            }
            headerInfoLabel.setText("<html><b>第 " + roundNumber + " 轮</b> <font color='#666666'>[" + timeStr + "]</font> "
                    + "<font color='#444444'>" + escapeHtml(promptSnippet) + "</font></html>");
            headerInfoLabel.setToolTipText(userPrompt);

            statusLabel.setText("<html><font color='#0066cc'>生成中...</font></html>");

            JPanel leftHeader = new JPanel(new BorderLayout(5, 0));
            leftHeader.setOpaque(false);
            leftHeader.add(toggleBtn, BorderLayout.WEST);
            leftHeader.add(headerInfoLabel, BorderLayout.CENTER);
            leftHeader.add(statusLabel, BorderLayout.EAST);

            checkBox.setSelected(false);
            checkBox.setOpaque(false);

            debugBtn.setMargin(new Insets(1, 6, 1, 6));
            debugBtn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            debugBtn.addActionListener(e -> showDebugDialog(root));

            copyBtn.setMargin(new Insets(1, 6, 1, 6));
            copyBtn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            copyBtn.addActionListener(e -> {
                StringSelection selection = new StringSelection(codeArea.getText());
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
                copyBtn.setText("✅ 已复制");
                Timer t = new Timer(1500, evt -> copyBtn.setText("📋 复制"));
                t.setRepeats(false);
                t.start();
            });

            JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            rightHeader.setOpaque(false);
            rightHeader.add(checkBox);
            rightHeader.add(debugBtn);
            rightHeader.add(copyBtn);

            headerBar.add(leftHeader, BorderLayout.CENTER);
            headerBar.add(rightHeader, BorderLayout.EAST);
            add(headerBar, BorderLayout.NORTH);

            codeArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            codeArea.setLineWrap(true);
            codeArea.setWrapStyleWord(true);
            codeArea.setEditable(false);
            codeArea.setMargin(new Insets(8, 10, 8, 10));
            codeArea.setText("// 正在请求模型生成...");

            codeScrollPane = new JScrollPane(codeArea) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension areaPref = codeArea.getPreferredSize();
                    int h = Math.max(48, areaPref.height + 22);
                    return new Dimension(100, h);
                }
            };
            codeScrollPane.setBorder(BorderFactory.createEmptyBorder());
            codeScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
            codeScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            add(codeScrollPane, BorderLayout.CENTER);
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }

        public void setExpanded(boolean expanded) {
            this.expanded = expanded;
            toggleBtn.setText(expanded ? "▼" : "▶");
            codeScrollPane.setVisible(expanded);
            revalidate();
        }

        public void setDebugInfo(String userPrompt, String targetPkg, String systemPrompt, int inheritedRoundsCount, List<String> kbFiles) {
            this.loadedKbFileList.clear();
            if (kbFiles != null) {
                this.loadedKbFileList.addAll(kbFiles);
            }

            this.debugPromptSummary = "【轮次】: 第 " + roundNumber + " 轮\n"
                    + "【目标包名】: " + targetPkg + "\n"
                    + "【多轮上下文】: " + (inheritedRoundsCount > 0 ? "已自动带入本话题前 " + inheritedRoundsCount + " 轮代码与需求" : "无（本话题首轮）") + "\n"
                    + "【本轮建模需求】:\n" + userPrompt + "\n\n"
                    + "【当前 System 规则骨架】:\n" + systemPrompt;
        }

        private void showDebugDialog(Component parentComponent) {
            Window win = SwingUtilities.getWindowAncestor(parentComponent);
            JDialog dlg = new JDialog(win, "🔍 本轮调用检视 (第 " + roundNumber + " 轮)", Dialog.ModalityType.MODELESS);
            dlg.setLayout(new BorderLayout(8, 8));

            JTabbedPane debugTabs = new JTabbedPane();

            JTextArea promptArea = new JTextArea(debugPromptSummary);
            promptArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            promptArea.setEditable(false);
            promptArea.setLineWrap(true);
            promptArea.setWrapStyleWord(true);
            debugTabs.addTab("Prompt 概览", new JScrollPane(promptArea));

            StringBuilder fileListText = new StringBuilder();
            if (loadedKbFileList.isEmpty()) {
                fileListText.append("未加载任何外部本地知识库文件（使用内置基础规则）。\n");
            } else {
                fileListText.append("本轮生成共参考了知识库中的 ").append(loadedKbFileList.size()).append(" 个规范与范例文件：\n\n");
                for (int i = 0; i < loadedKbFileList.size(); i++) {
                    fileListText.append(String.format("[%02d] %s\n", (i + 1), loadedKbFileList.get(i)));
                }
            }

            JTextArea fileListArea = new JTextArea(fileListText.toString());
            fileListArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            fileListArea.setEditable(false);
            fileListArea.setLineWrap(false);
            debugTabs.addTab("参考的知识库文件 (" + loadedKbFileList.size() + ")", new JScrollPane(fileListArea));

            dlg.add(debugTabs, BorderLayout.CENTER);

            JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            JButton copyFilesBtn = new JButton("📋 复制文件清单");
            copyFilesBtn.addActionListener(e -> {
                StringSelection selection = new StringSelection(fileListArea.getText());
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
                copyFilesBtn.setText("✅ 已复制");
                Timer t = new Timer(1500, evt -> copyFilesBtn.setText("📋 复制文件清单"));
                t.setRepeats(false);
                t.start();
            });

            JButton close = new JButton("关闭");
            close.addActionListener(e -> dlg.dispose());

            bottom.add(copyFilesBtn);
            bottom.add(close);
            dlg.add(bottom, BorderLayout.SOUTH);

            dlg.setSize(750, 480);
            dlg.setLocationRelativeTo(win);
            dlg.setVisible(true);
        }

        public void updateContent(String text) {
            codeArea.setText(text);
            revalidate();
        }

        public void markSuccess(String finalCode) {
            this.completedWithCode = true;
            this.checkBox.setSelected(true);
            statusLabel.setText("<html><b style='color:#008800;'>✅ 预检合规</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(249, 255, 249));
            setExpanded(true);
        }

        public void markFailed(String finalCode, String error) {
            this.completedWithCode = !finalCode.startsWith("// 调用过程异常");
            this.checkBox.setSelected(false);
            statusLabel.setText("<html><b style='color:#cc0000;'>❌ 存在错误</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(255, 249, 249));
            setExpanded(true);
        }

        public int getRoundNumber() {
            return roundNumber;
        }

        public String getUserPrompt() {
            return userPrompt;
        }

        public boolean isCompletedWithCode() {
            return completedWithCode && !getCode().isBlank();
        }

        public boolean isSelected() {
            return checkBox.isSelected();
        }

        public void setSelected(boolean b) {
            checkBox.setSelected(b);
        }

        public String getCode() {
            return codeArea.getText().trim();
        }
    }

    // -------------------------------------------------------------
    // 本地知识库切片装配引擎 (Grounding Engine) - 仅记录相对分类路径
    // -------------------------------------------------------------

    private String assembleGroundingKnowledge(String kbRootPath, String userPrompt, List<String> loadedFilesTracker) {
        if (kbRootPath == null || kbRootPath.isBlank()) {
            return "// [KB 状态]: 未指定本地知识库，使用内置基础规则。\n";
        }

        File rootDir = new File(kbRootPath);
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return "// [KB 状态]: 知识库目录不存在: " + kbRootPath + "\n";
        }

        StringBuilder kbContext = new StringBuilder();
        kbContext.append("======================================================================\n");
        kbContext.append("【本地 SysML v2 规范与黄金知识库 (Grounding Knowledge)】\n");
        kbContext.append("【严格声明】：你的生成必须严格限定在以下参考资料的语法与类型范围内，严禁超纲！\n");
        kbContext.append("======================================================================\n\n");

        // 1. 常驻加载：05_Tool_Constraints, 02_Standard_Lib, 03_3DS_SysMLv2_Customization
        loadDirectoryFiles(new File(rootDir, "05_Tool_Constraints"), kbContext, 5, loadedFilesTracker);
        loadDirectoryFiles(new File(rootDir, "02_Standard_Lib"), kbContext, 3, loadedFilesTracker);
        loadDirectoryFiles(new File(rootDir, "03_3DS_SysMLv2_Customization"), kbContext, 2, loadedFilesTracker);

        // 2. 动态匹配 01_Language_Overview 与 04_Samples
        String lower = userPrompt.toLowerCase();
        List<String> keywords = new ArrayList<>();
        if (lower.contains("端口") || lower.contains("port") || lower.contains("连接") || lower.contains("connect")) {
            keywords.add("port");
            keywords.add("connect");
        }
        if (lower.contains("需求") || lower.contains("requirement") || lower.contains("satisfy") || lower.contains("满足")) {
            keywords.add("requirement");
            keywords.add("satisfy");
        }
        if (lower.contains("流") || lower.contains("flow") || lower.contains("动作") || lower.contains("action")) {
            keywords.add("flow");
            keywords.add("action");
        }

        loadMatchingSysmlFiles(new File(rootDir, "01_Language_Overview"), kbContext, keywords, 2, loadedFilesTracker);
        loadMatchingSysmlFiles(new File(rootDir, "04_Samples"), kbContext, keywords, 2, loadedFilesTracker);

        return kbContext.toString();
    }

    private void loadDirectoryFiles(File dir, StringBuilder sb, int maxFiles, List<String> loadedFilesTracker) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null) return;
        int count = 0;
        for (File f : files) {
            if (count >= maxFiles) break;
            appendSingleFile(sb, f, loadedFilesTracker);
            count++;
        }
    }

    private void loadMatchingSysmlFiles(File dir, StringBuilder sb, List<String> keywords, int maxFiles, List<String> loadedFilesTracker) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null || files.length == 0) return;

        int count = 0;
        for (File f : files) {
            if (count >= maxFiles) break;
            String fname = f.getName().toLowerCase();
            boolean match = keywords.isEmpty();
            for (String k : keywords) {
                if (fname.contains(k)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                appendSingleFile(sb, f, loadedFilesTracker);
                count++;
            }
        }
        if (count == 0 && files.length > 0) {
            appendSingleFile(sb, files[0], loadedFilesTracker);
        }
    }

    private void appendSingleFile(StringBuilder sb, File file, List<String> loadedFilesTracker) {
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
            if (!content.isEmpty()) {
                String displayPath = file.getParentFile().getName() + "/" + file.getName();
                if (loadedFilesTracker != null) {
                    loadedFilesTracker.add(displayPath);
                }
                sb.append("/* --- 参考资料: ").append(displayPath).append(" --- */\n");
                sb.append(content).append("\n\n");
            }
        } catch (IOException ignored) {}
    }

    // -------------------------------------------------------------
    // LLM 请求调用逻辑（支持多轮 messages 数组）
    // -------------------------------------------------------------

    private String callLlmSelfHealing(String faultyCode, String compilerError) throws Exception {
        String kbPath = prefs.get(PREF_KB_DIR, "");
        String groundingKnowledge = assembleGroundingKnowledge(kbPath, "compiler error fix", null);

        String systemPrompt = "你是 CATIA Magic SysML v2 编译器自愈专家。"
                + "你此前生成的代码在 CATIA Magic 解析器中报错。\n"
                + "请结合报错信息与知识库范例，依据 OMG SysML v2 规范精准修复未解析类型、拓扑端口或语法缺失。\n"
                + "【关键约束】：\n"
                + "1. 严禁输出 package 声明头和最外层大括号，直接输出包内元素定义；\n"
                + "2. 标量属性只能使用 Real、Integer、Boolean、String 等标准基础类型；\n"
                + "3. 仅输出纯 SysML v2 代码，禁止输出解释。";

        String userContent = groundingKnowledge + "\n"
                + "【存在编译错误的代码】：\n" + faultyCode + "\n\n"
                + "【CATIA Magic 编译器返回的报错】：\n" + compilerError + "\n\n"
                + "请输出修复后的完整正确代码：";

        List<String[]> messages = new ArrayList<>();
        messages.add(new String[]{"system", systemPrompt});
        messages.add(new String[]{"user", userContent});
        return doHttpRequest(messages);
    }

    private String doHttpRequest(List<String[]> messages) throws Exception {
        StringBuilder msgJson = new StringBuilder("[");
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) msgJson.append(",");
            String[] msg = messages.get(i);
            String role = msg[0];
            String content = msg[1];
            msgJson.append("{\"role\":\"").append(escapeJson(role)).append("\",")
                    .append("\"content\":\"").append(escapeJson(content)).append("\"}");
        }
        msgJson.append("]");

        String body = "{"
                + "\"model\":\"" + escapeJson(getModelName()) + "\","
                + "\"temperature\":0.0,"
                + "\"messages\":" + msgJson
                + "}";

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(getApiUrl()))
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));

        String key = getApiKey();
        if (!key.isEmpty()) {
            reqBuilder.header("Authorization", "Bearer " + key);
        }

        HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new RuntimeException("HTTP " + response.statusCode() + ": " + response.body());
        }
        return stripMarkdownFences(extractContentFallback(response.body()));
    }

    // -------------------------------------------------------------
    // 设置对话框
    // -------------------------------------------------------------

    private String getApiUrl() {
        return prefs.get(PREF_API_URL, "https://api.deepseek.com/chat/completions");
    }

    private String getApiKey() {
        return prefs.get(PREF_API_KEY, "");
    }

    private String getModelName() {
        return prefs.get(PREF_MODEL_NAME, "deepseek-chat");
    }

    private void openSettingsDialog() {
        Window parentWindow = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(parentWindow, "AI 接口与知识库配置", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setLayout(new BorderLayout(10, 10));

        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 6, 6, 6);

        JTextField urlField = new JTextField(getApiUrl(), 26);
        JPasswordField keyField = new JPasswordField(getApiKey(), 26);
        JTextField modelField = new JTextField(getModelName(), 26);

        String[] limitOptions = {"5", "10", "全部保留"};
        JComboBox<String> historyLimitBox = new JComboBox<>(limitOptions);
        String currentLimit = prefs.get(PREF_MAX_HISTORY, "10");
        historyLimitBox.setSelectedItem(currentLimit);

        JTextField kbDirField = new JTextField(prefs.get(PREF_KB_DIR, ""), 20);
        JButton browseKbBtn = new JButton("📂 浏览...");
        JPanel kbPanel = new JPanel(new BorderLayout(4, 0));
        kbPanel.add(kbDirField, BorderLayout.CENTER);
        kbPanel.add(browseKbBtn, BorderLayout.EAST);

        browseKbBtn.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("选择 sysmlv2_kb 知识库根目录");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            String cur = kbDirField.getText().trim();
            if (!cur.isEmpty()) {
                chooser.setCurrentDirectory(new File(cur));
            }
            int ret = chooser.showOpenDialog(dialog);
            if (ret == JFileChooser.APPROVE_OPTION) {
                kbDirField.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.0;
        formPanel.add(new JLabel("API 端点 (URL):"), gbc);
        gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0;
        formPanel.add(urlField, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0.0;
        formPanel.add(new JLabel("API Key:"), gbc);
        gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0;
        formPanel.add(keyField, gbc);

        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.0;
        formPanel.add(new JLabel("模型名称 (Model):"), gbc);
        gbc.gridx = 1; gbc.gridy = 2; gbc.weightx = 1.0;
        formPanel.add(modelField, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.0;
        formPanel.add(new JLabel("话题保留上限:"), gbc);
        gbc.gridx = 1; gbc.gridy = 3; gbc.weightx = 1.0;
        formPanel.add(historyLimitBox, gbc);

        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0.0;
        formPanel.add(new JLabel("本地知识库路径:"), gbc);
        gbc.gridx = 1; gbc.gridy = 4; gbc.weightx = 1.0;
        formPanel.add(kbPanel, gbc);

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton saveBtn = new JButton("保存配置");
        JButton cancelBtn = new JButton("取消");

        saveBtn.addActionListener(e -> {
            String url = urlField.getText().trim();
            String key = new String(keyField.getPassword()).trim();
            String model = modelField.getText().trim();
            String selectedLimit = (String) historyLimitBox.getSelectedItem();
            String kbPath = kbDirField.getText().trim();

            if (url.isEmpty() || model.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "API URL 和模型名称不能为空！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }

            prefs.put(PREF_API_URL, url);
            prefs.put(PREF_API_KEY, key);
            prefs.put(PREF_MODEL_NAME, model);
            prefs.put(PREF_MAX_HISTORY, selectedLimit != null ? selectedLimit : "10");
            prefs.put(PREF_KB_DIR, kbPath);

            enforceHistoryLimit();
            refreshContextLabel();

            dialog.dispose();
            JOptionPane.showMessageDialog(this, "配置已保存生效！", "成功", JOptionPane.INFORMATION_MESSAGE);
        });

        cancelBtn.addActionListener(e -> dialog.dispose());

        actionsPanel.add(saveBtn);
        actionsPanel.add(cancelBtn);

        dialog.add(formPanel, BorderLayout.CENTER);
        dialog.add(actionsPanel, BorderLayout.SOUTH);
        dialog.pack();
        dialog.setLocationRelativeTo(parentWindow);
        dialog.setVisible(true);
    }

    private static String stripMarkdownFences(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String extractContentFallback(String json) {
        int idx = json.indexOf("\"content\":\"");
        if (idx < 0) return json;
        int start = idx + 11;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(++i);
                if (next == 'n') sb.append('\n');
                else if (next == 't') sb.append('\t');
                else sb.append(next);
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static class ScrollablePanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}