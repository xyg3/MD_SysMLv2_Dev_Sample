package com.dassault_systemes.modeler.magic.sysml.examples;

import com.dassault_systemes.modeler.magic.kerml.diagram.ui.dnd.CustomDropDiagramHandlerFactory;
import com.dassault_systemes.modeler.magic.sysml.examples.dnd.CustomDragAndDropSetOwnerImpl;
import com.nomagic.magicdraw.actions.ActionsConfiguratorsManager;
import com.nomagic.magicdraw.plugins.Plugin;

/**
 * Example plugin demonstrating how to use the Cameo SysML v2 Open API.
 * <p>
 * This plugin serves as a reference implementation and can be built and run
 * using one of the following approaches:
 * <ul>
 *   <li>
 *     <b>Predefined IntelliJ IDEA configuration</b> —
 *     The environment variable {@code MAGIC_DRAW_INSTALL_DIRECTORY} must be set
 *     to the Cameo/MagicDraw installation directory.
 *   </li>
 *   <li>
 *     <b>Custom IDE setup</b> —
 *     Any IDE may be used, provided that MagicDraw and plugin dependencies are
 *     configured according to the instructions in the Cameo Developer Guide,
 *     which is distributed with the Cameo product documentation.
 *   </li>
 * </ul>
 * <p>
 * The provided {@code build.xml} Ant script can be used in both cases. When using
 * the script, ensure that the Cameo installation directory is correctly specified.
 *
 * @author Mindaugas Genutis
 */
public class SysMLv2ExamplePlugin extends Plugin
{
	@Override
	public void init()
	{
		ActionsConfiguratorsManager manager = ActionsConfiguratorsManager.getInstance();
		manager.addContainmentBrowserContextConfigurator(new SysML2SampleBrowserContextAMConfigurator());

		//Registers custom Drag and Drop handler only to diagram.
		CustomDropDiagramHandlerFactory.register(CustomDragAndDropSetOwnerImpl::new);
	}

	@Override
	public boolean close()
	{
		return true;
	}

	@Override
	public boolean isSupported()
	{
		return true;
	}
}