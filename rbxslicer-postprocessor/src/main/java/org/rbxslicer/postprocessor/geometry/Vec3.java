package org.rbxslicer.postprocessor.geometry;

/**
 * A 3D point/vector. Replaces the legacy pipeline's dependency on
 * {@code org.apache.commons.math3.geometry.euclidean.threed.Vector3D} — see
 * {@code GCODE_POSTPROCESSING.md} §17 decision 2. Immutable.
 */
public final class Vec3
{
	private final double x;
	private final double y;
	private final double z;

	public Vec3(double x, double y, double z)
	{
		this.x = x;
		this.y = y;
		this.z = z;
	}

	public double getX()
	{
		return x;
	}

	public double getY()
	{
		return y;
	}

	public double getZ()
	{
		return z;
	}

	@Override
	public String toString()
	{
		return "Vec3{x=" + x + ", y=" + y + ", z=" + z + "}";
	}
}
