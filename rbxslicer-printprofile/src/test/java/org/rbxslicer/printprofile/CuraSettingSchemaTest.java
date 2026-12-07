package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Confirms every setting key any bundled profile actually uses resolves in the distilled schema
 * — the check that would have caught all 30 legacy keys the Cura 5 {@code slicermapping.dat}
 * had quietly stopped reading (see the migration plan's investigation notes).
 */
class CuraSettingSchemaTest
{
	@Test
	void loadsTheBundledSchema()
	{
		assertThat(CuraSettingSchema.size()).isGreaterThan(500);
	}

	@Test
	void knowsWellKnownCuraSettingIds()
	{
		assertThat(CuraSettingSchema.isKnown("wall_line_count")).isTrue();
		assertThat(CuraSettingSchema.isKnown("layer_height")).isTrue();
		assertThat(CuraSettingSchema.isKnown("adhesion_type")).isTrue();

		assertThat(CuraSettingSchema.get("wall_line_count")).isPresent();
		assertThat(CuraSettingSchema.get("wall_line_count").get().type()).isEqualTo("int");
	}

	@Test
	void unknownSettingIsAbsent()
	{
		assertThat(CuraSettingSchema.isKnown("not_a_real_cura_setting")).isFalse();
		assertThat(CuraSettingSchema.get("not_a_real_cura_setting")).isEmpty();
	}

	@Test
	void everyBundledProfileSettingKeyIsKnownToTheSchema() throws IOException
	{
		Set<String> unknownKeys = new HashSet<>();

		for (String relativePath : bundledProfileRelativePaths())
		{
			RbxPrintProfile profile;
			try (var in = CuraSettingSchemaTest.class.getResourceAsStream("/printprofiles/" + relativePath))
			{
				profile = RbxPrintProfileCodec.read(in);
			}

			for (String key : profile.getSettings().keySet())
				if (!CuraSettingSchema.isKnown(key))
					unknownKeys.add(relativePath + ":" + key);

			for (var extruder : profile.getExtruderSettings())
				for (String key : extruder.keySet())
					if (!CuraSettingSchema.isKnown(key))
						unknownKeys.add(relativePath + ":" + key);
		}

		assertThat(unknownKeys).isEmpty();
	}

	private static List<String> bundledProfileRelativePaths() throws IOException
	{
		Path resourcesDir = Path.of("src/main/resources/printprofiles");
		try (Stream<Path> files = Files.walk(resourcesDir))
		{
			return files.filter(p -> p.toString().endsWith(".rbxprintprofile"))
					.map(p -> resourcesDir.relativize(p).toString().replace(java.io.File.separatorChar, '/'))
					.toList();
		}
	}
}
