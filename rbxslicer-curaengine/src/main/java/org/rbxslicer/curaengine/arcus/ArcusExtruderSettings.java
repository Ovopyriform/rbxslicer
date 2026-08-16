package org.rbxslicer.curaengine.arcus;

import java.util.Map;

/**
 * One extruder's settings for a {@link SliceRequest} — Arcus's {@code Slice.extruders} is a flat
 * list of {@code (id, settings)} pairs, not indexed by position.
 *
 * @param id extruder index (0-based, matching Cura's own {@code extruder_nr})
 * @param settings this extruder's setting overrides (Cura setting id to raw string value)
 */
public record ArcusExtruderSettings(int id, Map<String, String> settings)
{
	public ArcusExtruderSettings
	{
		settings = Map.copyOf(settings);
	}
}
