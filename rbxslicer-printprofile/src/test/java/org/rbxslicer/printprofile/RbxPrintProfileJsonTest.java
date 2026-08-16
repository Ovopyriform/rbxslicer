package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class RbxPrintProfileJsonTest
{
	private static RbxPrintProfile sample()
	{
		return new RbxPrintProfile("base", "RBX01-SM Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "z_seam_type", "sharpest_corner", "cool_fan_enabled", true),
				List.of(Map.of("wall_line_width", 0.35), Map.of("wall_line_width", 0.35)),
				Map.of("ejectionVolume", List.of(0.8, 0.8), "firstLayerNozzle", 0));
	}

	@Test
	void roundTripsThroughJson() throws Exception
	{
		RbxPrintProfile original = sample();
		String json = RbxPrintProfileCodec.toJson(original);
		RbxPrintProfile roundTripped = RbxPrintProfileCodec.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

		assertThat(roundTripped.getId()).isEqualTo(original.getId());
		assertThat(roundTripped.getName()).isEqualTo(original.getName());
		assertThat(roundTripped.getHeadType()).isEqualTo(original.getHeadType());
		assertThat(roundTripped.getSettings()).isEqualTo(original.getSettings());
		assertThat(roundTripped.getExtruderSettings()).isEqualTo(original.getExtruderSettings());
		assertThat(roundTripped.getRoboxSettings()).isEqualTo(original.getRoboxSettings());
	}

	@Test
	void jsonFieldNamesMatchExpectedContract() throws Exception
	{
		String json = RbxPrintProfileCodec.toJson(sample());

		assertThat(json).contains("\"id\"");
		assertThat(json).contains("\"name\"");
		assertThat(json).contains("\"headType\"");
		assertThat(json).contains("\"settings\"");
		assertThat(json).contains("\"extruderSettings\"");
		assertThat(json).contains("\"roboxSettings\"");
		assertThat(json).doesNotContain("\"baseProfile\""); // isBaseProfile() must stay @JsonIgnore
	}

	@Test
	void explicitNullSettingValueSurvivesTheRoundTrip() throws Exception
	{
		RbxPrintProfile delta = new RbxPrintProfile("draft", "Draft", "RBX01-SM",
				mapWithNullValue("brim_line_count"), List.of(), Map.of());

		String json = RbxPrintProfileCodec.toJson(delta);
		RbxPrintProfile roundTripped = RbxPrintProfileCodec.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));

		assertThat(roundTripped.getSettings()).containsKey("brim_line_count");
		assertThat(roundTripped.getSettings().get("brim_line_count")).isNull();
	}

	private static Map<String, Object> mapWithNullValue(String key)
	{
		Map<String, Object> map = new java.util.HashMap<>();
		map.put(key, null);
		return map;
	}

	@Test
	void writeOutputStreamRoundTripsIdenticallyToWritePath() throws Exception
	{
		// Guards RbxPrintProfileCodec.write(RbxPrintProfile, OutputStream): the Path overload calls
		// path.toFile(), which throws on a zipfs Path (e.g. writing into a .rbxproj archive) — the
		// OutputStream overload is the one usable there.
		RbxPrintProfile original = sample();
		ByteArrayOutputStream out = new ByteArrayOutputStream();

		RbxPrintProfileCodec.write(original, out);
		RbxPrintProfile roundTripped = RbxPrintProfileCodec.read(new ByteArrayInputStream(out.toByteArray()));

		assertThat(roundTripped).isEqualTo(original);
	}
}
