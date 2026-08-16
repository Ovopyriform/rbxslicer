package org.rbxslicer.curaengine.arcus;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives {@link ArcusClient} against {@link FakeCuraEngineMain} — a real child process, spawned
 * and connected to exactly the way {@link ArcusClient} would spawn and connect to a real
 * CuraEngine — proving the process-spawn/listen/accept/send/receive plumbing end to end without
 * needing a native CuraEngine binary or a full settings profile (see {@link FakeCuraEngineMain}'s
 * Javadoc). {@link org.rbxslicer.curaengine.CuraEngineSmokeIT} is the complementary real-binary
 * check (native profile only, `help` output only, no slice).
 */
class ArcusClientTest
{
	@Test
	void sliceDrivesARealProcessOverTheRealWireProtocolAndAssemblesTheResult(@TempDir Path tempDir) throws Exception
	{
		Path fakeEngine = writeFakeEngineLauncher(tempDir);
		ArcusClient client = new ArcusClient(fakeEngine);

		List<Double> progressReports = new ArrayList<>();
		SliceRequest request = new SliceRequest(
				List.of(new ArcusMesh("cube", new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 }, java.util.Map.of())),
				java.util.Map.of("layer_height", "0.2"),
				List.of(new ArcusExtruderSettings(0, java.util.Map.of("material_diameter", "1.75"))),
				"test");

		SliceResult result = client.slice(request, progressReports::add);

		assertThat(progressReports).containsExactly(0.5);
		assertThat(result.gcode()).isEqualTo("; prefix\nG28\n");
		assertThat(result.estimates().getTimeInsetX()).isEqualTo(12.5f);
		assertThat(result.exitCode()).isZero();
	}

	/**
	 * A native launcher script (shell on macOS/Linux, batch on Windows) that runs
	 * {@link FakeCuraEngineMain} in a child JVM with this test JVM's own classpath — needed
	 * because {@link ArcusClient#slice} launches {@code curaEngineExecutable} directly via
	 * {@code ProcessBuilder}, the same way it launches a real {@code CuraEngine} binary, not
	 * through a shell.
	 */
	private static Path writeFakeEngineLauncher(Path dir) throws IOException
	{
		String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classpath = testClasspath();
		boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");

		if (windows)
		{
			Path script = dir.resolve("fake-curaengine.bat");
			Files.writeString(script, "@echo off\r\n\"" + javaBin + "\" -cp \"" + classpath + "\" "
					+ FakeCuraEngineMain.class.getName() + " %*\r\n");
			return script;
		}

		Path script = dir.resolve("fake-curaengine.sh");
		Files.writeString(script, "#!/bin/sh\nexec \"" + javaBin + "\" -cp \"" + classpath + "\" "
				+ FakeCuraEngineMain.class.getName() + " \"$@\"\n");
		Files.setPosixFilePermissions(script, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
				PosixFilePermission.OWNER_EXECUTE));
		return script;
	}

	/**
	 * {@code java.class.path} is unreliable here — Surefire runs this module's tests on the
	 * module path (this module has a {@code module-info.java}), not the classpath, so that
	 * system property can be empty or incomplete. Deriving the classpath from each dependency's
	 * own loaded {@link Class}'s code-source location works regardless of which path the current
	 * JVM was launched on.
	 */
	private static String testClasspath()
	{
		Set<Path> entries = new LinkedHashSet<>();
		for (Class<?> marker : new Class<?>[] { FakeCuraEngineMain.class, cura.proto.Cura.class,
				com.google.protobuf.Message.class, org.apache.logging.log4j.Logger.class,
				org.apache.logging.log4j.core.LoggerContext.class })
		{
			entries.add(codeSourceLocation(marker));
		}
		return entries.stream().map(Path::toString).collect(Collectors.joining(java.io.File.pathSeparator));
	}

	private static Path codeSourceLocation(Class<?> type)
	{
		CodeSource codeSource = type.getProtectionDomain().getCodeSource();
		if (codeSource == null)
		{
			throw new IllegalStateException("no code source for " + type + " — can't build the fake engine's classpath");
		}
		try
		{
			return Path.of(codeSource.getLocation().toURI());
		}
		catch (URISyntaxException e)
		{
			throw new IllegalStateException(e);
		}
	}
}
