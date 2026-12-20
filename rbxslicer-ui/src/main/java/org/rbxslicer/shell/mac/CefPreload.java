package org.rbxslicer.shell.mac;

import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Loads the Chromium Embedded Framework while the JVM is still quiet (macOS).
 *
 * <p>Loading it swaps the process's default malloc zone, and for a moment the system zone is not
 * registered. A {@code free()} on another thread in that gap traps ({@code SIGTRAP}) and kills the
 * app. {@code CefApp.startup} loads the framework on its own thread while the rest of the
 * application is starting, so it has to be loaded before that; its later load is then a no-op.
 */
public final class CefPreload
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** Where JetBrains Runtime keeps the framework, relative to {@code java.home}. */
	private static final String FRAMEWORK = "../Frameworks/cef_server.app/Contents/Frameworks/"
		+ "Chromium Embedded Framework.framework/Chromium Embedded Framework";

	private CefPreload()
	{
	}

	/**
	 * Call first in {@code main}, before anything starts a thread. Does nothing off macOS.
	 */
	public static void load()
	{
		if (System.getProperty("os.name", "").toLowerCase().contains("mac"))
			load(Path.of(System.getProperty("java.home")));
	}

	/**
	 * @param javaHome the runtime to load the framework from
	 * @return whether it was loaded; if not, {@code CefApp.startup} loads it as before
	 */
	static boolean load(Path javaHome)
	{
		Path framework = javaHome.resolve(FRAMEWORK).normalize();
		if (!Files.isRegularFile(framework))
		{
			LOGGER.warn("No Chromium Embedded Framework at {} - not loading it early", framework);
			return false;
		}
		try
		{
			SymbolLookup.libraryLookup(framework, Arena.global());
			return true;
		}
		catch (IllegalArgumentException e)
		{
			LOGGER.warn("Could not load {} early", framework, e);
			return false;
		}
	}
}
