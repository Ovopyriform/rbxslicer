package org.rbxslicer;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * App version/build metadata, read once from {@code build-info.properties} — a resource
 * Maven-filters at build time from {@code rbxslicer-build}'s {@code project.version} and
 * {@code rbxslicer-curaengine.version} plus this module's own {@code build.timestamp} property (see
 * {@code pom.xml}'s {@code <resources>} block). Used by {@link org.rbxslicer.shell.AboutDialog}.
 *
 * <p>A missing resource or key is logged and falls back to {@link #UNKNOWN} rather than throwing —
 * About information is display-only and must never be able to crash the app.
 */
public final class BuildInfo
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String UNKNOWN = "—"; // em dash

	private static final Properties PROPERTIES = load();

	private BuildInfo() {}

	/** The app version, e.g. {@code "1.0-SNAPSHOT"}. */
	public static String version()
	{
		return PROPERTIES.getProperty("version", UNKNOWN);
	}

	/** The build timestamp, e.g. {@code "20260909.1204"}. */
	public static String build()
	{
		return PROPERTIES.getProperty("build", UNKNOWN);
	}

	/** The pinned CuraEngine ref this build was made against, e.g. {@code "5.13.0"}. */
	public static String curaEngineVersion()
	{
		return PROPERTIES.getProperty("curaEngineVersion", UNKNOWN);
	}

	private static Properties load()
	{
		Properties properties = new Properties();
		try (InputStream in = BuildInfo.class.getResourceAsStream("/build-info.properties"))
		{
			if (in == null)
			{
				LOGGER.warn("build-info.properties not found on the classpath");
				return properties;
			}
			properties.load(in);
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read build-info.properties", e);
		}
		return properties;
	}
}
