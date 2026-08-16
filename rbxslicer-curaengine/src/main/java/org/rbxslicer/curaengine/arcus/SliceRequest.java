package org.rbxslicer.curaengine.arcus;

import java.util.List;
import java.util.Map;

/**
 * Everything one {@link ArcusClient#slice} call needs to build the Arcus {@code Slice} message.
 * Every setting the engine will ever look up must be present in {@code globalSettings}/each
 * extruder's settings — unlike CuraEngine's CLI mode, {@code connect} mode never loads a
 * {@code -j} definitions file, so there is no built-in fallback to a setting's schema default
 * (see this module's CLAUDE.md "Arcus" section). Building a fully resolved settings map from a
 * print profile is a caller's job (e.g. {@code rbxslicer-printprofile}'s
 * {@code CuraConfigEmitter}), not this record's.
 *
 * @param meshes the mesh group to slice (one {@code ObjectList} — one-at-a-time meshgroup
 *        printing, multiple {@code ObjectList}s, isn't exposed here; add it if/when a caller
 *        needs it)
 * @param globalSettings whole-print settings (Cura setting id to raw string value)
 * @param extruders per-extruder setting overrides
 * @param curaVersion the {@code Slice.cura_version} field CuraEngine logs/reports; purely
 *        informational on the wire
 */
public record SliceRequest(List<ArcusMesh> meshes, Map<String, String> globalSettings,
		List<ArcusExtruderSettings> extruders, String curaVersion)
{
	public SliceRequest
	{
		meshes = List.copyOf(meshes);
		globalSettings = Map.copyOf(globalSettings);
		extruders = List.copyOf(extruders);
	}
}
