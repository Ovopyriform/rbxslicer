package org.rbxslicer.mesh;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Rejoins {@link ObjPart}s that are only surfaces of one solid. An OBJ can name or paint individual
 * faces of a solid (a material per face, a CAD group per surface); split that way, each part is an
 * open shell that cannot be sliced.
 */
public final class ObjPartJoiner
{
	private ObjPartJoiner()
	{
	}

	/**
	 * Merges parts that share an open edge — an edge used an odd number of times within a part, with
	 * vertices compared as {@link MeshSeparator} welds them. Closed parts have none, so are never
	 * merged, even when they touch. A part left open with no partner stays as it is.
	 *
	 * <p>A merged part holds its members' triangles verbatim, takes the material of the member with
	 * the most triangles (the first of equals), and keeps the object name only if every member has it.
	 *
	 * @return the parts in order of each one's first member; a part that was not merged is the same instance
	 */
	public static List<ObjPart> joinOpenSurfaces(List<ObjPart> parts)
	{
		Map<MeshSeparator.VertexKey, Integer> ids = new HashMap<>();
		Map<Long, Integer> openEdgeOwners = new HashMap<>();
		int[] parent = new int[parts.size()];
		for (int p = 0; p < parts.size(); p++)
		{
			parent[p] = p;
			for (long edge : openEdges(parts.get(p).mesh(), ids))
			{
				Integer owner = openEdgeOwners.putIfAbsent(edge, p);
				if (owner != null)
					parent[find(parent, p)] = find(parent, owner);
			}
		}

		Map<Integer, List<ObjPart>> groups = new LinkedHashMap<>();
		for (int p = 0; p < parts.size(); p++)
			groups.computeIfAbsent(find(parent, p), root -> new ArrayList<>()).add(parts.get(p));
		return groups.values().stream().map(ObjPartJoiner::merge).toList();
	}

	/** The edges of {@code mesh} used an odd number of times, each as its two welded vertex ids. */
	private static List<Long> openEdges(TriangleMesh mesh, Map<MeshSeparator.VertexKey, Integer> ids)
	{
		float[] vertices = mesh.vertices();
		Map<Long, Boolean> odd = new HashMap<>();
		int[] corners = new int[3];
		for (int t = 0; t < mesh.triangleCount(); t++)
		{
			for (int c = 0; c < 3; c++)
				corners[c] = ids.computeIfAbsent(MeshSeparator.VertexKey.at(vertices, t * 3 + c), key -> ids.size());
			for (int c = 0; c < 3; c++)
			{
				int a = corners[c];
				int b = corners[(c + 1) % 3];
				if (a != b)
					odd.merge((long) Math.min(a, b) << 32 | Math.max(a, b), true, (x, y) -> !x);
			}
		}
		return odd.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).toList();
	}

	private static ObjPart merge(List<ObjPart> members)
	{
		ObjPart first = members.get(0);
		if (members.size() == 1)
			return first;

		ObjPart largest = first;
		String objectName = first.objectName();
		int length = 0;
		for (ObjPart member : members)
		{
			if (member.mesh().triangleCount() > largest.mesh().triangleCount())
				largest = member;
			if (!Objects.equals(objectName, member.objectName()))
				objectName = null;
			length += member.mesh().vertices().length;
		}

		float[] vertices = new float[length];
		int at = 0;
		for (ObjPart member : members)
		{
			float[] source = member.mesh().vertices();
			System.arraycopy(source, 0, vertices, at, source.length);
			at += source.length;
		}
		return new ObjPart(objectName, largest.materialName(), new TriangleMesh(vertices));
	}

	private static int find(int[] parent, int x)
	{
		while (parent[x] != x)
			x = parent[x] = parent[parent[x]];
		return x;
	}
}
