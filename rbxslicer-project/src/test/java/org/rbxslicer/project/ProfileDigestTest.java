package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printprofile.RbxPrintProfile;

class ProfileDigestTest {

	private static RbxPrintProfile profile(String id, Map<String, Object> settings) {
		return new RbxPrintProfile(id, id, "RBX01-SM", settings, List.of(), Map.of("firstLayerNozzle", 0));
	}

	@Test
	void sameContentGivesTheSameDigest() {
		assertThat(ProfileDigest.of(profile("a", Map.of("layer_height", 0.2))))
				.isEqualTo(ProfileDigest.of(profile("a", Map.of("layer_height", 0.2))));
	}

	@Test
	void aChangedSettingChangesTheDigest() {
		assertThat(ProfileDigest.of(profile("a", Map.of("layer_height", 0.2))))
				.isNotEqualTo(ProfileDigest.of(profile("a", Map.of("layer_height", 0.1))));
	}

	@Test
	void insertionOrderDoesNotChangeTheDigest() {
		Map<String, Object> forward = new LinkedHashMap<>();
		forward.put("layer_height", 0.2);
		forward.put("wall_line_count", 3);
		Map<String, Object> backward = new LinkedHashMap<>();
		backward.put("wall_line_count", 3);
		backward.put("layer_height", 0.2);

		assertThat(ProfileDigest.of(profile("a", forward))).isEqualTo(ProfileDigest.of(profile("a", backward)));
	}

	@Test
	void idAndNameDoNotChangeTheDigest() {
		assertThat(ProfileDigest.of(profile("a", Map.of("layer_height", 0.2))))
				.isEqualTo(ProfileDigest.of(profile("b", Map.of("layer_height", 0.2))));
	}

	@Test
	void changedRoboxSettingsChangeTheDigest() {
		RbxPrintProfile other = new RbxPrintProfile("a", "a", "RBX01-SM", Map.of("layer_height", 0.2), List.of(), Map.of("firstLayerNozzle", 1));

		assertThat(ProfileDigest.of(profile("a", Map.of("layer_height", 0.2)))).isNotEqualTo(ProfileDigest.of(other));
	}
}
