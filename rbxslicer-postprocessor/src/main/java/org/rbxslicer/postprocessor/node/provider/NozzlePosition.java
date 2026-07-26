package org.rbxslicer.postprocessor.node.provider;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * A B valve position: {@code 1.0} fully open, {@code 0} fully closed, values between partially
 * open. Ported verbatim from the legacy {@code providers.NozzlePosition}, including two
 * output-affecting quirks kept deliberately for golden-diff fidelity (see
 * {@code PORTING_LEDGER.md}):
 * <ul>
 * <li><b>Q-c</b> (shared with {@link Feedrate}) — {@link #renderForOutput()} sets a maximum of 2
 * fraction digits but no <em>minimum</em>, so a fully-open value renders {@code "B1"}, not
 * {@code "B1.00"}.</li>
 * <li><b>Q-g</b> — {@link #copy()} drops {@link #partialOpen}; a copied node silently loses the
 * flag.</li>
 * </ul>
 */
public class NozzlePosition implements IRenderable
{
	private boolean isBSet = false;
	private double b;
	private boolean partialOpen = false;

	public boolean isBSet()
	{
		return isBSet;
	}

	public double getB()
	{
		return b;
	}

	/** Deadband: any value under {@code 0.01} (including negatives) snaps to exactly {@code 0}. */
	public void setB(double b)
	{
		isBSet = true;
		if (b < 0.01)
		{
			b = 0;
		}
		this.b = b;
	}

	public void bNotInUse()
	{
		isBSet = false;
		this.b = 0;
	}

	public void setPartialOpen(boolean partialOpen)
	{
		this.partialOpen = partialOpen;
	}

	public boolean isPartialOpen()
	{
		return partialOpen;
	}

	/**
	 * <b>Q-c:</b> renders {@code "B<=2dp>"} with no minimum fraction digits — {@code "B1"} for a
	 * fully-open valve, {@code "B0.5"}, {@code "B0.33"}, never {@code "B1.00"}.
	 */
	@Override
	public String renderForOutput()
	{
		NumberFormat twoDPformatter = DecimalFormat.getNumberInstance(Locale.UK);
		twoDPformatter.setMaximumFractionDigits(2);
		twoDPformatter.setGroupingUsed(false);

		StringBuilder stringToReturn = new StringBuilder();

		if (isBSet)
		{
			stringToReturn.append("B");
			stringToReturn.append(twoDPformatter.format(b));
		}

		return stringToReturn.toString().trim();
	}

	/** <b>Q-g:</b> copies {@code isBSet}/{@code b} only — {@link #partialOpen} is dropped. */
	public NozzlePosition copy()
	{
		NozzlePosition newNode = new NozzlePosition();
		newNode.isBSet = this.isBSet;
		newNode.b = this.b;
		return newNode;
	}
}
