package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 单轮生成区块：支持随面板宽度动态折行、高度自适应、折叠开关与 Debug 检视
 */
public class GenerationRoundPanel extends JPanel {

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
    private String sentUserMessage = "";
    private String debugPromptSummary = "";
    private final List<String> newlyLoadedKbFileList = new ArrayList<>();
    private final List<String> totalLearnedKbFileList = new ArrayList<>();

    public GenerationRoundPanel(Component dialogOwner, TopicTabPanel parentTopic, int roundNumber, String userPrompt) {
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
        debugBtn.addActionListener(e -> showDebugDialog(dialogOwner));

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

    public void setSentUserMessage(String sentUserMessage) {
        this.sentUserMessage = sentUserMessage != null ? sentUserMessage : "";
    }

    public String getSentUserMessage() {
        return sentUserMessage;
    }

    public void setDebugInfo(
            String userPrompt,
            String targetPkg,
            String systemPrompt,
            int inheritedRoundsCount,
            List<String> newlyLoadedKbFiles,
            List<String> totalLearnedKbFiles,
            LlmClient.ChatResult usageResult
    ) {
        this.newlyLoadedKbFileList.clear();
        if (newlyLoadedKbFiles != null) {
            this.newlyLoadedKbFileList.addAll(newlyLoadedKbFiles);
        }
        this.totalLearnedKbFileList.clear();
        if (totalLearnedKbFiles != null) {
            this.totalLearnedKbFileList.addAll(totalLearnedKbFiles);
        }

        String usageLine = usageResult != null ? usageResult.formatCompactSummary() : "统计尚未返回";
        this.debugPromptSummary = "【轮次】: 第 " + roundNumber + " 轮\n"
                + "【目标包名】: " + targetPkg + "\n"
                + "【多轮上下文】: " + (inheritedRoundsCount > 0
                        ? "已原样回放本话题前 " + inheritedRoundsCount + " 轮历史（前缀缓存友好）"
                        : "无（本话题首轮）") + "\n"
                + "【知识库记忆】: 本轮新读 " + newlyLoadedKbFileList.size() + " 个，本话题累计记住 " + totalLearnedKbFileList.size() + " 个\n"
                + "【Token 与缓存】: " + usageLine + "\n"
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
        debugTabs.addTab("Prompt 与缓存统计", new JScrollPane(promptArea));

        StringBuilder fileListText = new StringBuilder();
        fileListText.append("=== 本轮新增读取的知识库文件 (").append(newlyLoadedKbFileList.size()).append(") ===\n");
        if (newlyLoadedKbFileList.isEmpty()) {
            fileListText.append("（本轮无需新增读取，直接复用前序轮次已学习的知识库上下文）\n");
        } else {
            for (int i = 0; i < newlyLoadedKbFileList.size(); i++) {
                fileListText.append(String.format("[+%02d] %s\n", (i + 1), newlyLoadedKbFileList.get(i)));
            }
        }

        fileListText.append("\n=== 本话题累计已记住的知识库文件 (").append(totalLearnedKbFileList.size()).append(") ===\n");
        if (totalLearnedKbFileList.isEmpty()) {
            fileListText.append("（未加载任何外部本地知识库文件，使用内置基础规则）\n");
        } else {
            for (int i = 0; i < totalLearnedKbFileList.size(); i++) {
                fileListText.append(String.format("[%02d] %s\n", (i + 1), totalLearnedKbFileList.get(i)));
            }
        }

        JTextArea fileListArea = new JTextArea(fileListText.toString());
        fileListArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        fileListArea.setEditable(false);
        fileListArea.setLineWrap(false);
        debugTabs.addTab("知识库记忆 (+" + newlyLoadedKbFileList.size() + " / 共" + totalLearnedKbFileList.size() + ")", new JScrollPane(fileListArea));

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

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
