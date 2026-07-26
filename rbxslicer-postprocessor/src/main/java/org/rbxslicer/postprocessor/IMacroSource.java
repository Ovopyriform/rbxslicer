package org.rbxslicer.postprocessor;

import java.util.List;

/**
 * Supplies the expanded body lines of a named macro (e.g. {@code "before_print"},
 * {@code "after_print"}) — mirrors the legacy {@code GCodeMacros.getMacroContents(name,
 * Optional<PrinterType>, headType, useNozzle0, useNozzle1, requireSafetyFeatures)} parameter
 * shape. Deliberately narrow: this module owns the header/footer <em>wrapper</em> text — the
 * banner, the settings-echo lines, and the sentinel comments (e.g. {@code "; End of Pre print
 * gcode"}, which {@code GCodeValidator.java:93} scans for) — and only asks this seam for the
 * macro's own body lines. Macro resolution (filesystem lookup, per-head/nozzle scoring) is a
 * printer-configuration concern, out of scope for this module — see {@code
 * GCODE_POSTPROCESSING.md} §19 decision 6.
 */
public interface IMacroSource
{
	/**
	 * @param macroName the macro to expand, e.g. {@code "before_print"} or {@code "after_print"}.
	 * @param headTypeCode the print head's type code, used by real macro resolution to pick a
	 * head-specific variant.
	 * @param useNozzle0 whether nozzle/extruder 0 is in use for this print.
	 * @param useNozzle1 whether nozzle/extruder 1 is in use for this print.
	 * @param requireSafetyFeatures whether safety-feature macro variants should be preferred.
	 * @return the macro's expanded body lines, in order, with no trailing newlines.
	 */
	List<String> macroLines(
			String macroName, String headTypeCode, boolean useNozzle0, boolean useNozzle1, boolean requireSafetyFeatures);
}
