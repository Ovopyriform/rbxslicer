package org.rbxslicer.printprofile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The distilled Cura setting schema — every setting key a {@code .rbxprintprofile} may use, with
 * its type, default, and range/options. Loaded once from the committed classpath resource
 * {@code /printprofiles/schema/cura-settings.json} (see {@link CuraSettingDefinition}).
 */
public final class CuraSettingSchema
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String SCHEMA_RESOURCE = "/printprofiles/schema/cura-settings.json";

	private static final Map<String, CuraSettingDefinition> DEFINITIONS = load();

	private CuraSettingSchema()
	{
	}

	public static Optional<CuraSettingDefinition> get(String settingId)
	{
		return Optional.ofNullable(DEFINITIONS.get(settingId));
	}

	public static boolean isKnown(String settingId)
	{
		return DEFINITIONS.containsKey(settingId);
	}

	public static Set<String> allSettingIds()
	{
		return DEFINITIONS.keySet();
	}

	public static int size()
	{
		return DEFINITIONS.size();
	}

	private static Map<String, CuraSettingDefinition> load()
	{
		ObjectMapper mapper = new ObjectMapper();
		try (InputStream in = CuraSettingSchema.class.getResourceAsStream(SCHEMA_RESOURCE))
		{
			if (in == null)
			{
				LOGGER.warn("Distilled Cura setting schema not found on classpath: {}", SCHEMA_RESOURCE);
				return Map.of();
			}
			return mapper.readValue(in, mapper.getTypeFactory()
					.constructMapType(Map.class, String.class, CuraSettingDefinition.class));
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to load distilled Cura setting schema: {}", SCHEMA_RESOURCE, e);
			return Map.of();
		}
	}
}
