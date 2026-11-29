package org.rbxslicer.mesh;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits a {@link TriangleMesh} into its connected pieces — the separate, unjoined shells a file
 * such as a multi-material export often holds in one mesh.
 *
 * <p>A {@link TriangleMesh} is an unindexed triangle soup, so connectivity is found by welding:
 * two vertices are the same point when their {@code x,y,z} are exactly equal ({@code -0.0} counts
 * as {@code 0.0}). Triangles sharing a welded vertex belong to the same piece, even when they meet
 * at that single point. No tolerance is applied — a mesh whose shared vertices differ by a rounding
 * error splits along that seam, and a mesh with no shared vertices at all (every triangle loose)
 * splits into one piece per triangle.
 *
 * <p>Triangles are copied verbatim into their piece — no vertex is moved, reordered within its
 * triangle, or re-wound — so every piece stays in the original mesh's own frame and the pieces
 * together are exactly the input.
 */
public final class MeshSeparator
{
	private MeshSeparator()
	{
	}

	/**
	 * @return the connected pieces of {@code mesh}, ordered by each piece's first triangle in
	 *         {@code mesh} (so the result is deterministic). A mesh with a single piece is returned
	 *         as-is, as the only element — the same instance, not a copy.
	 */
	public static List<TriangleMesh> separate(TriangleMesh mesh)
	{
		float[] vertices = mesh.vertices();
		int triangleCount = mesh.triangleCount();

		// Weld: give every distinct position one id.
		Map<VertexKey, Integer> ids = new HashMap<>();
		int[] vertexIds = new int[triangleCount * 3];
		for (int v = 0; v < vertexIds.length; v++)
		{
			VertexKey key = VertexKey.at(vertices, v);
			Integer id = ids.get(key);
			if (id == null)
			{
				id = ids.size();
				ids.put(key, id);
			}
			vertexIds[v] = id;
		}

		// Union the three vertices of every triangle. Iterative, so a huge mesh can't overflow the stack.
		int[] parent = new int[ids.size()];
		for (int i = 0; i < parent.length; i++)
			parent[i] = i;
		for (int t = 0; t < triangleCount; t++)
		{
			int root = find(parent, vertexIds[t * 3]);
			for (int v = 1; v < 3; v++)
			{
				int other = find(parent, vertexIds[t * 3 + v]);
				if (other != root)
					parent[other] = root;
			}
		}

		// Count triangles per piece, in order of each piece's first triangle.
		Map<Integer, Integer> counts = new LinkedHashMap<>();
		int[] triangleRoot = new int[triangleCount];
		for (int t = 0; t < triangleCount; t++)
		{
			int root = find(parent, vertexIds[t * 3]);
			triangleRoot[t] = root;
			counts.merge(root, 1, Integer::sum);
		}

		if (counts.size() <= 1)
			return List.of(mesh);

		Map<Integer, float[]> pieces = new LinkedHashMap<>();
		Map<Integer, Integer> filled = new HashMap<>();
		for (Map.Entry<Integer, Integer> entry : counts.entrySet())
			pieces.put(entry.getKey(), new float[entry.getValue() * 9]);
		for (int t = 0; t < triangleCount; t++)
		{
			int root = triangleRoot[t];
			int at = filled.merge(root, 1, Integer::sum) - 1;
			System.arraycopy(vertices, t * 9, pieces.get(root), at * 9, 9);
		}

		List<TriangleMesh> result = new ArrayList<>(pieces.size());
		for (float[] piece : pieces.values())
			result.add(new TriangleMesh(piece));
		return result;
	}

	private static int find(int[] parent, int x)
	{
		int root = x;
		while (parent[root] != root)
			root = parent[root];
		while (parent[x] != root) // path compression
		{
			int next = parent[x];
			parent[x] = root;
			x = next;
		}
		return root;
	}

	/** Bit pattern of {@code v}, with {@code -0.0} folded into {@code 0.0}. */
	private static int bits(float v)
	{
		return v == 0f ? 0 : Float.floatToIntBits(v);
	}

	/** A position as exact bits — what makes two soup vertices the same point. */
	record VertexKey(int x, int y, int z)
	{
		static VertexKey at(float[] vertices, int vertex)
		{
			return new VertexKey(bits(vertices[vertex * 3]), bits(vertices[vertex * 3 + 1]), bits(vertices[vertex * 3 + 2]));
		}
	}
}
