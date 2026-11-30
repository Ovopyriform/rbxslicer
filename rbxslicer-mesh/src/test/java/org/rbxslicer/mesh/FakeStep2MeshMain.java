package org.rbxslicer.mesh;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Stands in for the native {@code step2mesh}: STEP on stdin, the same output stream on stdout, run as
 * a real child process. The "STEP" input is a script, one directive per line: {@code part <name|-> <x>}
 * emits a one-triangle part whose first vertex is at {@code x}; {@code fail <message>} reports it and
 * exits non-zero at once, without reading the rest. Anything else is ignored.
 */
public final class FakeStep2MeshMain
{
	private FakeStep2MeshMain()
	{
	}

	public static void main(String[] args) throws Exception
	{
		List<String[]> parts = new ArrayList<>();
		BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		for (String line = input.readLine(); line != null; line = input.readLine())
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

		ByteBuffer out = ByteBuffer.allocate(1 << 20).order(ByteOrder.LITTLE_ENDIAN);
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
		System.out.write(bytes);
		System.out.flush();
	}
}
