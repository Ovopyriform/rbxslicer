package org.rbxslicer.curaengine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingSupplier;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link CuraEngineDistribution} extracts from classpath resources shaped by a
 * {@code natives-<classifier>} jar this module's own tests don't have (it's built later, in this
 * reactor's own package phase) — so these drive the package-visible test seams directly with a
 * synthetic {@code curaengine/<classifier>/...} tree on a throwaway {@link URLClassLoader},
 * exactly the shape the real natives jar produces (see BuildCuraEngine's relocate phase).
 */
class CuraEngineDistributionTest
{
	private static final String CLASSIFIER = "test-platform";

	@AfterEach
	void clearHomeOverride()
	{
		System.clearProperty(CuraEngineDistribution.HOME_PROPERTY);
	}

	@Test
	void isAvailableIsTrueWhenTheManifestResourceExists(@TempDir Path classpathRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, CLASSIFIER, "5.13.0");

		assertThat(CuraEngineDistribution.isAvailable(CLASSIFIER, loader)).isTrue();
	}

	@Test
	void isAvailableIsFalseWhenNoNativesArePresent(@TempDir Path classpathRoot) throws IOException
	{
		// nothing written under classpathRoot — an empty classpath entry
		URLClassLoader loader = new URLClassLoader(new URL[] { classpathRoot.toUri().toURL() }, null);

		assertThat(CuraEngineDistribution.isAvailable(CLASSIFIER, loader)).isFalse();
	}

	@Test
	void resolveWithNoNativesThrowsRatherThanReturningABrokenPath(@TempDir Path classpathRoot) throws MalformedURLException
	{
		URLClassLoader loader = new URLClassLoader(new URL[] { classpathRoot.toUri().toURL() }, null);

		assertThatThrownBy(() -> CuraEngineDistribution.resolve(CLASSIFIER, loader, classpathRoot.resolve("cache")))
				.isInstanceOf(IOException.class)
				.hasMessageContaining(CLASSIFIER);
	}

	@Test
	void resolveExtractsTheBundledTreeToTheCacheDirectory(@TempDir Path classpathRoot, @TempDir Path cacheRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, CLASSIFIER, "5.13.0");

		Path exe = CuraEngineDistribution.resolve(CLASSIFIER, loader, cacheRoot);

		assertThat(exe).exists();
		assertThat(Files.readString(exe)).isEqualTo("FAKE-BINARY");
		assertThat(exe.resolveSibling("lib").resolve("libFake.dylib")).exists();
		assertThat(exe.getParent().resolve(".extracted")).as("marker file recording the extraction").exists();
	}

	@Test
	void resolveSkipsReExtractionWhenAlreadyCached(@TempDir Path classpathRoot, @TempDir Path cacheRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, CLASSIFIER, "5.13.0");

		Path exe = CuraEngineDistribution.resolve(CLASSIFIER, loader, cacheRoot);
		// prove the second call didn't touch the cache: mutate the already-extracted file and
		// confirm a second resolve() leaves it alone rather than overwriting it back
		Files.writeString(exe, "MUTATED-BY-TEST");

		Path exeAgain = CuraEngineDistribution.resolve(CLASSIFIER, loader, cacheRoot);

		assertThat(exeAgain).isEqualTo(exe);
		assertThat(Files.readString(exeAgain))
				.as("cached extraction must not be redone once the marker file exists")
				.isEqualTo("MUTATED-BY-TEST");
	}

	@Test
	void resolveHonoursTheHomePropertyOverrideWithoutTouchingTheClasspathOrCache(@TempDir Path overrideHome)
	{
		System.setProperty(CuraEngineDistribution.HOME_PROPERTY, overrideHome.toString());

		Path exe = assertDoesNotThrow((ThrowingSupplier<Path>) CuraEngineDistribution::resolve);

		assertThat(exe.getParent()).isEqualTo(overrideHome);
	}

	@Test
	void resolveDefinitionsDirReturnsTheBundledFdmSchemaFiles(@TempDir Path classpathRoot, @TempDir Path cacheRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, CLASSIFIER, "5.13.0");

		Path definitionsDir = CuraEngineDistribution.resolveDefinitionsDir(CLASSIFIER, loader, cacheRoot);

		assertThat(definitionsDir.getFileName().toString()).isEqualTo("definitions");
		assertThat(Files.readString(definitionsDir.resolve("fdmprinter.def.json"))).isEqualTo("FAKE-FDM-PRINTER");
		assertThat(Files.readString(definitionsDir.resolve("fdmextruder.def.json"))).isEqualTo("FAKE-FDM-EXTRUDER");
	}

	@Test
	void macPrefersTheUniversalNativesOnEitherCpuViewWhenPresent(@TempDir Path classpathRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, "osx-universal", "5.13.0");

		// the universal app's x86_64 JVM view reports os.arch=x86_64, even on Apple silicon
		assertThat(CuraEngineDistribution.classifierFor("Mac OS X", "aarch64", loader)).isEqualTo("osx-universal");
		assertThat(CuraEngineDistribution.classifierFor("Mac OS X", "x86_64", loader)).isEqualTo("osx-universal");
	}

	@Test
	void macFallsBackToThePerArchClassifierWithoutUniversalNatives(@TempDir Path classpathRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, "osx-aarch_64", "5.13.0");

		assertThat(CuraEngineDistribution.classifierFor("Mac OS X", "aarch64", loader)).isEqualTo("osx-aarch_64");
		assertThat(CuraEngineDistribution.classifierFor("Mac OS X", "x86_64", loader)).isEqualTo("osx-x86_64");
	}

	@Test
	void universalNativesAreIgnoredOffMac(@TempDir Path classpathRoot) throws IOException
	{
		URLClassLoader loader = syntheticNatives(classpathRoot, "osx-universal", "5.13.0");

		assertThat(CuraEngineDistribution.classifierFor("Linux", "amd64", loader)).isEqualTo("linux-x86_64");
		assertThat(CuraEngineDistribution.classifierFor("Windows 11", "aarch64", loader)).isEqualTo("windows-aarch_64");
	}

	private static URLClassLoader syntheticNatives(Path classpathRoot, String classifier, String version) throws IOException
	{
		Path dir = classpathRoot.resolve("curaengine").resolve(classifier);
		Files.createDirectories(dir.resolve("lib"));
		Files.createDirectories(dir.resolve("definitions"));
		Files.writeString(dir.resolve("CuraEngine"), "FAKE-BINARY");
		Files.writeString(dir.resolve("lib").resolve("libFake.dylib"), "FAKE-LIB");
		Files.writeString(dir.resolve("definitions").resolve("fdmprinter.def.json"), "FAKE-FDM-PRINTER");
		Files.writeString(dir.resolve("definitions").resolve("fdmextruder.def.json"), "FAKE-FDM-EXTRUDER");
		Files.writeString(dir.resolve("manifest.properties"), """
				version=%s
				commit=abc1234
				classifier=%s
				enableArcus=true
				enablePlugins=false
				curaResourcesVersion=%s
				buildDate=2026-01-01T00:00:00Z
				""".formatted(version, classifier, version));

		return new URLClassLoader(new URL[] { classpathRoot.toUri().toURL() }, null);
	}
}
