package org.rbxslicer.curaengine;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Parsed contents of a bundled distribution's {@code manifest.properties}, written by
 * rbxslicer-curaengine's build orchestrator (see that module's {@code BuildCuraEngine}) during
 * relocation. Records exactly what this particular natives jar contains — the pinned CuraEngine
 * ref, the exact commit built, and which engine features were compiled in.
 *
 * @param version pinned CuraEngine ref this build was made from (e.g. {@code "5.13.0"})
 * @param commit CuraEngine git commit built
 * @param classifier the {@code <os>-<arch>} classifier this manifest was bundled for
 * @param enableArcus whether the engine was built with Arcus (socket-mode) support
 * @param enablePlugins whether the engine was built with plugin support
 * @param curaResourcesVersion version of the {@code cura_resources} Conan package the bundled
 *        {@code fdmprinter.def.json}/{@code fdmextruder.def.json} were pulled from
 * @param buildDate when the build/relocation ran, as an ISO-8601 instant string
 */
public record CuraEngineManifest(String version, String commit, String classifier, boolean enableArcus,
		boolean enablePlugins, String curaResourcesVersion, String buildDate)
{
	static CuraEngineManifest parse(InputStream in) throws IOException
	{
		Properties props = new Properties();
		props.load(in);
		return new CuraEngineManifest(
				props.getProperty("version", "unknown"),
				props.getProperty("commit", "unknown"),
				props.getProperty("classifier", "unknown"),
				Boolean.parseBoolean(props.getProperty("enableArcus", "false")),
				Boolean.parseBoolean(props.getProperty("enablePlugins", "false")),
				props.getProperty("curaResourcesVersion", "unknown"),
				props.getProperty("buildDate", "unknown"));
	}
}
