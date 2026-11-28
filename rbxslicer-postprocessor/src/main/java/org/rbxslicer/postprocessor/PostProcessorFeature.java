package org.rbxslicer.postprocessor;

/**
 * Optional post-processing features, enabled per-run via {@link PostProcessorFeatureSet}. Ported
 * verbatim from the legacy {@code nouveau.PostProcessorFeature}. Only three are live in the
 * legacy pipeline — {@link #REMOVE_ALL_UNRETRACTS}, {@link #OPEN_AND_CLOSE_NOZZLES},
 * {@link #INSERT_CAMERA_CONTROL_POINTS} — the rest are ported for contract completeness but have
 * no enabling code anywhere; see {@code GCODE_POSTPROCESSING.md} §14 for the dead-code inventory.
 */
public enum PostProcessorFeature
{
	FIRST_LAYER_OVERTRAVEL_CLOSE,
	REMOVE_ALL_UNRETRACTS,
	OPEN_NOZZLE_FULLY_AT_START,
	REPLENISH_BEFORE_OPEN,
	OPEN_AND_CLOSE_NOZZLES,
	INSERT_CAMERA_CONTROL_POINTS,
	RETRACT_AT_TOOLCHANGE,
	MOVE_PERIMETERS_TO_FRONT,
	MOVE_SUPPORT_AFTER_MODEL,
	/**
	 * Legacy timing: charge a nozzle select for a redundant (same nozzle) tool select, which emits
	 * no {@code T} command. Off in production (ledger N-15); only the golden diffs against captured
	 * legacy output enable it.
	 */
	CHARGE_REDUNDANT_TOOL_SELECTS
}
