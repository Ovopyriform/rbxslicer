package org.rbxslicer.curaengine.arcus;

import cura.proto.Cura;

/**
 * The outcome of one {@link ArcusClient#slice} call.
 *
 * @param gcode the fully assembled gcode text — the engine buffers the whole print job and, at
 *        the end of slicing, sends it as an ordered run of {@code GCodeLayer} messages (see
 *        {@code GCodeExport::sendFinalGCode()}), the file header first; this is their
 *        concatenation
 * @param estimates the engine's own print-time/material-use estimates; {@code null} if the
 *        engine never computed a slice at all (e.g. a {@link SliceRequest} with no meshes —
 *        CuraEngine silently skips computation for an empty object list rather than erroring)
 * @param exitCode the {@code CuraEngine connect} process's exit code after the connection closed
 */
public record SliceResult(String gcode, Cura.PrintTimeMaterialEstimates estimates, int exitCode)
{
}
