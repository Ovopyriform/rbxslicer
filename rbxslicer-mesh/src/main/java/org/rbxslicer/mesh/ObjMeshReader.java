package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;

/**
 * Reads Wavefront OBJ files into a {@link TriangleMesh}. Only {@code v} (vertex position) and
 * {@code f} (face) directives contribute geometry. {@code o}, {@code g} and {@code usemtl} are used
 * only by {@link #readParts(byte[])} to say which faces belong together; every other directive
 * ({@code vn}, {@code vt}, {@code vp}, {@code s}, {@code mtllib}, {@code l}, {@code p}, comments, …)
 * is recognised and discarded, and an unrecognised directive is skipped rather than rejected. The
 * {@code .mtl} file a {@code mtllib} line names is never opened.
 *
 * <p>Faces with more than 3 vertices are triangulated by fan (vertex 0 paired with each
 * consecutive edge) — correct for convex polygons, not for concave ones; proper ear-clipping is
 * out of scope. Vertex indices may be negative (relative to the current vertex count, per the OBJ
 * spec) or positive (1-based).
 *
 * <p><b>{@code read} merges every {@code o}/{@code g} block into one {@link TriangleMesh}</b> — OBJ
 * face indices are file-global and never reset at an object/group boundary, so a single running
 * vertex table covers every block. {@code readParts} instead returns one {@link ObjPart} per distinct
 * (object/group name, material) pair that has faces, in order of first appearance: the name is that
 * of the most recent {@code o} or {@code g} line, the material that of the most recent
 * {@code usemtl}, which stays in force across {@code o}/{@code g} lines.
 *
 * <p>Vertex winding order is preserved exactly as read, and — like {@link StlMeshReader} — no
 * axis remapping is applied. This deliberately does not carry over legacy {@code ObjImporter}'s
 * {@code (x, y, z) -> (x, -z, y)} Y-up remap. OBJ is conventionally authored {@code Y}-up in the
 * wild, unlike this reactor's own {@code Z}-up frame (see {@link TriangleMesh}'s javadoc and
 * {@code rbxslicer/COORDINATES.md}), so an OBJ import typically lands lying on its side —
 * correctable with an ordinary {@code rotationLean = 90} placement rather than a reader-level
 * fix-up baked in for one format's common case.
 */
public final class ObjMeshReader
{
	private ObjMeshReader()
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
		return new TriangleMesh(parse(bytes).vertices());
	}

	public static List<ObjPart> readParts(Path path) throws IOException
	{
		return readParts(Files.readAllBytes(path));
	}

	/** @param in content stream — not closed by this method */
	public static List<ObjPart> readParts(InputStream in) throws IOException
	{
		return readParts(in.readAllBytes());
	}

	/**
	 * Reads the file split by object/group and material — see the class javadoc.
	 *
	 * @return at least one part; a file naming neither yields a single part with both names {@code null}
	 * @throws MeshFormatException for the same content {@link #read(byte[])} rejects
	 */
	public static List<ObjPart> readParts(byte[] bytes) throws IOException
	{
		Parsed parsed = parse(bytes);
		int[] sizes = new int[parsed.keys().size()];
		for (int bucket : parsed.triangleBuckets())
			sizes[bucket] += 9;

		float[][] vertices = new float[sizes.length][];
		for (int i = 0; i < sizes.length; i++)
			vertices[i] = new float[sizes[i]];

		int[] filled = new int[sizes.length];
		for (int t = 0; t < parsed.triangleBuckets().length; t++)
		{
			int bucket = parsed.triangleBuckets()[t];
			System.arraycopy(parsed.vertices(), t * 9, vertices[bucket], filled[bucket], 9);
			filled[bucket] += 9;
		}

		List<ObjPart> parts = new ArrayList<>(sizes.length);
		for (int i = 0; i < sizes.length; i++)
		{
			PartKey key = parsed.keys().get(i);
			parts.add(new ObjPart(key.objectName(), key.materialName(), new TriangleMesh(vertices[i])));
		}
		return parts;
	}

	private record PartKey(String objectName, String materialName)
	{
	}

	/** Every triangle in file order, plus the index into {@code keys} of the part each belongs to. */
	private record Parsed(float[] vertices, int[] triangleBuckets, List<PartKey> keys)
	{
	}

	private static Parsed parse(byte[] bytes) throws IOException
	{
		String text = new String(bytes, StandardCharsets.UTF_8);
		if (!text.isEmpty() && text.charAt(0) == 0xFEFF)
			text = text.substring(1); // strip a leading UTF-8 BOM

		float[] verts = new float[300]; // 100 vertices, grown as needed
		int vertCount = 0;
		float[] out = new float[900]; // 100 triangles, grown as needed
		int outCount = 0;

		String objectName = null;
		String materialName = null;
		Map<PartKey, Integer> buckets = new LinkedHashMap<>();
		int[] triangleBuckets = new int[100];

		for (String line : joinLineContinuations(text.split("\\R")))
		{
			String trimmedLine = line.strip();
			StringTokenizer directiveTokenizer = new StringTokenizer(trimmedLine);
			String directive = directiveTokenizer.hasMoreTokens() ? directiveTokenizer.nextToken() : "";
			if (directive.equals("v"))
			{
				if (vertCount + 3 > verts.length)
					verts = grow(verts, vertCount + 3);

				try
				{
					for (int i = 0; i < 3; i++)
						verts[vertCount++] = Float.parseFloat(directiveTokenizer.nextToken());
				}
				catch (Exception e)
				{
					throw new MeshFormatException("Malformed OBJ vertex line: " + trimmedLine, e);
				}
			}
			else if (directive.equals("f"))
			{
				String[] tokens = new String[directiveTokenizer.countTokens()];
				for (int i = 0; i < tokens.length; i++)
					tokens[i] = directiveTokenizer.nextToken();

				if (tokens.length < 3)
					throw new MeshFormatException("OBJ face has fewer than 3 vertices: " + trimmedLine);

				int vertexCount = vertCount / 3;
				int v0 = vertexIndex(tokens[0], vertexCount, trimmedLine);
				// registered only here, so a name with no faces never becomes a part
				int bucket = buckets.computeIfAbsent(new PartKey(objectName, materialName), key -> buckets.size());
				for (int i = 1; i < tokens.length - 1; i++)
				{
					int v1 = vertexIndex(tokens[i], vertexCount, trimmedLine);
					int v2 = vertexIndex(tokens[i + 1], vertexCount, trimmedLine);

					if (outCount + 9 > out.length)
						out = grow(out, outCount + 9);
					int triangle = outCount / 9;
					if (triangle == triangleBuckets.length)
						triangleBuckets = Arrays.copyOf(triangleBuckets, triangle * 2);
					triangleBuckets[triangle] = bucket;
					outCount = appendTriangle(out, outCount, verts, v0, v1, v2);
				}
			}
			else if (directive.equals("o") || directive.equals("g"))
				objectName = argument(trimmedLine, directive);
			else if (directive.equals("usemtl"))
				materialName = argument(trimmedLine, directive);
			// everything else — vn/vt/vp/s/mtllib/l/p/#/blank/unrecognised — is a no-op
		}

		if (vertCount == 0)
			throw new MeshFormatException("OBJ file has no vertex data");
		if (outCount == 0)
			throw new MeshFormatException("OBJ file has no faces");

		return new Parsed(Arrays.copyOf(out, outCount), Arrays.copyOf(triangleBuckets, outCount / 9),
				List.copyOf(buckets.keySet()));
	}

	/** Everything after the directive, or {@code null} if there is nothing. */
	private static String argument(String line, String directive)
	{
		String rest = line.substring(directive.length()).strip();
		return rest.isEmpty() ? null : rest;
	}

	/** Resolves a {@code v}/{@code v/vt}/{@code v//vn}/{@code v/vt/vn} face token to a 0-based vertex index. */
	private static int vertexIndex(String token, int vertexCount, String faceLine) throws MeshFormatException
	{
		int slash = token.indexOf('/');
		String positionToken = slash >= 0 ? token.substring(0, slash) : token;

		int raw;
		try
		{
			raw = Integer.parseInt(positionToken);
		}
		catch (NumberFormatException e)
		{
			throw new MeshFormatException("Malformed OBJ face line: " + faceLine, e);
		}

		int index = raw < 0 ? raw + vertexCount : raw - 1;
		if (index < 0 || index >= vertexCount)
			throw new MeshFormatException(
					"OBJ face references vertex " + raw + " — only " + vertexCount + " vertices defined");
		return index;
	}

	private static int appendTriangle(float[] out, int outCount, float[] verts, int v0, int v1, int v2)
	{
		outCount = appendVertex(out, outCount, verts, v0);
		outCount = appendVertex(out, outCount, verts, v1);
		outCount = appendVertex(out, outCount, verts, v2);
		return outCount;
	}

	private static int appendVertex(float[] out, int outCount, float[] verts, int vertexIndex)
	{
		out[outCount++] = verts[vertexIndex * 3];
		out[outCount++] = verts[vertexIndex * 3 + 1];
		out[outCount++] = verts[vertexIndex * 3 + 2];
		return outCount;
	}

	/** Joins a {@code \}-terminated line onto the next — OBJ's line-continuation syntax. */
	private static List<String> joinLineContinuations(String[] lines)
	{
		List<String> joined = new ArrayList<>(lines.length);
		StringBuilder pending = null;
		for (String line : lines)
		{
			String stripped = line.stripTrailing();
			boolean continues = stripped.endsWith("\\");
			String content = continues ? stripped.substring(0, stripped.length() - 1) : line;

			if (pending == null)
				pending = new StringBuilder(content);
			else
				pending.append(' ').append(content);

			if (!continues)
			{
				joined.add(pending.toString());
				pending = null;
			}
		}
		if (pending != null)
			joined.add(pending.toString());
		return joined;
	}

	private static float[] grow(float[] array, int minSize)
	{
		int newSize = Math.max(minSize, array.length * 2);
		float[] grown = new float[newSize];
		System.arraycopy(array, 0, grown, 0, array.length);
		return grown;
	}
}
