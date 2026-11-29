package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * Proves {@link ProjectMeshLoader} reaches geometry entirely through
 * {@link IProjectModel#openContent()} — never a ZIP path of its own — by round-tripping a real
 * {@code .rbxproj} archive built with {@code rbxslicer-project}'s own concrete implementation.
 */
class ProjectMeshLoaderTest
{
	private static final float[] TRIANGLE = { 0, 0, 0, 1, 0, 0, 0, 1, 0 };

	@Test
	void loadsGeometryForEveryStlLeafViaOpenContent(@TempDir Path tempDir) throws Exception
	{
		Path source = tempDir.resolve("part.stl");
		Files.write(source, StlFixtures.binary(TRIANGLE));

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Mesh Loader Test");
		project.setPrinterModelId("RBX01");
		IProjectModel model = factory.createModel(source, "part");
		model.applyTransform(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		project.addModel(model);

		Path archive = tempDir.resolve("project.rbxproj");
		new RbxprojWriter().write(project, archive);

		IProject loaded = new RbxprojReader(factory, tempDir).read(archive);
		IProjectModel loadedLeaf = loaded.getTopLevelModels().get(0);
		assertThat(loadedLeaf.getSourcePath()).isNull(); // must resolve via the archive, not a base-filesystem path

		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(loaded);

		assertThat(meshes).hasSize(1);
		assertThat(meshes.get(loadedLeaf).vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void skipsLeavesInAnUnsupportedFormat(@TempDir Path tempDir) throws Exception
	{
		Path source = tempDir.resolve("part.3mf");
		Files.writeString(source, "PK");

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Unsupported Format Test");
		project.setPrinterModelId("RBX01");
		project.addModel(factory.createModel(source, "part"));

		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);

		assertThat(meshes).isEmpty();
	}

	@Test
	void skipsALeafWhoseContentIsMalformed(@TempDir Path tempDir) throws Exception
	{
		Path source = tempDir.resolve("part.obj");
		Files.writeString(source, "v 0 0 0"); // vertex data but no faces — ObjMeshReader rejects this

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Malformed Content Test");
		project.setPrinterModelId("RBX01");
		project.addModel(factory.createModel(source, "part"));

		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);

		assertThat(meshes).isEmpty();
	}

	@Test
	void loadsAnObjLeafViaOpenContentToo(@TempDir Path tempDir) throws Exception
	{
		Path stlSource = tempDir.resolve("part.stl");
		Files.write(stlSource, StlFixtures.binary(TRIANGLE));
		Path objSource = tempDir.resolve("part.obj");
		Files.write(objSource, ObjFixtures.singleTriangle());

		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		project.setProjectName("Mixed Format Test");
		project.setPrinterModelId("RBX01");
		IProjectModel stlModel = factory.createModel(stlSource, "stl-part");
		stlModel.applyTransform(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		project.addModel(stlModel);
		IProjectModel objModel = factory.createModel(objSource, "obj-part");
		objModel.applyTransform(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		project.addModel(objModel);

		Path archive = tempDir.resolve("mixed.rbxproj");
		new RbxprojWriter().write(project, archive);

		IProject loaded = new RbxprojReader(factory, tempDir).read(archive);
		assertThat(loaded.getTopLevelModels()).allSatisfy(model -> assertThat(model.getSourcePath()).isNull());

		Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(loaded);

		assertThat(meshes).hasSize(2);
		assertThat(meshes.values()).allSatisfy(mesh -> assertThat(mesh.vertices()).containsExactly(TRIANGLE));
	}

	@Test
	void loadsAStepLeafUnderEitherExtension(@TempDir Path tempDir) throws Exception
	{
		RbxProjectFactory factory = new RbxProjectFactory();
		IProject project = factory.create();
		for (String name : new String[] { "a.step", "b.stp" })
			project.addModel(factory.createModel(Files.writeString(tempDir.resolve(name), "part - 0\n"), name));

		FakeStep2Mesh.install(tempDir);
		try
		{
			Map<IProjectModel, TriangleMesh> meshes = ProjectMeshLoader.loadAll(project);

			assertThat(meshes).hasSize(2);
			assertThat(meshes.values()).allSatisfy(mesh -> assertThat(mesh.vertices()).containsExactly(TRIANGLE));
		}
		finally
		{
			FakeStep2Mesh.uninstall();
		}
	}
}
