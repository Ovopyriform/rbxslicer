package org.rbxslicer.curaengine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs {@link CuraEngineDistribution} against this module's own just-packaged
 * {@code natives-<classifier>} jar (not a synthetic tree — see {@link CuraEngineDistributionTest}
 * for that), proving the extraction API works end to end against a real relocated build.
 *
 * <p>Native profile only ({@code mvn verify -Pnative}): needs the jar this same reactor's
 * {@code package} phase just produced, whose path/classifier the pom passes in as system
 * properties (see the failsafe plugin config).
 */
class CuraEngineSmokeIT
{
	@TempDir
	private Path cacheRoot;

	@Test
	void resolvedExecutableRunsAndReportsThePinnedVersion() throws IOException, InterruptedException
	{
		String nativesJar = System.getProperty("curaengine.nativesJar");
		String classifier = System.getProperty("curaengine.testClassifier");
		assumeTrue(nativesJar != null && classifier != null,
				"curaengine.nativesJar/curaengine.testClassifier not set — run via `mvn verify -Pnative`");

		Path jarPath = Path.of(nativesJar);
		assumeTrue(java.nio.file.Files.exists(jarPath), "natives jar not built: " + jarPath);

		try (URLClassLoader loader = new URLClassLoader(new java.net.URL[] { jarPath.toUri().toURL() }, null))
		{
			assertThat(CuraEngineDistribution.isAvailable(classifier, loader)).isTrue();

			CuraEngineManifest manifest = CuraEngineDistribution.manifest(classifier, loader);
			assertThat(manifest.classifier()).isEqualTo(classifier);

			Path exe = CuraEngineDistribution.resolve(classifier, loader, cacheRoot);

			Process process = new ProcessBuilder(exe.toString(), "help")
					.redirectErrorStream(true)
					.start();
			String output = new String(process.getInputStream().readAllBytes());
			int exit = process.waitFor();

			assertThat(exit).isZero();
			assertThat(output).contains("Cura_SteamEngine version " + manifest.version());

			Path definitionsDir = CuraEngineDistribution.resolveDefinitionsDir(classifier, loader, cacheRoot);
			assertThat(definitionsDir.resolve("fdmprinter.def.json")).isNotEmptyFile();
			assertThat(definitionsDir.resolve("fdmextruder.def.json")).isNotEmptyFile();
		}
	}
}
