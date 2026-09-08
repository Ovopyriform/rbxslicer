package org.rbxslicer.browser;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static RbxModel baseModel()
	{
		return new RbxModel("SAMPLE-001", "widget.stl", "Widget", "A test widget",
			List.of("Sample"), "stl", 1024L, "2024-01-01T00:00:00Z", null, null);
	}

	/** A real bundled library — no store/favourites persistence, so this never touches
	 *  {@code Preferences}. Cheapest way to get a genuine {@link ModelLibrary} handle from this
	 *  package: {@link ModelLibrary}'s own factory methods are package-private to
	 *  {@code org.rbxslicer.model}. */
	private static ModelLibrary bundledLibrary()
	{
		return new ModelLibraryManager(null, null).getBundledLibrary();
	}

	// ── applyPatch ──────────────────────────────────────────────────────────

	@Test
	void applyPatchPreservesEverythingPatchOmits()
	{
		RbxModel base = baseModel();
		ObjectNode patch = MAPPER.createObjectNode().put("displayName", "New name");

		RbxModel merged = ModelJson.applyPatch(base, patch);

		assertThat(merged.getId()).isEqualTo(base.getId());
		assertThat(merged.getOriginalFileName()).isEqualTo(base.getOriginalFileName());
		assertThat(merged.getFormat()).isEqualTo(base.getFormat());
		assertThat(merged.getFileSizeBytes()).isEqualTo(base.getFileSizeBytes());
		assertThat(merged.getDateAdded()).isEqualTo(base.getDateAdded());
		assertThat(merged.getCategories()).isEqualTo(base.getCategories());
		assertThat(merged.getDisplayName()).isEqualTo("New name");
		assertThat(merged.getDescription()).isEqualTo(base.getDescription());
	}

	@Test
	void applyPatchAppliesBothEditableKeys()
	{
		RbxModel base = baseModel();
		ObjectNode patch = MAPPER.createObjectNode()
			.put("displayName", "Renamed widget")
			.put("description", "Updated description");

		RbxModel merged = ModelJson.applyPatch(base, patch);

		assertThat(merged.getDisplayName()).isEqualTo("Renamed widget");
		assertThat(merged.getDescription()).isEqualTo("Updated description");
	}

	@Test
	void applyPatchWithEmptyPatchReturnsEquivalentModel()
	{
		RbxModel base = baseModel();
		RbxModel merged = ModelJson.applyPatch(base, MAPPER.createObjectNode());

		assertThat(merged.getDisplayName()).isEqualTo(base.getDisplayName());
		assertThat(merged.getDescription()).isEqualTo(base.getDescription());
	}

	@Test
	void applyPatchNeverTouchesCategoriesEvenIfPatchCarriesThem()
	{
		// The bridge contract's ModelPatch has no categories key at all, but a stray one in the
		// wire payload must not leak through — categories are always Java's own current value.
		RbxModel base = baseModel();
		ObjectNode patch = MAPPER.createObjectNode();
		patch.putArray("categories").add("Hacked");

		RbxModel merged = ModelJson.applyPatch(base, patch);

		assertThat(merged.getCategories()).isEqualTo(base.getCategories());
	}

	// ── validate ────────────────────────────────────────────────────────────

	@Test
	void validateRejectsBlankDisplayName()
	{
		RbxModel blank = baseModel().copy("   ", "desc", List.of());
		assertThatThrownBy(() -> ModelJson.validate(blank))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessage("Name must not be empty");
	}

	@Test
	void validateRejectsNullDisplayName()
	{
		RbxModel blank = baseModel().copy(null, "desc", List.of());
		assertThatThrownBy(() -> ModelJson.validate(blank))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void validateAcceptsAWellFormedModel()
	{
		ModelJson.validate(baseModel()); // no exception
	}

	// ── requireSafeModelId ────────────────────────────────────────────────────

	@Test
	void requireSafeModelIdAcceptsRealIdShapes()
	{
		ModelJson.requireSafeModelId("SAMPLE-001");
		ModelJson.requireSafeModelId("M0123456789ABCDE");
	}

	@Test
	void requireSafeModelIdRejectsNull()
	{
		assertThatThrownBy(() -> ModelJson.requireSafeModelId(null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void requireSafeModelIdRejectsPathTraversal()
	{
		assertThatThrownBy(() -> ModelJson.requireSafeModelId("../../etc/passwd"))
			.isInstanceOf(IllegalArgumentException.class);
	}

	// ── modelSummaryJson / librarySummaryJson / modelLibraryStateJson — field-name lock ─────────

	@Test
	void modelSummaryJsonCarriesTheDocumentedFieldNames()
	{
		ModelLibrary bundled = bundledLibrary();
		ModelEntry entry = bundled.getEntries().get(0);

		ObjectNode json = ModelJson.modelSummaryJson(bundled, entry, true);

		assertThat(json.get("libraryId").asText()).isEqualTo(bundled.getId());
		assertThat(json.get("libraryName").asText()).isEqualTo(bundled.getDisplayName());
		assertThat(json.get("id").asText()).isEqualTo(entry.getModel().getId());
		assertThat(json.get("displayName").asText()).isEqualTo(entry.getModel().getDisplayName());
		assertThat(json.get("originalFileName").asText()).isEqualTo(entry.getModel().getOriginalFileName());
		assertThat(json.get("format").asText()).isEqualTo(entry.getModel().getFormat());
		assertThat(json.get("fileSizeBytes").asLong()).isEqualTo(entry.getModel().getFileSizeBytes());
		assertThat(json.get("dateAdded").asText()).isEqualTo(entry.getModel().getDateAdded());
		assertThat(json.get("origin").asText()).isEqualTo(entry.getOrigin().name());
		assertThat(json.get("mutable").asBoolean()).isEqualTo(entry.isMutable());
		assertThat(json.get("favourite").asBoolean()).isTrue();
		assertThat(json.get("categories").isArray()).isTrue();
	}

	@Test
	void librarySummaryJsonCarriesTheDocumentedFieldNames()
	{
		ModelLibrary bundled = bundledLibrary();

		ObjectNode json = ModelJson.librarySummaryJson(bundled);

		assertThat(json.get("id").asText()).isEqualTo(bundled.getId());
		assertThat(json.get("name").asText()).isEqualTo(bundled.getDisplayName());
		assertThat(json.get("colour").asText()).isEqualTo(bundled.getColour());
		assertThat(json.get("origin").asText()).isEqualTo(bundled.getOrigin().name());
		assertThat(json.get("writable").asBoolean()).isEqualTo(bundled.isWritable());
		assertThat(json.get("modelCount").asInt()).isEqualTo(bundled.getModels().size());
	}

	@Test
	void librarySummaryJsonOmitsPathForABundledLibrary()
	{
		ModelLibrary bundled = bundledLibrary();

		ObjectNode json = ModelJson.librarySummaryJson(bundled);

		assertThat(json.get("path").isNull()).isTrue();
	}

	@Test
	void librarySummaryJsonCarriesTheArchivePathForAUserLibrary(@TempDir Path tempDir) throws Exception
	{
		Path libraryFile = tempDir.resolve("library.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = new ModelLibraryManager(null, null).openLibrary(libraryFile);

		ObjectNode json = ModelJson.librarySummaryJson(library);

		assertThat(json.get("path").asText()).isEqualTo(libraryFile.toString());
	}

	@Test
	void modelLibraryStateJsonListsEveryBundledLibraryWithNoActiveLibrary()
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);

		JsonNode state = ModelJson.modelLibraryStateJson(manager);

		// Main sample library plus the curated sunglasses/packing-clips/money-box/cookie-cutter
		// libraries — see ModelLibrary#openAllBundled().
		assertThat(state.get("libraries").size()).isEqualTo(manager.getBundledLibraries().size());
		assertThat(state.get("activeLibraryId").isNull()).isTrue();
		assertThat(state.get("models").size()).isGreaterThan(0);
	}
}
