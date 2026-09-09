package org.rbxslicer.mesh;

import java.nio.charset.StandardCharsets;

/**
 * Hand-assembles OBJ text fixtures for tests, rather than committing files to source control —
 * see {@code rbxslicer-mesh}'s CLAUDE.md Testing section.
 */
final class ObjFixtures
{
	private ObjFixtures()
	{
	}

	static byte[] obj(String text)
	{
		return text.getBytes(StandardCharsets.UTF_8);
	}

	static byte[] singleTriangle()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 0 1 0
				f 1 2 3
				""");
	}

	static byte[] quad()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 1 1 0
				v 0 1 0
				f 1 2 3 4
				""");
	}

	static byte[] pentagon()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 1 1 0
				v 0.5 1.5 0
				v 0 1 0
				f 1 2 3 4 5
				""");
	}

	/** Two objects, the second's face indexing vertices declared after the first — proves file-global indexing. */
	static byte[] twoObjectBlocks()
	{
		return obj("""
				o top
				v 0 0 0
				v 1 0 0
				v 0 1 0
				f 1 2 3
				o bottom
				v 0 0 1
				v 1 0 1
				v 0 1 1
				f 4 5 6
				""");
	}

	static byte[] withNegativeIndices()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 0 1 0
				f -3 -2 -1
				""");
	}

	static byte[] withFaceAttributes()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 0 1 0
				vt 0 0
				vt 1 0
				vt 0 1
				vn 0 0 1
				f 1/1/1 2/2/1 3/3/1
				""");
	}

	static byte[] withNoise()
	{
		return obj("# a comment\r\n"
				+ "v 0 0 0\r\n"
				+ "v 1 0 0\r\n"
				+ "v 0 1 0\r\n"
				+ "\r\n"
				+ "mtllib scene.mtl\r\n"
				+ "usemtl red\r\n"
				+ "s off\r\n"
				+ "o part\r\n"
				+ "f 1 2 3\r\n");
	}

	static byte[] withLineContinuation()
	{
		return obj("""
				v 0 0 0
				v 1 0 0
				v 1 1 0
				v 0 1 0
				f 1 2 \\
				3 4
				""");
	}

	/** Tab-separated directives, as some exporters emit — not the space-separated norm the other fixtures use. */
	static byte[] withTabs()
	{
		return obj("v\t0\t0\t0\nv\t1\t0\t0\nv\t0\t1\t0\nf\t1\t2\t3\n");
	}

	static byte[] withBom()
	{
		byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
		byte[] body = obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
		byte[] result = new byte[bom.length + body.length];
		System.arraycopy(bom, 0, result, 0, bom.length);
		System.arraycopy(body, 0, result, bom.length, body.length);
		return result;
	}

	static byte[] noVertexData()
	{
		return obj("# nothing but a comment\n");
	}

	static byte[] noFaces()
	{
		return obj("v 0 0 0\nv 1 0 0\nv 0 1 0\n");
	}

	static byte[] faceWithTwoVertices()
	{
		return obj("v 0 0 0\nv 1 0 0\nf 1 2\n");
	}

	static byte[] faceIndexOutOfRange()
	{
		return obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 4\n");
	}

	static byte[] zeroFaceIndex()
	{
		return obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 0 1 2\n");
	}

	static byte[] malformedVertexLine()
	{
		return obj("v 0 0 notanumber\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
	}

	static byte[] malformedFaceIndexToken()
	{
		return obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 notanumber\n");
	}
}
