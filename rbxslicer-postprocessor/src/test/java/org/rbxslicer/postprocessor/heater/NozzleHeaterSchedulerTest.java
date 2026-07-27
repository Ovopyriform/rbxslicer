package org.rbxslicer.postprocessor.heater;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.LayerPostProcessResult;
import org.rbxslicer.postprocessor.helpers.LayerDefinition;
import org.rbxslicer.postprocessor.helpers.TestDataGenerator;
import org.rbxslicer.postprocessor.helpers.ToolDefinition;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;

/**
 * Ported verbatim from the legacy {@code FilamentSaverTest}'s 12 tests (all live, none commented)
 * — renamed for the class rename (spec §10 verdict). All use the already-ported
 * {@code TestDataGenerator} fixture engine unmodified.
 */
class NozzleHeaterSchedulerTest
{
	@Test
	void fixtureSetup_stampsDurationsAsExpected()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);

		assertThat(allLayerPostProcessResults).hasSize(1);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getFinishTimeFromStartOfPrint_secs()).contains(505.0);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).getFinishTimeFromStartOfPrint_secs()).contains(5.0);
		assertThat(((ToolSelectNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0)).getEstimatedDuration()).isEqualTo(5.0);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).getChildren()).hasSize(1);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0).getChildren().get(0).getFinishTimeFromStartOfPrint_secs()).contains(5.0);

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getFinishTimeFromStartOfPrint_secs()).contains(505.0);
		assertThat(((ToolSelectNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).getEstimatedDuration()).isEqualTo(500.0);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(34);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(33).getFinishTimeFromStartOfPrint_secs()).contains(505.0);
	}

	@Test
	void switchOffSimple()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 500)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(1);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(3);

		MCodeNode inserted = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1);
		assertThat(inserted.getMNumber()).isEqualTo(103);
		assertThat(inserted.getSNumber()).isZero();
	}

	@Test
	void switchOffSimple2_multipleToolTimesAddedToSwitchOffOtherHeater()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 10),
				new ToolDefinition(1, 15),
				new ToolDefinition(1, 14),
				new ToolDefinition(1, 16),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(1);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(7);

		MCodeNode inserted = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1);
		assertThat(inserted.getMNumber()).isEqualTo(103);
		assertThat(inserted.getSNumber()).isZero();
	}

	@Test
	void switchOffSimple3_canSwitchOffInAnEarlierLayer()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 10),
				new ToolDefinition(1, 15)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 14),
				new ToolDefinition(1, 16),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(4);

		MCodeNode inserted = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1);
		assertThat(inserted.getMNumber()).isEqualTo(103);
		assertThat(inserted.getSNumber()).isZero();
	}

	@Test
	void switchOffComplex1_correctPointWithMultipleUsesOfFirstHeater()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 5),
				new ToolDefinition(1, 10),
				new ToolDefinition(0, 6),
				new ToolDefinition(1, 45)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 35),
				new ToolDefinition(1, 25),
				new ToolDefinition(1, 150)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(5);

		MCodeNode inserted = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3);
		assertThat(inserted.getMNumber()).isEqualTo(103);
		assertThat(inserted.getSNumber()).isZero();
	}

	@Test
	void switchOffComplex2_insertsAtEachExpectedPoint()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 260),
				new ToolDefinition(1, 10),
				new ToolDefinition(0, 6),
				new ToolDefinition(1, 45)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 35),
				new ToolDefinition(1, 25),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(6);

		MCodeNode first = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(first.getMNumber()).isEqualTo(103);
		assertThat(first.isTAndNumber()).isTrue();

		MCodeNode second = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(4);
		assertThat(second.getMNumber()).isEqualTo(103);
		assertThat(second.isTOnly()).isTrue();

		MCodeNode third = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(4);
		assertThat(third.getMNumber()).isEqualTo(103);
		assertThat(third.isSAndNumber()).isTrue();
	}

	@Test
	void switchOnSimple1_switchesOnAtTheRightPoint()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 260),
				new ToolDefinition(1, 10),
				new ToolDefinition(0, 6),
				new ToolDefinition(1, 45)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 35),
				new ToolDefinition(1, 25),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(6);

		MCodeNode first = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(first.getMNumber()).isEqualTo(103);
		assertThat(first.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(19);
		MCodeNode second = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(4);
		assertThat(second.getMNumber()).isEqualTo(103);
		assertThat(second.isTOnly()).isTrue();

		MCodeNode third = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(4);
		assertThat(third.getMNumber()).isEqualTo(103);
		assertThat(third.isSAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(1).getLayerData().getChildren()).hasSize(4);
		MCodeNode fourth = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(0);
		assertThat(fourth.getMNumber()).isEqualTo(104);
		assertThat(fourth.isTOnly()).isTrue();
	}

	@Test
	void switchOnSimple2_switchesOnAtTheRightPoint()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 200),
				new ToolDefinition(1, 200),
				new ToolDefinition(0, 200),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(100, 120).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(1);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(8);

		MCodeNode c0 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(c0.getMNumber()).isEqualTo(103);
		assertThat(c0.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(15);
		MCodeNode c1 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(7);
		assertThat(c1.getMNumber()).isEqualTo(103);
		assertThat(c1.isTOnly()).isTrue();

		MCodeNode c2 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(2);
		assertThat(c2.getMNumber()).isEqualTo(103);
		assertThat(c2.isSAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3).getChildren()).hasSize(15);
		MCodeNode c3 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3).getChildren().get(7);
		assertThat(c3.getMNumber()).isEqualTo(103);
		assertThat(c3.isSOnly()).isTrue();

		MCodeNode c4 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(4);
		assertThat(c4.getMNumber()).isEqualTo(103);
		assertThat(c4.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(5)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(5).getChildren()).hasSize(15);
		MCodeNode c5 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(5).getChildren().get(7);
		assertThat(c5.getMNumber()).isEqualTo(103);
		assertThat(c5.isTOnly()).isTrue();

		MCodeNode c6 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(6);
		assertThat(c6.getMNumber()).isEqualTo(103);
		assertThat(c6.isSAndNumber()).isTrue();
	}

	@Test
	void switchOnComplex2_switchesOnEvenIfDueInThePreviousLayer()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 260),
				new ToolDefinition(1, 10),
				new ToolDefinition(0, 6),
				new ToolDefinition(1, 450)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 50),
				new ToolDefinition(0, 24),
				new ToolDefinition(1, 75),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(6);

		MCodeNode c0 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(c0.getMNumber()).isEqualTo(103);
		assertThat(c0.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(19);
		MCodeNode c1 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(4);
		assertThat(c1.getMNumber()).isEqualTo(103);
		assertThat(c1.isTOnly()).isTrue();

		MCodeNode c4 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(4);
		assertThat(c4.getMNumber()).isEqualTo(103);
		assertThat(c4.isSAndNumber()).isTrue();

		MCodeNode c5at19 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(5).getChildren().get(19);
		assertThat(c5at19.getMNumber()).isEqualTo(103);
		assertThat(c5at19.isSOnly()).isTrue();

		assertThat(allLayerPostProcessResults.get(1).getLayerData().getChildren()).hasSize(6);

		MCodeNode l1c0 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(0);
		assertThat(l1c0.getMNumber()).isEqualTo(104);
		assertThat(l1c0.isTOnly()).isTrue();

		MCodeNode l1c3 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(3);
		assertThat(l1c3.getMNumber()).isEqualTo(104);
		assertThat(l1c3.isSAndNumber()).isTrue();
		assertThat(l1c3.getSNumber()).isZero();
	}

	@Test
	void switchOnComplex1_switchesOnAtTheRightPoint()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 260),
				new ToolDefinition(1, 10),
				new ToolDefinition(0, 6),
				new ToolDefinition(1, 45)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(1, 350),
				new ToolDefinition(0, 24),
				new ToolDefinition(1, 75),
				new ToolDefinition(1, 200)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(200, 250).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(6);

		MCodeNode c0 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(c0.getMNumber()).isEqualTo(103);
		assertThat(c0.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(19);
		MCodeNode c1 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(4);
		assertThat(c1.getMNumber()).isEqualTo(103);
		assertThat(c1.isTOnly()).isTrue();

		MCodeNode c4 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(4);
		assertThat(c4.getMNumber()).isEqualTo(103);
		assertThat(c4.isSAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(1).getLayerData().getChildren()).hasSize(6);

		MCodeNode l1c0 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(0);
		assertThat(l1c0.getMNumber()).isEqualTo(104);
		assertThat(l1c0.isTOnly()).isTrue();

		MCodeNode l1c1at10 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(1).getChildren().get(10);
		assertThat(l1c1at10.getMNumber()).isEqualTo(104);
		assertThat(l1c1at10.isSOnly()).isTrue();

		MCodeNode l1c3 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(3);
		assertThat(l1c3.getMNumber()).isEqualTo(104);
		assertThat(l1c3.isSAndNumber()).isTrue();
		assertThat(l1c3.getSNumber()).isZero();
	}

	@Test
	void faultHeaterOffOnOverlap()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(1, 306),
				new ToolDefinition(0, 152)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(0, 28),
				new ToolDefinition(1, 64),
				new ToolDefinition(0, 42)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(100, 120).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(4);

		MCodeNode c0 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(c0.getMNumber()).isEqualTo(103);
		assertThat(c0.isSAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren()).hasSize(22);
		MCodeNode c1 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(1).getChildren().get(14);
		assertThat(c1.getMNumber()).isEqualTo(103);
		assertThat(c1.isSOnly()).isTrue();

		MCodeNode c2 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(2);
		assertThat(c2.getMNumber()).isEqualTo(103);
		assertThat(c2.isTAndNumber()).isTrue();

		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3)).isInstanceOf(ToolSelectNode.class);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3).getChildren()).hasSize(12);
		MCodeNode c3 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(3).getChildren().get(6);
		assertThat(c3.getMNumber()).isEqualTo(103);
		assertThat(c3.isTOnly()).isTrue();

		assertThat(allLayerPostProcessResults.get(1).getLayerData().getChildren()).hasSize(4);
		MCodeNode l1c0 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(0);
		assertThat(l1c0.getMNumber()).isEqualTo(104);
		assertThat(l1c0.isTOnly()).isTrue();
		assertThat(l1c0.isSOnly()).isTrue();
	}

	@Test
	void failureToManageSwitchOffWithShortFirstLayer()
	{
		List<LayerDefinition> layers = new ArrayList<>();
		layers.add(new LayerDefinition(0, new ToolDefinition[]{
				new ToolDefinition(0, 116)
		}));
		layers.add(new LayerDefinition(1, new ToolDefinition[]{
				new ToolDefinition(0, 77)
		}));

		List<LayerPostProcessResult> allLayerPostProcessResults = TestDataGenerator.generateLayerResults(layers);
		new NozzleHeaterScheduler(100, 120).scheduleHeaters(allLayerPostProcessResults, true, true);

		assertThat(allLayerPostProcessResults).hasSize(2);
		assertThat(allLayerPostProcessResults.get(0).getLayerData().getChildren()).hasSize(2);

		MCodeNode c0 = (MCodeNode) allLayerPostProcessResults.get(0).getLayerData().getChildren().get(0);
		assertThat(c0.getMNumber()).isEqualTo(103);
		assertThat(c0.getSNumber()).isZero();

		assertThat(allLayerPostProcessResults.get(1).getLayerData().getChildren()).hasSize(2);
		MCodeNode l1c0 = (MCodeNode) allLayerPostProcessResults.get(1).getLayerData().getChildren().get(0);
		assertThat(l1c0.getMNumber()).isEqualTo(104);
		assertThat(l1c0.isSOnly()).isTrue();
	}
}
