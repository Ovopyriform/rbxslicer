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
	 * @return {@code machine_width}/{@code depth}/{@code height}, the {@code mesh_position_x}/{@code y}
	 *         that cancels CuraEngine's bed-centre assumption, and the extruder count settings
	 */
	public static Map<String, Object> global(RbxPrinter printer, int nozzleCount)
	{
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("machine_width", (double) printer.getPrintVolumeWidthMm());
		settings.put("machine_depth", (double) printer.getPrintVolumeDepthMm());
		settings.put("machine_height", (double) printer.getPrintVolumeHeightMm());
		// CuraEngine's MeshGroup::finalize translates every mesh by (machine_width/2, machine_depth/2)
		// when machine_center_is_zero is false — it expects meshes centred on the bed, not in this
		// reactor's front-left-corner frame (rbxslicer-parent/COORDINATES.md). mesh_position_x/y
		// cancels exactly that, so a mesh printed from (x, y) in the project lands at (x, y) on the
		// bed — legacy's Cura4PlusConfigConvertor.addDefaultsForPrinter did the same. An earlier
		// version left these unset after a single cube "landed reasonably" with the offset still in
		// force; it was really sitting ~(+91,+71) off its placed position, and a model centred on the
		// bed (the Prepare view's default) was printed past the edge. See PORTING_LEDGER.md W-12.
		settings.put("mesh_position_x", -(double) printer.getPrintVolumeWidthMm() / 2);
		settings.put("mesh_position_y", -(double) printer.getPrintVolumeDepthMm() / 2);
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
	 * @return {@code machine_nozzle_size}, and a best-effort
	 *         {@code machine_nozzle_id} (the associated extruder letter — this module has no
	 *         other natural nozzle identifier to offer CuraEngine, which only ever echoes this
	 *         value back in diagnostics)
	 */
	public static Map<String, Object> perExtruder(Nozzle nozzle)
	{
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("machine_nozzle_size", (double) nozzle.getDiameterMm());
		settings.put("machine_nozzle_id", nozzle.getAssociatedExtruder());
		// machine_nozzle_offset_x/y are deliberately NOT sent: CuraEngine bakes them into every
		// coordinate it writes (the SM head's nozzle 0, offset 14/4, printed 14 mm left and 4 mm in
		// front of where it was placed), but Robox compensates for its calibrated nozzle offsets
		// itself — the firmware applies them, and rbxslicer-postprocessor has no offset logic.
		// Legacy never sent them either. See PORTING_LEDGER.md W-18.
		return settings;
	}
}
