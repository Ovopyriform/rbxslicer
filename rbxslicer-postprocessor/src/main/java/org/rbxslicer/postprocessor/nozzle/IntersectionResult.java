package org.rbxslicer.postprocessor.nozzle;

import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.node.GCodeEventNode;

/** Ported verbatim from the legacy {@code nouveau.IntersectionResult}. */
public class IntersectionResult
{
	private final GCodeEventNode closestNode;
	private final Vec2 intersectionPoint;

	public IntersectionResult(GCodeEventNode closestNode, Vec2 intersectionPoint)
	{
		this.closestNode = closestNode;
		this.intersectionPoint = intersectionPoint;
	}

	public GCodeEventNode getClosestNode()
	{
		return closestNode;
	}

	public Vec2 getIntersectionPoint()
	{
		return intersectionPoint;
	}
}
