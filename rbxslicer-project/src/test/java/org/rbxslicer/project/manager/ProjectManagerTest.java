package org.rbxslicer.project.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.ProjectMetadata;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectManagerTest {

	@TempDir
	Path tempDir;

	@Mock IProjectFactory projectFactory;
	@Mock IProjectReader projectReader;
	@Mock RbxprojWriter projectWriter;
	@Mock RegisteredPrinter printerA;
	@Mock RegisteredPrinter printerB;
	@Mock IProject project;

	private FakeStore store;
	private ProjectManager manager;

	@BeforeEach
	void setUp() {
		when(printerA.getIdentity()).thenReturn("printer-a");
		when(printerB.getIdentity()).thenReturn("printer-b");

		store = new FakeStore();
		manager = new ProjectManager(projectFactory, projectReader, projectWriter, store);
	}

	@Test
	void createProject_associatesWithGivenPrinterOnly() {
		when(projectFactory.create()).thenReturn(project);

		IProject created = manager.createProject(printerA, "My Project");

		assertThat(created).isSameAs(project);
		verify(project).setProjectName("My Project");
		assertThat(manager.getProjectsForPrinter(printerA)).extracting(ProjectSummary::getProjectName)
				.containsExactly("My Project");
		assertThat(manager.getProjectsForPrinter(printerB)).isEmpty();
	}

	@Test
	void openProject_delegatesToReader_andRegistersUnderPrinter() {
		Path path = tempDir.resolve("existing.rbxproj");
		when(projectReader.read(path)).thenReturn(project);
		when(project.getProjectName()).thenReturn("Loaded Project");

		IProject opened = manager.openProject(path, printerA);

		assertThat(opened).isSameAs(project);
		assertThat(manager.getProjectsForPrinter(printerA)).extracting(ProjectSummary::getPath)
				.containsExactly(path);
	}

	@Test
	void openProject_readerReturnsNull_registersNothing() {
		Path path = tempDir.resolve("broken.rbxproj");
		when(projectReader.read(path)).thenReturn(null);

		IProject opened = manager.openProject(path, printerA);

		assertThat(opened).isNull();
		assertThat(manager.getAllProjects()).isEmpty();
	}

	@Test
	void saveProject_onUntrackedProject_throws() {
		assertThatThrownBy(() -> manager.saveProject(project))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveProject_onProjectWithNoPath_throws() {
		when(projectFactory.create()).thenReturn(project);
		manager.createProject(printerA, "Unsaved");
		when(project.getProjectPath()).thenReturn(null);

		assertThatThrownBy(() -> manager.saveProject(project))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveProject_writesArchive_andPersistsUpdatedEntry() throws Exception {
		when(projectFactory.create()).thenReturn(project);
		manager.createProject(printerA, "My Project");

		Path path = tempDir.resolve("my-project.rbxproj");
		when(project.getProjectPath()).thenReturn(path);
		when(project.getProjectName()).thenReturn("My Project");

		manager.saveProject(project);

		verify(projectWriter).write(project, path);
		assertThat(manager.getProjectsForPrinter(printerA)).extracting(ProjectSummary::getPath)
				.containsExactly(path);
		assertThat(store.saves).isNotEmpty();
		assertThat(store.saves.get(store.saves.size() - 1)).extracting(PersistedProjectRef::getPath)
				.containsExactly(path.toString());
	}

	@Test
	void forgetProject_removesFromRegistry_butNotFromDisk() throws Exception {
		Path path = tempDir.resolve("existing.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(path)).thenReturn(Optional.of(
				new ProjectMetadata(1, "Existing", "2026-01-01T00:00:00Z", null)));

		manager.registerExistingProject(path, printerA);
		ProjectSummary summary = manager.getProjectsForPrinter(printerA).get(0);

		manager.forgetProject(summary);

		assertThat(manager.getAllProjects()).isEmpty();
		assertThat(Files.exists(path)).isTrue();
	}

	@Test
	void restore_skipsPersistedRefWhoseFileNoLongerExists() {
		Path missing = tempDir.resolve("gone.rbxproj");
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", missing.toString(), "Gone", "2026-01-01T00:00:00Z")));

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getAllProjects()).isEmpty();
	}

	@Test
	void restore_keepsPersistedRefWhoseFileStillExists() throws Exception {
		Path path = tempDir.resolve("still-here.rbxproj");
		Files.createFile(path);
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", path.toString(), "Still Here", "2026-01-01T00:00:00Z")));

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getAllProjects()).extracting(ProjectSummary::getProjectName)
				.containsExactly("Still Here");
	}

	/** Records every {@link #save} call, and seeds {@link #load()} from the most recent one. */
	private static final class FakeStore implements ProjectRegistryStore {
		final List<List<PersistedProjectRef>> saves = new ArrayList<>();

		@Override
		public List<PersistedProjectRef> load() {
			return saves.isEmpty() ? List.of() : saves.get(saves.size() - 1);
		}

		@Override
		public void save(List<PersistedProjectRef> refs) {
			saves.add(List.copyOf(refs));
		}
	}
}
