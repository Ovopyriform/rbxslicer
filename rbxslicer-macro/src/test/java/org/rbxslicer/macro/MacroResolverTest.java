package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MacroResolverTest
{
	private final MacroLibrary library = new MacroLibrary();
	private final MacroResolver resolver = new MacroResolver(library);

	private static MacroRequest request(String printerTypeCode, String headTypeCode, NozzleUse nozzleUse, SafetyMode safetyMode)
	{
		return new MacroRequest(printerTypeCode, headTypeCode, nozzleUse, safetyMode);
	}

	@Test
	void mostSpecificRungWinsOverGenericFallback()
	{
		// short_purge#RBX01-DM#N0 (head+nozzle exact) must beat short_purge#N0 (nozzle-only exact)
		// and short_purge#RBX01-DM (head-only exact, doesn't exist) for a DM head + nozzle 0.
		MacroVariant found = resolver.resolve(request(null, "RBX01-DM", NozzleUse.NOZZLE_0, null), "short_purge");
		assertThat(found.resourcePath()).isEqualTo("short_purge#RBX01-DM#N0.gcode");
	}

	@Test
	void headExactBeatsNozzleExact_fixesLegacyTie()
	{
		// The tie motivating the whole redesign: short_purge#N0 (nozzle exact, head generic) vs
		// short_purge#RBXDV-S1 (head exact, nozzle generic) legacy-scored an identical 4 and broke
		// the tie by filesystem listing order. The ladder must pick the head-exact file cleanly.
		MacroVariant found = resolver.resolve(request(null, "RBXDV-S1", NozzleUse.NOZZLE_0, null), "short_purge");
		assertThat(found.resourcePath()).isEqualTo("short_purge#RBXDV-S1.gcode");
	}

	@Test
	void genericFileWinsWhenNoHeadSpecificVariantExists()
	{
		MacroVariant found = resolver.resolve(request(null, "RBX01-DM", null, null), "home_all_axis_in_sequence");
		assertThat(found.resourcePath()).isEqualTo("home_all_axis_in_sequence.gcode");
	}

	@Test
	void printerSubdirectoryIsUsedWhenAnyVariantExistsThere()
	{
		MacroVariant found = resolver.resolve(request("RBX10", "RBX01-SM", null, null), "remove_head");
		assertThat(found.resourcePath()).isEqualTo("RBX10/remove_head.gcode");
	}

	@Test
	void baseNameAbsentFromPrinterSubdirectoryFallsBackToBaseDirectory()
	{
		// RBX10/ has no after_print* files at all - legacy GCodeMacrosTest:82-90 pins this exact case.
		MacroVariant found = resolver.resolve(request("RBX10", "RBX01-SM", null, null), "after_print");
		assertThat(found.resourcePath()).isEqualTo("after_print.gcode");
	}

	@Test
	void variantAbsentFromPrinterSubdirectoryDoesNotFallBackToBaseDirectory()
	{
		// x_test exists (bare) in both directories, but x_test#RBXDV-S1 exists only in the base
		// directory. RBX10 having ANY x_test file locks resolution to RBX10/ entirely - the
		// #RBXDV-S1 variant is unreachable on RBX10. Same shape for home_all_axis_in_sequence,
		// level_gantry_2-points, speed_test, z_test - see PORTING_LEDGER.md.
		MacroVariant found = resolver.resolve(request("RBX10", "RBXDV-S1", null, null), "x_test");
		assertThat(found.resourcePath()).isEqualTo("RBX10/x_test.gcode");
	}

	@Test
	void qualifiedReferencePinsItsAxesOverTheAmbientRequest()
	{
		// Ambient head is RBX01-DM, but the directive names RBXDV-S1 explicitly - the pin wins.
		MacroVariant found = resolver.resolve(request(null, "RBX01-DM", null, null), "short_purge#RBXDV-S1");
		assertThat(found.resourcePath()).isEqualTo("short_purge#RBXDV-S1.gcode");
	}

	@Test
	void unknownBaseNameThrowsMacroNotFound()
	{
		assertThatThrownBy(() -> resolver.resolve(request(null, "RBX01-SM", null, null), "no_such_macro"))
				.isInstanceOf(MacroNotFoundException.class);
	}

	@Test
	void wrongConcreteHeadIsNeverSelectedAsALeastBadFallback()
	{
		// eject_stuck_material has no unqualified file - every variant names a concrete head.
		// Requesting a head none of them name must throw, not silently return a mismatched file.
		assertThatThrownBy(() -> resolver.resolve(request(null, "RBXDV-S3", null, null), "eject_stuck_material"))
				.isInstanceOf(MacroNotFoundException.class);
	}

	// Note: the legacy quirk "an unqualified file counts as an exact match for the default
	// single-material head" (MacroResolver.headAxis) has no naturally-occurring collision to pin
	// against in the real bundled set - no base name has both a bare file and an explicit
	// RBX01-SM file, and the quirk applies identically to every head-unqualified candidate for a
	// given base name, so it can never change which candidate wins among real files (it only
	// ever matters as an artificial tie-break against a same-scoring RBX01-SM-qualified file,
	// which doesn't exist here). It is exercised transitively by LadderMatchesLegacyScoringTest's
	// full-matrix comparison against the legacy scoring oracle instead.
}
