package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;

import org.junit.jupiter.api.Test;

class RbxProjFileTest {

	@Test
	void constants_haveExpectedValues() {
		assertThat(RbxprojFile.EXTENSION).isEqualTo(".rbxproj");
		assertThat(RbxprojFile.EXTENSION_WITHOUT_DOT).isEqualTo("rbxproj");
		assertThat(RbxprojFile.MODELS_DIR).isEqualTo("models/");
		assertThat(RbxprojFile.MODELS_MANIFEST_ENTRY).isEqualTo("models/manifest.json");
		assertThat(RbxprojFile.PROFILES_DIR).isEqualTo("profiles/");
		assertThat(RbxprojFile.PROFILE_EXTENSION).isEqualTo(".rbxprintprofile");
		assertThat(RbxprojFile.GCODE_ENTRY).isEqualTo("gcode/output.gcode");
		assertThat(RbxprojFile.GCODE_SETTINGS_ENTRY).isEqualTo("gcode/settings.json");
		assertThat(RbxprojFile.GCODE_PROFILE_ENTRY).isEqualTo("gcode/profile.rbxprintprofile");
		assertThat(RbxprojFile.CURRENT_VERSION).isEqualTo(2);
		assertThat(RbxprojFile.MINIMUM_SUPPORTED_VERSION).isEqualTo(2);
		assertThat(RbxprojFile.GCODE_SETTINGS_VERSION).isEqualTo(1);
	}

	@Test
	void profileEntry_returnsExpectedPath() {
		assertThat(RbxprojFile.profileEntry("P7F3A9C21D4E8B6"))
				.isEqualTo("profiles/P7F3A9C21D4E8B6.rbxprintprofile");
	}

	@Test
	void profileEntry_rejectsPathSeparator() {
		assertThatThrownBy(() -> RbxprojFile.profileEntry("../escape"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void profileEntry_rejectsNullId() {
		assertThatThrownBy(() -> RbxprojFile.profileEntry(null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void requireSupportedVersion_acceptsCurrentVersion() {
		assertThatCode(() -> RbxprojFile.requireSupportedVersion(RbxprojFile.CURRENT_VERSION))
				.doesNotThrowAnyException();
	}

	@Test
	void requireSupportedVersion_rejectsNewerThanCurrent() {
		assertThatThrownBy(() -> RbxprojFile.requireSupportedVersion(RbxprojFile.CURRENT_VERSION + 1))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("newer");
	}

	@Test
	void requireSupportedVersion_rejectsOlderThanMinimum() {
		assertThatThrownBy(() -> RbxprojFile.requireSupportedVersion(RbxprojFile.MINIMUM_SUPPORTED_VERSION - 1))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("Unsupported");
	}

	@Test
	void requireSupportedVersion_rejectsMissingVersion() {
		// A missing "version" field deserializes an int constructor param to 0 (Jackson's primitive
		// default), which must fail the same way an explicitly-too-old version would.
		assertThatThrownBy(() -> RbxprojFile.requireSupportedVersion(0))
				.isInstanceOf(IOException.class);
	}
}
