package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.SessionManager;

import javax.annotation.CheckForNull;
import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.prefs.Preferences;

public class AiModelingPanel extends JPanel {

    private static final String PREF_API_URL = "ai_llm_api_url";
    private static final String PREF_API_KEY = "ai_llm_api_key";
    private static final String PREF_MODEL_NAME = "ai_llm_model_name";

    private final Preferences prefs = Preferences.userNodeForPackage(AiModelingPanel.class);

    // 核心改造 1：支持 HTML 自动折行的上下文标签
    private final JLabel contextLabel = new JLabel("<html>当前上下文：<font color='gray'>未选择 Namespace</font></html>");
    private final JButton settingsBtn = new JButton("⚙ 设置");

    // 核心改造 2：列数设为 0，防止固定列数撑宽面板，实现随 Tab 宽度自适应
    private final JTextArea promptInput = new JTextArea(4, 0);
    private final JTextArea codePreview = new JTextArea(16, 0);
    private final JButton generateBtn = new JButton("AI 生成 SysML v2");
    private final JButton applyBtn = new JButton("事务写回模型");

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    // 核心改造 3：持久保存选中的 Namespace 实例和名称
    @CheckForNull
    private Namespace targetNamespace = null;
    private String targetNamespaceName = "";
    private String currentContextText = "";

    public AiModelingPanel() {
        setLayout(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // 输入区域自适应换行
        promptInput.setLineWrap(true);
        promptInput.setWrapStyleWord(true);
        promptInput.setText("在当前包中新增一个电池热管理子系统（part def ThermalManager），包含温度传感器与冷却液泵，并添加一条温控需求。");

        // 核心改造 4：代码预览区开启自动折行与等宽字体
        codePreview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        codePreview.setLineWrap(true);
        codePreview.setWrapStyleWord(false); // 代码按字符边界换行更合理

        // 顶部操作区
        JPanel contextHeaderPanel = new JPanel(new BorderLayout(6, 0));
        contextHeaderPanel.add(contextLabel, BorderLayout.CENTER);
        settingsBtn.setMargin(new Insets(2, 6, 2, 6));
        contextHeaderPanel.add(settingsBtn, BorderLayout.EAST);

        JPanel topPanel = new JPanel(new BorderLayout(6, 6));
        topPanel.add(contextHeaderPanel, BorderLayout.NORTH);

        // 滚动面板：禁用横向滚动条，强制内部组件根据视口宽度换行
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
        generateBtn.addActionListener(e -> triggerAsyncGeneration());
        applyBtn.addActionListener(e -> applySysmlToModel());
    }

    public Component getPromptInput() {
        return promptInput;
    }

    // -------------------------------------------------------------
    // 上下文设置（保存 targetNamespace 引用）
    // -------------------------------------------------------------

    public void setTargetNamespace(@CheckForNull Namespace namespace) {
        if (namespace == null) {
            return;
        }
        this.targetNamespace = namespace;
        this.targetNamespaceName = namespace.getName() != null ? namespace.getName() : namespace.toString();

        String exported;
        try {
            exported = SysMLTextualNotationUtils.exportTextual(namespace);
        } catch (Exception ex) {
            exported = "";
        }
        this.currentContextText = exported != null ? exported : "";

        SwingUtilities.invokeLater(() -> {
            contextLabel.setText("<html>当前上下文：<b>" + escapeHtml(targetNamespaceName) + "</b><br><font size='2' color='gray'>（已提取 " + currentContextText.length() + " 字符）</font></html>");
            if (!currentContextText.isEmpty() && codePreview.getText().isBlank()) {
                codePreview.setText(currentContextText);
            }
        });
    }

    // -------------------------------------------------------------
    // 大模型异步生成逻辑（注入当前包名，约束输出范围）
    // -------------------------------------------------------------

    private void triggerAsyncGeneration() {
        String userPrompt = promptInput.getText().trim();
        if (userPrompt.isEmpty()) {
            return;
        }
        generateBtn.setEnabled(false);
        applyBtn.setEnabled(false);
        codePreview.setText("// 正在请求大模型生成 SysML v2 文本...\n// 目标写入包: " + targetNamespaceName);

        CompletableFuture.supplyAsync(() -> callLlmApi(currentContextText, userPrompt))
                .whenComplete((result, ex) -> SwingUtilities.invokeLater(() -> {
                    generateBtn.setEnabled(true);
                    applyBtn.setEnabled(true);
                    if (ex != null) {
                        codePreview.setText("// 调用失败：" + ex.getMessage());
                    } else {
                        codePreview.setText(stripMarkdownFences(result));
                    }
                }));
    }

    private String callLlmApi(String existingSysml, String userPrompt) {
        try {
            // 核心改造 5：系统提示词严格约束包名与所属关系
            String targetPkg = this.targetNamespaceName.isEmpty() ? "MyPackage" : this.targetNamespaceName;
            String systemPrompt = "你是 CATIA Magic 2026R2 SysML v2 建模专家。"
                    + "用户已选中目标包（Package）：'" + targetPkg + "'。"
                    + "请严格按照 OMG SysML v2 规范输出代码。"
                    + "【非常重要】：必须将生成的元素放置在 package '" + targetPkg + "' { ... } 的主体内部，严禁创造新的顶层包名，以保证其合入目标包。"
                    + "严禁输出任何中文说明、解释或 Markdown 代码块标记（如 ```sysml）。";

            String userContent = existingSysml.isEmpty()
                    ? ("目标包名：'" + targetPkg + "'\n建模需求：" + userPrompt)
                    : ("【目标包 '" + targetPkg + "' 当前已有的 SysML v2 文本】\n" + existingSysml + "\n\n【增量建模需求】\n" + userPrompt);

            String body = "{"
                    + "\"model\":\"" + escapeJson(getModelName()) + "\","
                    + "\"temperature\":0.2,"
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
            return extractContentFallback(response.body());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // -------------------------------------------------------------
    // 核心改造 6：智能识别重载方法写回模型（优先传入 targetNamespace）
    // -------------------------------------------------------------

    private void applySysmlToModel() {
        Project project = Application.getInstance().getProject();
        String sysmlText = codePreview.getText().trim();
        if (project == null || sysmlText.isEmpty()) {
            JOptionPane.showMessageDialog(this, "请先打开 SysML v2 项目并生成代码。");
            return;
        }

        try {
            SessionManager.getInstance().executeInsideSession(
                    project,
                    "AI Import SysML v2",
                    () -> doImportTextual(project, targetNamespace, sysmlText)
            );
            JOptionPane.showMessageDialog(this, "已成功写回目标包（支持 Ctrl+Z 撤销）。");
        } catch (Exception ex) {
            Application.getInstance().getGUILog().showError("AI SysML v2 导入失败：" + ex.getMessage());
        }
    }

    /**
     * 动态探测 SysMLTextualNotationUtils 是否提供以 Namespace 为目标的导入方法：
     * 1. 尝试 importTextual(Namespace, String)
     * 2. 尝试 importTextual(Project, Namespace, String)
     * 3. 回退到 importTextual(Project, String)（此时依靠文本中的 package '<目标包名>' 进行定位）
     */
    private void doImportTextual(Project project, @CheckForNull Namespace targetNs, String text) {
        if (targetNs != null) {
            // 尝试 1: importTextual(Namespace, String)
            try {
                Method m = SysMLTextualNotationUtils.class.getMethod("importTextual", Namespace.class, String.class);
                m.invoke(null, targetNs, text);
                return;
            } catch (NoSuchMethodException ignored) {}
            catch (Exception ex) { throw new RuntimeException(ex); }

            // 尝试 2: importTextual(Project, Namespace, String)
            try {
                Method m = SysMLTextualNotationUtils.class.getMethod("importTextual", Project.class, Namespace.class, String.class);
                m.invoke(null, project, targetNs, text);
                return;
            } catch (NoSuchMethodException ignored) {}
            catch (Exception ex) { throw new RuntimeException(ex); }
        }

        // 尝试 3: 回退标准 project 级别接口
        SysMLTextualNotationUtils.importTextual(project, text);
    }

    // -------------------------------------------------------------
    // 配置读写与常规工具方法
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
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static String extractContentFallback(String json) {
        int idx = json.indexOf("\"content\":\"");
        if (idx < 0) {
            return json;
        }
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