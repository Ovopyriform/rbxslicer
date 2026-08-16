package org.rbxslicer.curaengine.arcus;

import java.util.Map;

/**
 * One mesh to slice, as the Arcus {@code Object} message needs it: a flat interleaved
 * {@code x,y,z} vertex array (no index buffer — CuraEngine's {@code Object.vertices} is the raw
 * triangle soup, not an indexed mesh) plus any per-object setting overrides.
 *
 * @param name mesh name, surfaced back in CuraEngine's own logging/diagnostics only
 * @param vertices flat {@code x,y,z} triples, one per triangle vertex (length a multiple of 3,
 *        3 vertices per triangle — a valid mesh has a length that's also a multiple of 9)
 * @param settings per-object setting overrides (Cura setting id to raw string value); may be
 *        empty
 */
public record ArcusMesh(String name, float[] vertices, Map<String, String> settings)
{
	public ArcusMesh
	{
		settings = Map.copyOf(settings);
	}
}
