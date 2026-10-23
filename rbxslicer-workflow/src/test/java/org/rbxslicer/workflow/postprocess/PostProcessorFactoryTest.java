package org.rbxslicer.workflow.postprocess;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.postprocessor.PostProcessorFeature;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.ValveType;
import org.rbxslicer.project.RbxProjectFactory;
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

		RbxProjectFactory factory = new RbxProjectFactory();

		IProjectModel modelExtruder0 = factory.createModel(stlA, "a");
		modelExtruder0.setExtruder(0);

		IProjectModel modelExtruder1 = factory.createModel(stlB, "b");
		modelExtruder1.setExtruder(1);

		Map<Integer, Integer> map = PostProcessorFactory.buildObjectToNozzleNumberMap(
				List.of(modelExtruder0, modelExtruder1), dualMaterialHead);

		assertThat(map).containsExactly(Map.entry(0, 1), Map.entry(1, 0));
	}

	@Test
	void aPrintRoutedToOneNozzleSendsEveryObjectThroughIt(@TempDir Path tempDir) throws Exception
	{
		RbxPrintHead singleMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
		Path stl = tempDir.resolve("a.stl");
		Files.write(stl, binaryStlTriangle());
		IProjectModel model = new RbxProjectFactory().createModel(stl, "a");
		model.setExtruder(0);

		Map<Integer, Integer> map = PostProcessorFactory.buildObjectToNozzleNumberMap(
				List.of(model, model), singleMaterialHead, java.util.OptionalInt.of(1));

		assertThat(map).containsExactly(Map.entry(0, 1), Map.entry(1, 1));
	}

	@Test
	void enablesTheValveFeaturesButNotCameraControlPointsForANonStylusHead() throws Exception
	{
		RbxPrintHead singleMaterialHead = new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();

		PostProcessorFeatureSet featureSet = PostProcessorFactory.buildFeatureSet(singleMaterialHead);

		assertThat(featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS)).isTrue();
		assertThat(featureSet.isEnabled(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS)).isFalse();
		assertThat(featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)).isTrue();
	}

	@Test
	void suppressesNozzleOpenCloseForStylusHeads()
	{
		// No STYLUS_HEAD-typed head exists in rbxslicer-printhead's current bundled default set
		// (see buildFeatureSet's javadoc) — built synthetically to exercise the branch.
		RbxPrintHead stylusHead = new RbxPrintHead("SYNTHETIC-STYLUS", "Synthetic Stylus", null, HeadType.STYLUS_HEAD,
				ValveType.FITTED, false, 0f, java.util.List.of(), java.util.List.of()); // valved, to isolate the stylus gate

		PostProcessorFeatureSet featureSet = PostProcessorFactory.buildFeatureSet(stylusHead);

		assertThat(featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)).isFalse();
		assertThat(featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS)).isTrue();
	}

	/**
	 * With no valve to act on, replacing Cura's retracts with {@code B} open/close ramps is wrong; the
	 * valve-less path keeps them as plain retract/unretract of the ejection volume. Every bundled head
	 * with {@code valves: NOT_FITTED} must take that path.
	 */
	@Test
	void valvelessHeadsKeepRetractsInsteadOfOpeningAndClosingNozzles() throws Exception
	{
		PrintHeadLibraryManager heads = new PrintHeadLibraryManager(null);
		for (String id : List.of("RBXDV-S1", "RBXDV-S3"))
		{
			RbxPrintHead valveless = heads.findById(id).orElseThrow();
			assertThat(valveless.getValves()).as(id).isEqualTo(ValveType.NOT_FITTED);

			PostProcessorFeatureSet featureSet = PostProcessorFactory.buildFeatureSet(valveless);

			assertThat(featureSet.isEnabled(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES)).as(id).isFalse();
			assertThat(featureSet.isEnabled(PostProcessorFeature.REMOVE_ALL_UNRETRACTS)).as(id).isFalse();
			assertThat(featureSet.isEnabled(PostProcessorFeature.INSERT_CAMERA_CONTROL_POINTS)).as(id).isFalse();
		}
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
