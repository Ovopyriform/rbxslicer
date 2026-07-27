package org.rbxslicer.postprocessor.output;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.rbxslicer.postprocessor.IGCodeSink;
import org.rbxslicer.postprocessor.IMacroSource;
import org.rbxslicer.postprocessor.time.TimeAndVolumeCalcResult;

/**
 * Writes the post-print footer: the {@code after_print} macro wrapped in {@code "; Post print
 * gcode"}/{@code "; End of Post print gcode"}, then a time/volume summary comment block. Ported
 * from the legacy {@code OutputUtilities.appendPostPrintFooter}.
 */
public class FooterWriter
{
	private final IMacroSource macroSource;

	public FooterWriter(IMacroSource macroSource)
	{
		this.macroSource = macroSource;
	}

	public void appendPostPrintFooter(
			IGCodeSink writer,
			TimeAndVolumeCalcResult timeAndVolumeCalcResult,
			String headTypeCode,
			boolean useNozzle0,
			boolean useNozzle1,
			boolean requireSafetyFeatures)
	{
		try
		{
			writer.writeOutput(";\n; Post print gcode\n");
			for (String macroLine : macroSource.macroLines(
					"after_print", headTypeCode, useNozzle0, useNozzle1, requireSafetyFeatures))
			{
				writer.writeOutput(macroLine);
				writer.newLine();
			}
			writer.writeOutput("; End of Post print gcode\n");
			writer.writeOutput(";\n");
			writer.writeOutput("; Time and volume summary\n");
			writer.writeOutput("; =======================\n");
			writer.writeOutput(";\n");
			writer.writeOutput("; Extruder E\n");
			writer.writeOutput("; ----------\n");
			writer.writeOutput("; Volume of material - " + timeAndVolumeCalcResult.getExtruderEStats().getVolume() + "\n");
			writer.writeOutput("; Feedrate dependent time - "
					+ convertToHoursMinutesSeconds((int) timeAndVolumeCalcResult.getExtruderEStats().getDuration().getTotalDuration()) + "\n");
			writer.writeOutput("; ==========\n");
			writer.writeOutput("; Extruder D\n");
			writer.writeOutput("; ----------\n");
			writer.writeOutput("; Volume of material - " + timeAndVolumeCalcResult.getExtruderDStats().getVolume() + "\n");
			writer.writeOutput("; Feedrate dependent time - "
					+ convertToHoursMinutesSeconds((int) timeAndVolumeCalcResult.getExtruderDStats().getDuration().getTotalDuration()) + "\n");
			writer.writeOutput("; ==========\n");
			writer.writeOutput("; ----------------------------------\n");
			writer.writeOutput("; Feedrate independent time - "
					+ convertToHoursMinutesSeconds((int) timeAndVolumeCalcResult.getFeedrateIndependentDuration().getTotalDuration()) + "\n");
			writer.writeOutput("; ==================================================================\n");
			writer.writeOutput("; Total print time estimate - "
					+ convertToHoursMinutesSeconds((int) (timeAndVolumeCalcResult.getExtruderEStats().getDuration().getTotalDuration()
							+ timeAndVolumeCalcResult.getExtruderDStats().getDuration().getTotalDuration()
							+ timeAndVolumeCalcResult.getFeedrateIndependentDuration().getTotalDuration()))
					+ "\n");
			writer.writeOutput("; ===================================================================\n");
			writer.writeOutput(";\n");
		}
		catch (IOException ex)
		{
			throw new UncheckedIOException("Failed to add post-print footer in post processor", ex);
		}
	}

	/** Inlined from the legacy {@code TimeUtils} (its ~30 DEBUG timer pairs are not ported). */
	private static String convertToHoursMinutesSeconds(int secondsInput)
	{
		int minutes = secondsInput / 60;
		int hours = minutes / 60;
		minutes = minutes - (60 * hours);
		int seconds = secondsInput - (minutes * 60) - (hours * 3600);
		return String.format("%02d:%02d:%02d", hours, minutes, seconds);
	}
}
