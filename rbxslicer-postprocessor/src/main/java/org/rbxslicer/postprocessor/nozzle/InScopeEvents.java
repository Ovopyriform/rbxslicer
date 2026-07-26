package org.rbxslicer.postprocessor.nozzle;

import java.util.List;

import org.rbxslicer.postprocessor.node.GCodeEventNode;

/**
 * A reverse-order (unless noted otherwise by the caller) window of movement nodes a close may
 * draw from, plus the E extrusion available within it. Ported verbatim from the legacy
 * {@code nouveau.InScopeEvents}.
 */
public class InScopeEvents
{
	private final List<GCodeEventNode> inScopeEvents;
	private final double availableExtrusion;

	public InScopeEvents(List<GCodeEventNode> inScopeEvents, double availableExtrusion)
	{
		this.inScopeEvents = inScopeEvents;
		this.availableExtrusion = availableExtrusion;
	}

	public double getAvailableExtrusion()
	{
		return availableExtrusion;
	}

	public List<GCodeEventNode> getInScopeEvents()
	{
		return inScopeEvents;
	}
}
