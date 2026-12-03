package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.kerml.Element;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.SessionManager;

import javax.annotation.CheckForNull;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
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
    private final JButton settingsBtn = new JButton("⚙ 设置");
    private final JTextArea promptInput = new JTextArea(3, 0);
    private final JButton generateBtn = new JButton("AI 生成并自愈校验");
    private final JButton applyBtn = new JButton("事务写回勾选 Tab 文本");

    // 全高度 JTabbedPane 承载每次生成
    private final JTabbedPane historyTabbedPane = new JTabbedPane(JTabbedPane.TOP);
    private final List<GenerationTabPanel> tabPanels = new ArrayList<>();
    private int generationCounter = 0;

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
        settingsBtn.setMargin(new Insets(2, 6, 2, 6));
        contextHeaderPanel.add(settingsBtn, BorderLayout.EAST);

        JPanel topPanel = new JPanel(new BorderLayout(6, 6));
        topPanel.add(contextHeaderPanel, BorderLayout.NORTH);

        JScrollPane promptScroll = new JScrollPane(promptInput);
        promptScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        topPanel.add(promptScroll, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new GridLayout(1, 2, 6, 0));
        btnPanel.add(generateBtn);
        btnPanel.add(applyBtn);
        topPanel.add(btnPanel, BorderLayout.SOUTH);

        add(topPanel, BorderLayout.NORTH);

        // 中间区域：全高度 TabbedPane
        historyTabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(historyTabbedPane, BorderLayout.CENTER);

        refreshContextLabel();
        showInitialEmptyTab();

        settingsBtn.addActionListener(e -> openSettingsDialog());
        generateBtn.addActionListener(e -> triggerGenerationWithSelfHealing());
        applyBtn.addActionListener(e -> applySelectedSysmlToModel());
    }

    private void showInitialEmptyTab() {
        historyTabbedPane.removeAll();
        tabPanels.clear();

        JPanel emptyPanel = new JPanel(new GridBagLayout());
        JLabel tipLabel = new JLabel("<html><center><font color='#888888'>暂无生成的模型记录<br>在上方输入需求并点击“AI 生成并自愈校验”<br>每次生成将作为一个全屏 Tab 页独立呈现与检视</font></center></html>");
        emptyPanel.add(tipLabel);
        historyTabbedPane.addTab("提示", emptyPanel);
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
    // 第 1 步：上下文与可用符号提取
    // -------------------------------------------------------------

    public void setTargetNamespace(@CheckForNull Namespace namespace) {
        if (namespace == null) return;
        this.targetNamespace = namespace;

        String rawName = namespace.getName();
        if (rawName == null || rawName.isBlank() || rawName.contains("/")) {
            rawName = "Model";
        }
        this.targetNamespaceName = rawName.replaceAll("[^a-zA-Z0-9_]", "_");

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
    // 第 2 步：多层校验自愈，并收集知识库命中轨迹供 Debug 检视
    // -------------------------------------------------------------

    private void triggerGenerationWithSelfHealing() {
        String userPrompt = promptInput.getText().trim();
        if (userPrompt.isEmpty()) return;

        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先在 CATIA Magic 中打开 SysML v2 项目。");
            return;
        }

        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);

        if (tabPanels.isEmpty()) {
            historyTabbedPane.removeAll();
        }

        generationCounter++;
        String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
        String tabTitle = "#" + generationCounter + " [" + timeStr + "] (生成中...)";

        GenerationTabPanel tab = new GenerationTabPanel(this, generationCounter);
        tabPanels.add(tab);
        historyTabbedPane.addTab(tabTitle, tab);
        historyTabbedPane.setSelectedComponent(tab);

        enforceHistoryLimit();

        CompletableFuture.runAsync(() -> {
            try {
                String targetPkg = this.targetNamespaceName.isEmpty() ? "MyPackage" : this.targetNamespaceName;
                String kbPath = prefs.get(PREF_KB_DIR, "");

                // 用于记录本次引用的知识库文件列表（只存文件路径）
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
                        + "   - 严禁输出任何中文说明文字或 ```sysml 标记。";

                String userContent = groundingKnowledge + "\n"
                        + (!existingSymbols.isEmpty() ? "【当前包已存在的元素与类型】：\n" + String.join(", ", existingSymbols) + "\n\n" : "")
                        + (!currentContextText.isEmpty() ? "【当前包已有 SysML v2 代码】：\n" + currentContextText + "\n\n" : "")
                        + "【本次架构建模需求】：\n" + userPrompt;

                // 记录简化的调试信息：Prompt 概要 + 仅引用的知识库文件路径
                tab.setDebugInfo(userPrompt, targetPkg, systemPrompt, loadedKbFiles);

                // 发起首次生成
                String candidateSysml = doHttpRequest(systemPrompt, userContent);
                String lastError = null;

                // 闭环自愈验证
                for (int attempt = 0; attempt <= MAX_SELF_HEALING_RETRIES; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);
                    final int step = attempt + 1;

                    SwingUtilities.invokeLater(() -> tab.updateContent("// 正在通过 CATIA Magic 编译器预检语法 (轮次 " + step + ")...\n\n" + toValidate));

                    lastError = dryRunValidate(project, toValidate);

                    if (lastError == null) {
                        final String finalCode = toValidate;
                        SwingUtilities.invokeLater(() -> {
                            tab.markSuccess(finalCode);
                            updateTabTitle(tab, "#" + tab.getIndex() + " ✅ 通过");
                            selectOnlyThisTabForApply(tab);
                            generateBtn.setEnabled(true);
                            applyBtn.setEnabled(true);
                        });
                        return;
                    }

                    if (attempt < MAX_SELF_HEALING_RETRIES) {
                        final String err = lastError;
                        SwingUtilities.invokeLater(() -> tab.updateContent("// ⚠️ 发现语法错误: " + err + "\n// 正在自动触发 AI 自愈修复 (第 " + step + " 次)..."));
                        candidateSysml = callLlmSelfHealing(toValidate, lastError);
                    }
                }

                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                SwingUtilities.invokeLater(() -> {
                    tab.markFailed(finalFailedCode, finalErrorMsg);
                    updateTabTitle(tab, "#" + tab.getIndex() + " ❌ 错误");
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    tab.markFailed("// 调用过程异常：" + ex.getMessage(), ex.getMessage());
                    updateTabTitle(tab, "#" + tab.getIndex() + " ❌ 异常");
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });
            }
        });
    }

    private void updateTabTitle(GenerationTabPanel tab, String title) {
        int idx = historyTabbedPane.indexOfComponent(tab);
        if (idx >= 0) {
            historyTabbedPane.setTitleAt(idx, title);
        }
    }

    private void selectOnlyThisTabForApply(GenerationTabPanel targetTab) {
        for (GenerationTabPanel t : tabPanels) {
            t.setSelected(t == targetTab);
        }
    }

    private void enforceHistoryLimit() {
        int max = getMaxHistoryLimit();
        if (max <= 0) return;

        while (tabPanels.size() > max) {
            GenerationTabPanel oldest = tabPanels.remove(0);
            historyTabbedPane.remove(oldest);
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
    // 事务写回勾选 Tab 文本
    // -------------------------------------------------------------

    private void applySelectedSysmlToModel() {
        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先打开 SysML v2 项目并生成代码。");
            return;
        }

        List<String> selectedCodes = new ArrayList<>();
        for (GenerationTabPanel tab : tabPanels) {
            if (tab.isSelected() && !tab.getCode().isBlank()) {
                selectedCodes.add(tab.getCode());
            }
        }

        if (selectedCodes.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请在上方至少勾选一个需要写回模型的 Tab 页！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        StringBuilder merged = new StringBuilder();
        for (String code : selectedCodes) {
            merged.append(code).append("\n\n");
        }

        final String textToImport = sanitizeSysMLText(merged.toString());

        try {
            SessionManager.getInstance().executeInsideSession(
                    project,
                    "AI Import SysML v2 (Selected " + selectedCodes.size() + " Tabs)",
                    () -> SysMLTextualNotationUtils.importTextual(project, textToImport)
            );
            JOptionPane.showMessageDialog(this, "已成功将勾选的 " + selectedCodes.size() + " 个 Tab 模型文本写回当前包（支持 Ctrl+Z 撤销）。");
        } catch (Exception ex) {
            Application.getInstance().getGUILog().showError("最终写回失败：" + ex.getMessage());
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
    // 独立全高度 Tab 页面板（精简的 Debug 检视：Prompt 概览 + 命中的知识库文件列表）
    // -------------------------------------------------------------

    private static class GenerationTabPanel extends JPanel {
        private final int index;
        private final JCheckBox checkBox = new JCheckBox("写回此项");
        private final JLabel statusLabel = new JLabel();
        private final JButton copyBtn = new JButton("📋 复制文本");
        private final JButton debugBtn = new JButton("🔍 检视本次 Prompt");
        private final JTextArea codeArea = new JTextArea();

        // 简化的调试数据
        private String debugPromptSummary = "";
        private final List<String> loadedKbFileList = new ArrayList<>();

        public GenerationTabPanel(AiModelingPanel parent, int index) {
            this.index = index;
            setLayout(new BorderLayout(4, 4));
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

            JPanel toolBar = new JPanel(new BorderLayout(8, 0));
            toolBar.setBorder(BorderFactory.createEmptyBorder(2, 2, 6, 2));

            checkBox.setSelected(true);
            checkBox.setOpaque(false);

            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <font color='#0066cc'>正在调用生成...</font></html>");

            JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            leftPanel.add(checkBox);
            leftPanel.add(statusLabel);

            JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            debugBtn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            debugBtn.addActionListener(e -> showDebugDialog(parent));

            copyBtn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            copyBtn.addActionListener(e -> {
                StringSelection selection = new StringSelection(codeArea.getText());
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
                copyBtn.setText("✅ 已复制");
                Timer t = new Timer(1500, evt -> copyBtn.setText("📋 复制文本"));
                t.setRepeats(false);
                t.start();
            });

            rightPanel.add(debugBtn);
            rightPanel.add(copyBtn);

            toolBar.add(leftPanel, BorderLayout.WEST);
            toolBar.add(rightPanel, BorderLayout.EAST);
            add(toolBar, BorderLayout.NORTH);

            codeArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            codeArea.setLineWrap(false);
            codeArea.setEditable(false);
            codeArea.setMargin(new Insets(6, 8, 6, 8));

            JScrollPane codeScrollPane = new JScrollPane(codeArea);
            codeScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            codeScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
            add(codeScrollPane, BorderLayout.CENTER);
        }

        public void setDebugInfo(String userPrompt, String targetPkg, String systemPrompt, List<String> kbFiles) {
            this.loadedKbFileList.clear();
            if (kbFiles != null) {
                this.loadedKbFileList.addAll(kbFiles);
            }

            this.debugPromptSummary = "【目标包名】: " + targetPkg + "\n"
                    + "【建模需求输入】:\n" + userPrompt + "\n\n"
                    + "【当前 System 规则骨架 (固定)】:\n" + systemPrompt;
        }

        private void showDebugDialog(Component parentComponent) {
            Window win = SwingUtilities.getWindowAncestor(parentComponent);
            JDialog dlg = new JDialog(win, "🔍 本次生成调用检视 (Tab #" + index + ")", Dialog.ModalityType.MODELESS);
            dlg.setLayout(new BorderLayout(8, 8));

            JTabbedPane debugTabs = new JTabbedPane();

            // Tab 1: Prompt 概览文本
            JTextArea promptArea = new JTextArea(debugPromptSummary);
            promptArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            promptArea.setEditable(false);
            promptArea.setLineWrap(true);
            promptArea.setWrapStyleWord(true);
            debugTabs.addTab("Prompt 概览", new JScrollPane(promptArea));

            // Tab 2: 仅显示引用的 *.sysml 知识库文件列表（只显示文件名和路径）
            StringBuilder fileListText = new StringBuilder();
            if (loadedKbFileList.isEmpty()) {
                fileListText.append("未加载任何外部本地知识库文件（使用内置基础规则）。\n");
            } else {
                fileListText.append("本次生成共参考了知识库中的 ").append(loadedKbFileList.size()).append(" 个规范与范例文件：\n\n");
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
        }

        public void markSuccess(String finalCode) {
            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <b style='color:#008800;'>✅ 预检合规</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(250, 255, 250));
        }

        public void markFailed(String finalCode, String error) {
            this.checkBox.setSelected(false);
            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <b style='color:#cc0000;'>❌ 存在错误</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(255, 250, 250));
        }

        public int getIndex() {
            return index;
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
    // 本地知识库切片装配引擎 (Grounding Engine) - 记录加载的文件路径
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
            appendSingleFile(sb, files[0], loadedFilesTracker); // 取第 1 个样本兜底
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
                sb.append("/* --- 参考资料: ").append(file.getParentFile().getName()).append("/").append(file.getName()).append(" --- */\n");
                sb.append(content).append("\n\n");
            }
        } catch (IOException ignored) {}
    }

    // -------------------------------------------------------------
    // LLM 请求调用逻辑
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

        return doHttpRequest(systemPrompt, userContent);
    }

    private String doHttpRequest(String systemPrompt, String userContent) throws Exception {
        String body = "{"
                + "\"model\":\"" + escapeJson(getModelName()) + "\","
                + "\"temperature\":0.0,"
                + "\"messages\":["
                + "{\"role\":\"system\",\"content\":\"" + escapeJson(systemPrompt) + "\"},"
                + "{\"role\":\"user\",\"content\":\"" + escapeJson(userContent) + "\"}"
                + "]}";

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
        formPanel.add(new JLabel("历史保存条数:"), gbc);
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
}