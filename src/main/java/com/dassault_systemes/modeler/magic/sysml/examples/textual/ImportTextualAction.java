package com.dassault_systemes.modeler.magic.sysml.examples.textual;

import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.magic.sysml.examples.resources.SysMLv2ExampleResources;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.SessionManager;
import com.nomagic.magicdraw.ui.dialogs.MDDialogParentProvider;
import com.nomagic.ui.MDFileChooser;

import javax.annotation.CheckForNull;
import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * @author Muhammad Zeshan
 */
public class ImportTextualAction extends TextualAction
{
	private static final String ACTION_NAME = SysMLv2ExampleResources.getString("TEXTUAL_IMPORT_NAMESPACE");

	public ImportTextualAction(String group)
	{
		super(ACTION_NAME, ACTION_NAME, group);
	}

	@Override
	protected void actionPerformed(Namespace namespace)
	{
		String sysmlText = readSysMLTextFromFile();
		if (sysmlText != null && !sysmlText.isBlank())
		{
			Project project = Project.getProject(namespace);
			SessionManager.getInstance().executeInsideSession(project, SysMLv2ExampleResources.getString("IMPORT_TEXTUAL_COMMAND_NAME"),
															  () -> SysMLTextualNotationUtils.importTextual(project, sysmlText));
		}
	}

	@CheckForNull
	private static String readSysMLTextFromFile()
	{
		JFileChooser chooser = initializeTextFileChooser();
		if (JFileChooser.APPROVE_OPTION == new MDFileChooser(chooser).showOpenDialog(MDDialogParentProvider.getProvider().getDialogOwner()))
		{
			File file = chooser.getSelectedFile();
			try
			{
				// Reads the entire file into a String (UTF-8 by default)
				return Files.readString(file.toPath());
			}
			catch (IOException e)
			{
				logErrorAndNotifyUser(e);
			}
		}
		return null;
	}
}