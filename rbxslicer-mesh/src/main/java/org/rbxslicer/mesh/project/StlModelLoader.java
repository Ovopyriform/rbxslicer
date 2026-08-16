package org.rbxslicer.mesh.project;

import java.io.IOException;
import java.nio.file.Path;

import org.rbxslicer.mesh.StlMeshReader;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.project.api.IModelLoader;
import org.rbxslicer.project.api.IProjectModel;

/**
 * The one {@link IModelLoader} implementation this module offers — binary/ASCII {@code .stl}
 * only. {@code .obj}/{@code .svg} are additional loaders for a future module to add; the seam
 * already supports registering more than one.
 */
public final class StlModelLoader implements IModelLoader
{
	@Override
	public boolean supports(String extension)
	{
		return "stl".equalsIgnoreCase(extension);
	}

	@Override
	public IProjectModel load(Path path) throws IOException
	{
		TriangleMesh mesh = StlMeshReader.read(path);
		String modelName = baseName(path);
		return new MeshProjectModel(path, mesh, modelName);
	}

	private static String baseName(Path path)
	{
		String fileName = path.getFileName().toString();
		int dot = fileName.lastIndexOf('.');
		return dot > 0 ? fileName.substring(0, dot) : fileName;
	}
}
