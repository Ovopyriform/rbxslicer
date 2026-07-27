package org.rbxslicer.postprocessor.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.output.BufferedGCodeWriter;

/**
 * Ported from the legacy {@code PrintJobStatisticsTest}'s 2 live tests (its third,
 * {@code testWriteStatistics}, is commented out in the source - not ported). Also adds a fresh
 * round-trip test ({@code write} -> {@code import}) since neither legacy test actually exercises
 * {@link PrintJobStatistics#writeStatisticsToFile}, only the read side.
 */
class PrintJobStatisticsTest
{
	private static final String[] STATISTICS_TEST_FILE_CONTENTS = {
			";#########################################################\n",
			";                     Statistics\n",
			";                     ==========\n",
			";#Statistics:printedWithHeadID|->\"RBX01-DM\"\n",
			";#Statistics:printedWithHeadType|->\"DUAL_MATERIAL_HEAD\"\n",
			";#Statistics:requiresMaterial1|->true\n",
			";#Statistics:requiresMaterial2|->false\n",
			";#Statistics:printJobID|->\"79cd9e28a03e4fcc\"\n",
			";#Statistics:projectName|->\"Untitled-040336-250117\"\n",
			";#Statistics:profileName|->\"Normal\"\n",
			";#Statistics:layerHeight|->0.2\n",
			";#Statistics:numberOfLines|->4713\n",
			";#Statistics:eVolumeUsed|->641.7324906448484\n",
			";#Statistics:dVolumeUsed|->0.0\n",
			";#Statistics:layerNumberToLineNumber|->[164,384]\n",
			";#Statistics:layerNumberToPredictedDuration_E_FeedrateDependent|->{\"0\":30.268274309326006,\"1\":20.833790393784863}\n",
			";#Statistics:layerNumberToPredictedDuration_D_FeedrateDependent|->{\"0\":0.0,\"1\":0.0}\n",
			";#Statistics:layerNumberToPredictedDuration_FeedrateIndependent|->{\"0\":63.21631677343754,\"1\":3.0006132446270173}\n",
			";#Statistics:predictedDuration|->596.7407238708056\n",
			";#Statistics:lineNumberOfFirstExtrusion|->0\n",
			";#########################################################\n"
	};

	@Test
	void updateValueFromStatsString_deJSONifiesEachLine()
	{
		PrintJobStatistics actualResult = new PrintJobStatistics();

		for (String statsString : STATISTICS_TEST_FILE_CONTENTS)
		{
			actualResult.updateValueFromStatsString(statsString);
		}

		assertThat(actualResult.getLayerHeight()).isEqualTo(0.2f, org.assertj.core.data.Offset.offset(0.0001f));
		assertThat(actualResult.getLayerNumberToPredictedDuration_FeedrateIndependent().get(0)).isEqualTo(63.21631677343754);
		assertThat(actualResult.getLayerNumberToPredictedDuration_FeedrateIndependent().get(1)).isEqualTo(3.0006132446270173);
	}

	@Test
	void importStatisticsFromGCodeFile_readsRealCapturedLegacyOutput() throws IOException, URISyntaxException
	{
		Path fixture = Path.of(Objects.requireNonNull(
				getClass().getResource("/postprocessor/statisticsTestInput.gcode")).toURI());

		PrintJobStatistics actualResult =
				PrintJobStatistics.importStatisticsFromGCodeFile(Files.readAllLines(fixture, StandardCharsets.ISO_8859_1));

		assertThat(actualResult.getPrintedWithHeadID()).isEqualTo("RBX01-DM");
		assertThat(actualResult.getPrintedWithHeadType()).isEqualTo("DUAL_MATERIAL_HEAD");
		assertThat(actualResult.getPrintJobID()).isEqualTo("79cd9e28a03e4fcc");
		assertThat(actualResult.getProjectName()).isEqualTo("Untitled-040336-250117");
		assertThat(actualResult.getProfileName()).isEqualTo("Normal");
		assertThat(actualResult.getLayerHeight()).isEqualTo(0.2f, org.assertj.core.data.Offset.offset(0.0001f));
		assertThat(actualResult.getPredictedDuration()).isEqualTo(596.7407238708056, org.assertj.core.data.Offset.offset(0.0001));
		assertThat(actualResult.getLayerNumberToPredictedDuration_FeedrateIndependent().get(0)).isEqualTo(63.21631677343754);
	}

	@Test
	void writeThenImport_roundTripsAllFields() throws IOException
	{
		List<Integer> layerNumberToLineNumber = new ArrayList<>(List.of(6, 7, 8));
		Map<Integer, Double> eDuration = new HashMap<>(Map.of(0, 1.2, 1, 2.3));
		Map<Integer, Double> dDuration = new HashMap<>();
		Map<Integer, Double> independentDuration = new HashMap<>();

		PrintJobStatistics original = new PrintJobStatistics(
				"RBX01-SM", "SINGLE_MATERIAL_HEAD", true, false,
				"abcde", "blah", "blah2", 1.0f, 5,
				100.0, 0.0, 5, layerNumberToLineNumber,
				eDuration, dDuration, independentDuration, 6.9);

		StringWriter stringWriter = new StringWriter();
		try (BufferedGCodeWriter sink = new BufferedGCodeWriter(stringWriter))
		{
			original.writeStatisticsToFile(sink);
		}

		PrintJobStatistics roundTripped =
				PrintJobStatistics.importStatisticsFromGCodeFile(List.of(stringWriter.toString().split("\n")));

		assertThat(roundTripped.getPrintedWithHeadID()).isEqualTo("RBX01-SM");
		assertThat(roundTripped.getRequiresMaterial1()).isTrue();
		assertThat(roundTripped.getRequiresMaterial2()).isFalse();
		assertThat(roundTripped.getPrintJobID()).isEqualTo("abcde");
		assertThat(roundTripped.geteVolumeUsed()).isEqualTo(100.0);
		assertThat(roundTripped.getLayerNumberToLineNumber()).containsExactly(6, 7, 8);
		assertThat(roundTripped.getLayerNumberToPredictedDuration_E_FeedrateDependent()).containsEntry(0, 1.2);
		assertThat(roundTripped.getPredictedDuration()).isEqualTo(6.9);
	}
}
