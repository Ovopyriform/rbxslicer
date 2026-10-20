package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.data.EngineInfo;
import org.rbxslicer.project.data.GcodeSettingsData;

/**
 * Projects run on their own threads and a slice worker rewrites an archive while its project's
 * thread reads it: opening two ZIP file systems on one {@code .rbxproj} must never fail or yield a
 * half-written view.
 */
class ArchiveLocksTest {

	private static final byte[] CONTENT = "solid A\nendsolid A".getBytes(StandardCharsets.UTF_8);

	@Test
	void concurrentWritesAndReadsOfOneArchive_neverFailOrSeeATornArchive(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("part.stl");
		Files.write(source, CONTENT);
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Contended");
		project.addModel(factory.createModel(source, "part"));
		Path archive = tempDir.resolve("contended.rbxproj");
		new RbxprojWriter().write(project, archive);

		RbxprojReader reader = new RbxprojReader(factory, tempDir);
		ExecutorService pool = Executors.newFixedThreadPool(8);
		try {
			List<Future<Boolean>> results = new ArrayList<>();
			for (int i = 0; i < 4; i++)
				results.add(pool.submit(repeat(40, () -> {
					new RbxprojWriter().write(project, archive);
					return true;
				})));
			for (int i = 0; i < 4; i++)
				results.add(pool.submit(repeat(40, () -> {
					IProject loaded = reader.read(archive);
					return loaded != null
							&& "Contended".equals(loaded.getProjectName())
							&& loaded.getTopLevelModels().size() == 1
							&& reader.readMetadata(archive).isPresent();
				})));

			for (Future<Boolean> result : results)
				assertThat(result.get(60, TimeUnit.SECONDS)).as("every read/write succeeded").isTrue();
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void readGcode_twoCallsGetDistinctFiles_soOneCallersCleanupCannotDeleteAnothersCopy(@TempDir Path tempDir) throws Exception {
		Path archive = tempDir.resolve("sliced.rbxproj");
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Sliced");
		new RbxprojWriter().write(project, archive);
		Path gcode = tempDir.resolve("in.gcode");
		Files.writeString(gcode, "G28\n");
		new RbxprojWriter().updateGcode(archive, gcode,
				new GcodeSettingsData(RbxprojFile.GCODE_SETTINGS_VERSION, "2026-08-16T09:00:00Z", "RBX01", "RBX01-DM",
						"draft", "sha256:profile", "sha256:test", List.of(), false, new EngineInfo("5.13.0", "abc123")),
				new RbxPrintProfile("draft", "Sample", "RBX01-SM", Map.of("layer_height", 0.2), List.of(), Map.of()));
		RbxprojReader reader = new RbxprojReader(factory, tempDir.resolve("tmp"));

		Path first = reader.readGcode(archive).orElseThrow();
		Path second = reader.readGcode(archive).orElseThrow();

		assertThat(first).isNotEqualTo(second);
		Files.delete(first);
		assertThat(second).exists();
	}

	private static Callable<Boolean> repeat(int times, Callable<Boolean> action) {
		return () -> {
			boolean ok = true;
			for (int i = 0; i < times; i++)
				ok &= action.call();
			return ok;
		};
	}
}
