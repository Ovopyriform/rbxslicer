package org.rbxslicer.printprofile.migrate;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.printprofile.CuraSettingDefinition;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Exercises {@link CuraSchemaDistiller} against small synthetic definition files, not the real
 * multi-hundred-KB {@code fdmprinter.def.json} (that is what the bundled, committed {@code
 * cura-settings.json} resource — see {@code CuraSettingSchemaTest} — is for). */
class CuraSchemaDistillerTest
{
	private static final String FDM_PRINTER_JSON = """
			{
			  "settings": {
			    "shell": {
			      "children": {
			        "wall_line_count": {
			          "type": "int",
			          "label": "Wall Line Count",
			          "description": "The number of walls.",
			          "default_value": 2,
			          "minimum_value": "0",
			          "maximum_value": "999999",
			          "settable_per_extruder": false
			        },
			        "z_seam_type": {
			          "type": "enum",
			          "label": "Z Seam Alignment",
			          "description": "Where the seam goes.",
			          "default_value": "sharpest_corner",
			          "options": { "shortest": "Shortest", "sharpest_corner": "Sharpest Corner" }
			        }
			      }
			    },
			    "speed": {
			      "children": {
			        "speed_print": {
			          "type": "float",
			          "unit": "mm/s",
			          "label": "Print Speed",
			          "description": "How fast.",
			          "default_value": 60,
			          "maximum_value": "math.sqrt(machine_max_feedrate_x ** 2 + machine_max_feedrate_y ** 2)",
			          "settable_per_extruder": true
			        }
			      }
			    }
			  }
			}
			""";

	private static final String FDM_EXTRUDER_JSON = """
			{
			  "settings": {
			    "machine_settings": {
			      "children": {
			        "material_diameter": {
			          "type": "float",
			          "unit": "mm",
			          "label": "Diameter",
			          "description": "Filament diameter.",
			          "default_value": 2.85
			        }
			      }
			    }
			  }
			}
			""";

	@Test
	void distillsFlatSettingDefinitionsFromNestedCategoryTree(@TempDir Path dir) throws IOException
	{
		Path printerDef = dir.resolve("fdmprinter.def.json");
		Path extruderDef = dir.resolve("fdmextruder.def.json");
		Path output = dir.resolve("cura-settings.json");
		Files.writeString(printerDef, FDM_PRINTER_JSON);
		Files.writeString(extruderDef, FDM_EXTRUDER_JSON);

		CuraSchemaDistiller.Result result = CuraSchemaDistiller.distill(printerDef, extruderDef, output);

		assertThat(result.settingCount()).isEqualTo(4);
		assertThat(result.droppedMaximumValues()).isEqualTo(1); // speed_print's formula maximum_value

		Map<String, CuraSettingDefinition> definitions = new ObjectMapper().readValue(output.toFile(),
				new ObjectMapper().getTypeFactory().constructMapType(Map.class, String.class, CuraSettingDefinition.class));

		CuraSettingDefinition wallLineCount = definitions.get("wall_line_count");
		assertThat(wallLineCount.type()).isEqualTo("int");
		assertThat(wallLineCount.defaultValue()).isEqualTo(2);
		assertThat(wallLineCount.category()).isEqualTo("shell");
		assertThat(wallLineCount.minimumValue()).isEqualTo(0.0);

		CuraSettingDefinition speedPrint = definitions.get("speed_print");
		assertThat(speedPrint.maximumValue()).isNull(); // formula, dropped rather than evaluated
		assertThat(speedPrint.perExtruder()).isTrue();

		CuraSettingDefinition zSeamType = definitions.get("z_seam_type");
		assertThat(zSeamType.options()).containsEntry("sharpest_corner", "Sharpest Corner");

		assertThat(definitions.get("material_diameter").defaultValue()).isEqualTo(2.85);
	}

	/** Cura uses "effectively unlimited" defaults like 299792458000 — beyond 32 bits. Truncating
	 * them wrapped to a negative max feedrate that CuraEngine's connect mode then read verbatim. */
	@Test
	void integerDefaultsBeyond32BitsAreKeptNotWrapped(@TempDir Path dir) throws IOException
	{
		Path printerDef = dir.resolve("fdmprinter.def.json");
		Path extruderDef = dir.resolve("fdmextruder.def.json");
		Path output = dir.resolve("cura-settings.json");
		Files.writeString(printerDef, """
				{ "settings": { "machine_settings": { "children": {
				  "machine_max_feedrate_x": { "type": "float", "unit": "mm/s", "default_value": 299792458000 },
				  "gantry_height": { "type": "float", "default_value": 99999999999 },
				  "wall_line_count": { "type": "int", "default_value": 2 }
				} } } }
				""");
		Files.writeString(extruderDef, "{ \"settings\": {} }");

		CuraSchemaDistiller.distill(printerDef, extruderDef, output);

		Map<String, CuraSettingDefinition> definitions = new ObjectMapper().readValue(output.toFile(),
				new ObjectMapper().getTypeFactory().constructMapType(Map.class, String.class, CuraSettingDefinition.class));
		assertThat(((Number) definitions.get("machine_max_feedrate_x").defaultValue()).longValue()).isEqualTo(299792458000L);
		assertThat(((Number) definitions.get("gantry_height").defaultValue()).longValue()).isEqualTo(99999999999L);
		assertThat(definitions.get("wall_line_count").defaultValue()).isEqualTo(2);
	}
}
