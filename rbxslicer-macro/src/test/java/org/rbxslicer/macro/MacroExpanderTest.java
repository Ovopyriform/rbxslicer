package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

class MacroExpanderTest
{
	private final MacroLibrary library = new MacroLibrary();
	private final MacroExpander expander = new MacroExpander(library);

	@Test
	void bannerReflectsSafetyFeatureRequest()
	{
		List<String> on = expander.expand("home_all", null, "RBX01-SM", false, false, true);
		List<String> off = expander.expand("home_all", null, "RBX01-SM", false, false, false);

		assertThat(on.get(0)).isEqualTo("; Printed with safety features ON");
		assertThat(off.get(0)).isEqualTo("; Printed with safety features OFF");
	}

	@Test
	void wrapsEachMacroInStartAndEndMarkers()
	{
		List<String> lines = expander.expand("home_all", null, "RBX01-SM", false, false, false);

		assertThat(lines).contains("; Macro Start - home_all", "; Macro End - home_all");
	}

	@Test
	void recursivelyInlinesSubMacroDirectives()
	{
		// home_all.gcode is just "Macro:home_all_axis_in_sequence" + "M84" - its body must appear
		// inlined, wrapped in its own markers, inside the home_all expansion.
		List<String> lines = expander.expand("home_all", null, "RBX01-SM", false, false, false);

		assertThat(lines).contains("; Macro Start - home_all_axis_in_sequence", "; Macro End - home_all_axis_in_sequence");
		assertThat(lines).anyMatch(l -> l.startsWith("M84"));
	}

	@Test
	void aSubMacroInvokedRepeatedlyIsExpandedEveryTime()
	{
		// nozzle_clean#N0 calls "Macro:cleaning_subroutine" ten times in a row.
		List<String> lines = expander.expand("nozzle_clean", null, "RBX01-DM", true, false, false);

		long startCount = lines.stream().filter(l -> l.equals("; Macro Start - cleaning_subroutine")).count();
		assertThat(startCount).isEqualTo(10);
	}

	@Test
	void circularReferenceThrowsWithTheChainInTheMessage()
	{
		MacroLibrary cyclic = cyclicLibrary();
		MacroExpander cyclicExpander = new MacroExpander(cyclic);

		assertThatThrownBy(() -> cyclicExpander.expand("a", null, "RBX01-SM", false, false, false))
				.isInstanceOf(MacroLoadException.class)
				.hasMessageContaining("circular dependency")
				.hasMessageContaining("a->b->a");
	}

	@Test
	void operativeLineCountSkipsBlankAndCommentLinesAndRecursesThroughDirectives()
	{
		// home_all.gcode: "Macro:home_all_axis_in_sequence" (not counted directly - it recurses)
		// + "M84" (1 operative line). home_all_axis_in_sequence.gcode has 9 non-blank,
		// non-comment lines (verified against the bundled file directly).
		int count = expander.operativeLineCount("home_all", null, "RBX01-SM", false, false, false);
		int subCount = expander.operativeLineCount("home_all_axis_in_sequence", null, "RBX01-SM", false, false, false);

		assertThat(count).isEqualTo(subCount + 1);
	}

	@Test
	void matchesRealCapturedLegacyOutputForBeforePrintOnRbxdvS3()
	{
		// Ground truth: openautomaker-base GoldenCaptureTest.captureRungA_valveless, printer==null
		// (-> default printer RBX01, no macros/RBX01/ subdir -> base directory), head RBXDV-S3,
		// both nozzles false, safety features false. See rbxslicer-postprocessor's
		// HeaderWriterGoldenTest, which feeds this exact fixture back through a fake IMacroSource.
		List<String> actual = expander.expand("before_print", "RBX01", "RBXDV-S3", false, false, false);
		List<String> expected = readFixture("/golden/before_print_macro_body_dice_canonical.txt");

		assertThat(actual).containsExactlyElementsOf(expected);
	}

	@Test
	void canonicalFixtureDiffersFromTheCapturedLegacyOriginalOnlyOnMacroMarkerLines()
	{
		List<String> canonical = readFixture("/golden/before_print_macro_body_dice_canonical.txt");
		List<String> legacy = readFixture("/golden/before_print_macro_body_dice_legacy.txt");

		assertThat(canonical).hasSameSizeAs(legacy);
		for (int i = 0; i < canonical.size(); i++)
		{
			String c = canonical.get(i);
			String l = legacy.get(i);
			if (c.equals(l))
				continue;

			assertThat(c).as("line %d should only differ on a Macro Start/End marker", i)
					.matches("^; Macro (Start|End) - .*$");
			assertThat(l).as("line %d should only differ on a Macro Start/End marker", i)
					.matches("^; Macro (Start|End) - .*$");
		}
	}

	private static List<String> readFixture(String resourcePath)
	{
		try (InputStream in = MacroExpanderTest.class.getResourceAsStream(resourcePath))
		{
			String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			String[] lines = content.split("\n", -1);
			// drop the spurious trailing empty element caused by the file's final newline
			return List.of(lines).subList(0, lines.length - 1);
		}
		catch (IOException e)
		{
			throw new RuntimeException(e);
		}
	}

	private static MacroLibrary cyclicLibrary()
	{
		return new MacroLibrary(java.util.Map.of(
				"a.gcode", List.of("Macro:b"),
				"b.gcode", List.of("Macro:a")));
	}
}
