package org.rbxslicer.mesh;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StepMeshReaderTest
{
	private static final String TWO_PARTS = "part lid 0\npart - 5\n";

	@TempDir
	Path tempDir;

	@BeforeEach
	void fakeTheHelper() throws IOException
	{
		FakeStep2Mesh.install(tempDir);
	}

	@AfterEach
	void restoreTheHelper()
	{
		FakeStep2Mesh.uninstall();
	}

	@Test
	void readPartsKeepsTheHelpersOrderAndNames() throws IOException
	{
		List<StepPart> parts = StepMeshReader.readParts(step(TWO_PARTS));

		assertThat(parts).extracting(StepPart::name).containsExactly("lid", null);
		assertThat(parts.get(1).mesh().bounds().minX()).isEqualTo(5f);
	}

	@Test
	void readMergesEveryPartIntoOneMesh() throws IOException
	{
		assertThat(StepMeshReader.read(step(TWO_PARTS)).triangleCount()).isEqualTo(2);
	}

	@Test
	void readsFromBytesAndStreamsToo() throws IOException
	{
		byte[] bytes = TWO_PARTS.getBytes(StandardCharsets.UTF_8);

		assertThat(StepMeshReader.read(bytes).triangleCount()).isEqualTo(2);
		assertThat(StepMeshReader.read(new ByteArrayInputStream(bytes)).triangleCount()).isEqualTo(2);
	}

	@Test
	void rejectsAFileTheHelperRejectsWithItsReason() throws IOException
	{
		Path source = step("fail not a readable STEP file\n");

		assertThatThrownBy(() -> StepMeshReader.read(source))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("not a readable STEP file")
				.hasMessageNotContaining("chatter");
	}

	/** Far more than a pipe holds in both directions, which deadlocks unless every pipe is serviced. */
	@Test
	void pipesInputAndOutputLargerThanAPipeHolds() throws IOException
	{
		String script = "part lid 0\n".repeat(5_000) + "# padding\n".repeat(100_000);

		assertThat(StepMeshReader.readParts(script.getBytes(StandardCharsets.UTF_8))).hasSize(5_000);
	}

	@Test
	void keepsTheReasonWhenTheHelperStopsReadingEarly() throws IOException
	{
		String script = "fail unsupported schema\n" + "# padding\n".repeat(500_000);

		assertThatThrownBy(() -> StepMeshReader.read(script.getBytes(StandardCharsets.UTF_8)))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("unsupported schema");
	}

	@Test
	void readsAFileWhoseNameNoCommandLineCouldCarryAsIs() throws IOException
	{
		// Windows forbids '"' in a file name; its own command-line hazards (& % ^ ') stand in there.
		String name = System.getProperty("os.name").startsWith("Windows")
				? "Gehäuse '1' & 50% ^ 部品.step"
				: "Gehäuse \"1\" 部品.step";
		Path source = Files.writeString(tempDir.resolve(name), TWO_PARTS);

		assertThat(StepMeshReader.readParts(source)).hasSize(2);
	}

	@Test
	void aRebuiltHelperIsNotShadowedByTheCachedOne() throws IOException
	{
		Path natives = tempDir.resolve("natives/occt/linux-x86_64");
		Files.createDirectories(natives);
		try (var loader = new java.net.URLClassLoader(
				new java.net.URL[] { tempDir.resolve("natives").toUri().toURL() }, null))
		{
			Files.writeString(natives.resolve("manifest.properties"), "version=7.9.1\nsha256=aaaaaaaaaaaaaaaa\n");
			Files.writeString(natives.resolve("step2mesh"), "old");
			StepHelper.extract("linux-x86_64", loader, tempDir.resolve("cache"));
			Files.writeString(natives.resolve("manifest.properties"), "version=7.9.1\nsha256=bbbbbbbbbbbbbbbb\n");
			Files.writeString(natives.resolve("step2mesh"), "new");

			assertThat(StepHelper.extract("linux-x86_64", loader, tempDir.resolve("cache"))).hasContent("new");
		}
	}

	@Test
	void saysSoWhenStepSupportIsNotInstalled()
	{
		assertThatThrownBy(() -> StepHelper.extract("no-such-platform", getClass().getClassLoader(), tempDir))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("not installed");
	}

	@Test
	void extractsTheBundledHelperFromTheClasspath() throws IOException
	{
		Path natives = tempDir.resolve("natives/occt/linux-x86_64");
		Files.createDirectories(natives);
		Files.writeString(natives.resolve("manifest.properties"), "version=7.9.1\n");
		Files.writeString(natives.resolve("step2mesh"), "helper");

		try (var loader = new java.net.URLClassLoader(
				new java.net.URL[] { tempDir.resolve("natives").toUri().toURL() }, null))
		{
			Path executable = StepHelper.extract("linux-x86_64", loader, tempDir.resolve("cache"));

			assertThat(executable).hasContent("helper").isExecutable();
			assertThat(executable.getParent().getFileName()).hasToString("7.9.1-linux-x86_64");
		}
	}

	@Test
	void extractsTheLibrariesTheManifestListsBesideTheHelper() throws IOException
	{
		Path natives = tempDir.resolve("natives/occt/windows-x86_64");
		Files.createDirectories(natives);
		Files.writeString(natives.resolve("manifest.properties"),
				"version=7.9.1\nlibraries=msvcp140.dll, vcruntime140.dll\n");
		Files.writeString(natives.resolve("step2mesh.exe"), "helper");
		Files.writeString(natives.resolve("msvcp140.dll"), "msvcp");
		Files.writeString(natives.resolve("vcruntime140.dll"), "vcruntime");

		try (var loader = new java.net.URLClassLoader(
				new java.net.URL[] { tempDir.resolve("natives").toUri().toURL() }, null))
		{
			Path executable = StepHelper.extract("windows-x86_64", loader, tempDir.resolve("cache"));

			assertThat(executable).hasContent("helper");
			assertThat(executable.resolveSibling("msvcp140.dll")).hasContent("msvcp");
			assertThat(executable.resolveSibling("vcruntime140.dll")).hasContent("vcruntime");

			// A library lost from an existing extraction is restored, not silently missing.
			Files.delete(executable.resolveSibling("vcruntime140.dll"));
			StepHelper.extract("windows-x86_64", loader, tempDir.resolve("cache"));
			assertThat(executable.resolveSibling("vcruntime140.dll")).hasContent("vcruntime");
		}
	}

	@Test
	void saysSoWhenAListedLibraryIsMissing() throws IOException
	{
		Path natives = tempDir.resolve("natives/occt/windows-x86_64");
		Files.createDirectories(natives);
		Files.writeString(natives.resolve("manifest.properties"), "version=7.9.1\nlibraries=msvcp140.dll\n");
		Files.writeString(natives.resolve("step2mesh.exe"), "helper");

		try (var loader = new java.net.URLClassLoader(
				new java.net.URL[] { tempDir.resolve("natives").toUri().toURL() }, null))
		{
			assertThatThrownBy(() -> StepHelper.extract("windows-x86_64", loader, tempDir.resolve("cache")))
					.isInstanceOf(MeshFormatException.class)
					.hasMessageContaining("msvcp140.dll is missing");
		}
	}

	private Path step(String script) throws IOException
	{
		return Files.writeString(tempDir.resolve("part.step"), script);
	}
}
