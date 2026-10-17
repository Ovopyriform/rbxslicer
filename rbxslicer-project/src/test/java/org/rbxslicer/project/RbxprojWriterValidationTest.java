package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;

/**
 * Covers {@link RbxprojWriter#write}'s validation path — element I: a project profile that would
 * fail slicing (a required key removed by an explicit {@code null}) must be rejected on save, not
 * discovered as an {@code IllegalStateException} at slice time. Uses a real
 * {@link PrintProfileLibraryManager} (bundled defaults only) since validation needs a real base
 * profile to resolve against.
 */
class RbxprojWriterValidationTest {

	private static final String HEAD = "RBX01-SM";

	@TempDir
	Path tempDir;

	private PrintProfileLibraryManager library;
	private RbxprojWriter validatingWriter;
	private IProject project;

	@BeforeEach
	void setUp() {
		library = new PrintProfileLibraryManager(null);
		validatingWriter = new RbxprojWriter(library);

		project = mock(IProject.class);
		when(project.getProjectName()).thenReturn("ValidationTest");
		when(project.getTopLevelModels()).thenReturn(List.of());
		when(project.getPrinterModelId()).thenReturn("RBX01");
		when(project.getRecommendedMaterials()).thenReturn(List.of());
	}

	@Test
	void write_rejectsProjectProfileMissingARequiredKey() {
		Map<String, Object> settings = new HashMap<>();
		settings.put("layer_height", null); // removes a key the RBX01-SM base supplies
		RbxPrintProfile invalid = new RbxPrintProfile("P0000000000000", "Broken", HEAD, settings, List.of(), Map.of());
		when(project.getProfiles()).thenReturn(List.of(invalid));

		assertThatThrownBy(() -> validatingWriter.write(project, tempDir.resolve("invalid.rbxproj")))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("layer_height");
	}

	@Test
	void write_acceptsValidProjectProfile() throws IOException {
		RbxPrintProfile valid = new RbxPrintProfile("P0000000000001", "Fine tweak", HEAD,
				Map.of("layer_height", 0.1), List.of(), Map.of());
		when(project.getProfiles()).thenReturn(List.of(valid));

		validatingWriter.write(project, tempDir.resolve("valid.rbxproj"));

		assertThat(tempDir.resolve("valid.rbxproj")).exists();
	}

	@Test
	void write_skipsValidationWhenNoLibraryProvided() throws IOException {
		RbxprojWriter unvalidatingWriter = new RbxprojWriter();
		Map<String, Object> settings = new HashMap<>();
		settings.put("layer_height", null);
		RbxPrintProfile invalid = new RbxPrintProfile("P0000000000000", "Broken", HEAD, settings, List.of(), Map.of());
		when(project.getProfiles()).thenReturn(List.of(invalid));

		// No PrintProfileLibraryManager means no base to resolve against — write must not fail here;
		// see RbxprojWriter's class javadoc on the no-arg constructor.
		unvalidatingWriter.write(project, tempDir.resolve("unvalidated.rbxproj"));

		assertThat(tempDir.resolve("unvalidated.rbxproj")).exists();
	}

	@Test
	void write_skipsValidationForUnknownHeadType() throws IOException {
		RbxPrintProfile unknownHead = new RbxPrintProfile("P0000000000002", "Mystery head", "NOT-A-HEAD",
				Map.of(), List.of(), Map.of());
		when(project.getProfiles()).thenReturn(List.of(unknownHead));

		// No base profile exists for "NOT-A-HEAD" — nothing to resolve against, so validation is
		// skipped for this profile rather than treated as a failure.
		validatingWriter.write(project, tempDir.resolve("unknown-head.rbxproj"));

		assertThat(tempDir.resolve("unknown-head.rbxproj")).exists();
	}

	@Test
	void write_rejectsSettingOverridesThatRemoveARequiredKey() {
		Map<String, Object> overrides = new HashMap<>();
		overrides.put("layer_height", null);
		when(project.getProfiles()).thenReturn(List.of());
		when(project.getSelectedProfile()).thenReturn(new org.rbxslicer.project.data.ProfileRef(HEAD, "normal"));
		when(project.getSettingOverrides()).thenReturn(overrides);

		assertThatThrownBy(() -> validatingWriter.write(project, tempDir.resolve("bad-overrides.rbxproj")))
				.isInstanceOf(IOException.class)
				.hasMessageContaining("Setting overrides")
				.hasMessageContaining("layer_height");
	}

	@Test
	void write_acceptsValidSettingOverrides() throws IOException {
		when(project.getProfiles()).thenReturn(List.of());
		when(project.getSelectedProfile()).thenReturn(new org.rbxslicer.project.data.ProfileRef(HEAD, "normal"));
		when(project.getSettingOverrides()).thenReturn(Map.of("layer_height", 0.12, "infill_sparse_density", 45));

		validatingWriter.write(project, tempDir.resolve("good-overrides.rbxproj"));

		assertThat(tempDir.resolve("good-overrides.rbxproj")).exists();
	}
}
