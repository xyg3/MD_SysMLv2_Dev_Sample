package com.dassault_systemes.modeler.magic.sysml.examples;

import com.dassault_systemes.modeler.magic.sysml.examples.ai.AiModelingPanel;
import com.dassault_systemes.modeler.magic.sysml.examples.ai.OpenAiModelingAction;
import com.dassault_systemes.modeler.magic.sysml.examples.rescuedronemodel.CreateRescueDroneModelAction;
import com.dassault_systemes.modeler.magic.sysml.examples.resources.SysMLv2ExampleResources;
import com.dassault_systemes.modeler.magic.sysml.examples.textual.ExportTextualAction;
import com.dassault_systemes.modeler.magic.sysml.examples.textual.ImportTextualAction;
import com.nomagic.actions.AMConfigurator;
import com.nomagic.actions.ActionsCategory;
import com.nomagic.actions.ActionsManager;
import com.nomagic.magicdraw.actions.BrowserContextAMConfigurator;
import com.nomagic.magicdraw.ui.browser.Tree;

/**
 * Configures containment browser context actions that demonstrate SysML v2 Open API usage.
 *
 * @author Mindaugas Genutis
 */
class SysML2SampleBrowserContextAMConfigurator implements BrowserContextAMConfigurator
{
	static final String SYSML_V2_EXAMPLE_PLUGIN_CATEGORY = SysMLv2ExampleResources.getString("SYSML_V2_EXAMPLE_PLUGIN_CATEGORY");

	private final AiModelingPanel aiPanel;

	public SysML2SampleBrowserContextAMConfigurator(AiModelingPanel aiPanel) {
		this.aiPanel = aiPanel;
	}
	@Override
	public void configure(ActionsManager actionsManager, Tree tree)
	{
		ActionsCategory category = new ActionsCategory(SYSML_V2_EXAMPLE_PLUGIN_CATEGORY, SYSML_V2_EXAMPLE_PLUGIN_CATEGORY);
		category.setDisplayHeader(true);
		actionsManager.addCategory(category);
		category.addAction(new CreateRescueDroneModelAction());

		category.addAction(getTextualCategory());
		// 在 configure(ActionsManager manager, Tree browser) 中，把 AI 动作加到现有菜单分类里：
		category.addAction(new OpenAiModelingAction(aiPanel));
	}

	public static ActionsCategory getTextualCategory()
	{
		String textualCategoryName = SysMLv2ExampleResources.getString("TEXTUAL_MENU");
		ActionsCategory textualCategory = new ActionsCategory(textualCategoryName, textualCategoryName);
		textualCategory.setNested(true);
		textualCategory.addAction(new ImportTextualAction(textualCategoryName));
		textualCategory.addAction(new ExportTextualAction(textualCategoryName));
		return textualCategory;
	}

	@Override
	public int getPriority()
	{
		return AMConfigurator.LOW_PRIORITY;
	}
}