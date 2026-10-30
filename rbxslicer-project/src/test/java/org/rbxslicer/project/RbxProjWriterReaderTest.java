package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectModel;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.EngineInfo;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.ModelFileEntry;
import org.rbxslicer.project.data.ModelPlacementNode;
import org.rbxslicer.project.data.GroupOrigin;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementsData;
import org.rbxslicer.project.data.ProfileRef;

import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RbxProjWriterReaderTest {

	@TempDir
	Path tempDir;

	// -- writer-side mocks --
	@Mock IProject project;
	@Mock IProjectModel model;

	// -- reader-side mocks --
	@Mock IProjectFactory projectFactory;
	@Mock IProject loadedProject;

	private RbxprojWriter writer;
	private IProjectReader reader;

	@BeforeEach
	void setUp() {
		writer = new RbxprojWriter();
		reader = new RbxprojReader(projectFactory, tempDir);

		// Common writer stubs
		when(project.getProjectName()).thenReturn("TestProject");
		when(project.getTopLevelModels()).thenReturn(List.of());
		when(project.getPrinterModelId()).thenReturn("RBX01");
		when(project.getSelectedProfile()).thenReturn(null);
		when(project.getRecommendedMaterials()).thenReturn(List.of());
		when(project.getProfiles()).thenReturn(List.of());

		// Common reader stubs
		when(projectFactory.create()).thenReturn(loadedProject);
	}

	// -----------------------------------------------------------------------
	// Archive structure
	// -----------------------------------------------------------------------

	@Test
	void write_createsArchiveWithRequiredEntries() throws IOException {
		Path archive = tempDir.resolve("test.rbxproj");

		writer.write(project, archive);

		assertThat(archive).exists();
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY))).isTrue();
			assertThat(Files.exists(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY))).isTrue();
			assertThat(Files.exists(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY))).isTrue();
		}
	}

	@Test
	void write_updatesMetadataOnSubsequentSave() throws IOException {
		Path archive = tempDir.resolve("test.rbxproj");
		writer.write(project, archive);

		IProject project2 = mock(IProject.class);
		when(project2.getProjectName()).thenReturn("UpdatedProject");
		when(project2.getTopLevelModels()).thenReturn(List.of());
		when(project2.getPrinterModelId()).thenReturn("RBX01");
		when(project2.getProfiles()).thenReturn(List.of());

		writer.write(project2, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String json = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY)));
			assertThat(json).contains("UpdatedProject");
		}
	}

	@Test
	void write_preservesExistingModelFilesOnSubsequentSave() throws IOException {
		Path archive = tempDir.resolve("incremental.rbxproj");
		setupSingleModel();
		writer.write(project, archive);

		long countAfterFirst;
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			countAfterFirst = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
		}

		// Second save with no models — model file must remain in archive
		when(project.getTopLevelModels()).thenReturn(List.of());
		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long countAfterSecond = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(countAfterSecond).isEqualTo(countAfterFirst);
		}
	}

	@Test
	void write_doesNotRecopyModelWithSameContent() throws IOException {
		Path archive = tempDir.resolve("no-recopy.rbxproj");
		setupSingleModel();
		writer.write(project, archive);

		long countAfterFirst;
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			countAfterFirst = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
		}

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long countAfterSecond = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(countAfterSecond).isEqualTo(countAfterFirst);
		}
	}

	// -----------------------------------------------------------------------
	// Project metadata
	// -----------------------------------------------------------------------

	@Test
	void write_projectJsonContainsProjectName() throws IOException {
		Path archive = tempDir.resolve("name.rbxproj");
		when(project.getProjectName()).thenReturn("MyAwesomeProject");

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String json = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY)));
			assertThat(json).contains("MyAwesomeProject");
		}
	}

	@Test
	void write_projectJsonContainsPrinterAndSelectedProfileAndRecommendedMaterials() throws IOException {
		Path archive = tempDir.resolve("settings.rbxproj");
		when(project.getPrinterModelId()).thenReturn("RBX10");
		when(project.getSelectedProfile()).thenReturn(new ProfileRef("RBX01-DM", "fine"));
		when(project.getRecommendedMaterials()).thenReturn(List.of(org.rbxslicer.material.MaterialType.PLA));

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String json = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY)));
			assertThat(json).contains("RBX10");
			assertThat(json).contains("RBX01-DM");
			assertThat(json).contains("\"fine\"");
			assertThat(json).contains("PLA");
		}
	}

	@Test
	void write_projectJsonVersionIsCurrent() throws IOException {
		Path archive = tempDir.resolve("version.rbxproj");

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String json = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY)));
			assertThat(json).contains("\"version\" : " + RbxprojFile.CURRENT_VERSION);
		}
	}

	// -----------------------------------------------------------------------
	// Reader — project metadata
	// -----------------------------------------------------------------------

	@Test
	void read_returnsProjectFromFactory() throws IOException {
		Path archive = archiveWithNoModels();

		IProject result = reader.read(archive);

		assertThat(result).isSameAs(loadedProject);
	}

	@Test
	void read_setsProjectPath() throws IOException {
		Path archive = archiveWithNoModels();

		reader.read(archive);

		verify(loadedProject).setProjectPath(archive);
	}

	@Test
	void read_setsProjectName() throws IOException {
		Path archive = archiveWithNoModels();

		reader.read(archive);

		verify(loadedProject).setProjectName("TestProject");
	}

	@Test
	void read_setsPrinterModelIdAndSelectedProfileAndRecommendedMaterials() throws IOException {
		when(project.getPrinterModelId()).thenReturn("RBX10");
		when(project.getSelectedProfile()).thenReturn(new ProfileRef("RBX01-DM", "fine"));
		when(project.getRecommendedMaterials()).thenReturn(List.of(org.rbxslicer.material.MaterialType.PLA));
		Path archive = archiveWithNoModels();

		reader.read(archive);

		verify(loadedProject).setPrinterModelId("RBX10");
		verify(loadedProject).setSelectedProfile(new ProfileRef("RBX01-DM", "fine"));
		verify(loadedProject).setRecommendedMaterials(List.of(org.rbxslicer.material.MaterialType.PLA));
	}

	@Test
	void read_returnsNullForMissingFile() {
		IProject result = reader.read(tempDir.resolve("nonexistent.rbxproj"));
		assertThat(result).isNull();
	}

	@Test
	void read_returnsNullForNewerUnsupportedVersion() throws IOException {
		Path archive = archiveWithNoModels();
		bumpProjectJsonVersion(archive, RbxprojFile.CURRENT_VERSION + 1);

		assertThat(reader.read(archive)).isNull();
	}

	@Test
	void readMetadata_returnsEmptyForNewerUnsupportedVersion() throws IOException {
		Path archive = archiveWithNoModels();
		bumpProjectJsonVersion(archive, RbxprojFile.CURRENT_VERSION + 1);

		assertThat(reader.readMetadata(archive)).isEmpty();
	}

	// -----------------------------------------------------------------------
	// Model storage and retrieval
	// -----------------------------------------------------------------------

	@Test
	void write_copiesModelFileIntoArchive() throws IOException {
		Path archive = tempDir.resolve("model.rbxproj");
		setupSingleModel();

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long stlCount = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(stlCount).isEqualTo(1);
		}
	}

	@Test
	void write_placementsJsonReferencesStoredModel() throws IOException {
		Path archive = tempDir.resolve("placements.rbxproj");
		setupSingleModel();

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String placements = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY)));
			assertThat(placements).contains("models/");
			assertThat(placements).contains("part.stl");
			assertThat(placements).contains("\"type\" : \"model\"");
		}
	}

	@Test
	void read_createsModelViaFactoryWithOriginalName() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		IProjectModel returnedModel = mock(IProjectModel.class);
		when(projectFactory.createModel(isNull(), eq("part.stl"))).thenReturn(returnedModel);

		reader.read(archive);

		verify(projectFactory).createModel(null, "part.stl");
	}

	@Test
	void read_appliesTransformToLoadedModel() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		IProjectModel returnedModel = mock(IProjectModel.class);
		when(projectFactory.createModel(isNull(), eq("part.stl"))).thenReturn(returnedModel);

		reader.read(archive);

		verify(returnedModel).applyTransform(any(ModelTransformData.class));
	}

	@Test
	void read_setsExtruderOnLoadedModel() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		IProjectModel returnedModel = mock(IProjectModel.class);
		when(projectFactory.createModel(isNull(), eq("part.stl"))).thenReturn(returnedModel);

		reader.read(archive);

		verify(returnedModel).setExtruder(0);
	}

	@Test
	void read_addsLoadedModelToProject() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		IProjectModel returnedModel = mock(IProjectModel.class);
		when(projectFactory.createModel(isNull(), eq("part.stl"))).thenReturn(returnedModel);

		reader.read(archive);

		verify(loadedProject).addModel(returnedModel);
	}

	// -----------------------------------------------------------------------
	// Deduplication
	// -----------------------------------------------------------------------

	@Test
	void write_deduplicatesIdenticalModelFiles() throws IOException {
		Path archive = tempDir.resolve("dedup.rbxproj");
		Path sharedFile = createStlFile("shared.stl");
		IProjectModel model1 = modelMock(sharedFile);
		IProjectModel model2 = modelMock(sharedFile);
		when(project.getTopLevelModels()).thenReturn(List.of(model1, model2));

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long stlCount = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(stlCount).isEqualTo(1);
		}
	}

	@Test
	void write_storesBothFilesWhenContentDiffers() throws IOException {
		Path archive = tempDir.resolve("distinct.rbxproj");
		Path fileA = writeFile("a.stl", "solid a\nendsolid a");
		Path fileB = writeFile("b.stl", "solid b\nendsolid b");
		IProjectModel model1 = modelMock(fileA);
		IProjectModel model2 = modelMock(fileB);
		when(project.getTopLevelModels()).thenReturn(List.of(model1, model2));

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long stlCount = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(stlCount).isEqualTo(2);
		}
	}

	// -----------------------------------------------------------------------
	// Manifest
	// -----------------------------------------------------------------------

	@Test
	void write_manifestContainsOriginalFilenameAndHash() throws IOException {
		Path archive = tempDir.resolve("manifest.rbxproj");
		setupSingleModel();

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String manifest = new String(Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)));
			assertThat(manifest).contains("part.stl");
			assertThat(manifest).contains("contentHash");
			// SHA-256 hex = 64 chars
			assertThat(manifest).matches("(?s).*\"contentHash\"\\s*:\\s*\"[0-9a-f]{64}\".*");
		}
	}

	// -----------------------------------------------------------------------
	// Incremental model add/remove
	// -----------------------------------------------------------------------

	@Test
	void addModel_appendsNewManifestEntryAndCopiesFile() throws IOException {
		Path archive = archiveWithNoModels();
		IProjectModel toAdd = modelMock(createStlFile("added.stl"));

		ModelFileEntry entry = writer.addModel(archive, toAdd);

		assertThat(entry.originalName).isEqualTo("added.stl");
		verify(toAdd).setRbxprojEntryPath(entry.filePath);
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(entry.filePath))).isTrue();
			String manifest = new String(Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)));
			assertThat(manifest).contains("added.stl");
		}
	}

	@Test
	void addModel_returnsExistingEntryForIdenticalContent() throws IOException {
		Path archive = archiveWithNoModels();
		Path first = writeFile("first.stl", "solid shared\nendsolid shared");
		Path second = writeFile("second.stl", "solid shared\nendsolid shared");

		ModelFileEntry firstEntry = writer.addModel(archive, modelMock(first));
		ModelFileEntry secondEntry = writer.addModel(archive, modelMock(second));

		assertThat(secondEntry.filePath).isEqualTo(firstEntry.filePath);
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long stlCount = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(stlCount).isEqualTo(1);
		}
	}

	@Test
	void addModel_reusesStoredEntryWhenModelAlreadyCarriesContentHash() throws IOException {
		Path archive = archiveWithNoModels();
		Path original = writeFile("original.stl", "solid shared\nendsolid shared");
		ModelFileEntry stored = writer.addModel(archive, modelMock(original));

		IProjectModel reloaded = mock(IProjectModel.class);
		when(reloaded.getRbxprojContentHash()).thenReturn(stored.contentHash);

		ModelFileEntry entry = writer.addModel(archive, reloaded);

		assertThat(entry.filePath).isEqualTo(stored.filePath);
		verify(reloaded).setRbxprojEntryPath(stored.filePath);
		verify(reloaded, never()).getSourcePath();
	}

	@Test
	void addModel_appendsSecondEntryForDifferentContent() throws IOException {
		Path archive = archiveWithNoModels();
		Path fileA = writeFile("a.stl", "solid a\nendsolid a");
		Path fileB = writeFile("b.stl", "solid b\nendsolid b");

		ModelFileEntry entryA = writer.addModel(archive, modelMock(fileA));
		ModelFileEntry entryB = writer.addModel(archive, modelMock(fileB));

		assertThat(entryA.filePath).isNotEqualTo(entryB.filePath);
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			long stlCount = Files.walk(zip.getPath("models"))
					.filter(p -> p.toString().endsWith(".stl"))
					.count();
			assertThat(stlCount).isEqualTo(2);
		}
	}

	@Test
	void removeModel_leavesFileWhenStillReferencedByPlacement() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		String zipEntryPath = placementModelFile(archive);
		IProjectModel toRemove = mock(IProjectModel.class);
		when(toRemove.getRbxprojEntryPath()).thenReturn(zipEntryPath);

		boolean removed = writer.removeModel(archive, toRemove);

		assertThat(removed).isFalse();
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(zipEntryPath))).isTrue();
			String manifest = new String(Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)));
			assertThat(manifest).contains("part.stl");
		}
	}

	@Test
	void removeModel_deletesFileWhenNoLongerReferenced() throws IOException {
		Path archive = archiveWithNoModels();
		IProjectModel toAdd = modelMock(createStlFile("orphan.stl"));
		ModelFileEntry entry = writer.addModel(archive, toAdd);
		IProjectModel toRemove = mock(IProjectModel.class);
		when(toRemove.getRbxprojEntryPath()).thenReturn(entry.filePath);

		boolean removed = writer.removeModel(archive, toRemove);

		assertThat(removed).isTrue();
		verify(toRemove).setRbxprojEntryPath(null);
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(entry.filePath))).isFalse();
			String manifest = new String(Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)));
			assertThat(manifest).doesNotContain("orphan.stl");
		}
	}

	@Test
	void removeModel_preservesOtherManifestEntries() throws IOException {
		Path archive = archiveWithNoModels();
		ModelFileEntry keep = writer.addModel(archive, modelMock(createStlFile("keep.stl")));
		ModelFileEntry drop = writer.addModel(archive, modelMock(createStlFile("drop.stl")));
		IProjectModel toRemove = mock(IProjectModel.class);
		when(toRemove.getRbxprojEntryPath()).thenReturn(drop.filePath);

		writer.removeModel(archive, toRemove);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(keep.filePath))).isTrue();
			String manifest = new String(Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)));
			assertThat(manifest).contains("keep.stl").doesNotContain("drop.stl");
		}
	}

	@Test
	void removeModel_throwsWhenModelHasNoStoredEntry() throws IOException {
		Path archive = archiveWithNoModels();
		IProjectModel notStored = mock(IProjectModel.class);

		assertThrows(IllegalArgumentException.class, () -> writer.removeModel(archive, notStored));
	}

	// -----------------------------------------------------------------------
	// Project profiles
	// -----------------------------------------------------------------------

	@Test
	void write_writesEachProjectProfileToProfilesDirectory() throws IOException {
		Path archive = tempDir.resolve("profiles.rbxproj");
		RbxPrintProfile profile = sampleProfile("P7F3A9C21D4E8B6");
		when(project.getProfiles()).thenReturn(List.of(profile));

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.profileEntry("P7F3A9C21D4E8B6")))).isTrue();
		}
	}

	@Test
	void read_roundTripsProjectProfiles() throws IOException {
		Path archive = tempDir.resolve("profiles-read.rbxproj");
		RbxPrintProfile profile = sampleProfile("P7F3A9C21D4E8B6");
		when(project.getProfiles()).thenReturn(List.of(profile));
		writer.write(project, archive);

		reader.read(archive);

		verify(loadedProject).setProfiles(List.of(profile));
	}

	@Test
	void write_deletesProfileNoLongerInProjectOnResave() throws IOException {
		Path archive = tempDir.resolve("profile-delete.rbxproj");
		RbxPrintProfile profile = sampleProfile("P7F3A9C21D4E8B6");
		when(project.getProfiles()).thenReturn(List.of(profile));
		writer.write(project, archive);

		when(project.getProfiles()).thenReturn(List.of());
		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.profileEntry("P7F3A9C21D4E8B6")))).isFalse();
		}
	}

	@Test
	void read_hardFailsWhenSelectedProfileHeadTypeDisagreesWithProjectProfile() throws IOException {
		Path archive = tempDir.resolve("mismatch.rbxproj");
		RbxPrintProfile profile = sampleProfile("P7F3A9C21D4E8B6"); // headType RBX01-SM, see sampleProfile
		when(project.getProfiles()).thenReturn(List.of(profile));
		when(project.getSelectedProfile()).thenReturn(new ProfileRef("RBX01-DM", "P7F3A9C21D4E8B6"));
		writer.write(project, archive);

		assertThat(reader.read(archive)).isNull();
	}

	@Test
	void read_hardFailsWhenSelectedProfileNamesMissingProjectProfile() throws IOException {
		Path archive = tempDir.resolve("missing-ref.rbxproj");
		when(project.getSelectedProfile()).thenReturn(new ProfileRef("RBX01-SM", "P0000000000000"));
		writer.write(project, archive);

		assertThat(reader.read(archive)).isNull();
	}

	@Test
	void read_acceptsUnresolvableLibraryProfileReferenceAsSoftWarning() throws IOException {
		Path archive = tempDir.resolve("library-ref.rbxproj");
		when(project.getSelectedProfile()).thenReturn(new ProfileRef("RBX01-SM", "fine"));
		writer.write(project, archive);

		assertThat(reader.read(archive)).isSameAs(loadedProject);
	}

	// -----------------------------------------------------------------------
	// GCode write
	// -----------------------------------------------------------------------

	@Test
	void updateGcode_addsGcodeEntryToArchive() throws IOException {
		Path archive = archiveWithNoModels();
		Path gcodeFile = writeFile("out.gcode", "; layer 1\nG1 X10");
		writer.updateGcode(archive, gcodeFile, gcodeSettings(), sampleProfile("draft"));

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.GCODE_ENTRY))).isTrue();
		}
	}

	@Test
	void updateGcode_writesSettingsJson() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; g"), gcodeSettings(), sampleProfile("draft"));

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.GCODE_SETTINGS_ENTRY))).isTrue();
			String json = new String(Files.readAllBytes(zip.getPath(RbxprojFile.GCODE_SETTINGS_ENTRY)));
			assertThat(json).contains("RBX01").contains("RBX01-DM");
		}
	}

	@Test
	void updateGcode_writesResolvedProfileEntry() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; g"), gcodeSettings(), sampleProfile("draft"));

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			assertThat(Files.exists(zip.getPath(RbxprojFile.GCODE_PROFILE_ENTRY))).isTrue();
		}
	}

	@Test
	void updateGcode_replacesExistingGcode() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("first.gcode", "; first"), gcodeSettings(), sampleProfile("draft"));
		writer.updateGcode(archive, writeFile("second.gcode", "; second"), gcodeSettings(), sampleProfile("draft"));

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String content = new String(Files.readAllBytes(zip.getPath(RbxprojFile.GCODE_ENTRY)));
			assertThat(content).isEqualTo("; second");
		}
	}

	// -----------------------------------------------------------------------
	// Reader — GCode
	// -----------------------------------------------------------------------

	@Test
	void readGcode_extractsCorrectContent() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; layer 1"), gcodeSettings(), sampleProfile("draft"));

		Optional<Path> result = reader.readGcode(archive);

		assertThat(result).isPresent();
		assertThat(Files.readString(result.get())).isEqualTo("; layer 1");
	}

	@Test
	void readGcode_createsTheTempDirectoryWhenItDoesNotExistYet() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; layer 1"), gcodeSettings(), sampleProfile("draft"));
		RbxprojReader freshTempReader = new RbxprojReader(projectFactory, tempDir.resolve("not-yet-created"));

		Optional<Path> result = freshTempReader.readGcode(archive);

		assertThat(result).isPresent();
		assertThat(Files.readString(result.get())).isEqualTo("; layer 1");
	}

	@Test
	void readGcode_returnsEmptyWhenNoGcodeCached() throws IOException {
		Path archive = archiveWithNoModels();

		assertThat(reader.readGcode(archive)).isEmpty();
	}

	@Test
	void readGcodeSettings_returnsStoredSnapshot() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; g"), gcodeSettings(), sampleProfile("draft"));

		Optional<GcodeSettingsData> result = reader.readGcodeSettings(archive);

		assertThat(result).isPresent();
		assertThat(result.get().printerModelId()).isEqualTo("RBX01");
		assertThat(result.get().headTypeCode()).isEqualTo("RBX01-DM");
		assertThat(result.get().profileId()).isEqualTo("draft");
	}

	@Test
	void readGcodeSettings_returnsEmptyWhenNoneStored() throws IOException {
		Path archive = archiveWithNoModels();

		assertThat(reader.readGcodeSettings(archive)).isEmpty();
	}

	// -----------------------------------------------------------------------
	// Reader — geometry hash, gcode profile, model content
	// -----------------------------------------------------------------------

	@Test
	void readGeometryHash_matchesGeometryHasherOverStoredPlacementsAndManifest() throws IOException {
		Path archive = archiveWithOneModel("part.stl");

		Optional<String> result = reader.readGeometryHash(archive);

		assertThat(result).isPresent();
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			ObjectMapper mapper = new ObjectMapper();
			PlacementsData placements = mapper.readValue(
					Files.readAllBytes(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY)), PlacementsData.class);
			ModelsManifest manifest = mapper.readValue(
					Files.readAllBytes(zip.getPath(RbxprojFile.MODELS_MANIFEST_ENTRY)), ModelsManifest.class);
			assertThat(result.get()).isEqualTo(GeometryHasher.hash(placements, manifest));
		}
	}

	@Test
	void readGeometryHash_returnsEmptyForUnreadableArchive() {
		Path notAnArchive = tempDir.resolve("nonexistent.rbxproj");

		assertThat(reader.readGeometryHash(notAnArchive)).isEmpty();
	}

	@Test
	void write_returnsTheSameGeometryHashReadGeometryHashWouldDeriveIndependently() throws IOException {
		Path stlPath = createStlFile("part.stl");
		IProjectModel m = modelMock(stlPath);
		when(project.getTopLevelModels()).thenReturn(List.of(m));
		Path archive = tempDir.resolve(System.nanoTime() + ".rbxproj");

		String returnedHash = writer.write(project, archive);

		assertThat(returnedHash).isNotBlank();
		assertThat(returnedHash).isEqualTo(reader.readGeometryHash(archive).orElseThrow());
	}

	@Test
	void readGcodeProfile_returnsResolvedProfileStoredByUpdateGcode() throws IOException {
		Path archive = archiveWithNoModels();
		writer.updateGcode(archive, writeFile("out.gcode", "; g"), gcodeSettings(), sampleProfile("draft"));

		Optional<RbxPrintProfile> result = reader.readGcodeProfile(archive);

		assertThat(result).isPresent();
		assertThat(result.get().getId()).isEqualTo("draft");
	}

	@Test
	void readGcodeProfile_returnsEmptyWhenNoneStored() throws IOException {
		Path archive = archiveWithNoModels();

		assertThat(reader.readGcodeProfile(archive)).isEmpty();
	}

	@Test
	void readModelContent_returnsStoredModelBytes() throws IOException {
		Path archive = archiveWithOneModel("part.stl");
		String entryPath = placementModelFile(archive);

		Optional<byte[]> result = reader.readModelContent(archive, entryPath);

		assertThat(result).isPresent();
		assertThat(new String(result.get(), StandardCharsets.UTF_8))
				.isEqualTo("solid part.stl\nendsolid part.stl");
	}

	@Test
	void readModelContent_returnsEmptyForUnknownEntry() throws IOException {
		Path archive = archiveWithNoModels();

		assertThat(reader.readModelContent(archive, "models/does-not-exist.stl")).isEmpty();
	}

	// -----------------------------------------------------------------------
	// Groups
	// -----------------------------------------------------------------------

	@Test
	void write_nestedGroupAppearsInPlacementsJson() throws IOException {
		Path archive = tempDir.resolve("groups.rbxproj");
		ModelTransformData groupTransform = new ModelTransformData(5, 0, 5, 1, 1, 1, 0, 0, 0);
		IProjectModel leaf1 = modelMock(createStlFile("leaf1.stl"));
		IProjectModel leaf2 = modelMock(createStlFile("leaf2.stl"));
		IProjectModel group = mock(IProjectModel.class);
		when(group.getChildren()).thenReturn(List.of(leaf1, leaf2));
		when(group.getLeafModels()).thenReturn(Set.of(leaf1, leaf2));
		when(group.getTransform()).thenReturn(groupTransform);
		when(project.getTopLevelModels()).thenReturn(List.of(group));

		writer.write(project, archive);

		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			String placements = new String(Files.readAllBytes(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY)));
			assertThat(placements).contains("\"type\" : \"group\"");
			assertThat(placements).contains("leaf1.stl");
			assertThat(placements).contains("leaf2.stl");
		}
	}

	@Test
	void read_rebuildsNestedGroupViaFactory() throws Exception {
		Path archive = tempDir.resolve("groups-read.rbxproj");
		ModelTransformData groupTransform = new ModelTransformData(5, 0, 5, 1, 1, 1, 0, 0, 0);
		IProjectModel leaf1 = modelMock(createStlFile("leaf1.stl"));
		IProjectModel leaf2 = modelMock(createStlFile("leaf2.stl"));
		IProjectModel group = mock(IProjectModel.class);
		when(group.getChildren()).thenReturn(List.of(leaf1, leaf2));
		when(group.getLeafModels()).thenReturn(Set.of(leaf1, leaf2));
		when(group.getTransform()).thenReturn(groupTransform);
		when(project.getTopLevelModels()).thenReturn(List.of(group));
		writer.write(project, archive);

		IProjectModel childA = mock(IProjectModel.class);
		IProjectModel childB = mock(IProjectModel.class);
		when(projectFactory.createModel(isNull(), anyString())).thenReturn(childA, childB);
		IProjectModel rebuiltGroup = mock(IProjectModel.class);
		when(projectFactory.createGroup(anyList(), any(), any())).thenReturn(rebuiltGroup);

		reader.read(archive);

		verify(projectFactory).createGroup(eq(List.of(childA, childB)), any(ModelTransformData.class), eq(GroupOrigin.SPLIT));
		verify(loadedProject).addModel(rebuiltGroup);
	}

	// -----------------------------------------------------------------------
	// Helpers
	// -----------------------------------------------------------------------

	private void setupSingleModel() throws IOException {
		Path stlPath = createStlFile("part.stl");
		when(model.getSourcePath()).thenReturn(stlPath);
		when(model.getLeafModels()).thenReturn(Set.of(model));
		when(model.getChildren()).thenReturn(List.of());
		when(model.getModelName()).thenReturn("part");
		when(model.getExtruder()).thenReturn(0);
		when(model.getTransform()).thenReturn(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		when(project.getTopLevelModels()).thenReturn(List.of(model));
	}

	private IProjectModel modelMock(Path sourcePath) {
		IProjectModel m = mock(IProjectModel.class);
		when(m.getSourcePath()).thenReturn(sourcePath);
		when(m.getLeafModels()).thenReturn(Set.of(m));
		when(m.getChildren()).thenReturn(List.of());
		when(m.getModelName()).thenReturn(sourcePath.getFileName().toString());
		when(m.getExtruder()).thenReturn(0);
		when(m.getTransform()).thenReturn(new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0));
		return m;
	}

	private Path archiveWithNoModels() throws IOException {
		Path archive = tempDir.resolve(System.nanoTime() + ".rbxproj");
		writer.write(project, archive);
		return archive;
	}

	private Path archiveWithOneModel(String filename) throws IOException {
		Path stlPath = createStlFile(filename);
		IProjectModel m = modelMock(stlPath);
		when(project.getTopLevelModels()).thenReturn(List.of(m));
		Path archive = tempDir.resolve(System.nanoTime() + ".rbxproj");
		writer.write(project, archive);
		when(project.getTopLevelModels()).thenReturn(List.of()); // reset
		return archive;
	}

	private String placementModelFile(Path archive) throws IOException {
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			PlacementsData placements = new ObjectMapper()
					.readValue(Files.readAllBytes(zip.getPath(RbxprojFile.PLACEMENTS_JSON_ENTRY)), PlacementsData.class);
			return ((ModelPlacementNode) placements.placements.get(0)).modelFile;
		}
	}

	private Path createStlFile(String name) throws IOException {
		return writeFile(name, "solid " + name + "\nendsolid " + name);
	}

	private Path writeFile(String name, String content) throws IOException {
		Path file = tempDir.resolve(name);
		Files.writeString(file, content, StandardCharsets.UTF_8);
		return file;
	}

	private GcodeSettingsData gcodeSettings() {
		return new GcodeSettingsData(RbxprojFile.GCODE_SETTINGS_VERSION, "2026-08-16T09:00:00Z",
				"RBX01", "RBX01-DM", "draft", "sha256:profile", "sha256:test", List.of(), false,
				new EngineInfo("5.13.0", "abc123"));
	}

	private RbxPrintProfile sampleProfile(String id) {
		return new RbxPrintProfile(id, "Sample", "RBX01-SM", Map.of("layer_height", 0.2), List.of(), Map.of());
	}

	/** Rewrites {@code project.json}'s {@code version} field directly, bypassing the writer, to test the reader's version guard. */
	private void bumpProjectJsonVersion(Path archive, int version) throws IOException {
		try (FileSystem zip = FileSystems.newFileSystem(archive)) {
			Path entry = zip.getPath(RbxprojFile.PROJECT_JSON_ENTRY);
			String json = new String(Files.readAllBytes(entry), StandardCharsets.UTF_8);
			String rewritten = json.replaceFirst("\"version\"\\s*:\\s*\\d+", "\"version\" : " + version);
			Files.write(entry, rewritten.getBytes(StandardCharsets.UTF_8));
		}
	}
}
