package org.rbxslicer.browser;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.util.HashSet;
import java.util.Set;

import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelLibraryRegistryStore;
import org.rbxslicer.model.PersistedLibraryRef;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;
import org.rbxslicer.printer.ColourHex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static RbxModel baseModel()
	{
		return new RbxModel("SAMPLE-001", "widget.stl", "Widget", "A test widget",
			List.of("Sample"), "stl", 1024L, "2024-01-01T00:00:00Z", null, null, null);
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
		assertThat(json.get("hasThumbnail").asBoolean()).isEqualTo(entry.getModel().getThumbnailPath() != null);
		assertThat(json.has("thumbnailVersion")).isTrue();
		assertThat(json.get("thumbnailVersion").isNull()).isEqualTo(entry.getModel().getThumbnailUpdatedAt() == null);
	}

	@Test
	void librarySummaryJsonCarriesTheDocumentedFieldNames()
	{
		ModelLibrary bundled = bundledLibrary();

		ObjectNode json = ModelJson.librarySummaryJson(bundled);

		assertThat(json.get("id").asText()).isEqualTo(bundled.getId());
		assertThat(json.get("name").asText()).isEqualTo(bundled.getDisplayName());
		assertThat(json.get("colour").asText()).isEqualTo(ColourHex.normalise(bundled.getColour()));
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

	// ── libraryPreferencesJson ──────────────────────────────────────────────

	/** In-memory {@link ModelLibraryRegistryStore} so this test never touches real {@code
	 *  Preferences} — same discipline as {@code rbxslicer-model}'s own test-only {@code FakeStore}. */
	private static final class InMemoryRegistryStore implements ModelLibraryRegistryStore
	{
		private final Set<String> disabled = new HashSet<>();

		@Override
		public List<PersistedLibraryRef> load() { return List.of(); }

		@Override
		public void save(List<PersistedLibraryRef> refs) { }

		@Override
		public String loadActiveLibraryId() { return null; }

		@Override
		public void saveActiveLibraryId(String libraryId) { }

		@Override
		public boolean isBundledLibraryEnabled(String bundledId) { return !disabled.contains(bundledId); }

		@Override
		public void setBundledLibraryEnabled(String bundledId, boolean enabled)
		{
			if (enabled) disabled.remove(bundledId);
			else disabled.add(bundledId);
		}
	}

	@Test
	void libraryPreferencesJsonListsAllFiveBundledLibrariesInFixedOrder()
	{
		InMemoryRegistryStore store = new InMemoryRegistryStore();
		ModelLibraryManager manager = new ModelLibraryManager(store, null);

		JsonNode rows = ModelJson.libraryPreferencesJson(manager, store);

		assertThat(rows).hasSize(5);
		assertThat(rows.get(0).get("id").asText()).isEqualTo(ModelLibrary.BUNDLED_ID);
		assertThat(rows.get(1).get("id").asText()).isEqualTo(ModelLibrary.SUNGLASSES_BUNDLED_ID);
		assertThat(rows.get(2).get("id").asText()).isEqualTo(ModelLibrary.PACKING_CLIPS_BUNDLED_ID);
		assertThat(rows.get(3).get("id").asText()).isEqualTo(ModelLibrary.MONEY_BOX_BUNDLED_ID);
		assertThat(rows.get(4).get("id").asText()).isEqualTo(ModelLibrary.COOKIE_CUTTER_BUNDLED_ID);
	}

	@Test
	void libraryPreferencesJsonReportsAnEnabledOpenLibraryTruthfully()
	{
		InMemoryRegistryStore store = new InMemoryRegistryStore();
		ModelLibraryManager manager = new ModelLibraryManager(store, null);

		JsonNode row = findRow(ModelJson.libraryPreferencesJson(manager, store), ModelLibrary.BUNDLED_ID);

		assertThat(row.get("displayName").asText()).isEqualTo("Sample Models");
		assertThat(row.get("enabled").asBoolean()).isTrue();
		assertThat(row.get("open").asBoolean()).isTrue();
	}

	@Test
	void libraryPreferencesJsonReportsADisabledLibraryAsNeitherEnabledNorOpen()
	{
		InMemoryRegistryStore store = new InMemoryRegistryStore();
		store.setBundledLibraryEnabled(ModelLibrary.SUNGLASSES_BUNDLED_ID, false);
		// The predicate is only consulted at ModelLibraryManager construction time.
		ModelLibraryManager manager = new ModelLibraryManager(store, null);

		JsonNode row = findRow(ModelJson.libraryPreferencesJson(manager, store), ModelLibrary.SUNGLASSES_BUNDLED_ID);

		assertThat(row.get("enabled").asBoolean()).isFalse();
		assertThat(row.get("open").asBoolean()).isFalse();
	}

	@Test
	void libraryPreferencesJsonReportsAReEnabledButNotYetReopenedLibraryTruthfully()
	{
		InMemoryRegistryStore store = new InMemoryRegistryStore();
		store.setBundledLibraryEnabled(ModelLibrary.SUNGLASSES_BUNDLED_ID, false);
		ModelLibraryManager manager = new ModelLibraryManager(store, null);
		// Flipping the preference back on doesn't reopen it in this session — see
		// ModelLibraryManager's own documented contract (no live-reopen operation).
		store.setBundledLibraryEnabled(ModelLibrary.SUNGLASSES_BUNDLED_ID, true);

		JsonNode row = findRow(ModelJson.libraryPreferencesJson(manager, store), ModelLibrary.SUNGLASSES_BUNDLED_ID);

		assertThat(row.get("enabled").asBoolean()).isTrue();
		assertThat(row.get("open").asBoolean()).isFalse();
	}

	private static JsonNode findRow(JsonNode rows, String id)
	{
		for (JsonNode row : rows)
			if (row.get("id").asText().equals(id))
				return row;
		throw new AssertionError("No row for id: " + id);
	}
}
