package org.rbxslicer.postprocessor.settings;

/**
 * The two live per-nozzle values from the legacy profile's {@code NozzleParameters} — see
 * {@code GCODE_POSTPROCESSING.md} §6 and §19 decision 4. The other nine legacy fields
 * (closedPosition, openPosition, diameter, openOverVolume, preejectionVolume,
 * openValueAtMidPoint, midPointPercent, wipeVolume, travelBeforeForcedClose) are never written by
 * anything in the legacy codebase and are deliberately dropped, not carried forward as unused
 * record components.
 *
 * @param ejectionVolumeMm3 the volume, in mm³, a full nozzle close/open ramps over — the central
 * quantity the whole close/open logic is built around.
 * @param partialBMinimum floor on a partial-open B value, as a <b>0–1 fraction</b>. The legacy
 * {@code .roboxprofile} file stores this as a <b>percent</b> (e.g. {@code partialBMinimum=50}
 * meaning 50%) and divides by 100 when constructing {@code NozzleParameters}
 * (legacy {@code RoboxProfile.java:182}) — callers of this record must apply that conversion
 * themselves; passing the raw percent value here (e.g. {@code 50} instead of {@code 0.5}) will
 * silently produce wrong-but-plausible output.
 */
public record NozzleSettings(float ejectionVolumeMm3, float partialBMinimum)
{
}
