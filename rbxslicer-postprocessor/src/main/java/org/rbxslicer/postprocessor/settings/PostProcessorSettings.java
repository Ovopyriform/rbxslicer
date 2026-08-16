package org.rbxslicer.postprocessor.settings;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The entire slicer-profile input surface this module needs — 14 named settings plus a per-nozzle
 * {@link NozzleSettings} list — out of the legacy profile's ~80-90 keys and the settings-editor
 * UI's 221-setting schema. See {@code GCODE_POSTPROCESSING.md} §19 decision 4: this is a plain,
 * caller-constructed record, not an interface with no implementation — a future
 * {@code rbxslicer-profile} module constructs one of these from a real profile, but this module
 * is not blocked on that module existing.
 *
 * <p><b>Correction found while building the M2 header writer:</b> the doc's original count of
 * "13 profile values" (§7/§16) missed two — {@code infillLayerThickness} and
 * {@code fillExtrusionWidth_mm} — read by {@code OutputUtilities.prependPrePrintHeader} purely
 * to echo them verbatim into a header comment line (no business logic anywhere reads them back).
 * Carried here as raw {@code Optional<String>}, not parsed floats — the legacy code echoes
 * {@code getSpecificSettingAsStringWithDefault}'s raw profile-file text unmodified, and
 * round-tripping through a float would risk a formatting mismatch (e.g. profile text {@code "1"}
 * re-rendering as {@code "1.0"}) that would silently break the golden byte-diff.
 *
 * <p>Nozzle <b>count</b> is implicitly {@code nozzles.size()} — in the legacy {@code .roboxprofile}
 * format this is the length of the colon-separated {@code ejectionVolume} vector
 * (e.g. {@code ejectionVolume=0.8:0.8} means two nozzles), not a value derived from the print
 * head. Callers must supply one {@link NozzleSettings} per nozzle in tool-number order —
 * {@code nozzles.get(n)} is nozzle {@code n}.
 *
 * @param numberOfPerimeters legacy key {@code numberOfPerimeters}.
 * @param perimeterExtrusionWidthMm legacy key {@code perimeterExtrusionWidth_mm}.
 * @param firstLayerNozzle legacy key {@code firstLayerNozzle} — tool number used for every
 * section on layer 0, clamped to a valid nozzle index elsewhere in the legacy code; this record
 * does not clamp.
 * @param fillNozzle legacy key {@code fillNozzle} — used for fill/skin sections, and as the
 * fallback for any unmatched section type (including skirt).
 * @param perimeterNozzle legacy key {@code perimeterNozzle} — used for both outer and inner
 * perimeter sections.
 * @param supportNozzle legacy key {@code supportNozzle}.
 * @param supportInterfaceNozzle legacy key {@code supportInterfaceNozzle}.
 * @param infillBeforeWalls legacy key {@code infill_before_walls} — currently dead-gated in the
 * legacy pipeline (its only enabling code is commented out); ported for contract completeness.
 * @param supportAfterModel legacy key {@code support_after_model} — same dead-gated status as
 * {@code infillBeforeWalls}.
 * @param spiralPrint legacy key {@code spiralPrint} / Cura {@code magic_spiralize} — gates
 * {@link org.rbxslicer.postprocessor.pass.SpiralPrintFixer}. Legacy read this from
 * {@code PrinterSettingsOverrides} rather than the profile, a second copy of the same value that
 * could disagree with what the slicer was actually told; here it comes from the profile only.
 * @param layerHeightMm legacy key {@code layerHeight_mm}.
 * @param maxClosesBeforeNozzleReselect legacy key {@code maxClosesBeforeNozzleReselect} — governs
 * how often a plain {@code ToolReselectNode} is forced, to make the firmware re-home/re-seat the
 * valve.
 * @param nozzles per-nozzle ejection volume / partial-B-minimum, in tool-number order.
 * @param infillLayerThicknessDisplay legacy key {@code infillLayerThickness}, raw display text
 * for the header comment — empty if the profile has no such key, matching
 * {@code getSpecificSettingAsStringWithDefault(id, "")}'s empty-default behaviour.
 * @param fillExtrusionWidthMmDisplay legacy key {@code fillExtrusionWidth_mm}, same raw-display
 * treatment as {@code infillLayerThicknessDisplay}.
 */
public record PostProcessorSettings(
		int numberOfPerimeters,
		float perimeterExtrusionWidthMm,
		int firstLayerNozzle,
		int fillNozzle,
		int perimeterNozzle,
		int supportNozzle,
		int supportInterfaceNozzle,
		boolean infillBeforeWalls,
		boolean supportAfterModel,
		boolean spiralPrint,
		float layerHeightMm,
		int maxClosesBeforeNozzleReselect,
		List<NozzleSettings> nozzles,
		Optional<String> infillLayerThicknessDisplay,
		Optional<String> fillExtrusionWidthMmDisplay)
{
	public PostProcessorSettings
	{
		Objects.requireNonNull(nozzles, "nozzles");
		Objects.requireNonNull(infillLayerThicknessDisplay, "infillLayerThicknessDisplay");
		Objects.requireNonNull(fillExtrusionWidthMmDisplay, "fillExtrusionWidthMmDisplay");
		if (nozzles.isEmpty())
		{
			throw new IllegalArgumentException("nozzles must not be empty");
		}
		nozzles = List.copyOf(nozzles);
	}

	/** @return the {@link NozzleSettings} for the given tool number. */
	public NozzleSettings nozzle(int toolNumber)
	{
		return nozzles.get(toolNumber);
	}
}
