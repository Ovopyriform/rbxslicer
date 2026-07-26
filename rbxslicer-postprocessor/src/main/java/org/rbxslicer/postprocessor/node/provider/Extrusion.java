package org.rbxslicer.postprocessor.node.provider;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * An E/D extrusion amount. Ported verbatim from the legacy {@code providers.Extrusion},
 * including two output-affecting quirks kept deliberately for golden-diff fidelity (see
 * {@code PORTING_LEDGER.md}):
 * <ul>
 * <li><b>Q-a</b> — {@link #setE} / {@link #setD} treat a value of exactly {@code 0} as "not set"
 * rather than "set to zero" — an explicit {@code E0}/{@code D0} is unrepresentable.</li>
 * <li><b>Q-d</b> — {@link #renderForOutput()} emits D before E when both are set.</li>
 * </ul>
 */
public final class Extrusion implements IRenderable
{
	private boolean isESet = false;
	private double e = 0;
	private boolean isDSet = false;
	private double d = 0;

	public double getE()
	{
		return e;
	}

	/**
	 * <b>Q-a:</b> a value of exactly {@code 0} clears the set-flag rather than setting E to zero
	 * — {@code setE(0)} is indistinguishable from never calling {@code setE} at all.
	 */
	public void setE(double value)
	{
		if (value == 0)
		{
			isESet = false;
			this.e = 0;
		}
		else
		{
			isESet = true;
			this.e = value;
		}
	}

	public boolean isEInUse()
	{
		return isESet;
	}

	public void eNotInUse()
	{
		this.e = 0;
		isESet = false;
	}

	public boolean isDInUse()
	{
		return isDSet;
	}

	public void dNotInUse()
	{
		this.d = 0;
		isDSet = false;
	}

	public double getD()
	{
		return d;
	}

	/** <b>Q-a:</b> same zero-clears-the-flag behaviour as {@link #setE} — see there. */
	public void setD(double value)
	{
		if (value == 0)
		{
			isDSet = false;
			this.d = 0;
		}
		else
		{
			isDSet = true;
			this.d = value;
		}
	}

	public void extrudeUsingEOnly()
	{
		setE(getE() + getD());
		dNotInUse();
	}

	public void extrudeUsingDOnly()
	{
		setD(getE() + getD());
		eNotInUse();
	}

	/**
	 * <b>Q-d:</b> renders {@code "D<5dp> E<5dp>"} — D before E — when both are set, at 5 fraction
	 * digits (min and max pinned), {@code Locale.UK}.
	 */
	@Override
	public String renderForOutput()
	{
		NumberFormat fiveDPformatter = DecimalFormat.getNumberInstance(Locale.UK);
		fiveDPformatter.setMaximumFractionDigits(5);
		fiveDPformatter.setMinimumFractionDigits(5);
		fiveDPformatter.setGroupingUsed(false);

		StringBuilder stringToReturn = new StringBuilder();

		if (isDSet)
		{
			stringToReturn.append('D');
			stringToReturn.append(fiveDPformatter.format(d));
		}

		if (isESet)
		{
			if (isDSet)
			{
				stringToReturn.append(' ');
			}
			stringToReturn.append('E');
			stringToReturn.append(fiveDPformatter.format(e));
		}

		return stringToReturn.toString().trim();
	}

	public Extrusion copy()
	{
		Extrusion newNode = new Extrusion();

		newNode.d = this.d;
		newNode.isDSet = this.isDSet;
		newNode.e = this.e;
		newNode.isESet = this.isESet;

		return newNode;
	}
}
