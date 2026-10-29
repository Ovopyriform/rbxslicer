package org.rbxslicer.browser;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whitelist the Print settings panel and its Advanced dialog edit through. These pin what the
 * dialog relies on: the table it builds its controls from (the {@code specsJson} push) agrees with
 * the distilled Cura schema, and no bundled profile already sits outside a control's range (which
 * would make the dialog show a value its own input refuses).
 */
class PrintSettingsTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Test
	void everyOverridableSettingIsKnownToTheCuraSchema()
	{
		assertThat(PrintSettings.keys()).allSatisfy(key ->
				assertThat(CuraSettingSchema.isKnown(key)).as(key).isTrue());
	}

	@Test
	void specsJson_describesEverySetting_withTheSchemasUnitAndChoices()
	{
		ObjectNode specs = PrintSettings.specsJson(MAPPER);

		assertThat(specs.fieldNames()).toIterable().containsExactlyInAnyOrderElementsOf(PrintSettings.keys());
		for (String key : PrintSettings.keys())
		{
			JsonNode spec = specs.get(key);
			CuraSettingDefinition definition = CuraSettingSchema.get(key).orElseThrow();
			String kind = spec.get("kind").asText();

			assertThat(kind).as(key).isIn("float", "int", "bool", "enum");
			assertThat(spec.has("unit") ? spec.get("unit").asText() : null).as(key + " unit").isEqualTo(definition.unit());
			if (kind.equals("enum"))
			{
				Set<String> choices = new LinkedHashSet<>();
				spec.get("choices").forEach(c -> choices.add(c.asText()));
				assertThat(choices).as(key + " choices").isEqualTo(definition.options().keySet());
			}
			else
				assertThat(spec.has("choices")).as(key + " has no choices").isFalse();
			if (kind.equals("float") || kind.equals("int"))
			{
				assertThat(spec.get("min").asDouble()).as(key + " min").isLessThan(spec.get("max").asDouble());
				if (definition.minimumValue() != null)
					assertThat(spec.get("min").asDouble()).as(key + " min vs schema").isGreaterThanOrEqualTo(definition.minimumValue());
				if (definition.maximumValue() != null)
					assertThat(spec.get("max").asDouble()).as(key + " max vs schema").isLessThanOrEqualTo(definition.maximumValue());
			}
		}
	}

	@Test
	void everyBundledProfileValue_isAcceptedByItsOwnSpec()
	{
		PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);
		for (RbxPrintProfile profile : library.getProfiles())
		{
			RbxPrintProfile resolved = library.resolveEffective(profile.getHeadType(), profile.getId()).orElseThrow();
			for (Map.Entry<String, Object> setting : resolved.getSettings().entrySet())
			{
				if (!PrintSettings.keys().contains(setting.getKey()) || setting.getValue() == null)
					continue;
				assertThat(PrintSettings.normalise(setting.getKey(), setting.getValue()))
						.as(resolved.getHeadType() + "/" + resolved.getId() + " " + setting.getKey())
						.isNotNull();
			}
		}
	}
}
