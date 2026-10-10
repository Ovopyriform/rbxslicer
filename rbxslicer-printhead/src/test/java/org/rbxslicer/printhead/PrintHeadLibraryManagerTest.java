package org.rbxslicer.printhead;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PrintHeadLibraryManagerTest
{
	private static final String BUNDLED_ID = "RBX01-SM";
	private static final int BUNDLED_COUNT = 5;

	private static RbxPrintHead userHead(String id, String name)
	{
		NozzleHeater heater = new NozzleHeater(260, 4380.0f, 19193.0f);
		Nozzle nozzle = new Nozzle(0.3f, 14f, 13f, 16f, 4f, 3.5f, 5.5f, -0.4f, -3f, 3f,
				1.1f, 0.7f, 2.0f, 0f, 0f, 0f, "E");
		return new RbxPrintHead(id, name, null, HeadType.SINGLE_MATERIAL_HEAD, ValveType.FITTED, false, 0.0f,
				List.of(heater), List.of(nozzle));
	}

	@Test
	void loadsBundledDefaultSet()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT);
	}

	@Test
	void everyBundledHeadHasADescription()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThat(manager.getPrintHeads()).allSatisfy(h -> assertThat(h.getDescription()).isNotBlank());
	}

	@Test
	void onlyRbxdvS1IsHardenedInTheBundledSet()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThat(manager.getPrintHeads()).filteredOn(RbxPrintHead::isHardened)
				.extracting(RbxPrintHead::getId).containsExactly("RBXDV-S1");
	}

	@Test
	void findByIdLocatesBundledHead()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		Optional<RbxPrintHead> found = manager.findById(BUNDLED_ID);

		assertThat(found).isPresent();
		assertThat(found.get().getType()).isEqualTo(HeadType.SINGLE_MATERIAL_HEAD);
	}

	@Test
	void bundledDefaultsAreNotMutable()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		RbxPrintHead bundled = manager.findById(BUNDLED_ID).orElseThrow();

		assertThat(manager.isMutable(bundled)).isFalse();
	}

	@Test
	void userCreatedIdIsMutable()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThat(manager.isMutable(userHead("U1234567890ABCDE", "Custom"))).isTrue();
	}

	@Test
	void saveUserPrintHeadRoundTripsThroughUserDirectory(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		manager.saveUserPrintHead(userHead("U1234567890ABCDE", "Custom Head"));

		PrintHeadLibraryManager reloaded = new PrintHeadLibraryManager(tempDir);
		Optional<RbxPrintHead> found = reloaded.findById("U1234567890ABCDE");

		assertThat(found).isPresent();
		assertThat(found.get().getName()).isEqualTo("Custom Head");
	}

	@Test
	void savingOverrideShadowsDefault(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		RbxPrintHead original = manager.findById(BUNDLED_ID).orElseThrow();

		manager.saveUserPrintHead(original.copy(original.getId(), "Edited Head"));

		assertThat(manager.findById(BUNDLED_ID).orElseThrow().getName()).isEqualTo("Edited Head");
		assertThat(manager.classify(BUNDLED_ID)).isEqualTo(PrintHeadOrigin.OVERRIDDEN);
		assertThat(manager.isMutable(manager.findById(BUNDLED_ID).orElseThrow())).isTrue();
		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT);
	}

	@Test
	void deleteOverrideRestoresDefault(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		RbxPrintHead original = manager.findById(BUNDLED_ID).orElseThrow();
		manager.saveUserPrintHead(original.copy(original.getId(), "Edited Head"));

		boolean removed = manager.deleteUserPrintHead(BUNDLED_ID);

		assertThat(removed).isTrue();
		assertThat(manager.findById(BUNDLED_ID).orElseThrow().getName()).isEqualTo(original.getName());
		assertThat(manager.classify(BUNDLED_ID)).isEqualTo(PrintHeadOrigin.DEFAULT);
		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT);
	}

	@Test
	void userOnlyPrintHeadIsUserOrigin(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		manager.saveUserPrintHead(userHead("U1234567890ABCDE", "Custom Head"));

		assertThat(manager.classify("U1234567890ABCDE")).isEqualTo(PrintHeadOrigin.USER);
		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT + 1);

		boolean removed = manager.deleteUserPrintHead("U1234567890ABCDE");

		assertThat(removed).isTrue();
		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT);
		assertThat(manager.findById("U1234567890ABCDE")).isEmpty();
	}

	@Test
	void deleteUserPrintHeadReturnsFalseWhenAbsent(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);

		assertThat(manager.deleteUserPrintHead("NO-SUCH-ID")).isFalse();
	}

	@Test
	void copyPrintHeadMintsNewUserHead(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		RbxPrintHead source = manager.findById(BUNDLED_ID).orElseThrow();

		RbxPrintHead copy = manager.copyPrintHead(source);

		assertThat(copy.getId()).isNotEqualTo(source.getId());
		assertThat(copy.getId()).startsWith("U");
		assertThat(copy.getName()).isEqualTo(source.getName() + " (Copy)");
		assertThat(manager.classify(copy.getId())).isEqualTo(PrintHeadOrigin.USER);
		assertThat(manager.getPrintHeads()).hasSize(BUNDLED_COUNT + 1);
	}

	@Test
	void copyPrintHeadDoesNotShadowSource(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		RbxPrintHead source = manager.findById(BUNDLED_ID).orElseThrow();

		manager.copyPrintHead(source);

		assertThat(manager.classify(BUNDLED_ID)).isEqualTo(PrintHeadOrigin.DEFAULT);
		assertThat(manager.findById(BUNDLED_ID).orElseThrow().getName()).isEqualTo(source.getName());
	}

	@Test
	void copyWithoutUserDirThrows()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);
		RbxPrintHead source = manager.findById(BUNDLED_ID).orElseThrow();

		assertThatThrownBy(() -> manager.copyPrintHead(source))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveWithoutUserDirThrows()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThatThrownBy(() -> manager.saveUserPrintHead(userHead("U1234567890ABCDE", "Custom")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void deleteWithoutUserDirThrows()
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(null);

		assertThatThrownBy(() -> manager.deleteUserPrintHead(BUNDLED_ID))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void reloadPicksUpExternalChanges(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		assertThat(manager.findById("U1234567890ABCDE")).isEmpty();

		RbxPrintHeadCodec.write(userHead("U1234567890ABCDE", "External"), tempDir.resolve("U1234567890ABCDE.rbxprinthead"));

		manager.reload();

		assertThat(manager.findById("U1234567890ABCDE")).isPresent();
		assertThat(manager.findById("U1234567890ABCDE").get().getName()).isEqualTo("External");
	}

	@Test
	void getEntriesReportsOrigins(@TempDir Path tempDir) throws Exception
	{
		PrintHeadLibraryManager manager = new PrintHeadLibraryManager(tempDir);
		RbxPrintHead original = manager.findById(BUNDLED_ID).orElseThrow();
		manager.saveUserPrintHead(original.copy(original.getId(), "Edited Head"));
		manager.saveUserPrintHead(userHead("U1234567890ABCDE", "Custom Head"));

		List<PrintHeadEntry> entries = manager.getEntries();

		assertThat(entries).hasSize(BUNDLED_COUNT + 1);
		assertThat(entries.stream().filter(e -> e.getOrigin() == PrintHeadOrigin.DEFAULT).count()).isEqualTo(BUNDLED_COUNT - 1);
		assertThat(entries.stream().filter(e -> e.getOrigin() == PrintHeadOrigin.OVERRIDDEN).count()).isEqualTo(1);
		assertThat(entries.stream().filter(e -> e.getOrigin() == PrintHeadOrigin.USER).count()).isEqualTo(1);
	}
}
