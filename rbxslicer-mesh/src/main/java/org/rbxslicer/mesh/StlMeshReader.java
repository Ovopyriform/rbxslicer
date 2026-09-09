package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringTokenizer;

/**
 * Reads binary and ASCII STL files into a {@link TriangleMesh}. STL has no fixed magic number —
 * both variants may begin with the text {@code "solid"} — so format detection follows the
 * standard heuristic every STL reader uses: a binary file's declared triangle count (the
 * little-endian {@code uint32} at byte offset 80) must make the file's total length exactly
 * {@code 84 + 50 * triangleCount} (an 80-byte header, a 4-byte count, then 50 bytes per
 * triangle — 12 little-endian {@code float32}s for the normal and 3 vertices, plus a 2-byte
 * attribute byte count). A file failing that arithmetic check is parsed as ASCII instead.
 *
 * <p>Vertex winding order is preserved exactly as read — this reader does not reorder, cull
 * degenerate triangles, or validate normals, and applies no axis remapping. STL is conventionally
 * authored {@code Z}-up in the wild, matching this reactor's own frame (see {@link TriangleMesh}'s
 * javadoc and {@code rbxslicer-parent/COORDINATES.md}), so this is usually a no-op in practice; a
 * file that isn't {@code Z}-up imports lying on its side, correctable with an ordinary
 * {@code rotationLean}/{@code rotationTwist} placement rather than a reader-level fix-up.
 */
public final class StlMeshReader
{
	private static final int BINARY_HEADER_BYTES = 80;
	private static final int BINARY_TRIANGLE_BYTES = 50;

	private StlMeshReader()
	{
	}

	public static TriangleMesh read(Path path) throws IOException
	{
		byte[] bytes = Files.readAllBytes(path);
		return read(bytes);
	}

	/** @param in content stream, e.g. from {@link org.rbxslicer.project.api.IProjectModel#openContent()} — not closed by this method */
	public static TriangleMesh read(InputStream in) throws IOException
	{
		return read(in.readAllBytes());
	}

	public static TriangleMesh read(byte[] bytes) throws IOException
	{
		if (bytes.length >= BINARY_HEADER_BYTES + 4)
		{
			long declaredTriangleCount = readUnsignedInt32LE(bytes, BINARY_HEADER_BYTES);
			long expectedBinaryLength = BINARY_HEADER_BYTES + 4L + BINARY_TRIANGLE_BYTES * declaredTriangleCount;
			if (expectedBinaryLength == bytes.length)
				return readBinary(bytes, (int) declaredTriangleCount);
		}

		return readAscii(bytes);
	}

	private static TriangleMesh readBinary(byte[] bytes, int triangleCount) throws IOException
	{
		if (triangleCount == 0)
			throw new MeshFormatException("Binary STL declares zero triangles");

		ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		buffer.position(BINARY_HEADER_BYTES + 4);

		float[] vertices = new float[triangleCount * 9];
		int out = 0;
		for (int t = 0; t < triangleCount; t++)
		{
			buffer.position(buffer.position() + 12); // skip the facet normal (3 floats) — not read
			for (int v = 0; v < 9; v++)
				vertices[out++] = buffer.getFloat();
			buffer.position(buffer.position() + 2); // skip the attribute byte count
		}

		return new TriangleMesh(vertices);
	}

	private static boolean startsWithUtf8Bom(byte[] bytes)
	{
		if (bytes.length < UTF8_BOM.length)
			return false;
		for (int i = 0; i < UTF8_BOM.length; i++)
			if (bytes[i] != UTF8_BOM[i])
				return false;
		return true;
	}

	private static long readUnsignedInt32LE(byte[] bytes, int offset)
	{
		return (bytes[offset] & 0xFFL)
				| ((bytes[offset + 1] & 0xFFL) << 8)
				| ((bytes[offset + 2] & 0xFFL) << 16)
				| ((bytes[offset + 3] & 0xFFL) << 24);
	}

	private static final byte[] UTF8_BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

	private static TriangleMesh readAscii(byte[] bytes) throws IOException
	{
		// Strip a leading UTF-8 BOM at the byte level, before US_ASCII decoding mangles each of
		// its 3 bytes into a separate replacement character that stripLeading() wouldn't remove.
		int bomLength = startsWithUtf8Bom(bytes) ? UTF8_BOM.length : 0;
		String text = new String(bytes, bomLength, bytes.length - bomLength, StandardCharsets.US_ASCII);
		String trimmed = text.stripLeading();
		if (!trimmed.regionMatches(true, 0, "solid", 0, 5))
			throw new MeshFormatException(
					"Not a recognised STL file — binary triangle count doesn't match file length, and content doesn't start with 'solid'");

		List<Float> values = new ArrayList<>();
		for (String line : text.split("\\R"))
		{
			String trimmedLine = line.strip();
			if (!trimmedLine.toLowerCase(Locale.ROOT).startsWith("vertex"))
				continue;

			StringTokenizer tokenizer = new StringTokenizer(trimmedLine);
			tokenizer.nextToken(); // "vertex"
			try
			{
				for (int i = 0; i < 3; i++)
					values.add(Float.parseFloat(tokenizer.nextToken()));
			}
			catch (Exception e)
			{
				throw new MeshFormatException("Malformed ASCII STL vertex line: " + trimmedLine, e);
			}
		}

		if (values.isEmpty())
			throw new MeshFormatException("ASCII STL has no vertex data");
		if (values.size() % 9 != 0)
			throw new MeshFormatException("ASCII STL vertex count (" + values.size() / 3
					+ ") is not a multiple of 3 — incomplete triangle");

		float[] vertices = new float[values.size()];
		for (int i = 0; i < vertices.length; i++)
			vertices[i] = values.get(i);

		return new TriangleMesh(vertices);
	}
}
