package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link PrintJobGcode}: finding the lines the printer is on by its own line number. */
class PrintJobGcodeTest
{
	@TempDir
	Path dir;

	private PrintJobGcode index(String gcode) throws IOException
	{
		return PrintJobGcode.index(Files.writeString(dir.resolve("output.gcode"), gcode, StandardCharsets.ISO_8859_1));
	}

	private static List<Integer> numbers(List<PrintJobGcode.Line> lines)
	{
		return lines.stream().map(PrintJobGcode.Line::line).toList();
	}

	@Test
	void linesAreNumberedTheWayThePrinterCountsThem() throws IOException
	{
		// comments, blank lines and whitespace-only lines are not sent, so they are not counted
		PrintJobGcode gcode = index("""
				; header
				G28
				  ; indented comment

				G1 X1 ; inline comment
				\t
				M104 S200
				""");

		assertThat(gcode.lineCount()).isEqualTo(3);
		assertThat(gcode.window(2, 0, 0)).containsExactly(new PrintJobGcode.Line(2, "G1 X1 ; inline comment"));
		assertThat(gcode.window(1, 0, 0)).containsExactly(new PrintJobGcode.Line(1, "G28"));
		assertThat(gcode.window(3, 0, 0)).containsExactly(new PrintJobGcode.Line(3, "M104 S200"));
	}

	@Test
	void theWindowIsTheLinesAroundTheOneBeingRun_clippedAtTheFileEnds() throws IOException
	{
		PrintJobGcode gcode = index("L1\nL2\nL3\nL4\nL5\nL6\nL7\nL8\n");

		assertThat(numbers(gcode.window(5, 3, 2))).containsExactly(2, 3, 4, 5, 6, 7);
		assertThat(numbers(gcode.window(2, 3, 2))).as("clipped at the start").containsExactly(1, 2, 3, 4);
		assertThat(numbers(gcode.window(8, 3, 2))).as("clipped at the end").containsExactly(5, 6, 7, 8);
	}

	@Test
	void beforeTheFirstLineTheWindowShowsTheFirstLines() throws IOException
	{
		PrintJobGcode gcode = index("L1\nL2\nL3\nL4\nL5\n");

		assertThat(numbers(gcode.window(0, 3, 2))).containsExactly(1, 2, 3);
	}

	@Test
	void aLineNumberPastTheEndHasNothingToShow() throws IOException
	{
		PrintJobGcode gcode = index("L1\nL2\n");

		assertThat(gcode.window(10, 3, 2)).isEmpty();
	}

	@Test
	void windowsOverACrlfFileCarryNoCarriageReturns() throws IOException
	{
		PrintJobGcode gcode = index("G28\r\n; note\r\nG1 X1\r\n");

		assertThat(gcode.lineCount()).isEqualTo(2);
		assertThat(gcode.window(2, 1, 0)).containsExactly(new PrintJobGcode.Line(1, "G28"), new PrintJobGcode.Line(2, "G1 X1"));
	}

	@Test
	void aLastLineWithNoNewlineIsStillALine() throws IOException
	{
		PrintJobGcode gcode = index("G28\nG1 X1");

		assertThat(gcode.lineCount()).isEqualTo(2);
		assertThat(gcode.window(2, 0, 0)).containsExactly(new PrintJobGcode.Line(2, "G1 X1"));
	}

	@Test
	void anEmptyFileHasNoLines() throws IOException
	{
		PrintJobGcode gcode = index("");

		assertThat(gcode.lineCount()).isZero();
		assertThat(gcode.window(0, 3, 2)).isEmpty();
	}

	/** The index and {@link GcodeToolpath#isExecutable} are two implementations of one rule; they must not drift. */
	@Test
	void agreesWithTheToolpathParsersCountOnARealFile() throws IOException
	{
		Path file = dir.resolve("dice.gcode");
		try (java.io.InputStream in = getClass().getResourceAsStream("/gcode/cura_2_colour_dice_robox.gcode");
				java.io.InputStream stats = getClass().getResourceAsStream("/gcode/cura_2_colour_dice.statistics"))
		{
			Files.write(file, in.readAllBytes());
			Files.write(file, stats.readAllBytes(), java.nio.file.StandardOpenOption.APPEND);
		}

		long expected;
		try (java.util.stream.Stream<String> lines = Files.lines(file, StandardCharsets.ISO_8859_1))
		{
			expected = lines.filter(GcodeToolpath::isExecutable).count();
		}

		assertThat(PrintJobGcode.index(file).lineCount()).isEqualTo((int) expected);
	}
}
