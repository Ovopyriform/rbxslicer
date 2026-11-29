package org.rbxslicer.mesh;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Points {@link StepHelper} at {@link FakeStep2MeshMain} through a native launcher script, the way
 * {@code rbxslicer-curaengine}'s {@code ArcusClientTest} fakes CuraEngine.
 */
final class FakeStep2Mesh
{
	private FakeStep2Mesh()
	{
	}

	/** Sets the override property; the caller clears it with {@link #uninstall()}. */
	static void install(Path directory) throws IOException
	{
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classes;
		try
		{
			classes = Path.of(FakeStep2MeshMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
		}
		catch (URISyntaxException ex)
		{
			throw new IllegalStateException(ex);
		}

		boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
		Path script = directory.resolve(windows ? "fake-step2mesh.bat" : "fake-step2mesh.sh");
		String command = "\"" + java + "\" -cp \"" + classes + "\" " + FakeStep2MeshMain.class.getName();
		Files.writeString(script, windows ? "@echo off\r\n" + command + " %*\r\n" : "#!/bin/sh\nexec " + command + " \"$@\"\n");
		script.toFile().setExecutable(true);
		System.setProperty(StepHelper.EXECUTABLE_PROPERTY, script.toString());
	}

	static void uninstall()
	{
		System.clearProperty(StepHelper.EXECUTABLE_PROPERTY);
	}
}
