package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class MacroIdTest
{
	@Test
	void jobIdIsSixteenCharsDashPadded()
	{
		assertThat(MacroId.PURGE_MATERIAL.getMacroJobId()).isEqualTo("M13-------------").hasSize(16);
	}

	@Test
	void forPrintJobIdRoundTripsEveryMacro()
	{
		for (MacroId id : MacroId.values())
		{
			Optional<MacroId> found = MacroId.forPrintJobId(id.getMacroJobId());
			assertThat(found).contains(id);
		}
	}

	@Test
	void forPrintJobIdIsUnknownForAnArbitraryId()
	{
		assertThat(MacroId.forPrintJobId("M99-------------")).isEmpty();
	}

	@Test
	void levelGantryTwoPointsPointsAtTheBracketedFileNowResolved()
	{
		// Legacy LEVEL_GANTRY_TWO_POINTS pointed at the same base name as LEVEL_GANTRY, leaving
		// Level_Gantry_(2-points).gcode unreferenced by the catalogue - fixed here.
		assertThat(MacroId.LEVEL_GANTRY_TWO_POINTS.getMacroBaseName()).isEqualTo("level_gantry_2-points");
		assertThat(MacroId.LEVEL_GANTRY.getMacroBaseName()).isEqualTo("level_gantry");
		assertThat(MacroId.LEVEL_GANTRY_TWO_POINTS.getMacroBaseName()).isNotEqualTo(MacroId.LEVEL_GANTRY.getMacroBaseName());
	}

	@Test
	void homeAllAxisInSequenceUsesTheNextNeverIssuedJobNumber()
	{
		// Job numbers are wire identifiers and are never reused; M23 was the highest legacy number.
		assertThat(MacroId.HOME_ALL_AXIS_IN_SEQUENCE.getMacroJobId()).isEqualTo("M24-------------");
		assertThat(MacroId.forPrintJobId("M24-------------")).contains(MacroId.HOME_ALL_AXIS_IN_SEQUENCE);
	}

	@Test
	void singleAxisHomesUseTheNextNeverIssuedJobNumbers()
	{
		assertThat(MacroId.HOME_X.getMacroJobId()).isEqualTo("M25-------------");
		assertThat(MacroId.HOME_Y.getMacroJobId()).isEqualTo("M26-------------");
		assertThat(MacroId.HOME_Z.getMacroJobId()).isEqualTo("M27-------------");
		assertThat(MacroId.forPrintJobId("M25-------------")).contains(MacroId.HOME_X);
		assertThat(MacroId.forPrintJobId("M26-------------")).contains(MacroId.HOME_Y);
		assertThat(MacroId.forPrintJobId("M27-------------")).contains(MacroId.HOME_Z);
	}

	@Test
	void jobNumbersAreUnique()
	{
		long distinctNumbers = java.util.Arrays.stream(MacroId.values()).map(MacroId::getPrintJobNumber).distinct().count();
		assertThat(distinctNumbers).isEqualTo(MacroId.values().length);
	}
}
