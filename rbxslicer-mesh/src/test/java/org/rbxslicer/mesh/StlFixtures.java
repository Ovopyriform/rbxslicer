package org.rbxslicer.mesh;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Hand-assembles binary/ASCII STL byte layouts for tests, rather than committing binary blobs to
 * source control — see {@code rbxslicer-mesh}'s CLAUDE.md Testing section.
 */
final class StlFixtures
{
	private StlFixtures()
	{
	}

	/**
	 * @param triangles each element is 9 floats: {@code x1,y1,z1, x2,y2,z2, x3,y3,z3}
	 */
	static byte[] binary(float[]... triangles)
	{
		ByteBuffer buffer = ByteBuffer.allocate(80 + 4 + triangles.length * 50).order(ByteOrder.LITTLE_ENDIAN);
		buffer.position(80); // header, left zero-filled
		buffer.putInt(triangles.length);
		for (float[] triangle : triangles)
		{
			buffer.putFloat(0f).putFloat(0f).putFloat(0f); // facet normal, unused by the reader
			for (float value : triangle)
				buffer.putFloat(value);
			buffer.putShort((short) 0); // attribute byte count
		}
		return buffer.array();
	}

	/** A binary header declaring more triangles than the byte array actually holds. */
	static byte[] truncatedBinary()
	{
		byte[] full = binary(new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 });
		ByteBuffer buffer = ByteBuffer.wrap(full).order(ByteOrder.LITTLE_ENDIAN);
		buffer.putInt(80, 2); // claim 2 triangles, but only 1 is present
		return full;
	}

	static byte[] ascii(String solidName, float[]... triangles)
	{
		StringBuilder text = new StringBuilder();
		text.append("solid ").append(solidName).append('\n');
		for (float[] triangle : triangles)
		{
			text.append("  facet normal 0 0 0\n").append("    outer loop\n");
			for (int v = 0; v < 3; v++)
				text.append(String.format(Locale.ROOT, "      vertex %s %s %s%n",
						triangle[v * 3], triangle[v * 3 + 1], triangle[v * 3 + 2]));
			text.append("    endloop\n").append("  endfacet\n");
		}
		text.append("endsolid ").append(solidName).append('\n');
		return text.toString().getBytes(StandardCharsets.US_ASCII);
	}

	/** An ASCII STL prefixed with a UTF-8 BOM, as some editors write. */
	static byte[] asciiWithUtf8Bom(String solidName, float[]... triangles)
	{
		byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
		byte[] body = ascii(solidName, triangles);
		byte[] result = new byte[bom.length + body.length];
		System.arraycopy(bom, 0, result, 0, bom.length);
		System.arraycopy(body, 0, result, bom.length, body.length);
		return result;
	}

	static byte[] emptyAscii()
	{
		return "solid empty\nendsolid empty\n".getBytes(StandardCharsets.US_ASCII);
	}

	static byte[] garbage()
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (int i = 0; i < 37; i++)
			out.write(i);
		return out.toByteArray();
	}
}
