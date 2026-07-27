package org.rbxslicer.postprocessor.stats;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.postprocessor.IGCodeSink;

/**
 * The {@code ;#Statistics:...} block appended to every post-processed file, and the per-field
 * reflection-based (de)serialization that reads/writes it. Ported verbatim from the legacy
 * {@code postprocessor.PrintJobStatistics}, including field <b>declaration order</b>, which is
 * load-bearing: {@link #writeStatisticsToFile} walks {@code getClass().getDeclaredFields()} in
 * that order, and the golden byte-diff checks the exact resulting line order.
 *
 * <p>Kept as a plain mutable class rather than this module's usual immutable record — the
 * reflection-based {@link #updateValueFromStatsString} round-trip (reading a previously-written
 * file back field-by-field) is the actual legacy interop mechanism (e.g. re-importing a job's
 * stats later) and can't be done against {@code final} fields.
 *
 * <p>Field names with underscores (e.g. {@code layerNumberToPredictedDuration_E_FeedrateDependent})
 * are intentional, not a style violation — they are literal JSON keys in the wire format, matched
 * verbatim to the legacy file so existing/reference tooling that parses this format keeps working.
 */
public class PrintJobStatistics
{
	@JsonIgnore
	private static final Logger LOGGER = LogManager.getLogger();

	@JsonIgnore
	public static final String DATA_PREFIX_IN_FILE = ";#Statistics:";
	@JsonIgnore
	public static final String DATA_SEPARATOR = "|->";

	private String printedWithHeadID = "";
	private String printedWithHeadType = "";
	private boolean requiresMaterial1 = false;
	private boolean requiresMaterial2 = false;
	private String printJobID = "";
	private String projectName = "";
	private String profileName = "";
	private float layerHeight = 0;
	private int numberOfLines = 0;
	private double eVolumeUsed = 0;
	private double dVolumeUsed = 0;
	private List<Integer> layerNumberToLineNumber = null;
	private Map<Integer, Double> layerNumberToPredictedDuration_E_FeedrateDependent;
	private Map<Integer, Double> layerNumberToPredictedDuration_D_FeedrateDependent;
	private Map<Integer, Double> layerNumberToPredictedDuration_FeedrateIndependent;
	private double predictedDuration = 0;
	private int lineNumberOfFirstExtrusion = 0;
	private String projectPath;

	public PrintJobStatistics()
	{
	}

	public PrintJobStatistics(
			String printedWithHeadID,
			String printedWithHeadType,
			boolean requiresMaterial1,
			boolean requiresMaterial2,
			String printJobID,
			String projectName,
			String profileName,
			float layerHeight,
			int numberOfLines,
			double eVolumeUsed,
			double dVolumeUsed,
			int lineNumberOfFirstExtrusion,
			List<Integer> layerNumberToLineNumber,
			Map<Integer, Double> layerNumberToPredictedDuration_E_FeedrateDependent,
			Map<Integer, Double> layerNumberToPredictedDuration_D_FeedrateDependent,
			Map<Integer, Double> layerNumberToPredictedDuration_FeedrateIndependent,
			double predictedDuration)
	{
		this.printedWithHeadID = printedWithHeadID;
		this.printedWithHeadType = printedWithHeadType;
		this.requiresMaterial1 = requiresMaterial1;
		this.requiresMaterial2 = requiresMaterial2;
		this.printJobID = printJobID;
		this.projectName = projectName;
		this.profileName = profileName;
		this.layerHeight = layerHeight;
		this.numberOfLines = numberOfLines;
		this.eVolumeUsed = eVolumeUsed;
		this.dVolumeUsed = dVolumeUsed;
		this.lineNumberOfFirstExtrusion = lineNumberOfFirstExtrusion;
		this.layerNumberToLineNumber = layerNumberToLineNumber;
		this.layerNumberToPredictedDuration_E_FeedrateDependent = layerNumberToPredictedDuration_E_FeedrateDependent;
		this.layerNumberToPredictedDuration_D_FeedrateDependent = layerNumberToPredictedDuration_D_FeedrateDependent;
		this.layerNumberToPredictedDuration_FeedrateIndependent = layerNumberToPredictedDuration_FeedrateIndependent;
		this.predictedDuration = predictedDuration;
	}

	public String getPrintedWithHeadID()
	{
		return printedWithHeadID;
	}

	public String getPrintedWithHeadType()
	{
		return printedWithHeadType;
	}

	public boolean getRequiresMaterial1()
	{
		return requiresMaterial1;
	}

	public boolean getRequiresMaterial2()
	{
		return requiresMaterial2;
	}

	public String getPrintJobID()
	{
		return printJobID;
	}

	public int getNumberOfLines()
	{
		return numberOfLines;
	}

	public double geteVolumeUsed()
	{
		return eVolumeUsed;
	}

	public double getdVolumeUsed()
	{
		return dVolumeUsed;
	}

	public List<Integer> getLayerNumberToLineNumber()
	{
		return layerNumberToLineNumber;
	}

	public Map<Integer, Double> getLayerNumberToPredictedDuration_E_FeedrateDependent()
	{
		return layerNumberToPredictedDuration_E_FeedrateDependent;
	}

	public Map<Integer, Double> getLayerNumberToPredictedDuration_D_FeedrateDependent()
	{
		return layerNumberToPredictedDuration_D_FeedrateDependent;
	}

	public Map<Integer, Double> getLayerNumberToPredictedDuration_FeedrateIndependent()
	{
		return layerNumberToPredictedDuration_FeedrateIndependent;
	}

	public int getLineNumberOfFirstExtrusion()
	{
		return lineNumberOfFirstExtrusion;
	}

	public double getPredictedDuration()
	{
		return predictedDuration;
	}

	public float getLayerHeight()
	{
		return layerHeight;
	}

	public String getProjectName()
	{
		return projectName;
	}

	public String getProfileName()
	{
		return profileName;
	}

	public String getProjectPath()
	{
		return projectPath;
	}

	public void setProjectPath(String projectPath)
	{
		this.projectPath = projectPath;
	}

	/**
	 * Reads one {@code ;#Statistics:<field>|-><json>} line and sets the matching declared field
	 * by name via reflection — the actual legacy interop mechanism for re-reading a previously
	 * written file. Matches legacy's special-case: {@code layerNumberToPredictedDuration*} fields
	 * always deserialize their JSON object as {@code Map<Integer, Double>} (Jackson can't infer
	 * the key type from a raw field-type token alone).
	 */
	public void updateValueFromStatsString(String statsString)
	{
		ObjectMapper mapper = new ObjectMapper();

		if (!statsString.startsWith(DATA_PREFIX_IN_FILE) || !statsString.contains(DATA_SEPARATOR))
		{
			return;
		}

		String fieldName = statsString.substring(DATA_PREFIX_IN_FILE.length(), statsString.indexOf(DATA_SEPARATOR));
		String jsonData = statsString.substring(statsString.indexOf(DATA_SEPARATOR) + DATA_SEPARATOR.length());

		try
		{
			Field fieldToUpdate = PrintJobStatistics.class.getDeclaredField(fieldName);
			if (fieldName.startsWith("layerNumberToPredictedDuration"))
			{
				fieldToUpdate.set(this, mapper.readValue(jsonData, new TypeReference<Map<Integer, Double>>()
				{
				}));
			}
			else
			{
				fieldToUpdate.set(this, mapper.readValue(jsonData, fieldToUpdate.getType()));
			}
		}
		catch (NoSuchFieldException | IllegalAccessException | IOException ex)
		{
			LOGGER.error("Couldn't update field {}", fieldName);
		}
	}

	/**
	 * Writes the {@code ;#Statistics:...} block to {@code writer} — declared-field order, one
	 * {@code ;#Statistics:<field>|-><json>} line per non-{@code @JsonIgnore} field.
	 */
	public void writeStatisticsToFile(IGCodeSink writer) throws IOException
	{
		writer.writeOutput(";#########################################################\n");
		writer.writeOutput(";                     Statistics\n");
		writer.writeOutput(";                     ==========\n");

		ObjectMapper mapper = new ObjectMapper();

		for (Field field : this.getClass().getDeclaredFields())
		{
			if (field.getDeclaredAnnotation(JsonIgnore.class) != null)
			{
				continue;
			}
			try
			{
				String jsonifiedData = mapper.writeValueAsString(field.get(this));
				writer.writeOutput(DATA_PREFIX_IN_FILE + field.getName() + DATA_SEPARATOR + jsonifiedData + "\n");
			}
			catch (JsonProcessingException | IllegalAccessException ex)
			{
				LOGGER.error("Exception processing {}", field.getName(), ex);
			}
		}
		writer.writeOutput(";#########################################################\n");
	}

	public static PrintJobStatistics importStatisticsFromGCodeFile(Iterable<String> lines)
	{
		PrintJobStatistics result = new PrintJobStatistics();
		for (String line : lines)
		{
			result.updateValueFromStatsString(line);
		}
		return result;
	}
}
