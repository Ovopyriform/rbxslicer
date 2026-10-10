package org.rbxslicer.macro;

import java.util.Optional;

/**
 * The catalogue of logical macros the app runs, each mapped to a bundled macro base name and a
 * printer job number. Ported from legacy {@code org.openautomaker.base.configuration.Macro}.
 *
 * <p>Job numbers are wire identifiers reported back by the printer for the running job and are
 * <b>never changed or reused</b> — see {@link #forPrintJobId}.
 *
 * <p>Three legacy catalogue defects, resolved here (see {@code PORTING_LEDGER.md}):
 * <ul>
 * <li>legacy {@code LEVEL_Y} pointed at {@code "level_Y"}, which does not exist in the bundled
 * set — dropped;
 * <li>legacy {@code MOTE_INITIATED_PURGE} pointed at {@code "Mote_PurgeMaterial"}, which does not
 * exist in the bundled set (only in stale legacy test fixtures) — dropped;
 * <li>legacy {@code LEVEL_GANTRY_TWO_POINTS} pointed at the same base name as
 * {@code LEVEL_GANTRY} while {@code level_gantry_2-points.gcode} went unreferenced by the
 * catalogue — fixed to point at {@code "level_gantry_2-points"}.
 * </ul>
 *
 * <p>The legacy i18n key field is dropped: {@code rbxslicer-ui} owns its own {@code i18n.Messages},
 * and no library module carries UI strings.
 */
public enum MacroId
{
	CANCEL_PRINT("abort_print", "M1"),
	HOME_ALL("home_all", "M2"),
	// New in rbxslicer, no legacy counterpart. M24 because job numbers are never reused and the
	// highest legacy number ever issued was M23 (MOTE_INITIATED_PURGE, dropped above).
	HOME_ALL_AXIS_IN_SEQUENCE("home_all_axis_in_sequence", "M24"),
	// New in rbxslicer, no legacy counterpart: single-axis homes for the Monitor page's axis dial
	// (legacy sent a bare direct G28). Numbered after M24 — job numbers are never reused.
	HOME_X("home_x", "M25"),
	HOME_Y("home_y", "M26"),
	HOME_Z("home_z", "M27"),
	LEVEL_GANTRY("level_gantry", "M4"),
	LEVEL_GANTRY_TWO_POINTS("level_gantry_2-points", "M5"),
	SPEED_TEST("speed_test", "M6"),
	TEST_X("x_test", "M7"),
	TEST_Y("y_test", "M8"),
	TEST_Z("z_test", "M9"),
	CLEAN_NOZZLE("nozzle_clean", "M11"),
	PURGE_MATERIAL("purgematerial", "M13"),
	EJECT_STUCK_MATERIAL("eject_stuck_material", "M18"),
	REMOVE_HEAD("remove_head", "M20"),
	MINI_PURGE("short_purge", "M21"),
	BEFORE_NOZZLE_CALIBRATION("before_nozzle_cal", "M22"),
	COMMISSIONING_XMOTOR("x_commissioning", "C1"),
	COMMISSIONING_YMOTOR("y_commissioning", "C2"),
	COMMISSIONING_ZMOTOR_DIRECTION("commissioning_level_gantry_test", "C3"),
	COMMISSIONING_HEAD_FLUSH("commissioning_head_flush", "C4"),
	COMMISSIONING_EJECT_STUCK_MATERIAL("commissioning_eject_stuck_material", "C5"),
	COMMISSIONING_EJECT("commissioning_eject", "C6"),
	COMMISSIONING_ARTICULATE("commissioning_articulate", "C7");

	private final String macroBaseName;
	private final String printJobNumber;

	MacroId(String macroBaseName, String printJobNumber)
	{
		this.macroBaseName = macroBaseName;
		this.printJobNumber = printJobNumber;
	}

	/** The bundled macro base name this logical macro resolves to, e.g. {@code "before_print"}. */
	public String getMacroBaseName()
	{
		return macroBaseName;
	}

	/** The raw, unpadded print job number, e.g. {@code "M13"}. */
	public String getPrintJobNumber()
	{
		return printJobNumber;
	}

	/** The 16-character {@code -}-padded job id the printer reports back for a running job. */
	public String getMacroJobId()
	{
		return String.format("%1$-16s", printJobNumber).replace(' ', '-');
	}

	/**
	 * Reverse lookup from a printer-reported job id back to the {@link MacroId} that started it.
	 *
	 * @param printJobId the job id as reported by the printer, e.g. {@code "M13-------------"},
	 * or {@code null}
	 * @return the matching macro, or empty if the id is not one of ours (including {@code null})
	 */
	public static Optional<MacroId> forPrintJobId(String printJobId)
	{
		if (printJobId == null)
			return Optional.empty();

		String trimmed = printJobId.trim();
		for (MacroId id : values())
			if (id.getMacroJobId().equalsIgnoreCase(trimmed))
				return Optional.of(id);
		return Optional.empty();
	}
}
