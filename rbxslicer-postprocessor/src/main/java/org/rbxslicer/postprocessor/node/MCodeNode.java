package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * An {@code M<n>} command, optionally carrying S/T arguments (present-with-no-value or
 * present-with-value, tracked separately — this is what {@code OutputVerifier} and the heater
 * scheduler read for {@code M104}/{@code M103} heater state, and what the parser's M-code rule
 * produces generically with no per-M-number special-casing). Ported verbatim from the legacy
 * {@code nodes.MCodeNode}.
 */
public class MCodeNode extends GCodeEventNode implements IRenderable
{
	private int mNumber;
	private boolean sPresent = false;
	private boolean sNumberPresent = false;
	private int sNumber;
	private boolean tPresent = false;
	private boolean tNumberPresent = false;
	private int tNumber;
	private boolean ePresent = false;
	private boolean dPresent = false;
	private boolean cPresent = false;

	public MCodeNode()
	{
	}

	public MCodeNode(int mNumber)
	{
		this.mNumber = mNumber;
	}

	public int getMNumber()
	{
		return mNumber;
	}

	public void setMNumber(int value)
	{
		this.mNumber = value;
	}

	public int getSNumber()
	{
		return sNumber;
	}

	public void setSNumber(int value)
	{
		sPresent = true;
		sNumberPresent = true;
		this.sNumber = value;
	}

	public void setSOnly(boolean sOnly)
	{
		sPresent = sOnly;
	}

	public boolean isSOnly()
	{
		return sPresent && !sNumberPresent;
	}

	public boolean isSAndNumber()
	{
		return sPresent && sNumberPresent;
	}

	public int getTNumber()
	{
		return tNumber;
	}

	public void setTNumber(int value)
	{
		tPresent = true;
		tNumberPresent = true;
		this.tNumber = value;
	}

	public void setTOnly(boolean tOnly)
	{
		tPresent = tOnly;
	}

	public boolean isTOnly()
	{
		return tPresent && !tNumberPresent;
	}

	public boolean isTAndNumber()
	{
		return tPresent && tNumberPresent;
	}

	public void setEOnly(boolean eOnly)
	{
		ePresent = eOnly;
	}

	public boolean isEPresent()
	{
		return ePresent;
	}

	public void setDOnly(boolean dOnly)
	{
		dPresent = dOnly;
	}

	public boolean isDPresent()
	{
		return dPresent;
	}

	public void setCPresent(boolean cPresent)
	{
		this.cPresent = cPresent;
	}

	public boolean isCPresent()
	{
		return cPresent;
	}

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();

		stringToOutput.append("M");
		stringToOutput.append(getMNumber());

		if (sPresent)
		{
			stringToOutput.append(" S");
			if (sNumberPresent)
			{
				stringToOutput.append(sNumber);
			}
		}

		if (tPresent)
		{
			stringToOutput.append(" T");
			if (tNumberPresent)
			{
				stringToOutput.append(tNumber);
			}
		}

		if (ePresent)
		{
			stringToOutput.append(" E");
		}

		if (dPresent)
		{
			stringToOutput.append(" D");
		}

		if (cPresent)
		{
			stringToOutput.append(" C");
		}

		stringToOutput.append(getCommentText());

		return stringToOutput.toString().trim();
	}
}
