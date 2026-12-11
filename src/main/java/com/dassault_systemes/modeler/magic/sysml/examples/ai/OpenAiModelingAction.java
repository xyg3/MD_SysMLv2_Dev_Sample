package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.jidesoft.docking.DockContext;
import com.jidesoft.docking.DockableFrame;
import com.jidesoft.docking.DockingManager;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.ui.MainFrame;
import com.nomagic.magicdraw.ui.browser.Node;
import com.nomagic.magicdraw.ui.browser.Tree;
import com.nomagic.magicdraw.ui.browser.actions.DefaultBrowserAction;

import javax.annotation.CheckForNull;
import java.awt.event.ActionEvent;

public class OpenAiModelingAction extends DefaultBrowserAction {

    public static final String AI_FRAME_KEY = "AI4SysMLv2_Dockable_Sidebar";
    private final AiModelingPanel aiPanel;

    public OpenAiModelingAction(AiModelingPanel aiPanel) {
        super("AI_SYSML_V2_MODELING", "AI建模助手(SysMLv2)", null, null);
        this.aiPanel = aiPanel;
    }

    @Override
    public void actionPerformed(@CheckForNull ActionEvent e) {
        // 1. 设置选中的 Namespace 上下文
        Namespace namespace = getSelectedNamespace();
        if (namespace != null) {
            aiPanel.setTargetNamespace(namespace);
        }

        // 2. 唤醒并显示右侧停靠面板
        showAiSidebar(aiPanel);
    }

    /**
     * 唤醒并显示右侧 AI 建模助手停靠面板（供右键菜单与主菜单共用）
     */
    public static void showAiSidebar(AiModelingPanel aiPanel) {
        MainFrame mainFrame = Application.getInstance().getMainFrame();
        if (mainFrame == null) return;

        DockingManager dockingManager = mainFrame.getDockingManager();
        if (dockingManager == null) {
            Application.getInstance().getGUILog().showError("无法获取 CATIA Magic DockingManager！");
            return;
        }

        DockableFrame frame = dockingManager.getFrame(AI_FRAME_KEY);

        // 如果尚未注册，则动态进行初始化挂载
        if (frame == null) {
            frame = new DockableFrame(AI_FRAME_KEY);
            frame.setTitle("AI建模助手(SysMLv2)");
            frame.setTabTitle("AI 建模");
            frame.getContentPane().add(aiPanel);

            // 停靠在右侧 EAST
            frame.getContext().setInitSide(DockContext.DOCK_SIDE_EAST);
            frame.getContext().setInitIndex(0);
            // 设置为停靠状态（直接展开），也可以设为 STATE_AUTOHIDE
            frame.getContext().setInitMode(DockContext.STATE_FRAMEDOCKED);

            dockingManager.addFrame(frame);
        }

        // 显式显示并激活焦点
        dockingManager.showFrame(AI_FRAME_KEY);
        dockingManager.activateFrame(AI_FRAME_KEY);
    }

    @Override
    public void updateState() {
        setEnabled(getSelectedNamespace() != null);
    }

    @CheckForNull
    private Namespace getSelectedNamespace() {
        Tree tree = getTree();
        if (tree != null) {
            Node selectedNode = tree.getSelectedNode();
            if (selectedNode != null && selectedNode.getUserObject() instanceof Namespace) {
                return (Namespace) selectedNode.getUserObject();
            }
        }
        return null;
    }
}