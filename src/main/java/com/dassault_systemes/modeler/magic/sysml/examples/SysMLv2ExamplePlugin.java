package com.dassault_systemes.modeler.magic.sysml.examples;

import com.dassault_systemes.modeler.magic.sysml.examples.ai.AiModelingPanel;
import com.dassault_systemes.modeler.magic.sysml.examples.ai.OpenAiModelingAction;
import com.nomagic.actions.ActionsCategory;
import com.nomagic.actions.ActionsManager;
import com.nomagic.magicdraw.actions.ActionsConfiguratorsManager;
import com.nomagic.magicdraw.actions.BrowserContextAMConfigurator;
import com.nomagic.magicdraw.plugins.Plugin;
import com.nomagic.magicdraw.ui.browser.Tree;

public class SysMLv2ExamplePlugin extends Plugin {

	private AiModelingPanel aiPanel;

	@Override
	public void init() {
		this.aiPanel = new AiModelingPanel();

		// 注册 Containment 浏览器树右键菜单
		ActionsConfiguratorsManager.getInstance().addContainmentBrowserContextConfigurator(new BrowserContextAMConfigurator() {
			@Override
			public void configure(ActionsManager manager, Tree tree) {
				ActionsCategory category = manager.getCategory("AI_SYSML_V2_CATEGORY");
				if (category == null) {
					category = new ActionsCategory("AI_SYSML_V2_CATEGORY", "AI 建模");
					manager.addCategory(category);
				}
				category.addAction(new OpenAiModelingAction(aiPanel));
			}

			@Override
			public int getPriority() {
				return BrowserContextAMConfigurator.MEDIUM_PRIORITY;
			}
		});
	}

	@Override
	public boolean close() {
		return true;
	}

	@Override
	public boolean isSupported() {
		return true;
	}
}