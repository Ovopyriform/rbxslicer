package org.rbxslicer.printprofile;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One setting's distilled schema entry — type, default, range/options, and where it comes from
 * in Cura's own settings tree. Produced once by
 * {@code org.rbxslicer.printprofile.migrate.CuraSchemaDistiller} from {@code fdmprinter.def.json}
 * / {@code fdmextruder.def.json} and committed as {@code /printprofiles/schema/cura-settings.json};
 * this class only reads that committed resource, it never talks to Cura's definitions directly.
 *
 * <p>{@code unit}, {@code minimumValue}, {@code maximumValue} and {@code options} are {@code null}
 * when Cura declares none — no third {@code rbxslicer-*} module models optional JSON fields with
 * {@code java.util.Optional} (that convention belongs to the legacy app's
 * {@code PrintProfileSetting}, which needed Jackson's jdk8 module for it); plain nullability
 * matches {@code RbxPrintHead}/{@code RbxMaterial} instead.
 *
 * @param id           the Cura setting key, e.g. {@code "wall_line_width_0"}
 * @param type         Cura's {@code type} value verbatim: {@code float}, {@code int}, {@code
 *                     bool}, {@code enum}, {@code str}, {@code extruder}, {@code
 *                     optional_extruder}, {@code [int]}, {@code polygon}, {@code polygons}
 * @param unit         display unit, e.g. {@code "mm"}, or {@code null}
 * @param defaultValue Cura's {@code default_value}, JSON-native typed
 * @param label        human-readable label, English (Cura ships no i18n for these)
 * @param description  tooltip text
 * @param category     the top-level {@code fdmprinter.def.json} section this setting is declared under
 * @param perExtruder  Cura's {@code settable_per_extruder} — whether this key may appear per-extruder
 * @param minimumValue numeric {@code minimum_value}, or {@code null} if Cura declares none or
 *                     expresses it as a formula referencing other settings (those are dropped, not
 *                     evaluated — see {@code CuraSchemaDistiller})
 * @param maximumValue numeric {@code maximum_value}, or {@code null} for the same reason
 * @param options      for {@code type == "enum"}, the option id -> display label map, else {@code null}
 */
public record CuraSettingDefinition(
		@JsonProperty("id") String id,
		@JsonProperty("type") String type,
		@JsonProperty("unit") String unit,
		@JsonProperty("defaultValue") Object defaultValue,
		@JsonProperty("label") String label,
		@JsonProperty("description") String description,
		@JsonProperty("category") String category,
		@JsonProperty("perExtruder") boolean perExtruder,
		@JsonProperty("minimumValue") Double minimumValue,
		@JsonProperty("maximumValue") Double maximumValue,
		@JsonProperty("options") Map<String, String> options)
{
	@JsonCreator
	public CuraSettingDefinition
	{
	}
}
