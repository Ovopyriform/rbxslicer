package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;

/**
 * Loads geometry for every leaf model in an {@link IProject}, without touching the
 * {@code .rbxproj} archive directly — content is read via each leaf's own
 * {@link IProjectModel#openContent()}. This is the sanctioned bridge from {@code rbxslicer-project}
 * (which is deliberately geometry-free — see {@link IProjectModel}'s javadoc) to a real
 * {@link TriangleMesh}.
 */
public final class ProjectMeshLoader
{
	private static final Logger LOGGER = LogManager.getLogger();

	private ProjectMeshLoader()
	{
	}

	/**
	 * @param project supplies the placement tree to walk — every leaf under
	 *        {@link IProject#getTopLevelModels()} (recursing through groups)
	 * @return one entry per leaf whose content could be read and parsed as a supported format;
	 *         leaves in an unsupported format, or whose content isn't reachable, are logged at
	 *         WARN and skipped — mirroring {@code RbxprojReader}'s own "skip what can't load"
	 *         behaviour. Keyed by identity — {@link IProjectModel} implementations have no
	 *         {@code equals()}.
	 */
	public static Map<IProjectModel, TriangleMesh> loadAll(IProject project)
	{
		Map<IProjectModel, TriangleMesh> meshes = new IdentityHashMap<>();
		for (IProjectModel root : project.getTopLevelModels())
			for (IProjectModel leaf : root.getLeafModels())
				loadOne(leaf).ifPresent(mesh -> meshes.put(leaf, mesh));
		return meshes;
	}

	private static Optional<TriangleMesh> loadOne(IProjectModel leaf)
	{
		String extension = extensionOf(leaf);
		if (!isSupported(extension))
		{
			LOGGER.warn("No mesh reader for format '{}' — skipping model '{}'", extension, leaf.getModelName());
			return Optional.empty();
		}

		try (InputStream in = leaf.openContent())
		{
			return Optional.of(read(extension, in));
		}
		catch (IOException ex)
		{
			LOGGER.warn("Could not load mesh for model '{}' — skipping", leaf.getModelName(), ex);
			return Optional.empty();
		}
	}

	/** The formats {@link #read} dispatches over — kept adjacent so the two can't drift. */
	private static boolean isSupported(String extension)
	{
		return switch (extension)
		{
			case "stl", "obj", "step", "stp" -> true;
			default -> false;
		};
	}

	private static TriangleMesh read(String extension, InputStream in) throws IOException
	{
		return switch (extension)
		{
			case "stl" -> StlMeshReader.read(in);
			case "obj" -> ObjMeshReader.read(in);
			case "step", "stp" -> StepMeshReader.read(in);
			default -> throw new MeshFormatException("No mesh reader for format '" + extension + "'");
		};
	}

	/** Prefers the original source filename; falls back to the archive entry path for a loaded model. Lowercased. */
	private static String extensionOf(IProjectModel leaf)
	{
		Path source = leaf.getSourcePath();
		Path sourceFileName = source != null ? source.getFileName() : null;
		String name = sourceFileName != null ? sourceFileName.toString() : leaf.getRbxprojEntryPath();
		if (name == null)
			return "";
		int dot = name.lastIndexOf('.');
		return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
	}
}
