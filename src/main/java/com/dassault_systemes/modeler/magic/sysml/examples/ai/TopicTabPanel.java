package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 话题 Tab 面板：内部容纳多轮生成记录，外层统一滚动
 */
public class TopicTabPanel extends JPanel {

    private final Component dialogOwner;
    private final int topicIndex;
    private final JPanel roundsContainer = new ScrollablePanel();
    private final JScrollPane outerScrollPane;
    private final List<GenerationRoundPanel> rounds = new ArrayList<>();
    private final JLabel emptyTipLabel = new JLabel(
            "<html><center><font color='#888888'>当前话题暂无生成记录<br>"
                    + "在上方输入需求并点击“AI 生成并自愈校验”<br>"
                    + "同一话题内的多次生成将依次追加在此页，并自动继承前序代码上下文</font></center></html>"
    );

    public TopicTabPanel(Component dialogOwner, int topicIndex) {
        this.dialogOwner = dialogOwner;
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
        GenerationRoundPanel roundPanel = new GenerationRoundPanel(dialogOwner, this, roundNum, userPrompt);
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
