package org.rbxslicer.printprofile.migrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.RbxPrintProfileCodec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One-time tool that converts the legacy Cura 5 {@code .roboxprofile} catalog into the bundled
 * {@code .rbxprintprofile} set. Not run at build time; its output is committed to source control,
 * same contract as {@code LegacyHeadMigrator}/{@code LegacyFilamentMigrator}.
 *
 * <p>Requires {@code CuraSettingSchema} to already be populated — run {@link CuraSchemaDistiller}
 * first and make sure its output is on the classpath (the committed {@code
 * /printprofiles/schema/cura-settings.json}), since key coercion here looks up each Cura key's
 * declared type from that schema.
 *
 * <p>Per head directory, the base ({@code <HEAD>/<HEAD>.roboxprofile}) becomes {@code
 * base.rbxprintprofile} and each quality file ({@code Draft}/{@code Normal}/{@code
 * Fine.roboxprofile}) becomes a same-named lowercase delta — the legacy files already only
 * contain the changed keys, so translating each file's keys independently through {@link
 * RoboxKeyMapping} naturally reproduces the same base/delta split without an explicit diff step.
 *
 * <p>See {@code PORTING_LEDGER.md} for the full defect-fix rationale this applies beyond a plain
 * rename: two live typos ({@link RoboxKeyMapping#TYPO_FIXES}), the dead {@code brimWidth}/{@code
 * brimWidth_mm} duplication, and roughly two dozen keys the legacy Cura 5 mapping had silently
 * stopped reading.
 */
public final class LegacyProfileMigrator
{
	private static final String LEGACY_EXTENSION = ".roboxprofile";
	private static final String NEW_EXTENSION = ".rbxprintprofile";
	private static final String INDEX_FILE_NAME = "index.json";
	private static final List<String> QUALITY_IDS = List.of("draft", "normal", "fine");
	private static final List<String> QUALITY_LEGACY_NAMES = List.of("Draft", "Normal", "Fine");

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

	private LegacyProfileMigrator()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: LegacyProfileMigrator <legacy Cura5 print-profiles dir> <output dir>");
			System.exit(1);
		}

		Report report = migrate(Path.of(args[0]), Path.of(args[1]));
		System.out.println("Migrated " + report.headCount() + " heads, " + report.profileCount() + " profiles -> " + args[1]);
		System.out.println("Dropped keys (no Cura counterpart): " + report.droppedKeyOccurrences());
		if (!report.unmappedKeys().isEmpty())
			System.out.println("UNMAPPED (fell through every table, check RoboxKeyMapping): " + report.unmappedKeys());
	}

	public record Report(int headCount, int profileCount, int droppedKeyOccurrences, TreeSet<String> unmappedKeys)
	{
	}

	@SuppressWarnings("null")
	public static Report migrate(Path legacyCura5Dir, Path outputDir) throws IOException
	{
		if (CuraSettingSchema.size() == 0)
			throw new IllegalStateException("CuraSettingSchema is empty — run CuraSchemaDistiller first "
					+ "and make sure its output is on this JVM's classpath");

		Files.createDirectories(outputDir);
		List<String> indexEntries = new ArrayList<>();
		int[] droppedCount = {0};
		TreeSet<String> unmapped = new TreeSet<>();
		int headCount = 0;
		int profileCount = 0;

		try (Stream<Path> headDirs = Files.list(legacyCura5Dir))
		{
			for (Path headDir : headDirs.filter(Files::isDirectory).sorted().toList())
			{
				String headType = headDir.getFileName().toString();
				Path legacyBaseFile = headDir.resolve(headType + LEGACY_EXTENSION);
				if (!Files.exists(legacyBaseFile))
					continue; // not a head directory (e.g. no matching base file)

				headCount++;
				Path outHeadDir = outputDir.resolve(headType);
				Files.createDirectories(outHeadDir);

				RbxPrintProfile base = convert(RoboxProfileTextFormat.parse(legacyBaseFile), headType,
						RbxPrintProfile.BASE_PROFILE_ID, headType + " Base", droppedCount, unmapped);
				writeProfile(base, outHeadDir, indexEntries, headType);
				profileCount++;

				for (int i = 0; i < QUALITY_IDS.size(); i++)
				{
					Path legacyQualityFile = headDir.resolve(QUALITY_LEGACY_NAMES.get(i) + LEGACY_EXTENSION);
					if (!Files.exists(legacyQualityFile))
						continue;

					RbxPrintProfile delta = convert(RoboxProfileTextFormat.parse(legacyQualityFile), headType,
							QUALITY_IDS.get(i), QUALITY_LEGACY_NAMES.get(i), droppedCount, unmapped);
					writeProfile(delta, outHeadDir, indexEntries, headType);
					profileCount++;
				}
			}
		}

		indexEntries.sort(String::compareTo);
		INDEX_MAPPER.writeValue(outputDir.resolve(INDEX_FILE_NAME).toFile(), indexEntries);

		return new Report(headCount, profileCount, droppedCount[0], unmapped);
	}

	private static void writeProfile(RbxPrintProfile profile, Path outHeadDir, List<String> indexEntries, String headType) throws IOException
	{
		String fileName = profile.getId() + NEW_EXTENSION;
		RbxPrintProfileCodec.write(profile, outHeadDir.resolve(fileName));
		indexEntries.add(headType + "/" + fileName);
	}

	private static RbxPrintProfile convert(LinkedHashMap<String, String> raw, String headType, String id, String name,
			int[] droppedCount, TreeSet<String> unmapped)
	{
		LinkedHashMap<String, String> normalized = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : raw.entrySet())
		{
			String key = RoboxKeyMapping.TYPO_FIXES.getOrDefault(entry.getKey(), entry.getKey());
			normalized.put(key, entry.getValue());
		}
		normalized.remove("profileName");
		normalized.remove("headType");

		Map<String, Object> settings = new LinkedHashMap<>();
		List<Map<String, Object>> extruderSettings = new ArrayList<>();
		Map<String, Object> roboxSettings = new LinkedHashMap<>();

		String deferredFirstLayerExtrusionWidth = null;
		String deferredSupportPatternAngle = null;

		for (Map.Entry<String, String> entry : normalized.entrySet())
		{
			String key = entry.getKey();
			String value = entry.getValue();

			if (RoboxKeyMapping.DROP_KEYS.contains(key))
			{
				droppedCount[0]++;
				continue;
			}
			if (RoboxKeyMapping.ROBOX_ONLY_KEYS.contains(key))
			{
				roboxSettings.put(key, parseRoboxValue(value));
				continue;
			}
			if (key.equals(RoboxKeyMapping.FIRST_LAYER_EXTRUSION_WIDTH_KEY))
			{
				deferredFirstLayerExtrusionWidth = value;
				continue;
			}
			if (key.equals(RoboxKeyMapping.SUPPORT_PATTERN_ANGLE_KEY))
			{
				deferredSupportPatternAngle = value;
				continue;
			}

			List<String> targets = RoboxKeyMapping.RENAMES.get(key);
			if (targets != null)
			{
				for (String curaKey : targets)
					assignCuraValue(curaKey, value, settings, extruderSettings);
				continue;
			}

			if (CuraSettingSchema.isKnown(key))
			{
				assignCuraValue(key, value, settings, extruderSettings);
				continue;
			}

			unmapped.add(key);
		}

		if (deferredSupportPatternAngle != null)
		{
			int angle = (int) Math.round(Double.parseDouble(deferredSupportPatternAngle));
			settings.put(RoboxKeyMapping.SUPPORT_INFILL_ANGLES_KEY, "[" + angle + "]");
		}

		if (deferredFirstLayerExtrusionWidth != null)
		{
			Object wallLineWidth = settings.get(RoboxKeyMapping.WALL_LINE_WIDTH_KEY);
			if (wallLineWidth instanceof Number width && width.doubleValue() != 0)
			{
				double widthMm = Double.parseDouble(deferredFirstLayerExtrusionWidth);
				int factor = (int) Math.round(widthMm / width.doubleValue() * 100);
				settings.put(RoboxKeyMapping.INITIAL_LAYER_LINE_WIDTH_FACTOR_KEY, factor);
			}
			// else: no reference wall line width to compute a factor against — skip, leave Cura's
			// own default in force. See PORTING_LEDGER.md.
		}

		return new RbxPrintProfile(id, name, headType, settings, extruderSettings, roboxSettings);
	}

	private static void assignCuraValue(String curaKey, String rawValue, Map<String, Object> settings,
			List<Map<String, Object>> extruderSettings)
	{
		if (rawValue.indexOf(':') >= 0)
		{
			String[] parts = rawValue.split(":", -1);
			while (extruderSettings.size() < parts.length)
				extruderSettings.add(new LinkedHashMap<>());
			for (int i = 0; i < parts.length; i++)
				extruderSettings.get(i).put(curaKey, coerce(curaKey, parts[i]));
		}
		else
		{
			settings.put(curaKey, coerce(curaKey, rawValue));
		}
	}

	private static Object coerce(String curaKey, String rawValue)
	{
		CuraSettingDefinition definition = CuraSettingSchema.get(curaKey).orElse(null);
		if (definition == null)
			return parseRoboxValue(rawValue);

		return switch (definition.type())
		{
			case "float" -> Double.parseDouble(rawValue);
			case "int", "extruder", "optional_extruder" -> (int) Math.round(Double.parseDouble(rawValue));
			case "bool" -> Boolean.parseBoolean(rawValue);
			default -> rawValue; // enum, str, [int], polygon, polygons — keep the literal text
		};
	}

	/** Best-effort typed parse for values with no Cura schema entry (roboxSettings keys). */
	private static Object parseRoboxValue(String rawValue)
	{
		if (rawValue.indexOf(':') >= 0)
		{
			String[] parts = rawValue.split(":", -1);
			List<Object> values = new ArrayList<>(parts.length);
			for (String part : parts)
				values.add(parseScalar(part));
			return values;
		}
		return parseScalar(rawValue);
	}

	private static Object parseScalar(String rawValue)
	{
		if ("true".equalsIgnoreCase(rawValue) || "false".equalsIgnoreCase(rawValue))
			return Boolean.parseBoolean(rawValue);
		try
		{
			return Integer.parseInt(rawValue);
		}
		catch (NumberFormatException ignoredInt)
		{
			try
			{
				return Double.parseDouble(rawValue);
			}
			catch (NumberFormatException ignoredDouble)
			{
				return rawValue;
			}
		}
	}
}
