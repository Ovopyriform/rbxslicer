package org.rbxslicer.postprocessor;

/**
 * How tool numbers are resolved during nozzle assignment (§7 of
 * {@code GCODE_POSTPROCESSING.md}). Ported verbatim from the legacy
 * {@code nouveau.PostProcessingMode}. Only four values are reachable in the legacy pipeline —
 * {@link #TASK_BASED_NOZZLE_SELECTION} (the production default), {@link #FORCED_USE_OF_E_EXTRUDER},
 * {@link #FORCED_USE_OF_D_EXTRUDER}, {@link #NO_AVAILABLE_EXTRUDERS} — the rest are ported for
 * contract completeness but are only ever assigned from commented-out code; see
 * {@code GCODE_POSTPROCESSING.md} §14.
 */
public enum PostProcessingMode
{
	TASK_BASED_NOZZLE_SELECTION,
	SUPPORT_IN_FIRST_MATERIAL,
	SUPPORT_IN_SECOND_MATERIAL,
	FORCED_USE_OF_E_EXTRUDER,
	FORCED_USE_OF_D_EXTRUDER,
	NO_AVAILABLE_EXTRUDERS,
	LEAVE_TOOL_CHANGES_ALONE_DUAL,
	LEAVE_TOOL_CHANGES_ALONE_SINGLE
}
