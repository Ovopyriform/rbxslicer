package org.rbxslicer.postprocessor.node.provider;

/**
 * An F feedrate. Ported verbatim from the legacy {@code providers.Feedrate}, including two
 * output-affecting quirks kept deliberately for golden-diff fidelity (see
 * {@code PORTING_LEDGER.md}):
 * <ul>
 * <li><b>Q-b</b> — {@link #setFeedRate_mmPerSec} truncates to an {@code int} number of mm/min,
 * asymmetric with {@link #setFeedRate_mmPerMin} which keeps full {@code double} precision.</li>
 * <li><b>Q-c</b> — {@link #renderForOutput()} appends the raw {@code double} with no formatter,
 * unlike {@link Movement}/{@link Extrusion}/{@link NozzlePosition}, which all use fixed-precision
 * {@code Locale.UK} formatters.</li>
 * </ul>
 */
public final class Feedrate implements IRenderable
{
	private boolean isFeedRateSet = false;
	private double feedRate_mmPerMin = 0;
	private double feedRate_mmPerSec = 0;

	public boolean isFeedrateSet()
	{
		return isFeedRateSet;
	}

	/** Feedrate in mm per minute. */
	public double getFeedRate_mmPerMin()
	{
		return feedRate_mmPerMin;
	}

	/** Feedrate in mm per second. */
	public double getFeedRate_mmPerSec()
	{
		return feedRate_mmPerSec;
	}

	public void setFeedRate_mmPerMin(double feedRate_mmPerMin)
	{
		isFeedRateSet = true;
		this.feedRate_mmPerMin = feedRate_mmPerMin;
		this.feedRate_mmPerSec = feedRate_mmPerMin / 60.0;
	}

	/**
	 * <b>Q-b:</b> unlike {@link #setFeedRate_mmPerMin}, this truncates the derived mm/min value
	 * to an {@code int} — {@code setFeedRate_mmPerSec(10.999)} yields {@code mmPerMin == 659},
	 * not {@code 659.94}.
	 */
	public void setFeedRate_mmPerSec(double feedRate_mmPerSec)
	{
		isFeedRateSet = true;
		this.feedRate_mmPerSec = feedRate_mmPerSec;
		this.feedRate_mmPerMin = (int) (feedRate_mmPerSec * 60);
	}

	/**
	 * <b>Q-c:</b> appends the raw {@code double} value of {@code feedRate_mmPerMin} with no
	 * formatter — e.g. {@code "F1800.0"}, not a fixed-precision string.
	 */
	@Override
	public String renderForOutput()
	{
		StringBuilder stringToReturn = new StringBuilder();

		if (isFeedRateSet)
		{
			stringToReturn.append('F');
			stringToReturn.append(feedRate_mmPerMin);
		}

		return stringToReturn.toString().trim();
	}

	public Feedrate copy()
	{
		Feedrate newNode = new Feedrate();

		newNode.feedRate_mmPerMin = this.feedRate_mmPerMin;
		newNode.feedRate_mmPerSec = this.feedRate_mmPerSec;
		newNode.isFeedRateSet = this.isFeedRateSet;

		return newNode;
	}
}
