package com.dassault_systemes.modeler.magic.sysml.examples.textual;

import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.dassault_systemes.modeler.magic.sysml.examples.resources.SysMLv2ExampleResources;
import com.dassault_systemes.modeler.magic.sysml.textual.texteditor.ui.SysMLTextualNotationUtils;
import com.nomagic.magicdraw.ui.dialogs.MDDialogParentProvider;
import com.nomagic.ui.MDFileChooser;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * @author Muhammad Zeshan
 */
public class ExportTextualAction extends TextualAction
{
	private static final String ACTION_NAME = SysMLv2ExampleResources.getString("TEXTUAL_EXPORT_NAMESPACE");

	public ExportTextualAction(String group)
	{
		super(ACTION_NAME, ACTION_NAME, group);
	}

	@Override
	protected void actionPerformed(Namespace namespace)
	{
		String sysmlText = SysMLTextualNotationUtils.exportTextual(namespace);
		if (sysmlText != null && !sysmlText.isEmpty())
		{
			writeSysMLTextToFile(sysmlText);
		}
	}

	private static void writeSysMLTextToFile(String sysmlText)
	{
		JFileChooser chooser = initializeTextFileChooser();
		if (JFileChooser.APPROVE_OPTION == new MDFileChooser(chooser).showSaveDialog(MDDialogParentProvider.getProvider().getDialogOwner()))
		{
			File file = ensureFileHasExtension(chooser);
			if (!file.exists() || overwriteFile(file))
			{
				try
				{
					// Writes the string to the file (creates or overwrites)
					Files.write(file.toPath(), sysmlText.getBytes());
				}
				catch (IOException e)
				{
					logErrorAndNotifyUser(e);
				}
			}
		}
	}

	private static File ensureFileHasExtension(JFileChooser chooser)
	{
		File selectedFile = chooser.getSelectedFile();
		// Get the currently active filter in the dialog
		javax.swing.filechooser.FileFilter activeFilter = chooser.getFileFilter();

		if (activeFilter instanceof FileNameExtensionFilter)
		{
			String[] extensions = ((FileNameExtensionFilter) activeFilter).getExtensions();
			String primaryExt = extensions[0];

			String path = selectedFile.getAbsolutePath();
			if (!path.toLowerCase().endsWith("." + primaryExt.toLowerCase()))
			{
				selectedFile = new File(path + "." + primaryExt);
			}
		}
		return selectedFile;
	}
}