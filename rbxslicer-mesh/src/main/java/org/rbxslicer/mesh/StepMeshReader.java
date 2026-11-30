package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Reads STEP (ISO 10303-21, {@code .step}/{@code .stp}) files into a {@link TriangleMesh}.
 *
 * <p>STEP describes exact surfaces rather than triangles, so reading one means tessellating it. That
 * is done by {@code step2mesh}, a native helper built against OpenCASCADE by {@code rbxslicer-occt}
 * and run as a subprocess — see {@link StepHelper} for how it is found. A runtime without it can
 * still read STL and OBJ; reading STEP then fails with a {@link MeshFormatException}.
 *
 * <p>Tessellation tolerances are {@value #LINEAR_DEFLECTION_MM} mm (the furthest a triangle may sit
 * from the true surface) and {@value #ANGULAR_DEFLECTION_RAD} rad (between adjacent segments of a
 * curve). Coordinates come back in millimetres whatever unit the file declares — a unit conversion,
 * not an axis remap: like {@link StlMeshReader} and {@link ObjMeshReader}, no axes are remapped
 * (see {@code rbxslicer/COORDINATES.md}). Colours and materials are not read.
 *
 * <p>A STEP assembly split across several files (external references) is not followed: only the one
 * file's bytes reach the helper.
 *
 * <p>Reading is slow compared with STL (a process is started and surfaces are meshed), so a caller
 * that needs the geometry repeatedly should keep the result.
 */
public final class StepMeshReader
{
	static final String LINEAR_DEFLECTION_MM = "0.02";
	static final String ANGULAR_DEFLECTION_RAD = "0.2";

	private StepMeshReader()
	{
	}

	public static TriangleMesh read(Path path) throws IOException
	{
		return merge(readParts(path));
	}

	/** @param in content stream, e.g. from {@link org.rbxslicer.project.api.IProjectModel#openContent()} — not closed by this method */
	public static TriangleMesh read(InputStream in) throws IOException
	{
		return read(in.readAllBytes());
	}

	public static TriangleMesh read(byte[] bytes) throws IOException
	{
		return merge(readParts(bytes));
	}

	/**
	 * Reads the file split into its solids. The order is stable for a given file and helper, so a
	 * part's index identifies it across reads.
	 *
	 * @return at least one part
	 * @throws MeshFormatException if the file is not readable STEP, holds no surfaces, or STEP support
	 *         is not installed
	 */
	public static List<StepPart> readParts(Path path) throws IOException
	{
		if (!Files.isRegularFile(path))
			throw new IOException("No such file: " + path);
		return tessellate(Files.readAllBytes(path), String.valueOf(path.getFileName()));
	}

	/** @param in content stream — not closed by this method */
	public static List<StepPart> readParts(InputStream in) throws IOException
	{
		return readParts(in.readAllBytes());
	}

	public static List<StepPart> readParts(byte[] bytes) throws IOException
	{
		return tessellate(bytes, "a STEP stream");
	}

	private static List<StepPart> tessellate(byte[] bytes, String label) throws IOException
	{
		return StepMeshStream.parse(
				StepHelper.tessellate(bytes, label, LINEAR_DEFLECTION_MM, ANGULAR_DEFLECTION_RAD));
	}

	private static TriangleMesh merge(List<StepPart> parts)
	{
		if (parts.size() == 1)
			return parts.get(0).mesh();

		int length = 0;
		for (StepPart part : parts)
			length = Math.addExact(length, part.mesh().vertices().length);

		float[] vertices = new float[length];
		int offset = 0;
		for (StepPart part : parts)
		{
			float[] source = part.mesh().vertices();
			System.arraycopy(source, 0, vertices, offset, source.length);
			offset += source.length;
		}
		return new TriangleMesh(vertices);
	}
}
