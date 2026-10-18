package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.PostProcessorFeatureSet;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.NodeProcessingException;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.ToolSelectNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.settings.NozzleSettings;

/**
 * Fresh tests against the M3 port of {@link CloseLogic} — the legacy {@code CloseLogicTest}'s 19
 * tests are 100% commented out (confirmed by reading the source), so there is no verbatim suite
 * to port; behaviour is instead pinned against the ported code and cross-checked against the
 * legacy source read directly (see the class javadocs on {@link CloseLogic}/{@link CloseResult}).
 *
 * <p>{@link InScopeEvents} lists are conventionally reverse-print-order (last-printed node
 * first) — {@code overwriteClose}'s loop therefore assigns {@code B=0} to the first list element
 * and ramps upward as it walks earlier print positions, and {@code finalCloseNode} always ends up
 * being the first list element examined (the last-printed node before the retract), not the node
 * where B numerically reaches its extreme. This is a direct, deliberate consequence of the
 * ordering convention, not a bug - see {@code GCODE_POSTPROCESSING.md} §6.
 */
class CloseLogicTest
{
	private final PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
	private final CloseUtilities closeUtilities = new CloseUtilities(1, 0.4f);
	private final AtomicInteger idCounter = new AtomicInteger();
	private final CloseLogic closeLogic = new CloseLogic(featureSet, closeUtilities, () -> "ID" + idCounter.incrementAndGet());

	private static NozzleProxy nozzle(float ejectionVolume, float partialBMinimum)
	{
		NozzleProxy proxy = new NozzleProxy(new NozzleSettings(ejectionVolume, partialBMinimum));
		proxy.setNozzleReferenceNumber(0);
		return proxy;
	}

	private static ExtrusionNode extrusion(double e)
	{
		ExtrusionNode node = new ExtrusionNode();
		node.getExtrusion().setE((float) e);
		return node;
	}

	@Test
	void extractAvailableMovements_sumsEOnly_notD()
	{
		FillSectionNode fill = new FillSectionNode();
		ExtrusionNode e1 = extrusion(1.0);
		e1.getExtrusion().setD(5.0);
		ExtrusionNode e2 = extrusion(2.0);
		fill.addChildAtEnd(e1);
		fill.addChildAtEnd(e2);

		List<SectionNode> sections = new ArrayList<>(List.of(fill));

		InScopeEvents result = closeLogic.extractAvailableMovements(e2, sections, true, true, true, false);

		// Ledger B-04: kept as a documented inconsistency with NozzleTreeSearch.findAvailableExtrusion
		// (which sums E+D) - unifying would change copyClose's direction choice and break the golden diff.
		assertThat(result.getAvailableExtrusion()).isEqualTo(3.0);
	}

	@Test
	void overwriteClose_enoughExtrusion_rampsBFromCurrentPositionOnLastPrintedNode()
	{
		NozzleProxy nozzle = nozzle(2.0f, 0.1f);
		nozzle.setCurrentPosition(1.0);

		// Reverse-print-order: index 0 is the last-printed node before the retract.
		ExtrusionNode lastPrinted = extrusion(0.5);
		ExtrusionNode earlierPrinted = extrusion(1.5);
		InScopeEvents inScopeEvents = new InScopeEvents(List.of(lastPrinted, earlierPrinted), 2.0);

		Optional<CloseResult> result = assertDoesNotThrowOverwrite(() -> closeLogic.overwriteClose(inScopeEvents, nozzle, false));

		assertThat(result).isPresent();
		assertThat(lastPrinted.getNozzlePosition().getB()).isEqualTo(0.0);
		assertThat(lastPrinted.getExtrusion().isEInUse()).isFalse();
		// bValue for the EQUAL-branch node uses the running total *before* adding this node's own
		// extrusion: (0.5 / 2.0) * 1.0 = 0.25.
		assertThat(earlierPrinted.getNozzlePosition().getB()).isEqualTo(0.25);
		assertThat(result.get().getNodeContainingFinalClose()).isSameAs(lastPrinted);
		assertThat(lastPrinted.getElidedExtrusion()).isEqualTo(2.0);
		// B-02 fix: true starting position/volume are reported, not a hardcoded (1.0, ejectionVolume).
		assertThat(result.get().getNozzleStartPosition()).isEqualTo(1.0);
		assertThat(result.get().getNozzleCloseOverVolume()).isEqualTo(2.0);
	}

	@Test
	void overwriteClose_targetFallsMidNode_splitsExtrusionInTwo()
	{
		NozzleProxy nozzle = nozzle(1.0f, 0.1f);
		nozzle.setCurrentPosition(1.0);

		ExtrusionNode lastPrinted = extrusion(1.5);
		lastPrinted.getMovement().setX(10);
		lastPrinted.getMovement().setY(0);
		FillSectionNode fill = new FillSectionNode();
		// findPriorMovement needs a real tree if the split path is reached without a next-in-list
		// movement; here there IS a next list element, so the tree wiring isn't exercised, but the
		// node still needs a parent for addSiblingBefore to work.
		fill.addChildAtEnd(lastPrinted);

		ExtrusionNode earlierPrinted = extrusion(1.0);
		earlierPrinted.getMovement().setX(0);
		earlierPrinted.getMovement().setY(0);
		fill.addChildAtEnd(earlierPrinted);

		InScopeEvents inScopeEvents = new InScopeEvents(List.of(lastPrinted, earlierPrinted), 2.5);

		Optional<CloseResult> result = assertDoesNotThrowOverwrite(() -> closeLogic.overwriteClose(inScopeEvents, nozzle, false));

		assertThat(result).isPresent();
		// lastPrinted (E=1.5) alone exceeds the 1.0 target - it gets split into a "remainder"
		// sibling carrying the excess and a shortened close-start segment.
		assertThat(fill.getChildren()).hasSize(3);
		ExtrusionNode remainder = (ExtrusionNode) fill.getChildren().get(0);
		assertThat(remainder.getExtrusion().getE()).isEqualTo(0.5, org.assertj.core.data.Offset.offset(0.0001));
		ExtrusionNode closeStart = (ExtrusionNode) fill.getChildren().get(1);
		// The close-start segment's E was consumed by the running total then cleared via
		// eNotInUse() - B, not E, now drives this node's output (matches quirk Q-a).
		assertThat(closeStart.getExtrusion().isEInUse()).isFalse();
		assertThat(closeStart.getNozzlePosition().getB()).isEqualTo(0.0);
		assertThat(result.get().getNodeContainingFinalClose()).isSameAs(closeStart);
	}

	@Test
	void overwriteClose_splitsFirstExtrusionOfLayer_usingMovementBeforeLayerAsStartPoint()
	{
		// A support line that opens a layer: Cura put the travel to its start before ;LAYER, so the
		// layer tree holds nothing ahead of the extrusion that has to be split.
		TravelNode lastTravelOfPreviousLayer = new TravelNode();
		lastTravelOfPreviousLayer.getMovement().setX(0);
		lastTravelOfPreviousLayer.getMovement().setY(0);

		LayerNode layer = new LayerNode(3);
		layer.setMovementBeforeLayer(lastTravelOfPreviousLayer);
		FillSectionNode fill = new FillSectionNode();
		layer.addChildAtEnd(fill);
		ExtrusionNode firstOfLayer = extrusion(2.0);
		firstOfLayer.getMovement().setX(10);
		firstOfLayer.getMovement().setY(0);
		fill.addChildAtEnd(firstOfLayer);

		NozzleProxy nozzle = nozzle(1.0f, 0.1f);
		nozzle.setCurrentPosition(1.0);
		InScopeEvents inScopeEvents = new InScopeEvents(List.of(firstOfLayer), 2.0);

		Optional<CloseResult> result = assertDoesNotThrowOverwrite(() -> closeLogic.overwriteClose(inScopeEvents, nozzle, false));

		assertThat(result).isPresent();
		// 1.0 of the 2.0 mm^3 is needed to close; the split falls halfway along (0,0)->(10,0).
		assertThat(fill.getChildren()).hasSize(2);
		ExtrusionNode remainder = (ExtrusionNode) fill.getChildren().get(0);
		assertThat(remainder.getExtrusion().getE()).isEqualTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
		assertThat(remainder.getMovement().getX()).isEqualTo(5.0, org.assertj.core.data.Offset.offset(0.0001));
		assertThat(remainder.getMovement().getY()).isEqualTo(0.0, org.assertj.core.data.Offset.offset(0.0001));
	}

	@Test
	void overwriteClose_notEnoughExtrusion_andNotUsingAvailable_throws()
	{
		NozzleProxy nozzle = nozzle(5.0f, 0.1f);
		nozzle.setCurrentPosition(1.0);

		InScopeEvents inScopeEvents = new InScopeEvents(List.of(extrusion(1.0)), 1.0);

		assertThatThrownBy(() -> closeLogic.overwriteClose(inScopeEvents, nozzle, false))
				.isInstanceOf(NotEnoughAvailableExtrusionException.class);
	}

	@Test
	void insertProgressiveNozzleClose_noSectionParent_throwsNodeProcessingException()
	{
		LayerNode layer = new LayerNode();
		ExtrusionNode orphan = extrusion(1.0);
		layer.addChildAtEnd(orphan);

		NozzleProxy nozzle = nozzle(1.0f, 0.1f);

		assertThatThrownBy(() -> closeLogic.insertProgressiveNozzleClose(orphan, List.of(), nozzle))
				.isInstanceOf(NodeProcessingException.class);
	}

	@Test
	void insertProgressiveNozzleClose_fillSectionWithEnoughExtrusion_usesOverwriteCloseAndSetsBOnLastNode()
			throws NodeProcessingException, NotEnoughAvailableExtrusionException
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		FillSectionNode fill = new FillSectionNode();
		toolSelect.addChildAtEnd(fill);

		ExtrusionNode e1 = extrusion(1.0);
		ExtrusionNode e2 = extrusion(1.0);
		ExtrusionNode e3 = extrusion(1.0);
		fill.addChildAtEnd(e1);
		fill.addChildAtEnd(e2);
		fill.addChildAtEnd(e3);

		NozzleProxy nozzle = nozzle(1.5f, 0.1f);

		Optional<CloseResult> result = closeLogic.insertProgressiveNozzleClose(e3, List.of(fill), nozzle);

		assertThat(result).isPresent();
		// Search walks backwards from e3: e3 (E=1) then e2 (E=1) crosses the 1.5 target.
		assertThat(e3.getNozzlePosition().getB()).isEqualTo(0.0);
		assertThat(e2.getExtrusion().isEInUse()).isFalse();
		assertThat(e1.getExtrusion().isEInUse()).isTrue();
	}

	@Test
	void insertProgressiveNozzleClose_innerPerimeter_notEnoughExtrusionAnywhere_fallsBackToPartialOpen()
			throws NodeProcessingException, NotEnoughAvailableExtrusionException
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		InnerPerimeterSectionNode inner = new InnerPerimeterSectionNode();
		toolSelect.addChildAtEnd(inner);

		ExtrusionNode e1 = extrusion(0.1);
		inner.addChildAtEnd(e1);

		NozzleProxy nozzle = nozzle(5.0f, 0.1f);

		Optional<CloseResult> result = closeLogic.insertProgressiveNozzleClose(e1, List.of(inner), nozzle);

		// Both overwriteClose attempts are guarded by an availableExtrusion >= ejectionVolume
		// check before they're ever invoked, so they never actually throw here - the inner-perimeter
		// branch falls through to partialOpenAndCloseAtEndOfExtrusion, which always succeeds when
		// there is *any* extrusion (its B floor is partialBMinimum, not "enough to fully close").
		assertThat(result).isPresent();
		assertThat(result.get().getNozzleStartPosition()).isEqualTo(0.1, org.assertj.core.data.Offset.offset(0.0001));
	}

	@Test
	void copyClose_backwards_rampsBFrom1To0AndElidesOriginals() throws NotEnoughAvailableExtrusionException
	{
		LayerNode layer = new LayerNode();
		ToolSelectNode toolSelect = new ToolSelectNode();
		toolSelect.setToolNumber(0);
		layer.addChildAtEnd(toolSelect);

		FillSectionNode fill = new FillSectionNode();
		toolSelect.addChildAtEnd(fill);

		// Print order: e1, e2, e3 (e3 is nodeToAddClosesTo - the node the retract/close starts at).
		ExtrusionNode e1 = extrusion(1.0);
		e1.getMovement().setX(0);
		e1.getMovement().setY(0);
		ExtrusionNode e2 = extrusion(1.0);
		e2.getMovement().setX(5);
		e2.getMovement().setY(0);
		ExtrusionNode e3 = extrusion(1.0);
		e3.getMovement().setX(10);
		e3.getMovement().setY(0);
		fill.addChildAtEnd(e1);
		fill.addChildAtEnd(e2);
		fill.addChildAtEnd(e3);

		NozzleProxy nozzle = nozzle(2.0f, 0.1f);
		nozzle.setCurrentPosition(1.0);

		// extractAvailableMovements-shaped list: reverse-print-order (last-printed first).
		InScopeEvents inScopeEvents = new InScopeEvents(new ArrayList<>(List.of(e3, e2, e1)), 3.0);

		Optional<CloseResult> result = closeLogic.copyClose(inScopeEvents, e3, Optional.empty(), nozzle, false);

		assertThat(result).isPresent();
		assertThat(result.get().getNozzleStartPosition()).isEqualTo(1.0);
		assertThat(result.get().getNozzleCloseOverVolume()).isEqualTo(2.0);
		// e2 and e3 alone cover the 2.0mm3 target - they're elided (audit trail in their comment
		// text). e1 was only walked to *confirm* enough extrusion exists further back; it's never
		// actually part of the copy and is left untouched.
		assertThat(e3.getExtrusion().isEInUse()).isFalse();
		assertThat(e2.getExtrusion().isEInUse()).isFalse();
		assertThat(e3.getCommentText()).contains("Elided-");
		assertThat(e2.getCommentText()).contains("Elided-");
		assertThat(e1.getExtrusion().isEInUse()).isTrue();
		// Clones were appended as siblings after e3, carrying the B ramp down to 0.
		assertThat(fill.getChildren()).hasSizeGreaterThan(3);
		assertThat(result.get().getNodeContainingFinalClose().getNozzlePosition().getB()).isEqualTo(0.0);
	}

	private interface OverwriteCall
	{
		Optional<CloseResult> call() throws NotEnoughAvailableExtrusionException;
	}

	private static Optional<CloseResult> assertDoesNotThrowOverwrite(OverwriteCall call)
	{
		try
		{
			return call.call();
		}
		catch (NotEnoughAvailableExtrusionException ex)
		{
			throw new AssertionError("Expected enough extrusion", ex);
		}
	}
}
