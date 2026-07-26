package org.rbxslicer.postprocessor.geometry;

/**
 * A 2D point/vector. Replaces the legacy pipeline's dependency on
 * {@code org.apache.commons.math3.geometry.euclidean.twod.Vector2D} — see
 * {@code GCODE_POSTPROCESSING.md} §17 decision 2. Immutable.
 */
public final class Vec2
{
	private final double x;
	private final double y;

	public Vec2(double x, double y)
	{
		this.x = x;
		this.y = y;
	}

	public double getX()
	{
		return x;
	}

	public double getY()
	{
		return y;
	}

	public double distance(Vec2 other)
	{
		double dx = other.x - x;
		double dy = other.y - y;
		return Math.sqrt(dx * dx + dy * dy);
	}

	public Vec2 minus(Vec2 other)
	{
		return new Vec2(x - other.x, y - other.y);
	}

	public Vec2 plus(Vec2 other)
	{
		return new Vec2(x + other.x, y + other.y);
	}

	public Vec2 scale(double factor)
	{
		return new Vec2(x * factor, y * factor);
	}

	/** @return this vector scaled to unit length. */
	public Vec2 normalize()
	{
		double length = Math.sqrt(x * x + y * y);
		return new Vec2(x / length, y / length);
	}

	@Override
	public String toString()
	{
		return "Vec2{x=" + x + ", y=" + y + "}";
	}
}
