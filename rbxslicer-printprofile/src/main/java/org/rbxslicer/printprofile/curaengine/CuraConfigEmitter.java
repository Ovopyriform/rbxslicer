package org.rbxslicer.printprofile.curaengine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.printprofile.RbxPrintProfile;

/**
 * Turns a resolved {@link RbxPrintProfile} (see {@code ProfileResolver}) into a flat Cura
 * setting map. Because profiles already store settings under their native Cura key — see
 * {@code RBXPRINTPROFILE_FORMAT.md} — most of this is a direct copy; {@code roboxSettings} is
 * never emitted (it has no Cura counterpart, {@code rbxslicer-postprocessor} reads it directly
 * via {@link org.rbxslicer.printprofile.postprocessor.PostProcessorSettingsAdapter}).
 *
 * <p>A handful of Cura keys are still computed rather than stored literally, because the legacy
 * pipeline computed them from a value this format keeps in {@code roboxSettings} (no Cura
 * counterpart exists) or forced them from a boolean gate. Only derivations reachable by the
 * bundled profile set are implemented — see {@code PORTING_LEDGER.md} for the raft-literal and
 * tree-support conditionals from the legacy {@code slicermapping.dat} DSL that are deliberately
 * not implemented here, because no bundled profile sets {@code adhesion_type=raft} or
 * {@code support_structure=tree} to reach them:
 *
 * <ul>
 *   <li>{@code infill_sparse_thickness} — {@code roboxSettings.infillLayerThickness × layer_height}</li>
 *   <li>{@code support_infill_sparse_thickness} — {@code roboxSettings.supportInfillLayerThickness × layer_height}</li>
 *   <li>{@code layer_0_z_overlap} — {@code raft_airgap / 2}</li>
 *   <li>{@code raft_airgap} suppressed entirely when {@code adhesion_type == "none"}</li>
 *   <li>{@code support_z_distance}/{@code support_top_distance}/{@code support_bottom_distance}
 *       forced to {@code 0} when {@code roboxSettings.supportGapEnabled == false}</li>
 * </ul>
 */
public final class CuraConfigEmitter
{
	private CuraConfigEmitter()
	{
	}

	public static CuraConfig emit(RbxPrintProfile profile)
	{
		Map<String, Object> global = new LinkedHashMap<>(profile.getSettings());

		applyInfillSparseThickness(global, profile);
		applySupportInfillSparseThickness(global, profile);
		applyLayerZeroZOverlap(global);
		applyRaftAirgapSuppression(global);
		applySupportGapZeroing(global, profile);

		List<Map<String, Object>> perExtruder = new ArrayList<>(profile.getExtruderSettings().size());
		for (Map<String, Object> extruder : profile.getExtruderSettings())
			perExtruder.add(new LinkedHashMap<>(extruder));

		return new CuraConfig(global, perExtruder);
	}

	private static void applyInfillSparseThickness(Map<String, Object> global, RbxPrintProfile profile)
	{
		Object infillLayerThickness = profile.getRoboxSettings().get("infillLayerThickness");
		Object layerHeight = global.get("layer_height");
		if (infillLayerThickness instanceof Number thickness && layerHeight instanceof Number height)
			global.put("infill_sparse_thickness", thickness.doubleValue() * height.doubleValue());
	}

	private static void applySupportInfillSparseThickness(Map<String, Object> global, RbxPrintProfile profile)
	{
		Object supportInfillLayerThickness = profile.getRoboxSettings().get("supportInfillLayerThickness");
		Object layerHeight = global.get("layer_height");
		if (supportInfillLayerThickness instanceof Number thickness && layerHeight instanceof Number height)
			global.put("support_infill_sparse_thickness", thickness.doubleValue() * height.doubleValue());
	}

	private static void applyLayerZeroZOverlap(Map<String, Object> global)
	{
		Object raftAirgap = global.get("raft_airgap");
		if (raftAirgap instanceof Number airgap)
			global.put("layer_0_z_overlap", airgap.doubleValue() / 2.0);
	}

	private static void applyRaftAirgapSuppression(Map<String, Object> global)
	{
		if ("none".equals(global.get("adhesion_type")))
			global.remove("raft_airgap");
	}

	private static void applySupportGapZeroing(Map<String, Object> global, RbxPrintProfile profile)
	{
		Object supportGapEnabled = profile.getRoboxSettings().get("supportGapEnabled");
		if (Boolean.FALSE.equals(supportGapEnabled))
		{
			global.put("support_z_distance", 0);
			global.put("support_top_distance", 0);
			global.put("support_bottom_distance", 0);
		}
	}
}
