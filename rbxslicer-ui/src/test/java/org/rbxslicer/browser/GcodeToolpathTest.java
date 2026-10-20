package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/** {@link GcodeToolpath}: Robox post-processor output into renderable segments. */
class GcodeToolpathTest
{
	private static GcodeToolpath parse(String gcode) throws IOException
	{
		return GcodeToolpath.parse(new BufferedReader(new StringReader(gcode)));
	}

	/** One layer of a printable file: header noise before it, footer macro after it. */
	private static String layer(String body)
	{
		return "G0 X1 Y1 ; pre-print macro move, must not become a segment\n"
				+ ";LAYER:0 height:0.300\n" + body
				+ "; Post print gcode\nG0 X200 Y200 ; post-print macro move\n";
	}

	@Test
	void extrusionWidthIsVolumeOverLengthAndLayerThickness() throws IOException
	{
		// 10 mm long, first layer so thickness = z = 0.3; volume 1.5 mm³ -> width 0.5 mm
		GcodeToolpath path = parse(layer(";TYPE:WALL-OUTER\nG1 F12000 X0 Y0 Z0.3\nG1 F600 X10 Y0 E1.5\n"));

		assertThat(path.extrusionCount()).isEqualTo(1);
		float[] s = path.extrusions();
		assertThat(s[3]).isEqualTo(10f);
		assertThat(s[6]).isCloseTo(0.5f, within(1e-4f));
		assertThat(s[7]).isCloseTo(0.3f, within(1e-4f));
		assertThat(s[8]).isCloseTo(10f, within(1e-4f)); // F600 mm/min
		assertThat(s[9]).isEqualTo(GcodeToolpath.TYPE_OUTER_WALL);
		assertThat(s[10]).isEqualTo(0f); // E axis
	}

	@Test
	void theDAxisIsTheSecondExtruder() throws IOException
	{
		GcodeToolpath path = parse(layer("G1 F12000 X0 Y0 Z0.3\nG1 F600 X5 Y0 D0.6\n"));

		assertThat(path.extrusions()[10]).isEqualTo(1f);
		assertThat(path.volumeByExtruder()[1]).isCloseTo(0.6, within(1e-9));
		assertThat(path.volumeByExtruder()[0]).isZero();
	}

	@Test
	void eachToolRemembersWhichExtruderAxisItPrintedWith() throws IOException
	{
		// the dual-material head's convention: tool 0 pushes material through D, tool 1 through E
		GcodeToolpath path = parse(layer("T0\nG1 F12000 X0 Y0 Z0.3\nG1 F600 X5 Y0 D0.6\nT1\nG1 F600 X10 Y0 E0.6\n"));

		assertThat(path.extruderByTool()).containsExactly(1, 0);
		assertThat(path.volumeByTool()[0]).isCloseTo(0.6, within(1e-9));
		assertThat(path.volumeByTool()[1]).isCloseTo(0.6, within(1e-9));
	}

	@Test
	void aMoveWithNoExtruderAxisIsTravelNotExtrusion() throws IOException
	{
		GcodeToolpath path = parse(layer("G1 F12000 X0 Y0 Z0.3\nG1 F12000 X10 Y0\n"));

		assertThat(path.extrusionCount()).isZero();
		assertThat(path.travelCount()).isEqualTo(1);
		assertThat(path.travels()[3]).isEqualTo(10f);
	}

	@Test
	void aToolSelectSharingALineWithATravelIsBothAToolChangeAndAMove() throws IOException
	{
		GcodeToolpath path = parse(layer("T0\nG1 F12000 X0 Y0 Z0.3\nT1 F12000 X10 Y0\nG1 F600 X15 Y0 E0.5\n"));

		assertThat(path.toolChanges()).isEqualTo(1);
		assertThat(path.travelCount()).isEqualTo(1);
		assertThat(path.travels()[3]).isEqualTo(10f);
		assertThat(path.volumeByTool()[1]).isCloseTo(0.5, within(1e-9));
	}

	/**
	 * A valved nozzle extrudes with no E/D on the move: the close ramp steps B down, and the volume
	 * the valve meters instead of the extruder is only marked by an {@code Elided-} comment.
	 */
	@Test
	void valveMovesAreExtrusionEvenWithoutAnExtruderValue() throws IOException
	{
		GcodeToolpath path = parse(layer("""
				G1 F12000 X0 Y0 Z0.3
				G1 B1
				G1 F480 X2 Y0 D0.2
				G1 F480 X4 Y0 ; Elided-ID001
				G1 F480 X6 Y0 B0.5 ; copied node <ID004
				G1 F480 X7 Y0 B0 ; copied node <ID004
				G1 F480 X8 Y0 B0 ; End of copy close segment
				"""));

		// D move, elided, ramp 1->0.5, ramp 0.5->0 are extrusion; the final B0 -> B0 move is a closed travel
		assertThat(path.extrusionCount()).isEqualTo(4);
		assertThat(path.travelCount()).isEqualTo(1);
	}

	@Test
	void aMoveWithNoVolumeKeepsTheLastWidthOfItsFeatureType() throws IOException
	{
		GcodeToolpath path = parse(layer("""
				;TYPE:WALL-INNER
				G1 F12000 X0 Y0 Z0.3
				G1 F480 X10 Y0 D1.5
				G1 F480 X20 Y0 ; Elided-ID001
				"""));

		assertThat(path.extrusionCount()).isEqualTo(2);
		assertThat(path.extrusions()[GcodeToolpath.EXTRUSION_STRIDE + 6]).isCloseTo(0.5f, within(1e-4f));
		assertThat(path.extrusions()[GcodeToolpath.EXTRUSION_STRIDE + 10]).isEqualTo(1f); // stays on the D extruder
	}

	@Test
	void layersRecordAbsoluteZThicknessAndWhereTheirSegmentsEnd() throws IOException
	{
		GcodeToolpath path = parse("""
				;LAYER:0 height:0.300
				G1 F12000 X0 Y0 Z0.300
				G1 F600 X10 Y0 E1
				G1 F12000 X10 Y5
				;LAYER:1 height:0.500
				G1 F12000 X0 Y5 Z0.500
				G1 F600 X10 Y5 E1
				; Post print gcode
				""");

		assertThat(path.layers()).hasSize(2);
		GcodeToolpath.Layer first = path.layers().get(0);
		GcodeToolpath.Layer second = path.layers().get(1);
		assertThat(first.z()).isEqualTo(0.3f);
		assertThat(first.height()).isEqualTo(0.3f);
		assertThat(first.extrusionEnd()).isEqualTo(1);
		assertThat(first.travelEnd()).isEqualTo(1);
		assertThat(second.z()).isEqualTo(0.5f);
		assertThat(second.height()).isCloseTo(0.2f, within(1e-4f)); // thickness is the step between layers
		assertThat(second.extrusionEnd()).isEqualTo(2);
		assertThat(second.travelEnd()).isEqualTo(2);
	}

	@Test
	void aLayerWrittenWithZeroHeightTakesItsZFromWhereTheHeadIs() throws IOException
	{
		// the post-processor writes `height:0.000` when a layer has no Z move of its own: its Z move
		// is the last one of the layer before, so without this the extrusions render 2 mm wide and paper-thin
		GcodeToolpath path = parse("""
				;LAYER:0 height:0.300
				G1 F12000 X0 Y0 Z0.300
				G1 F600 X10 Y0 E1
				G1 F12000 X10 Y5 Z0.500
				;LAYER:1 height:0.000
				G1 F600 X0 Y5 E1
				; Post print gcode
				""");

		GcodeToolpath.Layer second = path.layers().get(1);
		assertThat(second.z()).isEqualTo(0.5f);
		assertThat(second.height()).isCloseTo(0.2f, within(1e-4f));
		// 10 mm long, 1 mm³, 0.2 mm thick -> 0.5 mm wide
		assertThat(path.extrusions()[GcodeToolpath.EXTRUSION_STRIDE + 6]).isCloseTo(0.5f, within(1e-4f));
		assertThat(path.extrusions()[GcodeToolpath.EXTRUSION_STRIDE + 7]).isCloseTo(0.2f, within(1e-4f));
	}

	/** The real file with its statistics block appended, as the Preview reads it. */
	private static GcodeToolpath parseRealDice() throws IOException
	{
		try (InputStream gcode = GcodeToolpathTest.class.getResourceAsStream("/gcode/cura_2_colour_dice_robox.gcode");
				InputStream stats = GcodeToolpathTest.class.getResourceAsStream("/gcode/cura_2_colour_dice.statistics");
				BufferedReader reader = new BufferedReader(new InputStreamReader(
						new SequenceInputStream(gcode, stats), StandardCharsets.UTF_8)))
		{
			return GcodeToolpath.parse(reader);
		}
	}

	@Test
	void theTimelineSpansExactlyWhatThePrintTimeEstimateSaysLayerByLayer() throws IOException
	{
		GcodeToolpath path = parseRealDice();

		GcodeToolpath.Layer previous = null;
		for (int i = 0; i < path.layers().size(); i++)
		{
			GcodeToolpath.Layer layer = path.layers().get(i);
			assertThat(layer.timeStart()).as("layer %d starts where the last ended", i)
					.isCloseTo(previous == null ? 0 : previous.timeEnd(), within(1e-9));
			assertThat(layer.timeEnd() - layer.timeStart()).as("layer %d length", i)
					.isCloseTo(SlicePreviewJson.secondsOfLayer(path.statistics(), i), within(1e-6));
			previous = layer;
		}
		assertThat(path.duration()).isCloseTo(path.statistics().getPredictedDuration(), within(1e-6));
	}

	@Test
	void everySegmentRunsForwardInsideItsOwnLayerInPrintOrder() throws IOException
	{
		GcodeToolpath path = parseRealDice();
		float[] timeline = path.timeline();
		assertThat(timeline).hasSize(2 * (path.extrusionCount() + path.travelCount()));

		int extrusion = 0;
		int travel = 0;
		for (GcodeToolpath.Layer layer : path.layers())
		{
			double length = layer.timeEnd() - layer.timeStart();
			float lastEnd = 0;
			for (; extrusion < layer.extrusionEnd(); extrusion++)
			{
				float start = timeline[2 * extrusion];
				float end = timeline[2 * extrusion + 1];
				assertThat(end).isGreaterThanOrEqualTo(start);
				assertThat(start).isGreaterThanOrEqualTo(lastEnd);
				assertThat((double) end).isLessThanOrEqualTo(length + 1e-3);
				lastEnd = end;
			}
			lastEnd = 0;
			for (; travel < layer.travelEnd(); travel++)
			{
				int at = 2 * (path.extrusionCount() + travel);
				assertThat(timeline[at + 1]).isGreaterThanOrEqualTo(timeline[at]);
				assertThat(timeline[at]).isGreaterThanOrEqualTo(lastEnd);
				lastEnd = timeline[at + 1];
			}
		}
	}

	@Test
	void theStopsAreHomingThenOneSecondPerToolChangeWithTheHeadStill() throws IOException
	{
		GcodeToolpath path = parseRealDice();

		GcodeToolpath.Wait homing = path.waits().get(0);
		assertThat(homing.kind()).isEqualTo(GcodeToolpath.WAIT_HOMING);
		assertThat(homing.start()).isZero();
		assertThat(homing.end()).isEqualTo(60.0);

		long toolChanges = path.waits().stream().filter(w -> w.kind().equals(GcodeToolpath.WAIT_TOOL_CHANGE)).count();
		assertThat(toolChanges).isGreaterThan(20);
		path.waits().stream().filter(w -> w.kind().equals(GcodeToolpath.WAIT_TOOL_CHANGE))
				.forEach(w -> assertThat(w.end() - w.start()).isCloseTo(1.0, within(1e-6)));
		// the printer is told to wait for temperature all through this file; the estimate does not time it
		path.waits().stream().filter(w -> w.kind().equals(GcodeToolpath.WAIT_HEAT))
				.forEach(w -> assertThat(w.end()).isEqualTo(w.start()));
		for (int i = 1; i < path.waits().size(); i++)
			assertThat(path.waits().get(i).start()).isGreaterThanOrEqualTo(path.waits().get(i - 1).start());
	}

	@Test
	void aDwellIsAStopAndNothingMovesDuringIt() throws IOException
	{
		GcodeToolpath path = parse(layer("G1 F12000 X0 Y0 Z0.3\nG1 F600 X10 Y0 E1.5\nG4 S5\nG1 F600 X20 Y0 E1.5\n"));

		GcodeToolpath.Wait dwell = path.waits().stream().filter(w -> w.kind().equals(GcodeToolpath.WAIT_DWELL)).findFirst().orElseThrow();
		assertThat(dwell.end() - dwell.start()).isCloseTo(5.0, within(1e-6));
		float[] timeline = path.timeline();
		assertThat(path.extrusionCount()).isEqualTo(2);
		// no statistics, so the layer runs from 0 and the clock is the replay's own: the second
		// extrusion starts when the dwell ends, the first has long finished
		assertThat((double) timeline[1]).isLessThanOrEqualTo(dwell.start() + 1e-3);
		assertThat((double) timeline[2]).isCloseTo(dwell.end(), within(1e-3));
		assertThat(path.duration()).isCloseTo(path.layers().get(0).timeEnd(), within(1e-9));
	}

	@Test
	void featureTypesMapToTheirColourSlots() throws IOException
	{
		assertThat(GcodeToolpath.typeOf("WALL-OUTER")).isEqualTo(GcodeToolpath.TYPE_OUTER_WALL);
		assertThat(GcodeToolpath.typeOf("WALL-INNER")).isEqualTo(GcodeToolpath.TYPE_INNER_WALL);
		assertThat(GcodeToolpath.typeOf("FILL")).isEqualTo(GcodeToolpath.TYPE_INFILL);
		assertThat(GcodeToolpath.typeOf("SKIN")).isEqualTo(GcodeToolpath.TYPE_TOP_BOTTOM);
		assertThat(GcodeToolpath.typeOf("SUPPORT")).isEqualTo(GcodeToolpath.TYPE_SUPPORT);
		assertThat(GcodeToolpath.typeOf("SUPPORT-INTERFACE")).isEqualTo(GcodeToolpath.TYPE_SUPPORT);
		assertThat(GcodeToolpath.typeOf("SKIRT")).isEqualTo(GcodeToolpath.TYPE_SKIRT);
		assertThat(GcodeToolpath.typeOf("SOMETHING-NEW")).isEqualTo(GcodeToolpath.TYPE_SKIRT);
	}

	@Test
	void theRealTwoColourDiceFileParsesIntoFiftyLayersOnBothExtruders() throws IOException
	{
		GcodeToolpath path;
		try (InputStream gcode = getClass().getResourceAsStream("/gcode/cura_2_colour_dice_robox.gcode");
				InputStream stats = getClass().getResourceAsStream("/gcode/cura_2_colour_dice.statistics");
				BufferedReader reader = new BufferedReader(new InputStreamReader(
						new SequenceInputStream(gcode, stats), StandardCharsets.UTF_8)))
		{
			path = GcodeToolpath.parse(reader);
		}

		assertThat(path.layers()).hasSize(50);
		assertThat(path.layers().get(0).z()).isEqualTo(0.3f);
		assertThat(path.layers().get(49).z()).isEqualTo(15.0f);
		assertThat(path.layers().get(49).extrusionEnd()).isEqualTo(path.extrusionCount());

		assertThat(path.volumeByExtruder()[0]).isGreaterThan(0);
		assertThat(path.volumeByExtruder()[1]).isGreaterThan(0);
		assertThat(path.toolChanges()).isGreaterThan(20);
		assertThat(path.volumeByType()[GcodeToolpath.TYPE_OUTER_WALL]).isGreaterThan(0);
		assertThat(path.volumeByType()[GcodeToolpath.TYPE_INNER_WALL]).isGreaterThan(0);
		assertThat(path.volumeByType()[GcodeToolpath.TYPE_INFILL]).isGreaterThan(0);

		// the post-processor's own volume accounting is the independent check on ours
		assertThat(path.statistics().geteVolumeUsed()).isCloseTo(1933.6, within(1.0));
		assertThat(path.volumeByExtruder()[0]).isCloseTo(path.statistics().geteVolumeUsed(), within(path.statistics().geteVolumeUsed() * 0.05));
		assertThat(path.volumeByExtruder()[1]).isCloseTo(path.statistics().getdVolumeUsed(), within(path.statistics().getdVolumeUsed() * 0.05));

		// nothing outside the 210 x 150 bed, and every width is a believable line
		float[] e = path.extrusions();
		for (int i = 0; i < path.extrusionCount(); i++)
		{
			int o = i * GcodeToolpath.EXTRUSION_STRIDE;
			assertThat(e[o]).isBetween(0f, 210f);
			assertThat(e[o + 1]).isBetween(0f, 150f);
			assertThat(e[o + 6]).isBetween(0.1f, 2.0f);
		}
		assertThat(path.minSpeed()).isGreaterThan(0f);
		assertThat(path.maxSpeed()).isGreaterThanOrEqualTo(path.minSpeed());
	}

	// -------------------------------------------------------------------------
	// The printer's line numbers
	// -------------------------------------------------------------------------

	/** Two layers, one extrusion each; the executable lines (1-based) are marked. */
	private static final String TWO_LAYERS = """
			G0 X1 Y1 ; pre-print macro move
			;LAYER:0 height:0.300
			   ; an indented comment is no line at all

			G1 F12000 X0 Y0 Z0.3
			G1 F600 X10 Y0 E1.5 ; the first extrusion
			;LAYER:1 height:0.600
			G1 F600 X20 Y0 Z0.6 E1.5
			; Post print gcode
			G0 X200 Y200
			""";

	@Test
	void executableLinesAreCountedTheWayTheStreamerCleansThem() throws IOException
	{
		// a comment-only line, a whitespace-only line and an empty one are not sent; a line with an inline comment is
		assertThat(parse(TWO_LAYERS).executableLines()).isEqualTo(5);
		assertThat(GcodeToolpath.isExecutable("G1 X1 ; move")).isTrue();
		assertThat(GcodeToolpath.isExecutable("  ; only a comment")).isFalse();
		assertThat(GcodeToolpath.isExecutable("   \t")).isFalse();
		assertThat(GcodeToolpath.isExecutable("")).isFalse();
	}

	@Test
	void theStateAtALineIsTheEndOfTheLastSegmentThePrinterHasTaken() throws IOException
	{
		GcodeToolpath path = parse(TWO_LAYERS);
		// line 1 is the pre-print move, 2 places the head, 3 is the first extrusion, 4 the second
		assertThat(path.extrusionCount()).isEqualTo(2);

		GcodeToolpath.LineState nothingYet = path.stateAtLine(0);
		assertThat(nothingYet.time()).isZero();
		assertThat(nothingYet.layer()).isZero();

		GcodeToolpath.LineState first = path.stateAtLine(3);
		assertThat(first.layer()).isZero();
		assertThat(first.z()).isEqualTo(0.3f);
		assertThat(first.speed()).isCloseTo(10f, within(1e-4f));
		assertThat(first.time()).isCloseTo(path.layers().get(0).timeStart() + path.timeline()[1], within(1e-6));

		GcodeToolpath.LineState second = path.stateAtLine(4);
		assertThat(second.layer()).isEqualTo(1);
		assertThat(second.z()).isEqualTo(0.6f);
		assertThat(second.time()).isCloseTo(path.layers().get(1).timeStart() + path.timeline()[3], within(1e-6));
		assertThat(second.time()).isGreaterThan(first.time());

		// the line after the last segment is not one of its own: still that segment's end
		assertThat(path.stateAtLine(4).time()).isLessThanOrEqualTo(path.duration());
	}

	@Test
	void onceEveryLineIsTakenThePrintIsDone() throws IOException
	{
		GcodeToolpath path = parse(TWO_LAYERS);

		assertThat(path.stateAtLine(path.executableLines()).time()).isEqualTo(path.duration());
		assertThat(path.stateAtLine(path.executableLines() + 10).layer()).isEqualTo(1);
	}

	@Test
	void aTravelCountsAsProgressToo() throws IOException
	{
		GcodeToolpath path = parse(layer("G1 F12000 X0 Y0 Z0.3\nG1 F600 X10 Y0 E1.5\nG1 F12000 X30 Y0\n"));
		// 1 pre-print, 2 place, 3 extrusion, 4 travel
		GcodeToolpath.LineState extruded = path.stateAtLine(3);
		GcodeToolpath.LineState travelled = path.stateAtLine(4);

		assertThat(travelled.time()).isGreaterThan(extruded.time());
		assertThat(travelled.speed()).as("speed is the last extrusion's").isEqualTo(extruded.speed());
	}

	/**
	 * The assumption the whole live view stands on: the printer's line number counts the lines that
	 * survive the streamer's cleaning, which is how the post-processor counted them into its own
	 * statistics — so a real file's two counts must agree, and its layer table must land each layer's
	 * last line on that layer.
	 */
	@Test
	void theRealFilesExecutableLinesAgreeWithThePostProcessorsOwnLineCounts() throws IOException
	{
		GcodeToolpath path;
		try (InputStream gcode = getClass().getResourceAsStream("/gcode/cura_2_colour_dice_robox.gcode");
				InputStream stats = getClass().getResourceAsStream("/gcode/cura_2_colour_dice.statistics");
				BufferedReader reader = new BufferedReader(new InputStreamReader(
						new SequenceInputStream(gcode, stats), StandardCharsets.UTF_8)))
		{
			path = GcodeToolpath.parse(reader);
		}

		assertThat(path.executableLines()).isEqualTo(path.statistics().getNumberOfLines());

		java.util.List<Integer> layerEnds = path.statistics().getLayerNumberToLineNumber();
		for (int layer = 0; layer < path.layers().size() - 1; layer++)
			assertThat(path.stateAtLine(layerEnds.get(layer)).layer()).as("layer %d", layer).isEqualTo(layer);
	}
}
