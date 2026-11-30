package org.rbxslicer.browser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Stands in for the native {@code step2mesh} (see {@code rbxslicer-mesh}'s {@code StepHelper}), run
 * as a real child process: STEP on stdin, mesh on stdout. The "STEP" input is a script: each {@code part <name|-> <x>} line emits a
 * closed 10 mm box at {@code x}; {@code fail <message>} reports it and exits non-zero.
 */
public final class FakeStep2MeshMain
{
	private static final String EXECUTABLE_PROPERTY = "rbxslicer.step2mesh.executable";

	private FakeStep2MeshMain()
	{
	}

	/** Points the STEP reader at this class; the caller undoes it with {@link #uninstall()}. */
	static void install(Path directory) throws Exception
	{
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Path classes = Path.of(FakeStep2MeshMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
		Path script = directory.resolve(windows ? "fake-step2mesh.bat" : "fake-step2mesh.sh");
		String command = "\"" + java + "\" -cp \"" + classes + "\" " + FakeStep2MeshMain.class.getName();
		Files.writeString(script, windows ? "@echo off\r\n" + command + " %*\r\n" : "#!/bin/sh\nexec " + command + " \"$@\"\n");
		script.toFile().setExecutable(true);
		System.setProperty(EXECUTABLE_PROPERTY, script.toString());
	}

	static void uninstall()
	{
		System.clearProperty(EXECUTABLE_PROPERTY);
	}

	public static void main(String[] args) throws Exception
	{
		List<String> lines = new String(System.in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		for (String line : lines)
			if (line.startsWith("fail "))
			{
				System.err.println(line.substring(5));
				System.exit(1);
			}
		List<String[]> parts = lines.stream().filter(line -> line.startsWith("part ")).map(line -> line.split(" ")).toList();

		int[][] faces = { { 0, 2, 1 }, { 0, 3, 2 }, { 4, 5, 6 }, { 4, 6, 7 }, { 0, 1, 5 }, { 0, 5, 4 },
				{ 1, 2, 6 }, { 1, 6, 5 }, { 2, 3, 7 }, { 2, 7, 6 }, { 3, 0, 4 }, { 3, 4, 7 } };
		ByteBuffer out = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);
		out.put("RBXM".getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(parts.size());
		for (String[] part : parts)
		{
			byte[] name = part[1].equals("-") ? new byte[0] : part[1].getBytes(StandardCharsets.UTF_8);
			out.putInt(name.length).put(name).putInt(faces.length);
			float x = Float.parseFloat(part[2]);
			float[][] c = { { x, 0, 0 }, { x + 10, 0, 0 }, { x + 10, 10, 0 }, { x, 10, 0 },
					{ x, 0, 10 }, { x + 10, 0, 10 }, { x + 10, 10, 10 }, { x, 10, 10 } };
			for (int[] face : faces)
				for (int corner : face)
					for (float value : c[corner])
						out.putFloat(value);
		}
		byte[] bytes = new byte[out.position()];
		out.flip().get(bytes);
		System.out.write(bytes);
		System.out.flush();
	}
}
