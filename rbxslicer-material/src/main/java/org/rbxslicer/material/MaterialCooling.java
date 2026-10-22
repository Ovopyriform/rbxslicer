package org.rbxslicer.material;

/**
 * The part-cooling fan settings a material owns, each mapped onto the Cura setting it becomes at
 * slice time. A {@link MaterialType} carries the default for its family
 * ({@link MaterialType#getDefaultCooling()}); an individual {@link RbxMaterial} may override any
 * field ({@link RbxMaterial#getCooling()} resolves the merge).
 *
 * @param fanEnabled {@code cool_fan_enabled}
 * @param fanSpeedMinPct {@code cool_fan_speed_min} — regular fan speed, percent
 * @param fanSpeedMaxPct {@code cool_fan_speed_max} — fan speed on the minimum layer time, percent
 * @param bridgeFanSpeedPct {@code bridge_fan_speed} — percent; global in Cura, so a multi-material
 *        print uses the highest value among the loaded reels
 * @param fanFullLayer {@code cool_fan_full_layer} — the layer at which the fan reaches regular speed
 */
public record MaterialCooling(boolean fanEnabled, int fanSpeedMinPct, int fanSpeedMaxPct,
		int bridgeFanSpeedPct, int fanFullLayer)
{
}
