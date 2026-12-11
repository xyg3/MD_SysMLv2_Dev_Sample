package com.dassault_systemes.modeler.magic.sysml.examples;

import com.dassault_systemes.modeler.magic.sysml.examples.ai.AiModelingPanel;
import com.dassault_systemes.modeler.magic.sysml.examples.ai.OpenAiModelingAction;
import com.dassault_systemes.modeler.magic.sysml.examples.ai.OpenAiModelingMainMenuAction;
import com.nomagic.actions.AMConfigurator;
import com.nomagic.actions.ActionsCategory;
import com.nomagic.actions.ActionsManager;
import com.nomagic.magicdraw.actions.ActionsConfiguratorsManager;
import com.nomagic.magicdraw.actions.BrowserContextAMConfigurator;
import com.nomagic.magicdraw.actions.MDActionsCategory;
import com.nomagic.magicdraw.plugins.Plugin;
import com.nomagic.magicdraw.ui.browser.Tree;

public class SysMLv2ExamplePlugin extends Plugin {

	private AiModelingPanel aiPanel;

	@Override
	public void init() {
		this.aiPanel = new AiModelingPanel();

		ActionsConfiguratorsManager configuratorsManager = ActionsConfiguratorsManager.getInstance();

		// 1. 注册 CATIA Magic 主菜单：AI建模助手 -> SysMLv2
		configuratorsManager.addMainMenuConfigurator(new AMConfigurator() {
			@Override
			public void configure(ActionsManager manager) {
				ActionsCategory category = manager.getCategory("AI_MODELING_ASSISTANT_MAIN_MENU");
				if (category == null) {
					category = new MDActionsCategory("AI_MODELING_ASSISTANT_MAIN_MENU", "AI建模助手");
					category.setNested(true);
					manager.addCategory(category);
				}
				category.addAction(new OpenAiModelingMainMenuAction(aiPanel));
			}

			@Override
			public int getPriority() {
				return AMConfigurator.MEDIUM_PRIORITY;
			}
		});

		// 2. 注册 Containment 浏览器树右键菜单
		configuratorsManager.addContainmentBrowserContextConfigurator(new BrowserContextAMConfigurator() {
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