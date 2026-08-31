package org.rbxslicer.workflow.settings;

import java.util.LinkedHashMap;
import java.util.Map;

import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.Nozzle;

/**
 * Machine/extruder settings derived from printer + nozzle hardware definitions — the direct
 * replacement for legacy's {@code Cura4PlusConfigConvertor.addDefaultsForPrinter}/
 * {@code addExtrudersAndDefaults}
 * ({@code openautomaker-base/.../slicer/Cura4PlusConfigConvertor.java:68-155}). Overlaid on top
 * of the profile's own emitted settings — a profile never carries machine geometry, only print
 * behaviour.
 */
public final class MachineSettings
{
	private MachineSettings()
	{
	}

	/**
	 * @param printer this project's printer hardware definition
	 * @param nozzleCount number of physical nozzles on the fitted head
	 * @return {@code machine_width}/{@code depth}/{@code height} and the extruder count settings
	 */
	public static Map<String, Object> global(RbxPrinter printer, int nozzleCount)
	{
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("machine_width", (double) printer.getPrintVolumeWidthMm());
		settings.put("machine_depth", (double) printer.getPrintVolumeDepthMm());
		settings.put("machine_height", (double) printer.getPrintVolumeHeightMm());
		// mesh_position_x/y deliberately left at 0 (no offset) — confirmed by real-engine testing
		// that CuraEngine places a single mesh group's bed footprint reasonably on its own; adding
		// a half-bed-width/depth offset here (an earlier version of this method, following what
		// looked like legacy's Cura4PlusConfigConvertor convention) instead pushed the object
		// toward the bed corner and off the edge. See PORTING_LEDGER.md W-09.
		settings.put("machine_extruder_count", nozzleCount);
		settings.put("extruders_enabled_count", nozzleCount);
		// Robox firmware and rbxslicer-postprocessor's TimeAndVolumeCalc both read gcode E/D words
		// as volumetric mm^3 (Robox-Firmware/src/position.c:198-202 divides by the filament
		// cross-section itself), matching legacy's forced "RepRap (Volumetric)"
		// (openautomaker-test-environment/.../Cura5/fdmprinter.def.json). Left unset, the distilled
		// schema's own default ("RepRap (Marlin/Sprinter)") makes CuraEngine emit linear filament
		// mm instead, under-extruding by roughly the filament cross-sectional area.
		settings.put("machine_gcode_flavor", "RepRap (Volumetric)");
		return settings;
	}

	/**
	 * @param nozzle the physical nozzle feeding this extruder
	 * @return {@code machine_nozzle_size}/{@code offset_x}/{@code offset_y}, and a best-effort
	 *         {@code machine_nozzle_id} (the associated extruder letter — this module has no
	 *         other natural nozzle identifier to offer CuraEngine, which only ever echoes this
	 *         value back in diagnostics)
	 */
	public static Map<String, Object> perExtruder(Nozzle nozzle)
	{
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("machine_nozzle_size", (double) nozzle.getDiameterMm());
		settings.put("machine_nozzle_id", nozzle.getAssociatedExtruder());
		settings.put("machine_nozzle_offset_x", (double) nozzle.getDefaultXOffsetMm());
		settings.put("machine_nozzle_offset_y", (double) nozzle.getDefaultYOffsetMm());
		return settings;
	}
}
