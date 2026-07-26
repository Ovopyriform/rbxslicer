package org.openautomaker.base.postprocessor.nouveau;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.openautomaker.base.configuration.RoboxProfile;
import org.openautomaker.base.configuration.datafileaccessors.HeadContainer;
import org.openautomaker.base.configuration.datafileaccessors.RoboxProfileSettingsContainer;
import org.openautomaker.base.configuration.fileRepresentation.HeadFile;
import org.openautomaker.base.configuration.fileRepresentation.PrinterSettingsOverrides;
import org.openautomaker.base.inject.BaseTestModule;
import org.openautomaker.base.postprocessor.RoboxiserResult;
import org.openautomaker.base.services.camera.CameraTriggerData;
import org.openautomaker.environment.Slicer;
import org.openautomaker.environment.inject.EnvironmentModule;

import com.google.inject.Guice;
import com.google.inject.Injector;

import javafx.beans.property.SimpleDoubleProperty;
import javafx.concurrent.Task;

/**
 * Captures legacy {@link PostProcessor} output as a golden reference for the
 * {@code rbxslicer-postprocessor} port's byte-diff harness (see
 * {@code rbxslicer-postprocessor/GCODE_POSTPROCESSING.md} §20). Never runs in CI —
 * {@code @Disabled} — re-run on demand (right-click / {@code mvn -o
 * -Dtest=GoldenCaptureTest#captureRungA test} with the {@code @Disabled} annotation
 * temporarily removed, or via an IDE "run ignored test" action) to regenerate the golden files
 * under {@code rbxslicer-postprocessor/src/test/resources/golden/}.
 *
 * <p>Two rungs captured here:
 * <ul>
 * <li><b>Rung A — valve-less</b> ({@code RBXDV-S3}, {@code printer == null}): closes/opens are
 * force-disabled inside {@link PostProcessor}'s constructor because the head's valves are
 * {@code NOT_FITTED}. No {@code CloseLogic} random IDs land in output.</li>
 * <li><b>Rung B — SM valved</b> ({@code RBX01-SM}, {@code printer == null}): full close/open
 * logic runs. Random 16-hex IDs from {@code SystemUtils.generate16DigitID()} land in output as
 * node comments and are normalised to sequential aliases before being written as golden.</li>
 * </ul>
 * Rung C (DM, dual-tool, needs a mocked {@link org.openautomaker.base.printerControl.model.Printer})
 * is deferred until the milestone that needs it (heater scheduling / final orchestrator).
 */
@Disabled("Golden capture — run on demand to (re)generate golden files, never in CI")
class GoldenCaptureTest
{
	// Exact text from OutputUtilities.java:50 — "; File post-processed by the CEL Tech Roboxiser
	// on <SimpleDateFormat("EEE d MMM y HH:mm:ss", Locale.UK)>".
	private static final Pattern HEADER_TIMESTAMP =
			Pattern.compile("(?m)^; File post-processed by the CEL Tech Roboxiser on .*$");
	private static final Pattern HEX_ID = Pattern.compile("[0-9a-fA-F]{16}");

	// BaseTestModule alone is missing a LocaleProvider binding (needed transitively by I18N ->
	// PrintProfileSettingsContainer -> Cura4ConfigWriter, all pulled in by BaseModule.configure()
	// even though this test never touches any of them) — EnvironmentModule supplies it.
	private final Injector injector = Guice.createInjector(new BaseTestModule(), new EnvironmentModule());

	private static Path goldenRoot()
	{
		// openautomaker-base and rbxslicer-postprocessor are sibling directories under the
		// workspace root, same convention HomePathPreference uses for test-environment resolution.
		return Path.of(System.getProperty("user.dir")).getParent()
				.resolve("rbxslicer-postprocessor/src/test/resources/golden");
	}

	private static final String[] FIXTURES = { "complexTest", "curaTwoObjects", "cura_2_colour_dice" };

	@Test
	void captureRungA_valveless() throws Exception
	{
		HeadContainer headContainer = injector.getInstance(HeadContainer.class);
		HeadFile head = headContainer.getHeadByID("RBXDV-S3");
		assertNotNull(head, "RBXDV-S3 head must exist in the test environment");

		for (String fixture : FIXTURES)
		{
			capture(fixture, head, "Normal", "A_valveless");
		}
	}

	@Test
	void captureRungB_smValved() throws Exception
	{
		HeadContainer headContainer = injector.getInstance(HeadContainer.class);
		HeadFile head = headContainer.getHeadByID("RBX01-SM");
		assertNotNull(head, "RBX01-SM head must exist in the test environment");

		for (String fixture : FIXTURES)
		{
			capture(fixture, head, "Normal", "B_sm_valved");
		}
	}

	private void capture(String fixtureName, HeadFile head, String profileName, String rungDir) throws Exception
	{
		RoboxProfileSettingsContainer profiles = injector.getInstance(RoboxProfileSettingsContainer.class);
		RoboxProfile profile = profiles.getRoboxProfileWithName(profileName, Slicer.CURA_4, head.typeCode)
				.orElseThrow(() -> new IllegalStateException(
						"No profile '" + profileName + "' for head " + head.typeCode));

		PrinterSettingsOverrides overrides = mock(PrinterSettingsOverrides.class);
		when(overrides.getSpiralPrintOverride()).thenReturn(false);

		PostProcessorFeatureSet featureSet = new PostProcessorFeatureSet();
		featureSet.enableFeature(PostProcessorFeature.REMOVE_ALL_UNRETRACTS);
		featureSet.enableFeature(PostProcessorFeature.OPEN_AND_CLOSE_NOZZLES);
		featureSet.enableFeature(PostProcessorFeature.OPEN_NOZZLE_FULLY_AT_START);
		featureSet.enableFeature(PostProcessorFeature.REPLENISH_BEFORE_OPEN);

		Path input = goldenRoot().resolve("input").resolve(fixtureName + ".gcode");
		Path outputDir = goldenRoot().resolve("expected").resolve(rungDir);
		Files.createDirectories(outputDir);
		Path output = outputDir.resolve(fixtureName + "_robox.gcode");

		// Constructed directly (not via PostProcessorFactory) so a genuine printer==null can be
		// passed — Guice's generated factory proxy rejects null for any @Assisted parameter
		// lacking an explicit @Nullable annotation, but PostProcessor's own constructor and body
		// (:163, :298, :383-386) treat printer==null as a real, intentional headless-slicing
		// path. Bypassing the factory preserves that legacy code path exactly, rather than
		// inventing a mocked Printer whose values might silently diverge from what the null path
		// actually does.
		PostProcessor postProcessor = new PostProcessor(
				injector.getInstance(org.openautomaker.base.inject.postprocessor.GCodeOutputWriterFactory.class),
				injector.getInstance(org.openautomaker.base.notification_manager.SystemNotificationManager.class),
				injector.getInstance(OutputUtilities.class),
				injector.getInstance(org.openautomaker.environment.I18N.class),
				injector.getInstance(org.openautomaker.base.inject.postprocessor.UtilityMethodsFactory.class),
				injector.getInstance(org.openautomaker.base.configuration.datafileaccessors.PrinterContainer.class),
				"GOLDEN-" + fixtureName,
				"golden-" + fixtureName,
				List.of(true, false),
				null, // printer — the real "no printer connected" headless path
				input,
				output,
				head,
				profile,
				overrides,
				featureSet,
				head.typeCode,
				new SimpleDoubleProperty(), // taskProgress — null-guarded in PostProcessor's body
											// (:298) but a plain constructor call has no
											// Guice-level non-null requirement either way; kept
											// non-null anyway to match production usage shape
				Map.of(0, 0, 1, 1),
				new CameraTriggerData(false, false, false, 0, 0),
				false, // safetyFeaturesRequired
				Slicer.CURA_4);

		RoboxiserResult result = postProcessor.processInput(new Task<Void>()
		{
			@Override
			protected Void call()
			{
				return null;
			}
		});

		assertTrue(result.isSuccess(), "legacy PostProcessor run for " + fixtureName + " / " + rungDir
				+ " must succeed to be usable as a golden");

		normaliseInPlace(output);

		if (result.getPrintJobStatistics() != null)
		{
			Path statsOutput = outputDir.resolve(fixtureName + ".statistics");
			result.getPrintJobStatistics().writeStatisticsToFile(statsOutput);
			normaliseInPlace(statsOutput);
		}

		writeManifest(outputDir.resolve(fixtureName + ".manifest.json"), head, profile, featureSet);
	}

	/**
	 * Strips the header timestamp and aliases every random 16-hex-digit ID to a sequential
	 * {@code ID001}, {@code ID002}, ... form in first-occurrence order — preserving the
	 * copied/elided pairing graph rather than masking it with a single blanket replacement.
	 */
	private static void normaliseInPlace(Path file) throws IOException
	{
		String text = Files.readString(file);

		text = HEADER_TIMESTAMP.matcher(text).replaceAll(";<post-processed-on timestamp normalised out>");

		Map<String, String> aliases = new LinkedHashMap<>();
		Matcher m = HEX_ID.matcher(text);
		while (m.find())
		{
			aliases.computeIfAbsent(m.group(), k -> "ID" + String.format("%03d", aliases.size() + 1));
		}

		StringBuilder rewritten = new StringBuilder();
		Matcher replacer = HEX_ID.matcher(text);
		int last = 0;
		while (replacer.find())
		{
			rewritten.append(text, last, replacer.start());
			rewritten.append(aliases.get(replacer.group()));
			last = replacer.end();
		}
		rewritten.append(text.substring(last));

		Files.writeString(file, rewritten.toString());
	}

	/**
	 * Dumps enough of the resolved settings that a module which cannot see {@code openautomaker-*}
	 * can reconstruct the run: the 13 settings values, head fields, and the enabled feature set.
	 */
	private static void writeManifest(
			Path manifestFile, HeadFile head, RoboxProfile profile, PostProcessorFeatureSet featureSet)
			throws IOException
	{
		StringBuilder json = new StringBuilder();
		json.append("{\n");
		json.append("  \"headTypeCode\": \"").append(head.typeCode).append("\",\n");
		json.append("  \"headType\": \"").append(head.type).append("\",\n");
		json.append("  \"valves\": \"").append(head.valves).append("\",\n");
		json.append("  \"profileName\": \"").append(profile.getName()).append("\",\n");
		json.append("  \"numberOfPerimeters\": ").append(profile.getSpecificIntSetting("numberOfPerimeters")).append(",\n");
		json.append("  \"perimeterExtrusionWidth_mm\": ").append(profile.getSpecificFloatSetting("perimeterExtrusionWidth_mm")).append(",\n");
		json.append("  \"layerHeight_mm\": ").append(profile.getSpecificFloatSetting("layerHeight_mm")).append(",\n");
		json.append("  \"maxClosesBeforeNozzleReselect\": ").append(profile.getSpecificIntSetting("maxClosesBeforeNozzleReselect")).append(",\n");
		json.append("  \"nozzles\": [\n");
		for (int i = 0; i < profile.getNozzleParameters().size(); i++)
		{
			var np = profile.getNozzleParameters().get(i);
			json.append("    {\"ejectionVolumeMm3\": ").append(np.getEjectionVolume())
					.append(", \"partialBMinimum\": ").append(np.getPartialBMinimum()).append("}");
			json.append(i < profile.getNozzleParameters().size() - 1 ? ",\n" : "\n");
		}
		json.append("  ],\n");
		json.append("  \"enabledFeatures\": [");
		boolean first = true;
		for (PostProcessorFeature feature : PostProcessorFeature.values())
		{
			if (featureSet.isEnabled(feature))
			{
				json.append(first ? "" : ", ").append('"').append(feature.name()).append('"');
				first = false;
			}
		}
		json.append("]\n");
		json.append("}\n");

		Files.writeString(manifestFile, json.toString());
	}
}
