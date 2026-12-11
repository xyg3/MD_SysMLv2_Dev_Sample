package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.kerml.Element;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.nomagic.magicdraw.actions.MDAction;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.ui.MainFrame;
import com.nomagic.magicdraw.ui.browser.Browser;
import com.nomagic.magicdraw.ui.browser.ContainmentTree;
import com.nomagic.magicdraw.ui.browser.Node;

import javax.annotation.CheckForNull;
import javax.swing.*;
import java.awt.event.ActionEvent;
import java.util.ArrayDeque;
import java.util.Queue;

/**
 * 主菜单入口：AI建模助手 -> SysMLv2
 * <ul>
 *     <li>未打开任何工程时，菜单项变灰不可用</li>
 *     <li>打开非 SysML v2 工程时，弹窗提示需打开 SysML v2 工程</li>
 *     <li>打开 SysML v2 工程时，同步上下文并弹出右侧 AI 建模助手面板</li>
 * </ul>
 */
public class OpenAiModelingMainMenuAction extends MDAction {

    private final AiModelingPanel aiPanel;

    public OpenAiModelingMainMenuAction(AiModelingPanel aiPanel) {
        super("AI_MODELING_ASSISTANT_SYSMLV2", "SysMLv2", null, null);
        this.aiPanel = aiPanel;
    }

    @Override
    public void actionPerformed(@CheckForNull ActionEvent e) {
        Project project = Application.getInstance().getProject();
        if (project == null) {
            showNeedSysMLv2ProjectWarning();
            return;
        }

        Namespace rootNamespace = findSysMLv2RootNamespace(project);
        if (rootNamespace == null) {
            showNeedSysMLv2ProjectWarning();
            return;
        }

        // 优先同步模型树当前选中包，若未选中则回退到工程根 Namespace
        aiPanel.syncTargetNamespaceFromSelection();
        if (isNoNamespaceSelected(project)) {
            aiPanel.setTargetNamespace(rootNamespace);
        }

        OpenAiModelingAction.showAiSidebar(aiPanel);
    }

    @Override
    public void updateState() {
        // 当没有任何工程打开时，SysMLv2 选项变灰
        Project project = Application.getInstance().getProject();
        setEnabled(project != null);
    }

    private void showNeedSysMLv2ProjectWarning() {
        MainFrame mainFrame = Application.getInstance().getMainFrame();
        JOptionPane.showMessageDialog(
                mainFrame,
                "当前未打开 SysML v2 工程，请先打开一个 SysML v2 工程后再使用 AI 建模助手。",
                "提示",
                JOptionPane.WARNING_MESSAGE
        );
    }

    private boolean isNoNamespaceSelected(Project project) {
        try {
            MainFrame mainFrame = Application.getInstance().getMainFrame();
            if (mainFrame == null || mainFrame.getBrowser() == null) return true;
            var activeTree = mainFrame.getBrowser().getActiveTree();
            if (activeTree == null) return true;
            Node[] nodes = activeTree.getSelectedNodes();
            if (nodes == null || nodes.length == 0) return true;
            Object userObj = nodes[0].getUserObject();
            return !(userObj instanceof Element);
        } catch (Exception ex) {
            return true;
        }
    }

    /**
     * 检测当前工程是否为 SysML v2 工程，并返回其根 Namespace；若不是 SysML v2 工程则返回 null。
     */
    @CheckForNull
    private Namespace findSysMLv2RootNamespace(Project project) {
        try {
            // 1. 优先从 Containment 树浅层遍历查找 KerML/SysML v2 Namespace
            MainFrame mainFrame = Application.getInstance().getMainFrame();
            if (mainFrame != null) {
                Browser browser = mainFrame.getBrowser();
                if (browser != null) {
                    ContainmentTree tree = browser.getContainmentTree();
                    if (tree != null && tree.getRootNode() != null) {
                        Namespace found = bfsFindNamespace(tree.getRootNode(), 2);
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }

            // 2. 兜底检查工程主模型对象（以 Object 判断避免硬绑定 UML Model）
            Object primaryModel = project.getPrimaryModel();
            if (primaryModel instanceof Namespace) {
                return (Namespace) primaryModel;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @CheckForNull
    private Namespace bfsFindNamespace(Node root, int maxDepth) {
        Queue<Node> queue = new ArrayDeque<>();
        Queue<Integer> depths = new ArrayDeque<>();
        queue.add(root);
        depths.add(0);

        while (!queue.isEmpty()) {
            Node current = queue.poll();
            int depth = depths.poll();
            if (current == null) continue;

            Object userObj = current.getUserObject();
            if (userObj instanceof Namespace) {
                return (Namespace) userObj;
            }

            if (depth < maxDepth) {
                int childCount = current.getChildCount();
                for (int i = 0; i < childCount; i++) {
                    Object child = current.getChildAt(i);
                    if (child instanceof Node) {
                        queue.add((Node) child);
                        depths.add(depth + 1);
                    }
                }
            }
        }
        return null;
    }
}
