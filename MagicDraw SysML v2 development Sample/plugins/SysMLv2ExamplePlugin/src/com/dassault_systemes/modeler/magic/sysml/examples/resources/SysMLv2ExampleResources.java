package com.dassault_systemes.modeler.magic.sysml.examples.resources;

import com.nomagic.annotation.Used;
import com.nomagic.magicdraw.resources.ResourceManager;

import java.text.MessageFormat;

/**
 * @author Muhammad Zeshan
 */
public class SysMLv2ExampleResources
{
	private static final String BUNDLE_NAME = SysMLv2ExampleResources.class.getPackage().getName() + ".resources";

	public static String getString(String key)
	{
		return ResourceManager.getStringFor(key, BUNDLE_NAME, SysMLv2ExampleResources.class.getClassLoader());
	}

	@Used
	public static String getStringFor(String key, Object... args)
	{
		String ret = getString(key);
		ret = ret.replace("'", "''");
		return MessageFormat.format(ret, args);
	}
}