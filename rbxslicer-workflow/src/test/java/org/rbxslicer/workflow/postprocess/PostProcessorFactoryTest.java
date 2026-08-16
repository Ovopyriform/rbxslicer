package org.rbxslicer.workflow.postprocess;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.mesh.project.MeshProjectFactory;
import org.rbxslicer.mesh.project.StlModelLoader;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.ValveType;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;

class PostProcessorFactoryTest
{
	@Test
	void mapsEachLeafModelsExtruderToItsPrintingNozzleIndex(@TempDir Path tempDir) throws Exception
	{
		// RBX01-DM: nozzle 0 -> extruder "D", nozzle 1 -> extruder "E" (see rbxslicer-printhead's
		// bundled definition) — legacy's Extruder.getExtruderLetterForNumber: 0 -> "E", 1 -> "D".
		RbxPrintHead dualMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-DM").orElseThrow();

		Path stlA = tempDir.resolve("a.stl");
		Path stlB = tempDir.resolve("b.stl");
		Files.write(stlA, binaryStlTriangle());
		Files.write(stlB, binaryStlTriangle());

		MeshProjectFactory factory = new MeshProjectFactory();
		StlModelLoader loader = new StlModelLoader();
		IProject project = factory.create();

		IProjectModel modelExtruder0 = loader.load(stlA);
		modelExtruder0.setExtruder(0);
		project.addModel(modelExtruder0);

		IProjectModel modelExtruder1 = loader.load(stlB);
		modelExtruder1.setExtruder(1);
		project.addModel(modelExtruder1);

		Map<Integer, Integer> map = PostProcessorFactory.buildObjectToNozzleNumberMap(project, dualMaterialHead);

		assertThat(map).containsExactly(Map.entry(0, 1), Map.entry(1, 0));
	}

	@Test
	void enablesTheThreeLiveFeaturesForANonStylusHead() throws Exception
	{
		RbxPrintHead singleMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();

		PostProcessorFeatureSet featureSet = PostProcessorFactory.buildFeatureSet(singleMaterialHead);

		assertThat(featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS)).isTrue();
		assertThat(featureSet.isEnabled(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS)).isTrue();
		assertThat(featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)).isTrue();
	}

	@Test
	void suppressesNozzleOpenCloseForStylusHeads()
	{
		// No STYLUS_HEAD-typed head exists in rbxslicer-printhead's current bundled default set
		// (see buildFeatureSet's javadoc) — built synthetically to exercise the branch.
		RbxPrintHead stylusHead = new RbxPrintHead("SYNTHETIC-STYLUS", "Synthetic Stylus", HeadType.STYLUS_HEAD,
				ValveType.NOT_FITTED, 0f, java.util.List.of(), java.util.List.of());

		PostProcessorFeatureSet featureSet = PostProcessorFactory.buildFeatureSet(stylusHead);

		assertThat(featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)).isFalse();
		assertThat(featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS)).isTrue();
	}

	private static byte[] binaryStlTriangle()
	{
		java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(80 + 4 + 50).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		buffer.position(80);
		buffer.putInt(1);
		buffer.putFloat(0f).putFloat(0f).putFloat(0f);
		for (float v : new float[] { 0, 0, 0, 1, 0, 0, 0, 1, 0 })
			buffer.putFloat(v);
		buffer.putShort((short) 0);
		return buffer.array();
	}
}
