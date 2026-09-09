package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MaterialLibraryManagerTest
{
	@Test
	void loadsBundledDefaultSet()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		assertThat(manager.getMaterials()).hasSize(163);
	}

	@Test
	void findByIdLocatesBundledMaterial()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		Optional<RbxMaterial> found = manager.findById("RBX-PLA-NT001");

		assertThat(found).isPresent();
		assertThat(found.get().getName()).isEqualTo("Robox® Natural Clear");
		assertThat(found.get().getMaterial()).isEqualTo(MaterialType.PLA);
	}

	@Test
	void bundledDefaultsAreNotMutable()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		RbxMaterial bundled = manager.findById("RBX-PLA-NT001").orElseThrow();

		assertThat(manager.isMutable(bundled)).isFalse();
	}

	@Test
	void userCreatedIdIsMutable()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		assertThat(manager.isMutable(userMaterial)).isTrue();
	}

	@Test
	void saveUserMaterialRoundTripsThroughUserDirectory(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		manager.saveUserMaterial(userMaterial);

		MaterialLibraryManager reloaded = new MaterialLibraryManager(tempDir);
		Optional<RbxMaterial> found = reloaded.findById("U1234567890ABCDE");

		assertThat(found).isPresent();
		assertThat(found.get().getName()).isEqualTo("Custom Blend");
	}

	@Test
	void savingOverrideShadowsDefault(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial original = manager.findById("RBX-PLA-NT001").orElseThrow();
		RbxMaterial override = new RbxMaterial(original.getId(), "Edited Clear", original.getMaterial(),
				original.getBrand(), original.getCategory(), original.getDiameterMm(),
				original.getFilamentMultiplier(), original.getFeedRateMultiplier(),
				original.getAmbientTemperatureC(), original.getFirstLayerBedTemperatureC(),
				original.getBedTemperatureC(), original.getFirstLayerNozzleTemperatureC(),
				original.getNozzleTemperatureC(), original.getDisplayColourHex(),
				original.getCostGbpPerKg(), original.getDefaultLengthM(), original.isFilled());

		manager.saveUserMaterial(override);

		assertThat(manager.findById("RBX-PLA-NT001").orElseThrow().getName()).isEqualTo("Edited Clear");
		assertThat(manager.classify("RBX-PLA-NT001")).isEqualTo(MaterialOrigin.OVERRIDDEN);
		assertThat(manager.isMutable(manager.findById("RBX-PLA-NT001").orElseThrow())).isTrue();
		assertThat(manager.getMaterials()).hasSize(163);
		assertThat(manager.findEntryById("RBX-PLA-NT001").orElseThrow().getOriginalMaterial().getName())
				.isEqualTo(original.getName());
	}

	@Test
	void getOriginalMaterialIsNullForDefaultAndUserEntries(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userOnly = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userOnly);

		MaterialEntry defaultEntry = manager.findEntryById("RBX-PLA-NT001").orElseThrow();
		MaterialEntry userEntry = manager.findEntryById("U1234567890ABCDE").orElseThrow();

		assertThat(defaultEntry.getOrigin()).isEqualTo(MaterialOrigin.DEFAULT);
		assertThat(defaultEntry.getOriginalMaterial()).isNull();
		assertThat(userEntry.getOrigin()).isEqualTo(MaterialOrigin.USER);
		assertThat(userEntry.getOriginalMaterial()).isNull();
	}

	@Test
	void getOriginalMaterialSurvivesReloadInAFreshManager(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial original = manager.findById("RBX-PLA-NT001").orElseThrow();
		manager.saveUserMaterial(original.copy(original.getId(), "Edited Clear"));

		MaterialLibraryManager reloaded = new MaterialLibraryManager(tempDir);
		MaterialEntry entry = reloaded.findEntryById("RBX-PLA-NT001").orElseThrow();

		assertThat(entry.getOrigin()).isEqualTo(MaterialOrigin.OVERRIDDEN);
		assertThat(entry.getOriginalMaterial()).isNotNull();
		assertThat(entry.getOriginalMaterial().getName()).isEqualTo(original.getName());
	}

	@Test
	void saveUserMaterialRejectsIdThatEscapesUserDirectory(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial escaping = new RbxMaterial("../escape", "Escaping", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		assertThatThrownBy(() -> manager.saveUserMaterial(escaping))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(tempDir.getParent().resolve("escape.rbxmaterial")).doesNotExist();
	}

	@Test
	void saveUserMaterialRejectsIdThatCollidesCaseInsensitivelyWithABundledDefault(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial colliding = new RbxMaterial("rbx-pla-nt001", "Colliding", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		assertThatThrownBy(() -> manager.saveUserMaterial(colliding))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(manager.findById("rbx-pla-nt001")).isEmpty();
		assertThat(manager.findById("RBX-PLA-NT001").orElseThrow().getName()).isNotEqualTo("Colliding");
	}

	@Test
	void saveUserMaterialRejectsIdThatCollidesCaseInsensitivelyWithAUserMaterial(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userMaterial);
		RbxMaterial colliding = userMaterial.copy("u1234567890abcde", "Colliding");

		assertThatThrownBy(() -> manager.saveUserMaterial(colliding))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(manager.findById("u1234567890abcde")).isEmpty();
	}

	@Test
	void savingTheSameIdVerbatimIsNotACaseCollision(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userMaterial);

		manager.saveUserMaterial(userMaterial.copy("U1234567890ABCDE", "Renamed"));

		assertThat(manager.findById("U1234567890ABCDE").orElseThrow().getName()).isEqualTo("Renamed");
	}

	@Test
	void deleteUserMaterialRejectsIdThatEscapesUserDirectory(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);

		assertThatThrownBy(() -> manager.deleteUserMaterial("../escape"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void deleteOverrideRestoresDefault(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial original = manager.findById("RBX-PLA-NT001").orElseThrow();
		RbxMaterial override = new RbxMaterial(original.getId(), "Edited Clear", original.getMaterial(),
				original.getBrand(), original.getCategory(), original.getDiameterMm(),
				original.getFilamentMultiplier(), original.getFeedRateMultiplier(),
				original.getAmbientTemperatureC(), original.getFirstLayerBedTemperatureC(),
				original.getBedTemperatureC(), original.getFirstLayerNozzleTemperatureC(),
				original.getNozzleTemperatureC(), original.getDisplayColourHex(),
				original.getCostGbpPerKg(), original.getDefaultLengthM(), original.isFilled());
		manager.saveUserMaterial(override);

		boolean removed = manager.deleteUserMaterial("RBX-PLA-NT001");

		assertThat(removed).isTrue();
		assertThat(manager.findById("RBX-PLA-NT001").orElseThrow().getName()).isEqualTo(original.getName());
		assertThat(manager.classify("RBX-PLA-NT001")).isEqualTo(MaterialOrigin.DEFAULT);
		assertThat(manager.getMaterials()).hasSize(163);
	}

	@Test
	void userOnlyMaterialIsUserOrigin(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		manager.saveUserMaterial(userMaterial);

		assertThat(manager.classify("U1234567890ABCDE")).isEqualTo(MaterialOrigin.USER);
		assertThat(manager.getMaterials()).hasSize(164);

		boolean removed = manager.deleteUserMaterial("U1234567890ABCDE");

		assertThat(removed).isTrue();
		assertThat(manager.getMaterials()).hasSize(163);
		assertThat(manager.findById("U1234567890ABCDE")).isEmpty();
	}

	@Test
	void deleteUserMaterialReturnsFalseWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);

		assertThat(manager.deleteUserMaterial("NO-SUCH-ID")).isFalse();
	}

	@Test
	void copyMaterialMintsNewUserMaterial(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial source = manager.findById("RBX-PLA-NT001").orElseThrow();

		RbxMaterial copy = manager.copyMaterial(source);

		assertThat(copy.getId()).isNotEqualTo(source.getId());
		assertThat(copy.getId()).startsWith("U");
		assertThat(copy.getName()).isEqualTo(source.getName() + " (Copy)");
		assertThat(manager.classify(copy.getId())).isEqualTo(MaterialOrigin.USER);
		assertThat(manager.getMaterials()).hasSize(164);
	}

	@Test
	void copyMaterialDoesNotShadowSource(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial source = manager.findById("RBX-PLA-NT001").orElseThrow();

		manager.copyMaterial(source);

		assertThat(manager.classify("RBX-PLA-NT001")).isEqualTo(MaterialOrigin.DEFAULT);
		assertThat(manager.findById("RBX-PLA-NT001").orElseThrow().getName()).isEqualTo(source.getName());
	}

	@Test
	void copyMaterialCopiesFieldsExceptIdAndName(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial source = manager.findById("RBX-PLA-NT001").orElseThrow();

		RbxMaterial copy = manager.copyMaterial(source);

		assertThat(copy.getMaterial()).isEqualTo(source.getMaterial());
		assertThat(copy.getNozzleTemperatureC()).isEqualTo(source.getNozzleTemperatureC());
		assertThat(copy.getBedTemperatureC()).isEqualTo(source.getBedTemperatureC());
		assertThat(copy.getDisplayColourHex()).isEqualTo(source.getDisplayColourHex());
		assertThat(copy.getCostGbpPerKg()).isEqualTo(source.getCostGbpPerKg());
	}

	@Test
	void copyMaterialOfUserOnlyMaterialYieldsNewUserEntry(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userMaterial);

		RbxMaterial copy = manager.copyMaterial(userMaterial);

		assertThat(copy.getId()).isNotEqualTo(userMaterial.getId());
		assertThat(manager.classify(copy.getId())).isEqualTo(MaterialOrigin.USER);
		assertThat(manager.classify("U1234567890ABCDE")).isEqualTo(MaterialOrigin.USER);
		assertThat(manager.getMaterials()).hasSize(165);
	}

	@Test
	void newMaterialMintsUniqueUserId()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		RbxMaterial a = manager.newMaterial(MaterialType.PLA);
		RbxMaterial b = manager.newMaterial(MaterialType.PLA);

		assertThat(a.getId()).startsWith("U");
		assertThat(a.getId()).isNotEqualTo(b.getId());
	}

	@Test
	void newMaterialStartsBlankAtGenericDefaults()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		RbxMaterial material = manager.newMaterial(MaterialType.ABS);

		assertThat(material.getMaterial()).isEqualTo(MaterialType.ABS);
		assertThat(material.getName()).isEmpty();
		assertThat(material.getDisplayColourHex()).isEqualTo("000000");
		assertThat(material.getDiameterMm()).isEqualTo(1.75f);
		assertThat(material.getFilamentMultiplier()).isEqualTo(1.0f);
		assertThat(material.getDefaultLengthM()).isEqualTo(240);
	}

	@Test
	void newMaterialDoesNotPersist()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);
		int before = manager.getMaterials().size();

		manager.newMaterial(MaterialType.ABS);

		assertThat(manager.getMaterials()).hasSize(before);
	}

	@Test
	void newMaterialRejectsNullType()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		assertThatThrownBy(() -> manager.newMaterial(null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void copyWithoutUserDirThrows()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);
		RbxMaterial source = manager.findById("RBX-PLA-NT001").orElseThrow();

		assertThatThrownBy(() -> manager.copyMaterial(source))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveWithoutUserDirThrows()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);

		assertThatThrownBy(() -> manager.saveUserMaterial(userMaterial))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void deleteWithoutUserDirThrows()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		assertThatThrownBy(() -> manager.deleteUserMaterial("RBX-PLA-NT001"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void reloadPicksUpExternalChanges(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		assertThat(manager.findById("U1234567890ABCDE")).isEmpty();

		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "External", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		RbxMaterialCodec.write(userMaterial, tempDir.resolve("U1234567890ABCDE.rbxmaterial"));

		manager.reload();

		assertThat(manager.findById("U1234567890ABCDE")).isPresent();
		assertThat(manager.findById("U1234567890ABCDE").get().getName()).isEqualTo("External");
	}

	@Test
	void getEntriesReportsOrigins(@TempDir Path tempDir) throws Exception
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir);
		RbxMaterial original = manager.findById("RBX-PLA-NT001").orElseThrow();
		RbxMaterial override = new RbxMaterial(original.getId(), "Edited Clear", original.getMaterial(),
				original.getBrand(), original.getCategory(), original.getDiameterMm(),
				original.getFilamentMultiplier(), original.getFeedRateMultiplier(),
				original.getAmbientTemperatureC(), original.getFirstLayerBedTemperatureC(),
				original.getBedTemperatureC(), original.getFirstLayerNozzleTemperatureC(),
				original.getNozzleTemperatureC(), original.getDisplayColourHex(),
				original.getCostGbpPerKg(), original.getDefaultLengthM(), original.isFilled());
		manager.saveUserMaterial(override);
		RbxMaterial userOnly = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userOnly);

		List<MaterialEntry> entries = manager.getEntries();

		assertThat(entries).hasSize(164);
		assertThat(entries.stream().filter(e -> e.getOrigin() == MaterialOrigin.DEFAULT).count()).isEqualTo(162);
		assertThat(entries.stream().filter(e -> e.getOrigin() == MaterialOrigin.OVERRIDDEN).count()).isEqualTo(1);
		assertThat(entries.stream().filter(e -> e.getOrigin() == MaterialOrigin.USER).count()).isEqualTo(1);
	}

	// --- favourites ---

	@Test
	void setFavouriteMarksAKnownMaterialFavourited()
	{
		FakeMaterialFavouritesStore fake = new FakeMaterialFavouritesStore();
		MaterialLibraryManager manager = new MaterialLibraryManager(null, fake);

		boolean changed = manager.setFavourite("RBX-PLA-NT001", true);

		assertThat(changed).isTrue();
		assertThat(manager.isFavourite("RBX-PLA-NT001")).isTrue();
		assertThat(manager.getFavourites()).containsExactly("RBX-PLA-NT001");
		assertThat(manager.getFavouriteMaterials()).extracting(RbxMaterial::getId).containsExactly("RBX-PLA-NT001");
		assertThat(fake.ids).containsExactly("RBX-PLA-NT001");
	}

	@Test
	void setFavouriteRejectsAnUnknownMaterial()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null, new FakeMaterialFavouritesStore());

		boolean changed = manager.setFavourite("NO-SUCH-ID", true);

		assertThat(changed).isFalse();
		assertThat(manager.isFavourite("NO-SUCH-ID")).isFalse();
		assertThat(manager.getFavourites()).isEmpty();
	}

	@Test
	void setFavouriteFalseUnfavourites()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null, new FakeMaterialFavouritesStore());
		manager.setFavourite("RBX-PLA-NT001", true);

		boolean changed = manager.setFavourite("RBX-PLA-NT001", false);

		assertThat(changed).isTrue();
		assertThat(manager.isFavourite("RBX-PLA-NT001")).isFalse();
	}

	@Test
	void setFavouriteIsANoOpWhenStateAlreadyMatches()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null, new FakeMaterialFavouritesStore());

		assertThat(manager.setFavourite("RBX-PLA-NT001", false)).isFalse();
	}

	@Test
	void favouritesWorkWithoutAStore()
	{
		MaterialLibraryManager manager = new MaterialLibraryManager(null);

		assertThat(manager.setFavourite("RBX-PLA-NT001", true)).isTrue();
		assertThat(manager.isFavourite("RBX-PLA-NT001")).isTrue();
	}

	@Test
	void favouritesRoundTripThroughTheStore(@TempDir Path tempDir) throws Exception
	{
		FakeMaterialFavouritesStore fake = new FakeMaterialFavouritesStore();
		MaterialLibraryManager first = new MaterialLibraryManager(tempDir, fake);
		first.setFavourite("RBX-PLA-NT001", true);

		MaterialLibraryManager second = new MaterialLibraryManager(tempDir, fake);

		assertThat(second.isFavourite("RBX-PLA-NT001")).isTrue();
		assertThat(second.getFavouriteMaterials()).extracting(RbxMaterial::getId).containsExactly("RBX-PLA-NT001");
	}

	@Test
	void favouritePrunedWhenDeletingAUserOnlyMaterial(@TempDir Path tempDir) throws Exception
	{
		FakeMaterialFavouritesStore fake = new FakeMaterialFavouritesStore();
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir, fake);
		RbxMaterial userMaterial = new RbxMaterial("U1234567890ABCDE", "Custom Blend", MaterialType.PLA,
				"", "", 1.75f, 1f, 1f, 30, 65, 55, 220, 205, "FFFFFF", 40f, 240, false);
		manager.saveUserMaterial(userMaterial);
		manager.setFavourite("U1234567890ABCDE", true);

		boolean removed = manager.deleteUserMaterial("U1234567890ABCDE");

		assertThat(removed).isTrue();
		assertThat(manager.isFavourite("U1234567890ABCDE")).isFalse();
		assertThat(manager.getFavourites()).isEmpty();
		assertThat(fake.ids).isEmpty();
	}

	@Test
	void favouriteSurvivesSavingThenResettingAnOverride(@TempDir Path tempDir) throws Exception
	{
		FakeMaterialFavouritesStore fake = new FakeMaterialFavouritesStore();
		MaterialLibraryManager manager = new MaterialLibraryManager(tempDir, fake);
		RbxMaterial original = manager.findById("RBX-PLA-NT001").orElseThrow();
		manager.setFavourite("RBX-PLA-NT001", true);

		RbxMaterial override = new RbxMaterial(original.getId(), "Edited Clear", original.getMaterial(),
				original.getBrand(), original.getCategory(), original.getDiameterMm(),
				original.getFilamentMultiplier(), original.getFeedRateMultiplier(),
				original.getAmbientTemperatureC(), original.getFirstLayerBedTemperatureC(),
				original.getBedTemperatureC(), original.getFirstLayerNozzleTemperatureC(),
				original.getNozzleTemperatureC(), original.getDisplayColourHex(),
				original.getCostGbpPerKg(), original.getDefaultLengthM(), original.isFilled());
		manager.saveUserMaterial(override);

		assertThat(manager.classify("RBX-PLA-NT001")).isEqualTo(MaterialOrigin.OVERRIDDEN);
		assertThat(manager.isFavourite("RBX-PLA-NT001")).isTrue();

		boolean removed = manager.deleteUserMaterial("RBX-PLA-NT001");

		assertThat(removed).isTrue();
		assertThat(manager.classify("RBX-PLA-NT001")).isEqualTo(MaterialOrigin.DEFAULT);
		assertThat(manager.isFavourite("RBX-PLA-NT001")).isTrue();
		assertThat(manager.getFavouriteMaterials()).extracting(RbxMaterial::getId).containsExactly("RBX-PLA-NT001");
		assertThat(fake.ids).containsExactly("RBX-PLA-NT001");
	}

	@Test
	void favouriteThatNoLongerResolvesIsKeptButNotListed()
	{
		FakeMaterialFavouritesStore fake = new FakeMaterialFavouritesStore();
		fake.ids.add("U1234567890ABCDE");

		MaterialLibraryManager manager = new MaterialLibraryManager(null, fake);

		assertThat(manager.getFavourites()).containsExactly("U1234567890ABCDE");
		assertThat(manager.getFavouriteMaterials()).isEmpty();
		assertThat(fake.ids).containsExactly("U1234567890ABCDE");
	}

	/** In-memory {@link MaterialFavouritesStore}, so manager tests never touch real {@link java.util.prefs.Preferences}. */
	private static final class FakeMaterialFavouritesStore implements MaterialFavouritesStore
	{
		private List<String> ids = new ArrayList<>();

		@Override
		public List<String> load()
		{
			return new ArrayList<>(ids);
		}

		@Override
		public void save(List<String> ids)
		{
			this.ids = new ArrayList<>(ids);
		}
	}
}
