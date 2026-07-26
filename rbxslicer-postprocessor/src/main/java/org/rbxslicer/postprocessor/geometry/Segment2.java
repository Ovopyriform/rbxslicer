package org.rbxslicer.postprocessor.geometry;

/**
 * A 2D line segment (bounded, unlike an infinite line). Replaces the legacy pipeline's
 * dependency on commons-math3's {@code Segment}/{@code Line} pairing — see
 * {@code GCODE_POSTPROCESSING.md} §17 decision 2.
 */
public final class Segment2
{
	private final Vec2 start;
	private final Vec2 end;

	public Segment2(Vec2 start, Vec2 end)
	{
		this.start = start;
		this.end = end;
	}

	public Vec2 getStart()
	{
		return start;
	}

	public Vec2 getEnd()
	{
		return end;
	}
}
