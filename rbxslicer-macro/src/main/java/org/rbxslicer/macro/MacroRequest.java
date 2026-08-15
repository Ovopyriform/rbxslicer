package org.rbxslicer.macro;

/**
 * The ambient context a macro is being resolved for. A qualified {@code Macro:} reference (e.g.
 * {@code Macro:Short_Purge#RBXDV-S1}) pins the axes it names and overrides this request for those
 * axes only — see {@link MacroResolver#resolve}.
 *
 * @param printerTypeCode the requesting printer's type code (e.g. {@code "RBX10"}), or
 * {@code null} if unknown — governs {@code <printerType>/} subdirectory selection
 * @param headTypeCode the print head's type code. Never {@code null} at resolution time —
 * callers with no head selected should pass {@code "RBX01-SM"} (the legacy default; ported
 * verbatim from {@code GCodeMacros.getMacroContents}), not {@code null}
 * @param nozzleUse which nozzle(s) are in use, or {@code null} if it doesn't matter for this macro
 * @param safetyMode the requested safety-feature variant, or {@code null} if it doesn't matter.
 * Only {@link SafetyMode#SAFETIES_OFF} is ever meaningfully requested — see
 * {@code PORTING_LEDGER.md}, "{@code #S} is never selected"
 */
public record MacroRequest(String printerTypeCode, String headTypeCode, NozzleUse nozzleUse, SafetyMode safetyMode)
{
	/** The legacy default head type code substituted when no head is selected. */
	public static final String DEFAULT_HEAD_TYPE_CODE = "RBX01-SM";

	public MacroRequest
	{
		if (headTypeCode == null)
			throw new IllegalArgumentException(
					"headTypeCode must not be null — pass MacroRequest.DEFAULT_HEAD_TYPE_CODE for \"no head selected\"");
	}
}
