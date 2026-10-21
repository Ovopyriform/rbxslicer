package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The bed and chamber targets a dual-material print runs at are chosen by the host (it sends them
 * in a {@code SET_TEMPERATURES} before the job streams — see {@code rbxslicer-printer}'s
 * {@code MaterialTemperatureLoader}). A {@code before_print} that said {@code M139 D}/{@code M170 E}
 * would re-read one reel's EEPROM after that and silently undo it, so this pins that every nozzle
 * selection of the dual-material {@code before_print} uses the bare forms, like the both-nozzles one.
 */
class BeforePrintBedAndChamberTest
{
	private static final String DM_HEAD = "RBX01-DM";

	/** {@code M139}/{@code M140}/{@code M170} naming an extruder: the firmware reads that reel's EEPROM. */
	private static final Pattern READS_A_REEL = Pattern.compile("^M(139|140|170)\\s+[DE]\\b.*");

	private final MacroExpander expander = new MacroExpander(new MacroLibrary());

	@Test
	void everyNozzleSelectionOfTheDualMaterialHead_leavesBedAndChamberTargetsToTheHost()
	{
		for (String printerType : new String[] { null, "RBX01", "RBX10" })
			for (boolean[] nozzles : new boolean[][] { { true, false }, { false, true }, { true, true } })
				for (boolean safety : new boolean[] { true, false })
				{
					List<String> lines = expander.expand("before_print", printerType, DM_HEAD, nozzles[0], nozzles[1], safety);
					String context = "printer=" + printerType + " nozzle0=" + nozzles[0] + " nozzle1=" + nozzles[1];

					assertThat(lines).as(context).noneMatch(l -> READS_A_REEL.matcher(l).matches());
					assertThat(lines).as(context).anyMatch(l -> l.matches("^M139\\s*(;.*)?$"));
					assertThat(lines).as(context).anyMatch(l -> l.matches("^M170\\s*(;.*)?$"));
				}
	}

	@Test
	void aSingleNozzleSelection_stillHeatsOnlyThatNozzle()
	{
		// Guards the test above against passing because it resolved some other file: N0 heats nozzle 0 (S),
		// N1 heats nozzle 1 (T).
		List<String> nozzle0 = expander.expand("before_print", null, DM_HEAD, true, false, true);
		List<String> nozzle1 = expander.expand("before_print", null, DM_HEAD, false, true, true);

		assertThat(nozzle0).anyMatch(l -> l.startsWith("M103 S"));
		assertThat(nozzle0).noneMatch(l -> l.startsWith("M103 T"));
		assertThat(nozzle1).anyMatch(l -> l.startsWith("M103 T"));
		assertThat(nozzle1).noneMatch(l -> l.startsWith("M103 S"));
	}
}
