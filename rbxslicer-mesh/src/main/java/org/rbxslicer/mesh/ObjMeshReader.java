package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;

/**
 * Reads Wavefront OBJ files into a {@link TriangleMesh}. Only {@code v} (vertex position) and
 * {@code f} (face) directives contribute geometry; every other directive ({@code vn}, {@code vt},
 * {@code vp}, {@code o}, {@code g}, {@code s}, {@code mtllib}, {@code usemtl}, {@code l},
 * {@code p}, comments, …) is recognised and discarded — {@link TriangleMesh} has no field to put
 * normals, texture coordinates, groups, or materials in, and an unrecognised directive is simply
 * skipped rather than rejected.
 *
 * <p>Faces with more than 3 vertices are triangulated by fan (vertex 0 paired with each
 * consecutive edge) — correct for convex polygons, not for concave ones; proper ear-clipping is
 * out of scope. Vertex indices may be negative (relative to the current vertex count, per the OBJ
 * spec) or positive (1-based).
 *
 * <p><b>Every {@code o}/{@code g} block in the file contributes to one merged
 * {@link TriangleMesh}</b> — OBJ face indices are file-global and never reset at an object/group
 * boundary, so a single running vertex table already merges every block with no extra code. This
 * differs deliberately from the legacy, non-rbxslicer {@code ObjImporter}
 * ({@code openautomaker-project}'s {@code org.openautomaker.project.importer.ObjImporter}), which
 * split each block into its own mesh and kept only the first.
 *
 * <p>Vertex winding order is preserved exactly as read, and — like {@link StlMeshReader} — no
 * axis remapping is applied. This deliberately does not carry over legacy {@code ObjImporter}'s
 * {@code (x, y, z) -> (x, -z, y)} Y-up remap. OBJ is conventionally authored {@code Y}-up in the
 * wild, unlike this reactor's own {@code Z}-up frame (see {@link TriangleMesh}'s javadoc and
 * {@code rbxslicer-parent/COORDINATES.md}), so an OBJ import typically lands lying on its side —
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
		String text = new String(bytes, StandardCharsets.UTF_8);
		if (!text.isEmpty() && text.charAt(0) == 0xFEFF)
			text = text.substring(1); // strip a leading UTF-8 BOM

		float[] verts = new float[300]; // 100 vertices, grown as needed
		int vertCount = 0;
		float[] out = new float[900]; // 100 triangles, grown as needed
		int outCount = 0;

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
				for (int i = 1; i < tokens.length - 1; i++)
				{
					int v1 = vertexIndex(tokens[i], vertexCount, trimmedLine);
					int v2 = vertexIndex(tokens[i + 1], vertexCount, trimmedLine);

					if (outCount + 9 > out.length)
						out = grow(out, outCount + 9);
					outCount = appendTriangle(out, outCount, verts, v0, v1, v2);
				}
			}
			// everything else — vn/vt/vp/o/g/s/mtllib/usemtl/l/p/#/blank/unrecognised — is a no-op
		}

		if (vertCount == 0)
			throw new MeshFormatException("OBJ file has no vertex data");
		if (outCount == 0)
			throw new MeshFormatException("OBJ file has no faces");

		float[] vertices = new float[outCount];
		System.arraycopy(out, 0, vertices, 0, outCount);
		return new TriangleMesh(vertices);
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
