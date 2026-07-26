package org.rbxslicer.postprocessor.nozzle;

import org.rbxslicer.postprocessor.node.ExtrusionNode;

/**
 * The outcome of a nozzle close: where the valve started, how much volume it closed over, and
 * the final node of the close (the sole channel carrying elided volume to the next open — see
 * {@code GCODE_POSTPROCESSING.md} §8). Ported verbatim from the legacy {@code nouveau.CloseResult}.
 *
 * <p><b>Ledger B-02:</b> legacy's {@code overwriteClose} always constructed this with a hardcoded
 * {@code (1.0, ejectionVolume, ...)} regardless of the true starting position/volume — fixed here
 * to report the real values (confirmed output-invisible: no caller reads these fields, only
 * {@code Optional::isPresent}). {@code copyClose}'s {@code (1.0, volumeToCloseOver, ...)} is
 * <em>not</em> the same bug: its B ramp always runs {@code 1 -> 0} by construction
 * ({@code bValue = 1 - (running/volume)}), so {@code 1.0} is the genuine starting position there,
 * not a misreport — kept as-is.
 */
public class CloseResult
{
	private final double nozzleStartPosition;
	private final double nozzleCloseOverVolume;
	private final ExtrusionNode nodeContainingFinalClose;

	public CloseResult(double nozzleStartPosition, double nozzleCloseOverVolume, ExtrusionNode nodeContainingFinalClose)
	{
		this.nozzleStartPosition = nozzleStartPosition;
		this.nozzleCloseOverVolume = nozzleCloseOverVolume;
		this.nodeContainingFinalClose = nodeContainingFinalClose;
	}

	public double getNozzleStartPosition()
	{
		return nozzleStartPosition;
	}

	public double getNozzleCloseOverVolume()
	{
		return nozzleCloseOverVolume;
	}

	public ExtrusionNode getNodeContainingFinalClose()
	{
		return nodeContainingFinalClose;
	}
}
