package org.rbxslicer.postprocessor.output;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.IMacroSource;
import org.rbxslicer.postprocessor.time.ExtruderTimeAndVolumeCalcComponent;
import org.rbxslicer.postprocessor.time.TimeAndVolumeCalcResult;
import org.rbxslicer.postprocessor.time.TimeCalcComponent;

/**
 * Byte-diffs {@link FooterWriter}'s output against the real footer captured from legacy for
 * rung A / {@code cura_2_colour_dice.gcode}. Unlike {@link HeaderWriterGoldenTest}, there is no
 * separately-captured {@code after_print} macro-body fixture (the golden manifest doesn't record
 * expanded macro text) — the macro body is sliced directly out of the golden {@code _robox.gcode}
 * file's own {@code "; Post print gcode"} section and fed back via a fixed {@link IMacroSource},
 * the same "feed back what was captured, prove the wrapper is byte-exact" strategy.
 */
class FooterWriterGoldenTest
{
	@Test
	void matchesGoldenFooterForRungA_cura2ColourDice() throws IOException
	{
		String golden = readGoldenFile();
		List<String> macroBody = extractPostPrintMacroBody(golden);
		IMacroSource fixedMacroSource = (name, headTypeCode, n0, n1, safety) -> macroBody;

		// Values read directly from the golden footer's own summary block:
		// E volume 2083.173949618519 / 823s (00:13:43), D volume 0 / 0s, feedrate-independent
		// 165s (00:02:45), total 988s (00:16:28).
		ExtruderTimeAndVolumeCalcComponent eStats = new ExtruderTimeAndVolumeCalcComponent();
		eStats.incrementVolume(2083.173949618519);
		eStats.getDuration().incrementDuration(0, 823);
		ExtruderTimeAndVolumeCalcComponent dStats = new ExtruderTimeAndVolumeCalcComponent();
		TimeCalcComponent feedrateIndependent = new TimeCalcComponent();
		feedrateIndependent.incrementDuration(0, 165);
		TimeAndVolumeCalcResult result = new TimeAndVolumeCalcResult(eStats, dStats, feedrateIndependent);

		StringWriter out = new StringWriter();
		BufferedGCodeWriter sink = new BufferedGCodeWriter(out);
		new FooterWriter(fixedMacroSource).appendPostPrintFooter(sink, result, "RBXDV-S3", false, false, false);
		sink.flush();

		String expected = golden.substring(golden.indexOf(";\n; Post print gcode\n"));
		assertThat(out.toString()).isEqualTo(expected);
	}

	private static List<String> extractPostPrintMacroBody(String golden)
	{
		String startMarker = ";\n; Post print gcode\n";
		String endMarker = "; End of Post print gcode\n";
		int start = golden.indexOf(startMarker) + startMarker.length();
		int end = golden.indexOf(endMarker, start);
		String body = golden.substring(start, end);
		String[] lines = body.split("\n", -1);
		return List.of(lines).subList(0, lines.length - 1);
	}

	private static String readGoldenFile() throws IOException
	{
		try (InputStream in = FooterWriterGoldenTest.class
				.getResourceAsStream("/golden/expected/A_valveless/cura_2_colour_dice_robox.gcode"))
		{
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
