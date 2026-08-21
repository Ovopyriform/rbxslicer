package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrintProfileLibraryManagerTest
{
	private static final String BUNDLED_HEAD = "RBX01-SM";
	private static final String BUNDLED_ID = "draft";
	@SuppressWarnings("unused")
	private static final int BUNDLED_HEAD_COUNT = 5;
	private static final int BUNDLED_PROFILE_COUNT = 20; // 5 heads x {base, draft, normal, fine}

	private static RbxPrintProfile userProfile(String headType, String id, String name)
	{
		return new RbxPrintProfile(id, name, headType, Map.of("layer_height", 0.25), List.of(), Map.of());
	}

	@Test
	void loadsBundledDefaultSet()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT);
		assertThat(manager.getProfilesForHead(BUNDLED_HEAD)).hasSize(4);
	}

	@Test
	void findByIdLocatesBundledProfile()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThat(manager.findById(BUNDLED_HEAD, BUNDLED_ID)).isPresent();
		assertThat(manager.findById(BUNDLED_HEAD, "no-such-id")).isEmpty();
	}

	@Test
	void bundledDefaultsAreNotMutable()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		RbxPrintProfile draft = manager.findById(BUNDLED_HEAD, BUNDLED_ID).orElseThrow();
		assertThat(manager.isMutable(draft)).isFalse();
	}

	@Test
	void userCreatedIdIsMutable()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThat(manager.isMutable(userProfile(BUNDLED_HEAD, "U123456789ABCDEF", "Custom"))).isTrue();
	}

	@Test
	void saveUserProfileRoundTripsThroughUserDirectory(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		RbxPrintProfile custom = userProfile(BUNDLED_HEAD, "extra-fast", "Extra Fast");

		manager.saveUserProfile(custom);

		PrintProfileLibraryManager reloaded = new PrintProfileLibraryManager(userDir);
		assertThat(reloaded.findById(BUNDLED_HEAD, "extra-fast")).isPresent();
		assertThat(reloaded.findById(BUNDLED_HEAD, "extra-fast").get().getName()).isEqualTo("Extra Fast");
	}

	@Test
	void savingOverrideShadowsDefault(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		RbxPrintProfile override = userProfile(BUNDLED_HEAD, BUNDLED_ID, "Draft (edited)");

		manager.saveUserProfile(override);

		assertThat(manager.findById(BUNDLED_HEAD, BUNDLED_ID).get().getName()).isEqualTo("Draft (edited)");
		assertThat(manager.classify(BUNDLED_HEAD, BUNDLED_ID)).isEqualTo(PrintProfileOrigin.OVERRIDDEN);
		assertThat(manager.isMutable(manager.findById(BUNDLED_HEAD, BUNDLED_ID).get())).isTrue();
		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT);
	}

	@Test
	void deleteOverrideRestoresDefault(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		manager.saveUserProfile(userProfile(BUNDLED_HEAD, BUNDLED_ID, "Draft (edited)"));

		boolean removed = manager.deleteUserProfile(BUNDLED_HEAD, BUNDLED_ID);

		assertThat(removed).isTrue();
		assertThat(manager.findById(BUNDLED_HEAD, BUNDLED_ID).get().getName()).isEqualTo("Draft");
		assertThat(manager.classify(BUNDLED_HEAD, BUNDLED_ID)).isEqualTo(PrintProfileOrigin.DEFAULT);
		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT);
	}

	@Test
	void userOnlyProfileIsUserOriginAndRemovableEntirely(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		manager.saveUserProfile(userProfile(BUNDLED_HEAD, "extra-fast", "Extra Fast"));

		assertThat(manager.classify(BUNDLED_HEAD, "extra-fast")).isEqualTo(PrintProfileOrigin.USER);
		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT + 1);

		manager.deleteUserProfile(BUNDLED_HEAD, "extra-fast");

		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT);
		assertThat(manager.findById(BUNDLED_HEAD, "extra-fast")).isEmpty();
	}

	@Test
	void deleteUserProfileReturnsFalseWhenAbsent(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);

		assertThat(manager.deleteUserProfile(BUNDLED_HEAD, "no-such-id")).isFalse();
	}

	@Test
	void copyProfileMintsNewUserProfileForTheSameHead(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		RbxPrintProfile draft = manager.findById(BUNDLED_HEAD, BUNDLED_ID).orElseThrow();

		RbxPrintProfile copy = manager.copyProfile(draft);

		assertThat(copy.getId()).isNotEqualTo(BUNDLED_ID).startsWith("U");
		assertThat(copy.getHeadType()).isEqualTo(BUNDLED_HEAD);
		assertThat(copy.getName()).isEqualTo("Draft (Copy)");
		assertThat(manager.classify(BUNDLED_HEAD, copy.getId())).isEqualTo(PrintProfileOrigin.USER);
		assertThat(manager.getProfiles()).hasSize(BUNDLED_PROFILE_COUNT + 1);
	}

	@Test
	void copyProfileDoesNotShadowSource(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		RbxPrintProfile draft = manager.findById(BUNDLED_HEAD, BUNDLED_ID).orElseThrow();

		manager.copyProfile(draft);

		assertThat(manager.classify(BUNDLED_HEAD, BUNDLED_ID)).isEqualTo(PrintProfileOrigin.DEFAULT);
	}

	@Test
	void copyWithoutUserDirThrows()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);
		RbxPrintProfile draft = manager.findById(BUNDLED_HEAD, BUNDLED_ID).orElseThrow();

		assertThatThrownBy(() -> manager.copyProfile(draft)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveWithoutUserDirThrows()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThatThrownBy(() -> manager.saveUserProfile(userProfile(BUNDLED_HEAD, "x", "X")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void deleteWithoutUserDirThrows()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThatThrownBy(() -> manager.deleteUserProfile(BUNDLED_HEAD, BUNDLED_ID))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void reloadPicksUpExternalChanges(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		assertThat(manager.findById(BUNDLED_HEAD, "extra-fast")).isEmpty();

		Files.createDirectories(userDir.resolve(BUNDLED_HEAD));
		RbxPrintProfileCodec.write(userProfile(BUNDLED_HEAD, "extra-fast", "Extra Fast"),
				userDir.resolve(BUNDLED_HEAD).resolve("extra-fast.rbxprintprofile"));

		manager.reload();

		assertThat(manager.findById(BUNDLED_HEAD, "extra-fast")).isPresent();
	}

	@Test
	void getEntriesReportsOrigins(@TempDir Path userDir) throws IOException
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(userDir);
		manager.saveUserProfile(userProfile(BUNDLED_HEAD, BUNDLED_ID, "Draft (edited)")); // override
		manager.saveUserProfile(userProfile(BUNDLED_HEAD, "extra-fast", "Extra Fast"));   // user-only

		long defaults = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintProfileOrigin.DEFAULT).count();
		long overridden = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintProfileOrigin.OVERRIDDEN).count();
		long userOnly = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintProfileOrigin.USER).count();

		assertThat(defaults).isEqualTo(BUNDLED_PROFILE_COUNT - 1);
		assertThat(overridden).isEqualTo(1);
		assertThat(userOnly).isEqualTo(1);
	}

	@Test
	void resolveEffectiveMergesBaseAndQuality()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		RbxPrintProfile base = manager.findById(BUNDLED_HEAD, RbxPrintProfile.BASE_PROFILE_ID).orElseThrow();
		RbxPrintProfile resolved = manager.resolveEffective(BUNDLED_HEAD, "fine").orElseThrow();

		assertThat(resolved.getSettings()).containsEntry("layer_height", 0.1); // Fine's override
		assertThat(resolved.getSettings()).containsKey("adhesion_type"); // inherited from base, untouched by Fine
		assertThat(resolved.getSettings().get("adhesion_type")).isEqualTo(base.getSettings().get("adhesion_type"));
	}

	@Test
	void resolveEffectiveIsEmptyForUnknownHeadOrQuality()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		assertThat(manager.resolveEffective("NOT-A-HEAD", "fine")).isEmpty();
		assertThat(manager.resolveEffective(BUNDLED_HEAD, "not-a-quality")).isEmpty();
	}
}
