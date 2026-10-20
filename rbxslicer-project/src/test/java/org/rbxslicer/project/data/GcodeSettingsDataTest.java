package org.rbxslicer.project.data;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

class GcodeSettingsDataTest {

	private final ObjectMapper mapper = new ObjectMapper()
			.configure(SerializationFeature.INDENT_OUTPUT, true);

	private static GcodeSettingsData sample() {
		return new GcodeSettingsData(1, "2026-08-16T09:14:00Z", "RBX01", "RBX01-DM", "P7F3A9C21D4E8B6",
				"sha256:profile", "sha256:4a1f", Arrays.asList(
						new GcodeMaterialRecord("RBX-PLA-NT001", "PLA Natural", "Robox", MaterialType.PLA, "F0F0F0", "sha256:material"),
						null),
				true, new EngineInfo("5.13.0", "a3f9c21"));
	}

	@Test
	void roundTrip_preservesAllFields() throws Exception {
		GcodeSettingsData original = sample();
		String json = mapper.writeValueAsString(original);
		GcodeSettingsData restored = mapper.readValue(json, GcodeSettingsData.class);

		assertThat(restored).isEqualTo(original);
	}

	@Test
	void serialise_includesExpectedTopLevelKeys() throws Exception {
		String json = mapper.writeValueAsString(sample());

		assertThat(json).contains("printerModelId");
		assertThat(json).contains("headTypeCode");
		assertThat(json).contains("profileId");
		assertThat(json).contains("geometryHash");
		assertThat(json).contains("materials");
		assertThat(json).contains("safetyFeaturesRequired");
		assertThat(json).contains("engine");
	}

	@Test
	void isStaleAgainst_falseWhenOnlyTimestampDiffers() {
		GcodeSettingsData original = sample();
		GcodeSettingsData sameInputsLaterTimestamp = new GcodeSettingsData(original.version(), "2026-08-17T00:00:00Z",
				original.printerModelId(), original.headTypeCode(), original.profileId(), original.profileDigest(), original.geometryHash(),
				original.materials(), original.safetyFeaturesRequired(), original.engine());

		assertThat(original.isStaleAgainst(sameInputsLaterTimestamp)).isFalse();
	}

	@Test
	void isStaleAgainst_trueWhenGeometryHashDiffers() {
		GcodeSettingsData original = sample();
		GcodeSettingsData movedModel = new GcodeSettingsData(original.version(), original.slicedAt(),
				original.printerModelId(), original.headTypeCode(), original.profileId(), original.profileDigest(), "sha256:different",
				original.materials(), original.safetyFeaturesRequired(), original.engine());

		assertThat(original.isStaleAgainst(movedModel)).isTrue();
	}

	@Test
	void isStaleAgainst_trueWhenMaterialSettingsDigestDiffers_evenIfMaterialIdIsTheSame() {
		GcodeSettingsData original = sample();
		GcodeSettingsData editedMaterial = new GcodeSettingsData(original.version(), original.slicedAt(),
				original.printerModelId(), original.headTypeCode(), original.profileId(), original.profileDigest(), original.geometryHash(),
				Arrays.asList(new GcodeMaterialRecord("RBX-PLA-NT001", "PLA Natural", "Robox", MaterialType.PLA, "F0F0F0", "sha256:edited"), null),
				original.safetyFeaturesRequired(), original.engine());

		assertThat(original.isStaleAgainst(editedMaterial)).isTrue();
	}

	@Test
	void isStaleAgainst_trueWhenProfileIdDiffers() {
		GcodeSettingsData original = sample();
		GcodeSettingsData switchedProfile = new GcodeSettingsData(original.version(), original.slicedAt(),
				original.printerModelId(), original.headTypeCode(), "P0000000000000", original.profileDigest(), original.geometryHash(),
				original.materials(), original.safetyFeaturesRequired(), original.engine());

		assertThat(original.isStaleAgainst(switchedProfile)).isTrue();
	}

	@Test
	void isStaleAgainst_trueWhenProfileDigestDiffers_evenIfProfileIdIsTheSame() {
		GcodeSettingsData original = sample();
		GcodeSettingsData editedProfile = new GcodeSettingsData(original.version(), original.slicedAt(),
				original.printerModelId(), original.headTypeCode(), original.profileId(), "sha256:edited",
				original.geometryHash(), original.materials(), original.safetyFeaturesRequired(), original.engine());

		assertThat(original.isStaleAgainst(editedProfile)).isTrue();
	}

	@Test
	void isStaleAgainst_trueForACacheWrittenBeforeTheDigestExisted() throws Exception {
		GcodeSettingsData current = sample();
		String legacyJson = mapper.writeValueAsString(current).replaceAll("\"profileDigest\"\\s*:\\s*\"[^\"]*\",?", "");
		GcodeSettingsData legacy = mapper.readValue(legacyJson, GcodeSettingsData.class);

		assertThat(legacy.profileDigest()).isNull();
		assertThat(legacy.isStaleAgainst(current)).isTrue();
	}
}
