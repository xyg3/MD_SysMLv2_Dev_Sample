package com.dassault_systemes.modeler.magic.sysml.examples.textual;

import com.dassault_systemes.modeler.kerml.model.kerml.Namespace;
import com.nomagic.magicdraw.core.Application;
import com.nomagic.magicdraw.core.GUILog;
import com.nomagic.magicdraw.resources.DialogResource;
import com.nomagic.magicdraw.ui.browser.actions.DefaultBrowserAction;

import javax.annotation.CheckForNull;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.event.ActionEvent;
import java.io.File;

/**
 * @author Muhammad Zeshan
 */
abstract class TextualAction extends DefaultBrowserAction
{
	private static final String SYSML_FILE_EXTENSION = "sysml";

	protected TextualAction(@CheckForNull String actionID, @CheckForNull String actionName, @CheckForNull String group)
	{
		super(actionID, actionName, null, group);
	}

	@Override
	public final void actionPerformed(@CheckForNull ActionEvent e)
	{
		Namespace namespace = getSelectedNamespace();
		if (namespace != null)
		{
			actionPerformed(namespace);
		}
	}

	protected abstract void actionPerformed(Namespace namespace);

	@Override
	public final void updateState()
	{
		setEnabled(getSelectedNamespace() != null);
	}

	@CheckForNull
	private Namespace getSelectedNamespace()
	{
		return getFirstElement() instanceof Namespace namespace ? namespace : null;
	}

	protected static JFileChooser initializeTextFileChooser()
	{
		JFileChooser fileChooser = new JFileChooser();
		// Create a filter for sysml files
		FileNameExtensionFilter filter = new FileNameExtensionFilter("SysMLv2 Files (*." + SYSML_FILE_EXTENSION + ")", SYSML_FILE_EXTENSION);
		fileChooser.setFileFilter(filter);
		return fileChooser;
	}

	/**
	 * Show question dialog if file exists, return true if overwrite file.
	 *
	 * @param file file which exists
	 * @return true if user selected to overwrite.
	 */
	public static boolean overwriteFile(File file)
	{
		String message = DialogResource.getString("FILE_ALREADY_EXIST_QUESTION", file.getAbsolutePath());
		return Application.getInstance().getGUILog().showQuestion(message);
	}

	protected static void logErrorAndNotifyUser(Exception e)
	{
		GUILog guiLog = Application.getInstance().getGUILog();
		guiLog.log(e.getMessage());
		guiLog.showError(e.getMessage());
	}
}