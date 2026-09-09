package org.rbxslicer.macro.postprocessor;

import java.util.List;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.postprocessor.IMacroSource;

/**
 * Implements {@code rbxslicer-postprocessor}'s {@link IMacroSource} seam over this module's
 * {@link MacroLibrary}. Bound to one printer type per instance — {@link IMacroSource#macroLines}
 * has no printer-type parameter, so the printer is fixed at construction, mirroring
 * {@code rbxslicer-printprofile}'s {@code PostProcessorSettingsAdapter}.
 */
public final class MacroSourceAdapter implements IMacroSource
{
	private final MacroExpander expander;
	private final String printerTypeCode;

	/**
	 * @param expander the (shared, DI-provided) macro expander to resolve against
	 * @param printerTypeCode the printer this adapter serves, e.g. {@code "RBX10"}, or
	 * {@code null} if unknown
	 */
	public MacroSourceAdapter(MacroExpander expander, String printerTypeCode)
	{
		this.expander = expander;
		this.printerTypeCode = printerTypeCode;
	}

	@Override
	public List<String> macroLines(String macroName, String headTypeCode, boolean useNozzle0, boolean useNozzle1,
			boolean requireSafetyFeatures)
	{
		return expander.expand(macroName, printerTypeCode, headTypeCode, useNozzle0, useNozzle1, requireSafetyFeatures);
	}
}
