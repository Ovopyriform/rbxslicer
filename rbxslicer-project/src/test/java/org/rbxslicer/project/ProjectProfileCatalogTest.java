package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printprofile.PrintProfileEntry;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.PrintProfileOrigin;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.data.ProfileRef;

class ProjectProfileCatalogTest {

	private static final String HEAD = "RBX01-SM";

	private PrintProfileLibraryManager library;
	private IProject project;

	@BeforeEach
	void setUp() {
		library = new PrintProfileLibraryManager(null); // bundled defaults only
		project = mock(IProject.class);
		when(project.getProfiles()).thenReturn(List.of());
	}

	@Test
	void forHead_excludesBaseProfile() {
		List<PrintProfileEntry> entries = ProjectProfileCatalog.forHead(library, project, HEAD);

		assertThat(entries).noneMatch(e -> e.getProfile().isBaseProfile());
	}

	@Test
	void forHead_includesBundledQualitiesAsDefault() {
		List<PrintProfileEntry> entries = ProjectProfileCatalog.forHead(library, project, HEAD);

		assertThat(entries)
				.filteredOn(e -> "draft".equals(e.getProfile().getId()))
				.singleElement()
				.satisfies(e -> assertThat(e.getOrigin()).isEqualTo(PrintProfileOrigin.DEFAULT));
	}

	@Test
	void forHead_includesProjectProfilesAsProjectOrigin() {
		RbxPrintProfile projectProfile = new RbxPrintProfile("P7F3A9C21D4E8B6", "My tweaks", HEAD,
				java.util.Map.of("layer_height", 0.15), List.of(), java.util.Map.of());
		when(project.getProfiles()).thenReturn(List.of(projectProfile));

		List<PrintProfileEntry> entries = ProjectProfileCatalog.forHead(library, project, HEAD);

		assertThat(entries)
				.filteredOn(e -> "P7F3A9C21D4E8B6".equals(e.getProfile().getId()))
				.singleElement()
				.satisfies(e -> assertThat(e.getOrigin()).isEqualTo(PrintProfileOrigin.PROJECT));
	}

	@Test
	void forHead_excludesProjectProfilesForADifferentHeadType() {
		RbxPrintProfile otherHead = new RbxPrintProfile("P0000000000000", "Other head", "RBX01-DM",
				java.util.Map.of(), List.of(), java.util.Map.of());
		when(project.getProfiles()).thenReturn(List.of(otherHead));

		List<PrintProfileEntry> entries = ProjectProfileCatalog.forHead(library, project, HEAD);

		assertThat(entries).noneMatch(e -> "P0000000000000".equals(e.getProfile().getId()));
	}

	@Test
	void resolveSelected_baseRefReturnsBaseUnchanged() {
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				library, project, new ProfileRef(HEAD, RbxPrintProfile.BASE_PROFILE_ID));

		assertThat(resolved).isPresent();
		assertThat(resolved.get().getId()).isEqualTo(RbxPrintProfile.BASE_PROFILE_ID);
	}

	@Test
	void resolveSelected_libraryQualityFallsBackToLibraryResolveEffective() {
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				library, project, new ProfileRef(HEAD, "fine"));

		assertThat(resolved).isPresent();
		assertThat(resolved.get().getId()).isEqualTo("fine");
		// resolved against base — carries the full setting set, not just fine's sparse delta
		assertThat(resolved.get().getSettings()).containsKey("layer_height");
	}

	@Test
	void resolveSelected_projectDeltaResolvesAgainstBase() {
		RbxPrintProfile projectDelta = new RbxPrintProfile("P7F3A9C21D4E8B6", "My tweaks", HEAD,
				java.util.Map.of("layer_height", 0.15), List.of(), java.util.Map.of());
		when(project.getProfiles()).thenReturn(List.of(projectDelta));

		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				library, project, new ProfileRef(HEAD, "P7F3A9C21D4E8B6"));

		assertThat(resolved).isPresent();
		assertThat(resolved.get().getSettings()).containsEntry("layer_height", 0.15);
		// still carries the base's other settings — this is a merge, not a bare substitution
		assertThat(resolved.get().getSettings()).containsKey("wall_line_count");
	}

	@Test
	void resolveSelected_unknownIdResolvesEmpty() {
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				library, project, new ProfileRef(HEAD, "not-a-real-id"));

		assertThat(resolved).isEmpty();
	}

	@Test
	void resolveSelected_unknownHeadTypeResolvesEmpty() {
		Optional<RbxPrintProfile> resolved = ProjectProfileCatalog.resolveSelected(
				library, project, new ProfileRef("NOT-A-HEAD", "draft"));

		assertThat(resolved).isEmpty();
	}

	@Test
	void resolveSelected_nullRefResolvesEmpty() {
		assertThat(ProjectProfileCatalog.resolveSelected(library, project, null)).isEmpty();
	}

	@Test
	void resolveSelected_appliesSettingOverridesOverTheSelectedProfile() {
		when(project.getSettingOverrides()).thenReturn(Map.of("layer_height", 0.15, "support_enable", true));

		RbxPrintProfile resolved = ProjectProfileCatalog.resolveSelected(library, project, new ProfileRef(HEAD, "fine")).orElseThrow();

		assertThat(resolved.getId()).isEqualTo("fine");
		assertThat(resolved.getSettings()).containsEntry("layer_height", 0.15).containsEntry("support_enable", true);
		// untouched settings still come from fine's own merge, not the overrides
		assertThat(resolved.getSettings()).containsKey("wall_line_count");
	}

	@Test
	void resolveSelectedIgnoringOverrides_isTheValueAnOverrideRevertsTo() {
		RbxPrintProfile fine = ProjectProfileCatalog.resolveSelected(library, project, new ProfileRef(HEAD, "fine")).orElseThrow();
		when(project.getSettingOverrides()).thenReturn(Map.of("layer_height", 0.15));

		RbxPrintProfile ignoring = ProjectProfileCatalog.resolveSelectedIgnoringOverrides(library, project, new ProfileRef(HEAD, "fine")).orElseThrow();

		assertThat(ignoring.getSettings()).isEqualTo(fine.getSettings());
	}

	@Test
	void resolveSelected_withNoOverridesReturnsTheSameValuesAsBefore() {
		RbxPrintProfile withCall = ProjectProfileCatalog.resolveSelected(library, project, new ProfileRef(HEAD, "draft")).orElseThrow();
		RbxPrintProfile ignoring = ProjectProfileCatalog.resolveSelectedIgnoringOverrides(library, project, new ProfileRef(HEAD, "draft")).orElseThrow();

		assertThat(withCall).isEqualTo(ignoring);
	}
}
