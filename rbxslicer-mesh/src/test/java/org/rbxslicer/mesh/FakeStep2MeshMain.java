package org.rbxslicer.mesh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Stands in for the native {@code step2mesh}: same arguments, same output stream, run as a real
 * child process. The "STEP" input is a script, one directive per line: {@code part <name|-> <x>}
 * emits a one-triangle part whose first vertex is at {@code x}; {@code fail <message>} reports it
 * and exits non-zero. Anything else is ignored.
 */
public final class FakeStep2MeshMain
{
	private FakeStep2MeshMain()
	{
	}

	public static void main(String[] args) throws Exception
	{
		List<String[]> parts = new ArrayList<>();
		for (String line : Files.readAllLines(Path.of(args[0])))
		{
			if (line.startsWith("fail "))
			{
				System.err.println("chatter before the reason");
				System.err.println(line.substring(5));
				System.exit(1);
			}
			if (line.startsWith("part "))
				parts.add(line.split(" "));
		}

		ByteBuffer out = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);
		out.put("RBXM".getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(parts.size());
		for (String[] part : parts)
		{
			byte[] name = part[1].equals("-") ? new byte[0] : part[1].getBytes(StandardCharsets.UTF_8);
			out.putInt(name.length).put(name).putInt(1);
			float x = Float.parseFloat(part[2]);
			for (float value : new float[] { x, 0, 0, x + 1, 0, 0, x, 1, 0 })
				out.putFloat(value);
		}
		byte[] bytes = new byte[out.position()];
		out.flip().get(bytes);
		Files.write(Path.of(args[1]), bytes);
	}
}
