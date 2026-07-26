package org.rbxslicer.postprocessor.node.provider;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;

import org.rbxslicer.postprocessor.geometry.Vec2;
import org.rbxslicer.postprocessor.geometry.Vec3;

/**
 * An X/Y/Z position, each axis independently present or absent (a GCode line may set any subset
 * of the three). Ported verbatim from the legacy {@code providers.Movement}, including its
 * commons-math3 {@code Vector2D}/{@code Vector3D} conversions (now {@link Vec2}/{@link Vec3} —
 * see {@code GCODE_POSTPROCESSING.md} §17 decision 2, no commons-math3 dependency).
 */
public final class Movement implements IRenderable
{
	private boolean isXSet = false;
	private double x;

	private boolean isYSet = false;
	private double y;

	private boolean isZSet = false;
	private double z;

	public boolean isXSet()
	{
		return isXSet;
	}

	public double getX()
	{
		return x;
	}

	public void setX(double x)
	{
		isXSet = true;
		this.x = x;
	}

	public void xNotInUse()
	{
		isXSet = false;
		x = 0.0;
	}

	public boolean isYSet()
	{
		return isYSet;
	}

	public double getY()
	{
		return y;
	}

	public void setY(double y)
	{
		isYSet = true;
		this.y = y;
	}

	public void yNotInUse()
	{
		isYSet = false;
		y = 0.0;
	}

	public boolean isZSet()
	{
		return isZSet;
	}

	public double getZ()
	{
		return z;
	}

	public void setZ(double z)
	{
		isZSet = true;
		this.z = z;
	}

	public void zNotInUse()
	{
		isZSet = false;
		z = 0.0;
	}

	/**
	 * Renders each set axis as {@code "X<3dp> Y<3dp> Z<3dp>"} (only the axes actually set), using
	 * {@code Locale.UK} formatting with exactly 3 fraction digits (min and max pinned).
	 */
	@Override
	public String renderForOutput()
	{
		NumberFormat threeDPformatter = DecimalFormat.getNumberInstance(Locale.UK);
		threeDPformatter.setMaximumFractionDigits(3);
		threeDPformatter.setMinimumFractionDigits(3);
		threeDPformatter.setGroupingUsed(false);

		StringBuilder stringToReturn = new StringBuilder();

		if (isXSet)
		{
			stringToReturn.append('X');
			stringToReturn.append(threeDPformatter.format(x));
			stringToReturn.append(' ');
		}

		if (isYSet)
		{
			stringToReturn.append('Y');
			stringToReturn.append(threeDPformatter.format(y));
			stringToReturn.append(' ');
		}

		if (isZSet)
		{
			stringToReturn.append('Z');
			stringToReturn.append(threeDPformatter.format(z));
			stringToReturn.append(' ');
		}

		return stringToReturn.toString().trim();
	}

	/** @return this movement's X/Y as a 2D vector, regardless of whether X/Y are actually set. */
	public Vec2 toVec2()
	{
		return new Vec2(x, y);
	}

	/** @return this movement's X/Y/Z as a 3D vector, regardless of whether X/Y/Z are actually set. */
	public Vec3 toVec3()
	{
		return new Vec3(x, y, z);
	}

	public Movement copy()
	{
		Movement newNode = new Movement();

		newNode.isXSet = this.isXSet;
		newNode.x = this.x;
		newNode.isYSet = this.isYSet;
		newNode.y = this.y;
		newNode.isZSet = this.isZSet;
		newNode.z = this.z;

		return newNode;
	}
}
