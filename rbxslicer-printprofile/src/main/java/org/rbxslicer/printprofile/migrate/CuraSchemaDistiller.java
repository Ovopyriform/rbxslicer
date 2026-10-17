package org.rbxslicer.printprofile.migrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.rbxslicer.printprofile.CuraSettingDefinition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One-time tool that flattens Cura's own {@code fdmprinter.def.json} and {@code
 * fdmextruder.def.json} — the nested {@code settings}/{@code children} tree Cura itself uses to
 * describe every setting it understands — into the flat {@code cura-settings.json} resource
 * {@code CuraSettingSchema} loads at runtime. Not run at build time; its output is committed to
 * source control the same way {@code LegacyHeadMigrator}'s and {@code LegacyFilamentMigrator}'s
 * are.
 *
 * <p>Source the two {@code .def.json} files from a built {@code rbxslicer-curaengine} natives
 * distribution ({@code target/dist/curaengine/<classifier>/definitions/}) — those are Cura's
 * genuine upstream {@code cura_resources} files. Do not source them from
 * {@code openautomaker-test-environment}'s {@code Cura5/} tree: per
 * {@code rbxslicer-curaengine/CLAUDE.md} those are hand-modified forks (edited
 * {@code setting_version}, {@code author} changed to {@code "Unknown"}).
 *
 * <p>{@code minimum_value}/{@code maximum_value} are sometimes Python expressions referencing
 * other settings (e.g. {@code "math.sqrt(machine_max_feedrate_x ** 2 + …)"}) rather than a plain
 * number. Those are dropped rather than evaluated — no Python evaluator is shipped for this — and
 * the count of drops is printed to stdout so a re-run can be sanity-checked against the previous
 * one.
 */
public final class CuraSchemaDistiller
{
	private static final ObjectMapper JSON = new ObjectMapper();

	private CuraSchemaDistiller()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 3)
		{
			System.err.println("Usage: CuraSchemaDistiller <fdmprinter.def.json> <fdmextruder.def.json> <output cura-settings.json>");
			System.exit(1);
		}

		Result result = distill(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]));
		System.out.println("Distilled " + result.settingCount() + " settings ("
				+ result.droppedMinimumValues() + " non-numeric minimum_value, "
				+ result.droppedMaximumValues() + " non-numeric maximum_value dropped) -> " + args[2]);
	}

	public record Result(int settingCount, int droppedMinimumValues, int droppedMaximumValues)
	{
	}

	public static Result distill(Path fdmprinterDefJson, Path fdmextruderDefJson, Path outputFile) throws IOException
	{
		Map<String, CuraSettingDefinition> definitions = new LinkedHashMap<>();
		int[] dropped = new int[2];

		collect(fdmprinterDefJson, definitions, dropped);
		// fdmextruder.def.json's own settings tree wins on key collision — it is the more specific
		// (per-extruder) definition, the same precedence CuraDefaultSettingsEditor's dual load uses.
		collect(fdmextruderDefJson, definitions, dropped);

		ObjectMapper writer = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
		Files.createDirectories(outputFile.getParent());
		writer.writeValue(outputFile.toFile(), definitions);

		return new Result(definitions.size(), dropped[0], dropped[1]);
	}

	private static void collect(Path defJsonPath, Map<String, CuraSettingDefinition> out, int[] dropped) throws IOException
	{
		JsonNode root = JSON.readTree(defJsonPath.toFile());
		JsonNode settings = root.path("settings");
		for (Map.Entry<String, JsonNode> category : settings.properties())
			walk(category.getValue().path("children"), category.getKey(), out, dropped);
	}

	private static void walk(JsonNode children, String category, Map<String, CuraSettingDefinition> out, int[] dropped)
	{
		if (children == null || children.isMissingNode())
			return;

		for (Map.Entry<String, JsonNode> entry : children.properties())
		{
			String id = entry.getKey();
			JsonNode node = entry.getValue();

			if (node.has("type"))
				out.put(id, toDefinition(id, node, category, dropped));

			walk(node.path("children"), category, out, dropped);
		}
	}

	private static CuraSettingDefinition toDefinition(String id, JsonNode node, String category, int[] dropped)
	{
		String type = node.path("type").asText(null);
		String unit = node.hasNonNull("unit") ? node.get("unit").asText() : null;
		Object defaultValue = toJavaValue(node.get("default_value"));
		String label = node.hasNonNull("label") ? node.get("label").asText() : null;
		String description = node.hasNonNull("description") ? node.get("description").asText() : null;
		boolean perExtruder = node.path("settable_per_extruder").asBoolean(false);

		Double minimumValue = numericOrNull(node.get("minimum_value"));
		if (node.hasNonNull("minimum_value") && minimumValue == null)
			dropped[0]++;

		Double maximumValue = numericOrNull(node.get("maximum_value"));
		if (node.hasNonNull("maximum_value") && maximumValue == null)
			dropped[1]++;

		Map<String, String> options = null;
		if (node.has("options"))
		{
			options = new LinkedHashMap<>();
			for (Map.Entry<String, JsonNode> option : node.get("options").properties())
				options.put(option.getKey(), option.getValue().asText());
		}

		return new CuraSettingDefinition(id, type, unit, defaultValue, label, description, category,
				perExtruder, minimumValue, maximumValue, options);
	}

	private static Double numericOrNull(JsonNode node)
	{
		if (node == null || node.isNull())
			return null;
		if (node.isNumber())
			return node.asDouble();
		if (node.isTextual())
		{
			try
			{
				return Double.parseDouble(node.asText());
			}
			catch (NumberFormatException e)
			{
				return null; // a formula expression, e.g. "2 * machine_nozzle_size" — dropped, not evaluated
			}
		}
		return null;
	}

	private static Object toJavaValue(JsonNode node)
	{
		if (node == null || node.isNull())
			return null;
		if (node.isBoolean())
			return node.asBoolean();
		if (node.isIntegralNumber())
			return node.canConvertToInt() ? (Object) node.asInt() : (Object) node.asLong(); // asInt() would silently wrap, e.g. machine_max_feedrate_x's 299792458000
		if (node.isFloatingPointNumber())
			return node.asDouble();
		if (node.isTextual())
			return node.asText();
		return node.toString(); // rare: array/object default values
	}
}
