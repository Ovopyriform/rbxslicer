package org.rbxslicer.postprocessor.settings;

/**
 * Replaces the legacy {@code Printer} (a JavaFX-property interface) with plain values — see
 * {@code GCODE_POSTPROCESSING.md} §19 decision 6. Legacy resolves these from
 * {@code Printer.printerConfigurationProperty()}/{@code extrudersProperty()} when a printer is
 * connected, or from a default printer's definition when {@code printer == null} (the headless
 * path). The parser uses the print-volume triple for the same X/Y/Z bounds validation the legacy
 * grammar performs (with the same {@code +0.2mm} Z tolerance, firmware v753+ / ARR-26 / ARR-21 —
 * see {@code GCODE_POSTPROCESSING.md} §4); {@code eFitted}/{@code dFitted} feed the tool
 * assignment and DM-head logic landing in M3/M5.
 *
 * @param printVolumeWidthMm bed X extent, mm. {@code 0} disables the X bounds check, matching
 * legacy (`printVolumeWidth > 0` guards the check).
 * @param printVolumeDepthMm bed Y extent, mm. Same zero-disables convention.
 * @param printVolumeHeightMm bed Z extent, mm, before the {@code +0.2mm} tolerance is applied.
 * Same zero-disables convention.
 * @param eFitted whether the E extruder is fitted.
 * @param dFitted whether the D extruder is fitted.
 */
public record PrinterInfo(
		double printVolumeWidthMm,
		double printVolumeDepthMm,
		double printVolumeHeightMm,
		boolean eFitted,
		boolean dFitted)
{
}
