package org.rbxslicer.mesh.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.mesh.MeshFormatException;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.project.RbxprojFile;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * The first {@code .rbxproj} write/read round trip exercised anywhere in {@code rbxslicer} — see
 * {@code rbxslicer-project}'s CLAUDE.md: "no implementation of [{@code IModelLoader}] exists in
 * this module or anywhere in rbxslicer yet" was true until this module existed.
 */
class MeshProjectRoundTripTest
{
	private static final byte[] TRIANGLE_A_BYTES = binaryStl(0, 0, 0, 1, 0, 0, 0, 1, 0);
	private static final byte[] TRIANGLE_B_BYTES = binaryStl(0, 0, 0, 2, 0, 0, 0, 2, 0);

	@Test
	void writtenProjectReadsBackWithModelsGroupsAndDedup(@TempDir Path tempDir) throws Exception
	{
		Path sourceA = tempDir.resolve("triangleA.stl");
		Path sourceB = tempDir.resolve("triangleB.stl");
		Files.write(sourceA, TRIANGLE_A_BYTES);
		Files.write(sourceB, TRIANGLE_B_BYTES);

		MeshProjectFactory factory = new MeshProjectFactory();
		StlModelLoader loader = new StlModelLoader();

		IProject project = factory.create();
		project.setProjectName("Round Trip Project");
		project.setPrinterModelId("RBX01");

		IProjectModel modelA = loader.load(sourceA);
		modelA.setExtruder(0);
		modelA.applyTransform(new ModelTransformData(10, 0, 20, 1, 1, 1, 0, 0, 0));
		project.addModel(modelA);

		// Two placements importing the *same* source content — must dedup to one stored archive entry.
		IProjectModel modelBFirst = loader.load(sourceB);
		modelBFirst.setExtruder(1);
		IProjectModel modelBSecond = loader.load(sourceB);
		modelBSecond.setExtruder(1);
		IProjectModel group = factory.createGroup(List.of(modelBFirst, modelBSecond),
				new ModelTransformData(-5, 0, -5, 1, 1, 1, 0, 0, 0));
		project.addModel(group);

		Path rbxprojPath = tempDir.resolve("project.rbxproj");
		new RbxprojWriter().write(project, rbxprojPath);

		RbxprojReader reader = new RbxprojReader(factory, List.of(loader), tempDir);
		IProject loaded = reader.read(rbxprojPath);

		assertThat(loaded).isNotNull();
		assertThat(loaded.getProjectName()).isEqualTo("Round Trip Project");
		assertThat(loaded.getPrinterModelId()).isEqualTo("RBX01");
		assertThat(loaded.getTopLevelModels()).hasSize(2);

		IProjectModel loadedA = loaded.getTopLevelModels().get(0);
		assertThat(loadedA.getChildren()).isEmpty();
		assertThat(loadedA.getExtruder()).isEqualTo(0);
		assertThat(loadedA.getTransform().x).isEqualTo(10);
		assertThat(loadedA.getTransform().z).isEqualTo(20);
		TriangleMesh meshA = MeshAccess.meshOf(loadedA).orElseThrow();
		assertThat(meshA.vertices()).containsExactly(0, 0, 0, 1, 0, 0, 0, 1, 0);

		IProjectModel loadedGroup = loaded.getTopLevelModels().get(1);
		assertThat(loadedGroup.getChildren()).hasSize(2);
		assertThat(loadedGroup.getTransform().x).isEqualTo(-5);
		IProjectModel loadedBFirst = loadedGroup.getChildren().get(0);
		assertThat(loadedBFirst.getExtruder()).isEqualTo(1);
		TriangleMesh meshB = MeshAccess.meshOf(loadedBFirst).orElseThrow();
		assertThat(meshB.vertices()).containsExactly(0, 0, 0, 2, 0, 0, 0, 2, 0);

		assertThat(storedModelFileCount(rbxprojPath)).isEqualTo(2);
	}

	@Test
	void loaderRejectsAMalformedStlFile(@TempDir Path tempDir) throws Exception
	{
		Path bad = tempDir.resolve("bad.stl");
		Files.write(bad, new byte[] { 1, 2, 3 });

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> new StlModelLoader().load(bad))
				.isInstanceOf(MeshFormatException.class);
	}

	private static int storedModelFileCount(Path rbxprojPath) throws Exception
	{
		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath))
		{
			try (var files = Files.list(zip.getPath(RbxprojFile.MODELS_DIR)))
			{
				return (int) files.filter(p -> !p.toString().endsWith("manifest.json")).count();
			}
		}
	}

	/** Assembles a minimal one-triangle binary STL, matching {@code StlMeshReaderTest}'s fixture builder. */
	private static byte[] binaryStl(float... vertices)
	{
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(80 + 4 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(1);
		buffer.putFloat(0f).putFloat(0f).putFloat(0f);
		for (float v : vertices)
			buffer.putFloat(v);
		buffer.putShort((short) 0);
		return buffer.array();
	}
}
