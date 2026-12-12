package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.prefs.Preferences;

/**
 * AI 接口、历史记录上限与本地知识库路径配置管理器
 */
public class AiSettingsManager {

    private static final String PREF_API_URL = "ai_llm_api_url";
    private static final String PREF_API_KEY = "ai_llm_api_key";
    private static final String PREF_MODEL_NAME = "ai_llm_model_name";
    private static final String PREF_MAX_HISTORY = "ai_llm_max_history";
    private static final String PREF_KB_DIR = "ai_llm_kb_dir";
    private static final String PREF_KB_CHAR_BUDGET = "ai_llm_kb_char_budget";
    private static final String PREF_VIEW_MODE = "ai_llm_view_mode";

    public static final String VIEW_MODE_DECLARATIVE = "声明式视图 (推荐)";
    public static final String VIEW_MODE_NONE = "不生成视图";

    private final Preferences prefs = Preferences.userNodeForPackage(AiModelingPanel.class);

    public String getApiUrl() {
        return prefs.get(PREF_API_URL, "https://api.deepseek.com/chat/completions");
    }

    public String getApiKey() {
        return prefs.get(PREF_API_KEY, "");
    }

    public String getModelName() {
        return prefs.get(PREF_MODEL_NAME, "deepseek-chat");
    }

    public String getKbDir() {
        return prefs.get(PREF_KB_DIR, "");
    }

    public int getMaxHistoryLimit() {
        String val = prefs.get(PREF_MAX_HISTORY, "10");
        if ("全部保留".equals(val) || "0".equals(val)) return 0;
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return 10;
        }
    }

    /**
     * 单轮增量知识库字符预算（返回 0 表示无限制）
     */
    public int getKbCharBudget() {
        String val = prefs.get(PREF_KB_CHAR_BUDGET, String.valueOf(SysmlGroundingEngine.DEFAULT_ROUND_CHAR_BUDGET));
        if ("无限制".equals(val) || "0".equals(val)) return 0;
        try {
            return Integer.parseInt(val);
        } catch (Exception e) {
            return SysmlGroundingEngine.DEFAULT_ROUND_CHAR_BUDGET;
        }
    }

    public String getViewMode() {
        String val = prefs.get(PREF_VIEW_MODE, VIEW_MODE_DECLARATIVE);
        if (VIEW_MODE_NONE.equals(val)) {
            return VIEW_MODE_NONE;
        }
        return VIEW_MODE_DECLARATIVE;
    }

    public void setViewMode(String mode) {
        if (mode != null && !mode.isBlank()) {
            prefs.put(PREF_VIEW_MODE, mode);
        }
    }

    public void openSettingsDialog(Component parentComponent, Runnable onSavedCallback) {
        Window parentWindow = SwingUtilities.getWindowAncestor(parentComponent);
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

        String[] budgetOptions = {"8000", "16000", "32000", "无限制"};
        JComboBox<String> kbBudgetBox = new JComboBox<>(budgetOptions);
        String currentBudget = prefs.get(PREF_KB_CHAR_BUDGET, String.valueOf(SysmlGroundingEngine.DEFAULT_ROUND_CHAR_BUDGET));
        kbBudgetBox.setSelectedItem(currentBudget);

        JTextField kbDirField = new JTextField(getKbDir(), 20);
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

        gbc.gridx = 0; gbc.gridy = 5; gbc.weightx = 0.0;
        formPanel.add(new JLabel("单轮知识库字符预算:"), gbc);
        gbc.gridx = 1; gbc.gridy = 5; gbc.weightx = 1.0;
        formPanel.add(kbBudgetBox, gbc);

        JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton saveBtn = new JButton("保存配置");
        JButton cancelBtn = new JButton("取消");

        saveBtn.addActionListener(e -> {
            String url = urlField.getText().trim();
            String key = new String(keyField.getPassword()).trim();
            String model = modelField.getText().trim();
            String selectedLimit = (String) historyLimitBox.getSelectedItem();
            String kbPath = kbDirField.getText().trim();
            String selectedBudget = (String) kbBudgetBox.getSelectedItem();

            if (url.isEmpty() || model.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "API URL 和模型名称不能为空！", "提示", JOptionPane.WARNING_MESSAGE);
                return;
            }

            prefs.put(PREF_API_URL, url);
            prefs.put(PREF_API_KEY, key);
            prefs.put(PREF_MODEL_NAME, model);
            prefs.put(PREF_MAX_HISTORY, selectedLimit != null ? selectedLimit : "10");
            prefs.put(PREF_KB_DIR, kbPath);
            prefs.put(PREF_KB_CHAR_BUDGET, selectedBudget != null ? selectedBudget : String.valueOf(SysmlGroundingEngine.DEFAULT_ROUND_CHAR_BUDGET));

            if (onSavedCallback != null) {
                onSavedCallback.run();
            }

            dialog.dispose();
            JOptionPane.showMessageDialog(parentComponent, "配置已保存生效！", "成功", JOptionPane.INFORMATION_MESSAGE);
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
}
