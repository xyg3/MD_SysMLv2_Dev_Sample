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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
    private static final String PREF_MAX_HISTORY = "ai_llm_max_history"; // 历史保留数量配置项

    private static final int MAX_SELF_HEALING_RETRIES = 2; // 最大自愈重试次数

    private final Preferences prefs = Preferences.userNodeForPackage(AiModelingPanel.class);

    private final JLabel contextLabel = new JLabel("<html>当前上下文：<font color='gray'>未选择 Namespace</font></html>");
    private final JButton settingsBtn = new JButton("⚙ 设置");
    private final JTextArea promptInput = new JTextArea(4, 0);
    private final JButton generateBtn = new JButton("AI 生成并自愈校验");
    private final JButton applyBtn = new JButton("事务写回勾选文本");

    // 聊天流式历史卡片列表容器
    private final JPanel historyListContainer = new JPanel();
    private final JScrollPane historyScrollPane;
    private final List<HistoryCard> historyCards = new ArrayList<>();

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

        // 中间区域：历史卡片滚动列表容器
        historyListContainer.setLayout(new BoxLayout(historyListContainer, BoxLayout.Y_AXIS));
        historyListContainer.setBackground(Color.WHITE);

        historyScrollPane = new JScrollPane(historyListContainer);
        historyScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        historyScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        historyScrollPane.getVerticalScrollBar().setUnitIncrement(16);
        add(historyScrollPane, BorderLayout.CENTER);

        // 显示初始引导提示占位符
        showInitialEmptyPlaceholder();

        settingsBtn.addActionListener(e -> openSettingsDialog());
        generateBtn.addActionListener(e -> triggerGenerationWithSelfHealing());
        applyBtn.addActionListener(e -> applySelectedSysmlToModel());
    }

    private void showInitialEmptyPlaceholder() {
        historyListContainer.removeAll();
        JLabel tipLabel = new JLabel("<html><center><br><br><font color='#888888'>暂无生成的模型记录<br>在上方输入需求并点击“AI 生成并自愈校验”生成 SysML v2 模型</font></center></html>");
        tipLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        historyListContainer.add(tipLabel);
        historyListContainer.revalidate();
        historyListContainer.repaint();
    }

    // -------------------------------------------------------------
    // 第 1 步：上下文与可用符号提取（带包名严格消毒）
    // -------------------------------------------------------------

    public void setTargetNamespace(@CheckForNull Namespace namespace) {
        if (namespace == null) {
            return;
        }
        this.targetNamespace = namespace;

        // 严谨提取与消毒包名：防止 toString() 输出含斜杠和 UUID 的非法标识符
        String rawName = namespace.getName();
        if (rawName == null || rawName.isBlank() || rawName.contains("/")) {
            rawName = "Model";
        }
        // 移除非英文字母、数字和下划线的特殊符号
        this.targetNamespaceName = rawName.replaceAll("[^a-zA-Z0-9_]", "_");

        // 1. 导出选中包的文本
        try {
            this.currentContextText = SysMLTextualNotationUtils.exportTextual(namespace);
        } catch (Exception ex) {
            this.currentContextText = "";
        }
        if (this.currentContextText == null) this.currentContextText = "";

        // 2. 提取当前包内部已有符号列表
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

        SwingUtilities.invokeLater(() -> contextLabel.setText("<html>当前上下文：<b>" + escapeHtml(targetNamespaceName) + "</b> "
                + "<font color='gray'>（已提取 " + currentContextText.length() + " 字符，发现 " + existingSymbols.size() + " 个已有符号）</font></html>"));
    }

    // -------------------------------------------------------------
    // 第 2 步：多层校验与自动自愈流水线（生成卡片式追加）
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

        // 动态创建并插入一个带有加载状态的实时卡片
        HistoryCard liveCard = new HistoryCard("正在调用大模型生成初始 SysML v2 文本...", false);
        addCardToHistory(liveCard);

        CompletableFuture.runAsync(() -> {
            try {
                String candidateSysml = callLlmInitial(userPrompt);
                String lastError = null;

                for (int attempt = 0; attempt <= MAX_SELF_HEALING_RETRIES; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);
                    final int step = attempt + 1;

                    SwingUtilities.invokeLater(() -> liveCard.updateContent("// 正在通过 CATIA Magic 编译器预检语法 (轮次 " + step + ")...\n\n" + toValidate));

                    lastError = dryRunValidate(project, toValidate);

                    if (lastError == null) {
                        // 预检 100% 通过！
                        final String finalCode = toValidate;
                        SwingUtilities.invokeLater(() -> {
                            liveCard.markSuccess(finalCode);
                            // 默认仅勾选最新生成的这条，取消其余卡片勾选
                            selectOnlyThisCard(liveCard);
                            generateBtn.setEnabled(true);
                            applyBtn.setEnabled(true);
                        });
                        return;
                    }

                    // 如果校验失败且未达到上限，触发自愈修复
                    if (attempt < MAX_SELF_HEALING_RETRIES) {
                        final String err = lastError;
                        SwingUtilities.invokeLater(() -> liveCard.updateContent("// ⚠️ 发现语法错误: " + err + "\n// 正在自动触发 AI 自愈修复 (第 " + step + " 次)..."));
                        candidateSysml = callLlmSelfHealing(toValidate, lastError);
                    }
                }

                // 超过重试上限仍有错误
                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                SwingUtilities.invokeLater(() -> {
                    liveCard.markFailed(finalFailedCode, finalErrorMsg);
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    liveCard.markFailed("// 调用过程异常：" + ex.getMessage(), ex.getMessage());
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });
            }
        });
    }

    /**
     * 使用显式 Session 生命周期进行试解析预检
     */
    private String dryRunValidate(Project project, String sysmlText) {
        SessionManager sm = SessionManager.getInstance();
        try {
            sm.createSession(project, "SysMLv2_Validation_DryRun");
            try {
                SysMLTextualNotationUtils.importTextual(project, sysmlText);
                return null; // 语法完全合规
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
    // 历史卡片管理：添加、容量修剪与单选联动
    // -------------------------------------------------------------

    private void addCardToHistory(HistoryCard newCard) {
        SwingUtilities.invokeLater(() -> {
            if (historyCards.isEmpty()) {
                historyListContainer.removeAll(); // 移除初始引导文字
            }

            historyCards.add(newCard);
            historyListContainer.add(newCard);

            enforceHistoryLimit();

            historyListContainer.revalidate();
            historyListContainer.repaint();

            // 自动平滑滚动到底部
            SwingUtilities.invokeLater(() -> {
                JScrollBar vBar = historyScrollPane.getVerticalScrollBar();
                vBar.setValue(vBar.getMaximum());
            });
        });
    }

    private void selectOnlyThisCard(HistoryCard targetCard) {
        for (HistoryCard c : historyCards) {
            c.setSelected(c == targetCard);
        }
    }

    private void enforceHistoryLimit() {
        int max = getMaxHistoryLimit();
        if (max <= 0) return; // 0 代表“全部保留”

        while (historyCards.size() > max) {
            HistoryCard oldest = historyCards.remove(0);
            historyListContainer.remove(oldest);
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

    // -------------------------------------------------------------
    // 事务写回勾选文本（合并选中的卡片）
    // -------------------------------------------------------------

    private void applySelectedSysmlToModel() {
        Project project = Application.getInstance().getProject();
        if (project == null) {
            JOptionPane.showMessageDialog(this, "请先打开 SysML v2 项目并生成代码。");
            return;
        }

        List<String> selectedCodes = new ArrayList<>();
        for (HistoryCard card : historyCards) {
            if (card.isSelected() && !card.getCode().isBlank()) {
                selectedCodes.add(card.getCode());
            }
        }

        if (selectedCodes.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请至少勾选一条需要写回模型的生成记录！", "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // 合并所有勾选的代码段
        StringBuilder merged = new StringBuilder();
        for (String code : selectedCodes) {
            merged.append(code).append("\n\n");
        }

        final String textToImport = sanitizeSysMLText(merged.toString());

        try {
            SessionManager.getInstance().executeInsideSession(
                    project,
                    "AI Import SysML v2 (Selected " + selectedCodes.size() + " items)",
                    () -> SysMLTextualNotationUtils.importTextual(project, textToImport)
            );
            JOptionPane.showMessageDialog(this, "已成功将勾选的 " + selectedCodes.size() + " 条模型文本写回当前包（支持 Ctrl+Z 撤销）。");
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
    // 独立历史卡片组件：带复选框、一键复制、独立预览
    // -------------------------------------------------------------

    private static class HistoryCard extends JPanel {
        private final JCheckBox checkBox = new JCheckBox("写回此项");
        private final JLabel statusLabel = new JLabel();
        private final JButton copyBtn = new JButton("📋 复制");
        private final JTextArea codeArea = new JTextArea();

        public HistoryCard(String initialText, boolean checked) {
            setLayout(new BorderLayout(4, 4));
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEmptyBorder(4, 4, 6, 4),
                    BorderFactory.createLineBorder(new Color(220, 220, 220), 1, true)
            ));
            setBackground(new Color(250, 250, 250));

            // 卡片头部
            JPanel headerPanel = new JPanel(new BorderLayout(6, 0));
            headerPanel.setOpaque(false);
            headerPanel.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

            checkBox.setSelected(checked);
            checkBox.setOpaque(false);

            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <font color='#0066cc'>正在生成...</font></html>");

            JPanel leftHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            leftHeader.setOpaque(false);
            leftHeader.add(checkBox);
            leftHeader.add(statusLabel);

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

            headerPanel.add(leftHeader, BorderLayout.WEST);
            headerPanel.add(copyBtn, BorderLayout.EAST);
            add(headerPanel, BorderLayout.NORTH);

            // 卡片代码展示区
            codeArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            codeArea.setLineWrap(true);
            codeArea.setWrapStyleWord(false);
            codeArea.setText(initialText);
            codeArea.setEditable(false);

            JScrollPane scrollPane = new JScrollPane(codeArea);
            scrollPane.setPreferredSize(new Dimension(0, 160));
            scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            add(scrollPane, BorderLayout.CENTER);

            // 保持堆叠卡片具有弹性和最大高度限制
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 220));
        }

        public void updateContent(String text) {
            codeArea.setText(text);
        }

        public void markSuccess(String finalCode) {
            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <b style='color:#008800;'>✅ 校验通过</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(248, 255, 248));
        }

        public void markFailed(String finalCode, String error) {
            this.checkBox.setSelected(false);
            String timeStr = new SimpleDateFormat("HH:mm:ss").format(new Date());
            statusLabel.setText("<html><font color='#666666'>[" + timeStr + "]</font> <b style='color:#cc0000;'>❌ 存在错误</b></html>");
            codeArea.setText(finalCode);
            codeArea.setBackground(new Color(255, 248, 248));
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
    // LLM 请求构建（注入规范约束与类型白名单，temperature=0.0）
    // -------------------------------------------------------------

    private String callLlmInitial(String userPrompt) throws Exception {
        String targetPkg = this.targetNamespaceName.isEmpty() ? "MyPackage" : this.targetNamespaceName;

        String systemPrompt = "你是 CATIA Magic 2026R2 SysML v2 建模专家。"
                + "请严格按照 OMG SysML v2 正式标准生成代码。\n"
                + "【硬性规则】：\n"
                + "1. 严禁输出 package 声明头和最外层大括号，直接输出包内元素定义（将由宿主工具直接导入当前包）。\n"
                + "2. 必须包含标准库引入：private import ScalarValues::*;\n"
                + "3. 标量属性（attribute）严格限制使用基本标量类型：Real、Integer、Boolean、String，严禁使用未解析类型。\n"
                + "4. 【非常重要 - 继承与子使用规则】：\n"
                + "   当在 part usage 中引用某个 part def 时（如 part s : Sensor;），它已自动继承该 def 的所有属性。\n"
                + "   严禁在其大括号内重复声明已有属性！如果无需重定义或赋初值，请直接简写（如 part temperatureSensor : TemperatureSensor; 不要带空的大括号或重复声明内部 attribute）。\n"
                + "5. 严禁输出任何中文说明文字或 ```sysml 标记。";

        String userContent = "目标包名：" + targetPkg + "\n"
                + (!existingSymbols.isEmpty() ? "【当前包已存在的元素与类型】：\n" + String.join(", ", existingSymbols) + "\n\n" : "")
                + (!currentContextText.isEmpty() ? "【当前包已有 SysML v2 代码】：\n" + currentContextText + "\n\n" : "")
                + "【建模需求】：\n" + userPrompt;

        return doHttpRequest(systemPrompt, userContent);
    }

    private String callLlmSelfHealing(String faultyCode, String compilerError) throws Exception {
        String targetPkg = this.targetNamespaceName.isEmpty() ? "MyPackage" : this.targetNamespaceName;

        String systemPrompt = "你是 CATIA Magic SysML v2 编译器自愈专家。"
                + "你此前生成的代码在 CATIA Magic 解析器中报错。\n"
                + "请结合具体的报错信息，依据 OMG SysML v2 规范精准修复未解析类型、作用域或语法缺失。\n"
                + "【关键约束】：\n"
                + "1. 严禁输出 package 声明头和最外层大括号，直接输出包内元素定义（将由宿主工具直接导入当前包）。\n"
                + "2. 必须包含标准库引入：private import ScalarValues::*;\n"
                + "3. 标量属性（attribute）严格限制使用基本标量类型：Real、Integer、Boolean、String，严禁使用未解析类型。\n"
                + "4. 【非常重要 - 继承与子使用规则】：\n"
                + "   当在 part usage 中引用某个 part def 时（如 part s : Sensor;），它已自动继承该 def 的所有属性。\n"
                + "   严禁在其大括号内重复声明已有属性！如果无需重定义或赋初值，请直接简写（如 part temperatureSensor : TemperatureSensor; 不要带空的大括号或重复声明内部 attribute）。\n"
                + "5. 严禁输出任何中文说明文字或 ```sysml 标记。";

        String userContent = "【存在编译错误的代码】：\n" + faultyCode + "\n\n"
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
    // 设置对话框（增加历史保留上限配置：5、10、全部保留）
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
        JDialog dialog = new JDialog(parentWindow, "AI 接口与历史配置", Dialog.ModalityType.APPLICATION_MODAL);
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

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton saveBtn = new JButton("保存配置");
        JButton cancelBtn = new JButton("取消");

        saveBtn.addActionListener(e -> {
            String url = urlField.getText().trim();
            String key = new String(keyField.getPassword()).trim();
            String model = modelField.getText().trim();
            String selectedLimit = (String) historyLimitBox.getSelectedItem();

            if (url.isEmpty() || model.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "API URL 和模型名称不能为空！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }

            prefs.put(PREF_API_URL, url);
            prefs.put(PREF_API_KEY, key);
            prefs.put(PREF_MODEL_NAME, model);
            prefs.put(PREF_MAX_HISTORY, selectedLimit != null ? selectedLimit : "10");

            enforceHistoryLimit(); // 立即应用容量上限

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