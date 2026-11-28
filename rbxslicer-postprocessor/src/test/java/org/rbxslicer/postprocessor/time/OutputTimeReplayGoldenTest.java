package org.rbxslicer.postprocessor.time;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.rbxslicer.postprocessor.stats.PrintJobStatistics;

/**
 * Replays {@link OutputTimeReplay} over every real captured legacy output and holds it to the
 * estimate the legacy pipeline wrote into the same file: the clock at each tool node against the
 * {@code T start} it recorded, and each layer's total against the sum of the three per-layer
 * buckets in its {@code .statistics}.
 *
 * <p>Valve-less output (rung A) replays <em>exactly</em> (1e-6 s). Valved output does not: the
 * estimator reads each node's full-precision {@code B} (and the feedrate of the close ramp's
 * computed moves), but the file only carries {@code B} to two decimals, so every valve move's
 * duration is off by a rounding error. Measured on the three fixtures that is up to ~2.6% of a
 * layer and ~0.15% of a print — bounded here, and why a consumer wanting the estimate itself
 * (the Preview timeline) anchors each layer's move time to the {@code .statistics} figure.
 */
class OutputTimeReplayGoldenTest
{
	private static final String LAYER_PREFIX = ";LAYER:";
	private static final String POST_PRINT_MARKER = "; Post print gcode";
	private static final Pattern TOOL_START = Pattern.compile("T start ([0-9.eE+-]+)");
	private static final double VALVED_LAYER_TOLERANCE = 0.03;
	private static final double VALVED_TOTAL_TOLERANCE = 0.005;
	private static final double HOMING_AND_PURGE = TimeAndVolumeCalc.TIME_FOR_INITIAL_HOMING_S
			+ TimeAndVolumeCalc.TIME_FOR_PURGE_AND_LEVELLING_S;

	@TestFactory
	Stream<DynamicTest> replayMatchesTheCapturedEstimate()
	{
		List<DynamicTest> tests = new ArrayList<>();
		for (String rung : new String[] { "A_valveless", "B_sm_valved", "C_dm_valved" })
			for (String fixture : new String[] { "complexTest", "curaTwoObjects", "cura_2_colour_dice" })
				tests.add(DynamicTest.dynamicTest(rung + "/" + fixture, () -> check(rung, fixture)));
		return tests.stream();
	}

	private static void check(String rung, String fixture) throws IOException
	{
		List<String> gcode = read(rung, fixture + "_robox.gcode");
		boolean exact = rung.startsWith("A_");
		PrintJobStatistics stats = PrintJobStatistics.importStatisticsFromGCodeFile(read(rung, fixture + ".statistics"));

		// the captures are legacy output, which charges time for redundant tool selects (ledger N-15)
		OutputTimeReplay replay = new OutputTimeReplay(true);
		List<Double> layerSeconds = new ArrayList<>();
		double clock = 0;
		boolean inLayers = false;
		int toolAnchors = 0;
		for (String line : gcode)
		{
			if (line.startsWith(LAYER_PREFIX))
			{
				inLayers = true;
				layerSeconds.add(layerSeconds.isEmpty() ? HOMING_AND_PURGE : 0.0);
				continue;
			}
			if (line.startsWith(POST_PRINT_MARKER))
				break;
			if (!inLayers)
				continue;

			if (line.startsWith("; Suppressed Tool Node"))
			{
				Matcher m = TOOL_START.matcher(line);
				assertThat(m.find()).isTrue();
				double anchor = Double.parseDouble(m.group(1));
				toolAnchors++;
				if (exact)
					assertThat(clock).as("clock at suppressed tool node #%d", toolAnchors).isCloseTo(anchor, offset(1e-6));
				else
					assertThat(clock).as("clock at suppressed tool node #%d", toolAnchors)
							.isCloseTo(anchor, offset(Math.max(1.0, anchor * VALVED_TOTAL_TOLERANCE * 4)));
			}
			OutputTimeReplay.LineTime time = replay.accept(line);
			clock += time.seconds();
			int last = layerSeconds.size() - 1;
			layerSeconds.set(last, layerSeconds.get(last) + time.seconds());
		}

		for (int layer = 0; layer < layerSeconds.size(); layer++)
		{
			double expected = stats.getLayerNumberToPredictedDuration_E_FeedrateDependent().getOrDefault(layer, 0.0)
					+ stats.getLayerNumberToPredictedDuration_D_FeedrateDependent().getOrDefault(layer, 0.0)
					+ stats.getLayerNumberToPredictedDuration_FeedrateIndependent().getOrDefault(layer, 0.0);
			assertThat(layerSeconds.get(layer)).as("layer %d seconds", layer)
					.isCloseTo(expected, offset(exact ? 1e-6 : expected * VALVED_LAYER_TOLERANCE));
		}
		double total = stats.getPredictedDuration();
		assertThat(clock + HOMING_AND_PURGE).as("total")
				.isCloseTo(total, offset(exact ? 1e-6 : total * VALVED_TOTAL_TOLERANCE));
	}

	private static List<String> read(String rung, String name) throws IOException
	{
		try (InputStream in = OutputTimeReplayGoldenTest.class.getResourceAsStream("/golden/expected/" + rung + "/" + name))
		{
			assertThat(in).as(name).isNotNull();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
	}
}
