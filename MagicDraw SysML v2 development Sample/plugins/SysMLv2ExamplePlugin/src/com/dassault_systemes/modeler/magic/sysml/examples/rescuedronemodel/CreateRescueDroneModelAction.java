package com.dassault_systemes.modeler.magic.sysml.examples.rescuedronemodel;

import com.dassault_systemes.modeler.foundation.editing.Editing;
import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.ui.browser.actions.DefaultBrowserAction;

import javax.annotation.CheckForNull;
import java.awt.event.ActionEvent;

/**
 * @author Mindaugas Genutis
 */
public class CreateRescueDroneModelAction extends DefaultBrowserAction
{
	private static final String CREATE_RESCUE_DRONE_MODEL = "Create Rescue Drone Model";

	public CreateRescueDroneModelAction()
	{
		super(CREATE_RESCUE_DRONE_MODEL, CREATE_RESCUE_DRONE_MODEL, null, null);
	}

	@Override
	public void actionPerformed(ActionEvent e)
	{
		Namespace namespace = getSelectedNamespace();
		if (namespace != null)
		{
			RescueDroneModelCreator rescueDroneCreator = new RescueDroneModelCreator(namespace);
			Project project = Project.getProject(namespace);
			executeCommand(project, rescueDroneCreator::createRescueDroneModel);
			rescueDroneCreator.displayNestedActionsForExecuteSearchShape();
			rescueDroneCreator.displayTreeStyleFeaturesForRescueDrone();
			rescueDroneCreator.displayNestedFeaturesForEnvironmentShape();
			rescueDroneCreator.displaySwimlanesCreateNewPerformerAndInsertMissingPerformer();
			executeCommand(project, rescueDroneCreator::findAndChangeStyle);
			executeCommand(project, rescueDroneCreator::enableCompartmentOnActionsForExecuteSearchShape);
		}
	}

	private void executeCommand(Project project, Runnable runnable)
	{
		Editing.getInstance(project).execute(getName(), runnable);
	}

	@Override
	public void updateState()
	{
		setEnabled(getSelectedNamespace() != null);
	}

	@CheckForNull
	private Namespace getSelectedNamespace()
	{
		return getFirstElement() instanceof Namespace namespace ? namespace : null;
	}
}