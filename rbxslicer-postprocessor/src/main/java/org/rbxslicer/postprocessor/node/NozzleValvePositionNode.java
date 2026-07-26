package org.rbxslicer.postprocessor.node;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;

import org.rbxslicer.postprocessor.node.provider.INozzlePositionProvider;
import org.rbxslicer.postprocessor.node.provider.IRenderable;
import org.rbxslicer.postprocessor.node.provider.NozzlePosition;

/**
 * A nozzle-open line, injected by post-processing (never parser-emitted): {@code G1 B<pos>},
 * fused with an optional E/D replenish of the material elided during the preceding close — see
 * {@code GCODE_POSTPROCESSING.md} §8. Ported verbatim from the legacy
 * {@code nodes.NozzleValvePositionNode}, including the behaviour that E/D replenish are gated
 * <em>independently</em> on {@code > 0}: a zero replenish emits neither token, and a replenish
 * with both E and D set emits the hardcoded {@code F150} feedrate twice on the same line.
 */
public class NozzleValvePositionNode extends GCodeEventNode implements INozzlePositionProvider, IRenderable
{
	private boolean fastAsPossible = false;
	private final NozzlePosition nozzlePosition = new NozzlePosition();
	private double replenishExtrusionE = 0;
	private double replenishExtrusionD = 0;

	public void setMoveAsFastAsPossible(boolean fastAsPossible)
	{
		this.fastAsPossible = fastAsPossible;
	}

	public void setReplenishExtrusionE(double replenishExtrusionE)
	{
		this.replenishExtrusionE = replenishExtrusionE;
	}

	public void setReplenishExtrusionD(double replenishExtrusionD)
	{
		this.replenishExtrusionD = replenishExtrusionD;
	}

	@Override
	public String renderForOutput()
	{
		NumberFormat fiveDPformatter = DecimalFormat.getNumberInstance(Locale.UK);
		fiveDPformatter.setMaximumFractionDigits(5);
		fiveDPformatter.setMinimumFractionDigits(5);
		fiveDPformatter.setGroupingUsed(false);

		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append('G');
		if (fastAsPossible)
		{
			stringToOutput.append('0');
		}
		else
		{
			stringToOutput.append('1');
		}
		stringToOutput.append(' ');
		stringToOutput.append(nozzlePosition.renderForOutput());

		if (replenishExtrusionE > 0)
		{
			stringToOutput.append(" F150 E");
			stringToOutput.append(fiveDPformatter.format(replenishExtrusionE));
		}

		if (replenishExtrusionD > 0)
		{
			stringToOutput.append(" F150 D");
			stringToOutput.append(fiveDPformatter.format(replenishExtrusionD));
		}

		stringToOutput.append(getCommentText());

		return stringToOutput.toString().trim();
	}

	@Override
	public NozzlePosition getNozzlePosition()
	{
		return nozzlePosition;
	}
}
