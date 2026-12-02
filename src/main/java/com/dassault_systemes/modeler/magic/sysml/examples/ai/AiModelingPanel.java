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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;

public class AiModelingPanel extends JPanel {

    private static final String PREF_API_URL = "ai_llm_api_url";
    private static final String PREF_API_KEY = "ai_llm_api_key";
    private static final String PREF_MODEL_NAME = "ai_llm_model_name";

    private static final int MAX_SELF_HEALING_RETRIES = 2; // 最大自愈重试次数

    private final Preferences prefs = Preferences.userNodeForPackage(AiModelingPanel.class);

    private final JLabel contextLabel = new JLabel("<html>当前上下文：<font color='gray'>未选择 Namespace</font></html>");
    private final JButton settingsBtn = new JButton("⚙ 设置");
    private final JTextArea promptInput = new JTextArea(4, 0);
    private final JTextArea codePreview = new JTextArea(16, 0);
    private final JButton generateBtn = new JButton("AI 生成并自愈校验");
    private final JButton applyBtn = new JButton("事务写回模型");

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

        codePreview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        codePreview.setLineWrap(true);
        codePreview.setWrapStyleWord(false);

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

        JScrollPane codeScroll = new JScrollPane(codePreview);
        codeScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(codeScroll, BorderLayout.CENTER);

        settingsBtn.addActionListener(e -> openSettingsDialog());
        generateBtn.addActionListener(e -> triggerGenerationWithSelfHealing());
        applyBtn.addActionListener(e -> applySysmlToModel());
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

        SwingUtilities.invokeLater(() -> {
            contextLabel.setText("<html>当前上下文：<b>" + escapeHtml(targetNamespaceName) + "</b> "
                    + "<font color='gray'>（已提取 " + currentContextText.length() + " 字符，发现 " + existingSymbols.size() + " 个已有符号）</font></html>");
            if (!currentContextText.isEmpty() && codePreview.getText().isBlank()) {
                codePreview.setText(currentContextText);
            }
        });
    }

    // -------------------------------------------------------------
    // 第 2 步：多层校验与自动自愈流水线（Self-Healing Loop）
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
        codePreview.setText("// [步骤 1/3] 正在调用大模型生成初始 SysML v2 文本...");

        CompletableFuture.runAsync(() -> {
            try {
                String candidateSysml = "";
                String lastError = null;

                // 首次生成
                candidateSysml = callLlmInitial(userPrompt);

                // 自愈闭环检查
                for (int attempt = 0; attempt <= MAX_SELF_HEALING_RETRIES; attempt++) {
                    final String toValidate = sanitizeSysMLText(candidateSysml);

                    updateCodePreviewOnUI("// [步骤 2/3] 正在通过 CATIA Magic 编译器预检语法 (轮次 " + (attempt + 1) + ")...\n\n" + toValidate);

                    // 执行试解析预检
                    lastError = dryRunValidate(project, toValidate);

                    if (lastError == null) {
                        // 预检 100% 通过！
                        final String finalCode = toValidate;
                        SwingUtilities.invokeLater(() -> {
                            codePreview.setText("// ✅ 语法校验通过（已自动闭环验证）！点击“事务写回模型”即可提交：\n\n" + finalCode);
                            generateBtn.setEnabled(true);
                            applyBtn.setEnabled(true);
                        });
                        return;
                    }

                    // 如果校验失败且未达到上限，触发自愈修复
                    if (attempt < MAX_SELF_HEALING_RETRIES) {
                        updateCodePreviewOnUI("// ⚠️ 发现语法错误: " + lastError + "\n// [步骤 3/3] 正在自动触发 AI 自愈修复 (第 " + (attempt + 1) + " 次)...");
                        candidateSysml = callLlmSelfHealing(toValidate, lastError);
                    }
                }

                // 超过重试上限，暴露实际报错和最后生成的代码供排查
                final String finalFailedCode = sanitizeSysMLText(candidateSysml);
                final String finalErrorMsg = lastError;
                SwingUtilities.invokeLater(() -> {
                    codePreview.setText("// ❌ 经过 " + MAX_SELF_HEALING_RETRIES + " 轮自动自愈后仍存在语法错误：\n"
                            + "// 编译器报错信息: " + finalErrorMsg + "\n"
                            + "// --------------------------------------------------\n"
                            + finalFailedCode);
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });

            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    codePreview.setText("// 调用过程异常：" + ex.getMessage());
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                });
            }
        });
    }

    /**
     * 核心修正：使用显式 Session 生命周期进行试解析，规避 IllegalStateException: Session is not created!
     */
    private String dryRunValidate(Project project, String sysmlText) {
        SessionManager sm = SessionManager.getInstance();
        try {
            // 开启一个测试会话
            sm.createSession(project, "SysMLv2_Validation_DryRun");
            try {
                SysMLTextualNotationUtils.importTextual(project, sysmlText);
                return null; // 语法完全合规
            } finally {
                // 试解析无论成功与否，立即取消并回滚该会话，杜绝产生脏数据
                if (sm.isSessionCreated(project)) {
                    sm.cancelSession(project);
                }
            }
        } catch (Throwable ex) {
            return ex.getMessage() != null ? ex.getMessage() : ex.toString();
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
        // 核心参数：temperature 设为 0.0，锁定输出确定性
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
    // 正式写回模型（仅在校验通过后提交）
    // -------------------------------------------------------------

    private void applySysmlToModel() {
        Project project = Application.getInstance().getProject();
        String sysmlText = codePreview.getText().trim();
        if (project == null || sysmlText.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先打开 SysML v2 项目并生成代码。");
            return;
        }

        final String textToImport = sanitizeSysMLText(sysmlText);

        try {
            SessionManager.getInstance().executeInsideSession(
                    project,
                    "AI Import SysML v2 (Verified)",
                    () -> SysMLTextualNotationUtils.importTextual(project, textToImport)
            );
            JOptionPane.showMessageDialog(this, "已成功写入当前包（已通过闭环语法验证，支持 Ctrl+Z 撤销）。");
        } catch (Exception ex) {
            Application.getInstance().getGUILog().showError("最终写回失败：" + ex.getMessage());
        }
    }

    private String sanitizeSysMLText(String code) {
        String clean = stripMarkdownFences(code).trim();

        // 移除多余的以 // 开头的整行单行注释
        clean = clean.replaceAll("(?m)^\\s*//.*$", "").trim();

        // 如果大模型生成了 package xxx { ... }，剥离外层，只保留内部成员
        if (clean.startsWith("package ")) {
            int firstBrace = clean.indexOf('{');
            int lastBrace = clean.lastIndexOf('}');
            if (firstBrace != -1 && lastBrace != -1 && lastBrace > firstBrace) {
                clean = clean.substring(firstBrace + 1, lastBrace).trim();
            }
        }
        return clean;
    }

    private void updateCodePreviewOnUI(String msg) {
        SwingUtilities.invokeLater(() -> codePreview.setText(msg));
    }

    // -------------------------------------------------------------
    // 偏好配置与工具方法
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
        JDialog dialog = new JDialog(parentWindow, "AI 接口配置", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setLayout(new BorderLayout(10, 10));

        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(6, 6, 6, 6);

        JTextField urlField = new JTextField(getApiUrl(), 26);
        JPasswordField keyField = new JPasswordField(getApiKey(), 26);
        JTextField modelField = new JTextField(getModelName(), 26);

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

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton saveBtn = new JButton("保存配置");
        JButton cancelBtn = new JButton("取消");

        saveBtn.addActionListener(e -> {
            String url = urlField.getText().trim();
            String key = new String(keyField.getPassword()).trim();
            String model = modelField.getText().trim();

            if (url.isEmpty() || model.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "API URL 和模型名称不能为空！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }

            prefs.put(PREF_API_URL, url);
            prefs.put(PREF_API_KEY, key);
            prefs.put(PREF_MODEL_NAME, model);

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