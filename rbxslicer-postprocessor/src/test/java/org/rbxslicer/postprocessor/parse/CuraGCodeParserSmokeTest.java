package org.rbxslicer.postprocessor.parse;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.CommentNode;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OrphanObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.settings.PrinterInfo;

/**
 * Cheap end-to-end smoke test before translating the full 29-case legacy corpus — proves the
 * recursive-descent structure itself (object sections, orphan sections, section boundaries) on a
 * small hand-written snippet shaped like real Cura output.
 */
class CuraGCodeParserSmokeTest
{
	private static final PrinterInfo NO_BOUNDS = new PrinterInfo(0, 0, 0, true, true);

	private final CuraGCodeParser parser = new CuraGCodeParser();

	@Test
	void parsesOrphanPreambleThenObjectWithSections()
	{
		String buffer = String.join("\n",
				";LAYER:0",
				"M107",
				"G1 F1800 E-0.50000",
				"T0",
				";TYPE:WALL-OUTER",
				"G1 F480 X10.000 Y10.000 E0.02000",
				";TYPE:FILL",
				"G1 X11.000 Y11.000 E0.03000",
				"") + "\n"; // trailing blank -> trailing \n per precondition, then final split

		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		LayerNode layer = result.layer();

		assertThat(layer.getLayerNumber()).isZero();
		assertThat(layer.getChildren()).hasSize(2); // orphan-object(M107,retract) + T0-object

		// Legacy's OrphanObjectSection wraps AnySection results, and AnySection's OrphanSection
		// fallback itself greedily absorbs every ChildDirective-shaped line up to the next real
		// boundary (a T<n> line or a section designator) via its own OneOrMore(ChildDirective())
		// loop. So top-level content with no preceding T<n> is *always* wrapped two levels deep —
		// OrphanObjectDelineationNode > OrphanSectionNode > [the actual line nodes] — never bare
		// directly under LayerNode. Confirmed by re-deriving the grammar trace by hand; this is
		// non-obvious enough to be worth asserting explicitly rather than just relying on it.
		GCodeEventNode orphanObject = layer.getChildren().get(0);
		assertThat(orphanObject).isInstanceOf(OrphanObjectDelineationNode.class);
		assertThat(orphanObject.getChildren()).hasSize(1);
		GCodeEventNode orphanSection = orphanObject.getChildren().get(0);
		assertThat(orphanSection).isInstanceOf(org.rbxslicer.postprocessor.node.OrphanSectionNode.class);
		assertThat(orphanSection.getChildren()).hasSize(2);
		assertThat(orphanSection.getChildren().get(0)).isInstanceOf(MCodeNode.class);
		assertThat(orphanSection.getChildren().get(1)).isInstanceOf(RetractNode.class);

		GCodeEventNode object = layer.getChildren().get(1);
		assertThat(object).isInstanceOf(ObjectDelineationNode.class);
		assertThat(((ObjectDelineationNode) object).getObjectNumber()).isZero();
		assertThat(object.getChildren()).hasSize(2);
		assertThat(object.getChildren().get(0)).isInstanceOf(OuterPerimeterSectionNode.class);
		assertThat(object.getChildren().get(1)).isInstanceOf(FillSectionNode.class);

		GCodeEventNode wallOuter = object.getChildren().get(0);
		assertThat(wallOuter.getChildren()).hasSize(1);
		assertThat(wallOuter.getChildren().get(0)).isInstanceOf(ExtrusionNode.class);

		ExtrusionNode firstExtrusion = (ExtrusionNode) wallOuter.getChildren().get(0);
		assertThat(firstExtrusion.getMovement().getX()).isEqualTo(10.0);
		assertThat(firstExtrusion.getExtrusion().getE()).isEqualTo(0.02);
		assertThat(firstExtrusion.getFeedrate().getFeedRate_mmPerMin()).isEqualTo(480.0);

		// Second extrusion has no F token, but inherits feedrateInForce like every other
		// movement directive — confirmed empirically against the real legacy parser (the
		// inheritance lives in the shared Feedrate(Var) grammar rule's unconditional fallback
		// branch, not in each directive's own action; an earlier reading of only the directive
		// action code missed this and wrongly concluded Extrusion was the odd one out).
		ExtrusionNode secondExtrusion = (ExtrusionNode) object.getChildren().get(1).getChildren().get(0);
		assertThat(secondExtrusion.getFeedrate().isFeedrateSet()).isTrue();
		assertThat(secondExtrusion.getFeedrate().getFeedRate_mmPerMin()).isEqualTo(480.0);
	}

	@Test
	void travelWithZBecomesLayerChangeNotTravel()
	{
		String buffer = String.join("\n",
				";LAYER:1",
				"G0 F12000 X5.000 Y6.000 Z0.300",
				"") + "\n";

		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		GCodeEventNode child = unwrapOrphan(result.layer());

		assertThat(child).isInstanceOf(org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode.class);
	}

	@Test
	void carryOverStateThreadsAcrossLayers()
	{
		// Uses a travel line (not extrusion) to demonstrate feedrate carry-over — extrusion is
		// the one directive that does not inherit feedrateInForce (see the test above).
		String buffer1 = String.join("\n", ";LAYER:0", "G0 F900 X1.000 Y1.000", "") + "\n";
		LayerParseResult r1 = parser.parseLayer(buffer1, LayerParseState.initial(), NO_BOUNDS);

		String buffer2 = String.join("\n", ";LAYER:1", "G0 X2.000 Y2.000", "") + "\n";
		LayerParseResult r2 = parser.parseLayer(buffer2, r1.stateOut(), NO_BOUNDS);

		// A travel line matches OrphanObjectSection's own FirstOf(TravelDirective, AnySection)
		// branch directly, so it's wrapped only ONE level deep (OrphanObjectDelineationNode >
		// TravelNode) — not two like the AnySection/OrphanSection fallback path unwrapOrphan()
		// handles below. Different content shapes take different paths through the same rule.
		org.rbxslicer.postprocessor.node.TravelNode secondLayerFirstMove =
				(org.rbxslicer.postprocessor.node.TravelNode) r2.layer().getChildren().get(0).getChildren().get(0);
		// No F on this line -> inherits feedrateInForce carried over from layer 0.
		assertThat(secondLayerFirstMove.getFeedrate().getFeedRate_mmPerMin()).isEqualTo(900.0);
		assertThat(secondLayerFirstMove.getMovement().getX()).isEqualTo(2.0);
	}

	@Test
	void zOnlyFirstMoveOfLayerInheritsXYFromPreviousLayer()
	{
		// Cura emits a Z-only hop at a layer boundary when the extruder switches. Without X/Y
		// carry-over it rendered as a travel to the bed corner (X0 Y0), and the valve-open that
		// followed dragged a thread from there to the model.
		String buffer1 = String.join("\n", ";LAYER:0", "G0 F900 X150.000 Y100.000", "") + "\n";
		LayerParseResult r1 = parser.parseLayer(buffer1, LayerParseState.initial(), NO_BOUNDS);

		String buffer2 = String.join("\n", ";LAYER:1", "G1 F5400 Z21.100", "") + "\n";
		LayerParseResult r2 = parser.parseLayer(buffer2, r1.stateOut(), NO_BOUNDS);

		org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode hop =
				(org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode) unwrapOrphan(r2.layer());
		assertThat(hop.getMovement().getX()).isEqualTo(150.0);
		assertThat(hop.getMovement().getY()).isEqualTo(100.0);
		assertThat(hop.getMovement().getZ()).isEqualTo(21.1);
	}

	@Test
	void layerWithNoZMoveOfItsOwnKeepsThePreviousLayersHeight()
	{
		// Cura writes the Z move to the next layer at the end of the layer before it. A layer that opens
		// straight onto an extrusion therefore has no Z move in its own body and used to report
		// ";LAYER:n height:0.000" because the head height reset to 0 per layer.
		String buffer1 = String.join("\n", ";LAYER:0", "T0", ";TYPE:WALL-INNER", "G1 F900 X1.000 Y1.000 Z20.100 E0.02000", "") + "\n";
		LayerParseResult r1 = parser.parseLayer(buffer1, LayerParseState.initial(), NO_BOUNDS);

		String buffer2 = String.join("\n", ";LAYER:1", "G1 F900 X2.000 Y2.000 E0.02000", "") + "\n";
		LayerParseResult r2 = parser.parseLayer(buffer2, r1.stateOut(), NO_BOUNDS);

		assertThat(r1.layer().getLayerHeight_mm()).isEqualTo(20.1);
		assertThat(r2.layer().getLayerHeight_mm()).isEqualTo(20.1);
	}

	@Test
	void zMoveCarryingAnUnretractIsSplitIntoUnretractThenMove()
	{
		// CuraEngine 5 folds the extruder-switch prime into the hop-down when a layer opens on a tool
		// change. Parsed as one line it is an ExtrusionNode: the 32.47 prime is printed as material
		// on the valve-open plunge (a blob). It must parse as the unretract and the move a normal
		// tool switch has separately.
		String buffer = String.join("\n",
				";LAYER:99",
				"T0",
				";TYPE:WALL-INNER",
				"G1 F5400 Z20.1 E32.47131",
				"G1 F858.7 X145.602 Y100.792 E0.00965",
				"") + "\n";
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);

		java.util.List<GCodeEventNode> movesAndExtrusions = nodesOfInterest(result.layer());

		assertThat(movesAndExtrusions).hasSize(3);
		org.rbxslicer.postprocessor.node.UnretractNode unretract =
				(org.rbxslicer.postprocessor.node.UnretractNode) movesAndExtrusions.get(0);
		assertThat(unretract.getExtrusion().getE()).isEqualTo(32.47131);
		org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode drop =
				(org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode) movesAndExtrusions.get(1);
		assertThat(drop.getMovement().getZ()).isEqualTo(20.1);
		assertThat(drop.getFeedrate().getFeedRate_mmPerMin()).as("the move keeps the line's own feedrate").isEqualTo(5400.0);
		ExtrusionNode wall = (ExtrusionNode) movesAndExtrusions.get(2);
		assertThat(wall.getExtrusion().getE()).as("only the real wall segment extrudes").isEqualTo(0.00965);
	}

	@Test
	void zMoveCarryingARetractIsSplitIntoRetractThenMove()
	{
		String buffer = String.join("\n",
				";LAYER:1",
				"T0",
				";TYPE:WALL-INNER",
				"G1 F1200 Z21.1 E-3.00000",
				"") + "\n";
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);

		java.util.List<GCodeEventNode> movesAndExtrusions = nodesOfInterest(result.layer());

		assertThat(movesAndExtrusions).hasSize(2);
		assertThat(movesAndExtrusions.get(0)).isInstanceOf(RetractNode.class);
		assertThat(((RetractNode) movesAndExtrusions.get(0)).getExtrusion().getE()).isEqualTo(-3.0);
		assertThat(movesAndExtrusions.get(1)).isInstanceOf(org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode.class);
	}

	@Test
	void extrudingMoveWithXYAndZIsStillAnExtrusion()
	{
		// Only a Z-only move with an extruder word is a folded retraction; anything that also moves
		// in X/Y is a real extruding move and must not be split.
		String buffer = String.join("\n",
				";LAYER:1",
				"T0",
				";TYPE:WALL-INNER",
				"G1 F858.7 X10.000 Y10.000 Z0.3 E0.02000",
				"") + "\n";
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);

		java.util.List<GCodeEventNode> movesAndExtrusions = nodesOfInterest(result.layer());

		assertThat(movesAndExtrusions).hasSize(1);
		assertThat(movesAndExtrusions.get(0)).isInstanceOf(ExtrusionNode.class);
	}

	private static java.util.List<GCodeEventNode> nodesOfInterest(LayerNode layer)
	{
		java.util.List<GCodeEventNode> found = new java.util.ArrayList<>();
		var it = layer.treeSpanningIterator(null);
		while (it.hasNext())
		{
			GCodeEventNode node = it.next();
			if (node instanceof org.rbxslicer.postprocessor.node.UnretractNode || node instanceof RetractNode
					|| node instanceof org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode || node instanceof ExtrusionNode)
			{
				found.add(node);
			}
		}
		return found;
	}

	@Test
	void commentLineIsPreserved()
	{
		String buffer = String.join("\n", ";LAYER:0", ";Generated with Cura_SteamEngine DEV", "") + "\n";
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		GCodeEventNode child = unwrapOrphan(result.layer());
		assertThat(child).isInstanceOf(CommentNode.class);
		assertThat(((CommentNode) child).getRawCommentText()).isEqualTo("Generated with Cura_SteamEngine DEV");
	}

	/** Unwraps OrphanObjectDelineationNode > OrphanSectionNode > firstChild — see the note above. */
	private static GCodeEventNode unwrapOrphan(LayerNode layer)
	{
		return layer.getChildren().get(0).getChildren().get(0).getChildren().get(0);
	}
}
