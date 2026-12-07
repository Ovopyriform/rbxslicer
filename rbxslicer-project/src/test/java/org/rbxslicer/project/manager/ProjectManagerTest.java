package org.rbxslicer.project.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.api.IProjectWriter;
import org.rbxslicer.project.data.ProjectMetadata;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectManagerTest {

	@TempDir
	Path tempDir;

	@Mock IProjectFactory projectFactory;
	@Mock IProjectReader projectReader;
	@Mock IProjectWriter projectWriter;
	@Mock RegisteredPrinter printerA;
	@Mock RegisteredPrinter printerB;
	@Mock IProject project;

	private FakeStore store;
	private ProjectManager manager;

	/** The project loaded in {@code manager}'s active session for {@code printer}, read on that session's thread. */
	private static IProject activeProject(ProjectManager manager, RegisteredPrinter printer) {
		ProjectSession session = manager.getActiveSession(printer);
		return session == null ? null : session.call(p -> p);
	}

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

		ProjectSession created = manager.createProject(printerA, "My Project");

		assertThat(created.<IProject>call(p -> p)).isSameAs(project);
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

		ProjectSession opened = manager.openProject(path, printerA);

		assertThat(opened.<IProject>call(p -> p)).isSameAs(project);
		assertThat(manager.getProjectsForPrinter(printerA)).extracting(ProjectSummary::getPath)
				.containsExactly(path);
	}

	@Test
	void openProject_readerReturnsNull_registersNothing() {
		Path path = tempDir.resolve("broken.rbxproj");
		when(projectReader.read(path)).thenReturn(null);

		ProjectSession opened = manager.openProject(path, printerA);

		assertThat(opened).isNull();
		assertThat(manager.getAllProjects()).isEmpty();
	}

	@Test
	void saveProject_onSessionNotFromThisManager_throws() {
		ProjectManager other = new ProjectManager(projectFactory, projectReader, projectWriter, new FakeStore());
		when(projectFactory.create()).thenReturn(project);
		ProjectSession foreign = other.createProject(printerA, "Foreign");

		assertThatThrownBy(() -> manager.saveProject(foreign))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveProject_onProjectWithNoPath_throws() {
		when(projectFactory.create()).thenReturn(project);
		ProjectSession unsaved = manager.createProject(printerA, "Unsaved");
		when(project.getProjectPath()).thenReturn(null);

		assertThatThrownBy(() -> manager.saveProject(unsaved))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void saveProject_writesArchive_andPersistsUpdatedEntry() throws Exception {
		when(projectFactory.create()).thenReturn(project);
		ProjectSession session = manager.createProject(printerA, "My Project");

		Path path = tempDir.resolve("my-project.rbxproj");
		when(project.getProjectPath()).thenReturn(path);
		when(project.getProjectName()).thenReturn("My Project");

		manager.saveProject(session);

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
				new ProjectMetadata(2, "Existing", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));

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
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", missing.toString(), "Gone", "2026-01-01T00:00:00Z", false)));

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getAllProjects()).isEmpty();
	}

	@Test
	void restore_keepsPersistedRefWhoseFileStillExists() throws Exception {
		Path path = tempDir.resolve("still-here.rbxproj");
		Files.createFile(path);
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", path.toString(), "Still Here", "2026-01-01T00:00:00Z", false)));

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getAllProjects()).extracting(ProjectSummary::getProjectName)
				.containsExactly("Still Here");
	}

	@Test
	void restore_eagerlyLoadsRefMarkedActive() throws Exception {
		Path path = tempDir.resolve("active.rbxproj");
		Files.createFile(path);
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", path.toString(), "Active", "2026-01-01T00:00:00Z", true)));
		when(projectReader.read(path)).thenReturn(project);

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(activeProject(restored, printerA)).isSameAs(project);
	}

	@Test
	void restore_activeRefFailsToLoad_leavesNoActiveProject() throws Exception {
		Path path = tempDir.resolve("broken-active.rbxproj");
		Files.createFile(path);
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(new PersistedProjectRef("printer-a", path.toString(), "Broken", "2026-01-01T00:00:00Z", true)));
		when(projectReader.read(path)).thenReturn(null);

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getActiveSession(printerA)).isNull();
		assertThat(restored.getAllProjects()).extracting(ProjectSummary::getProjectName).containsExactly("Broken");
	}

	@Test
	void setActiveProject_loadsArchive_andLeavesPreviousActiveLive() throws Exception {
		Path pathOne = tempDir.resolve("one.rbxproj");
		Files.createFile(pathOne);
		Path pathTwo = tempDir.resolve("two.rbxproj");
		Files.createFile(pathTwo);
		when(projectReader.readMetadata(pathOne)).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		when(projectReader.readMetadata(pathTwo)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Two", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(pathOne, printerA);
		manager.registerExistingProject(pathTwo, printerA);
		ProjectSummary summaryOne = manager.getProjectsForPrinter(printerA).get(0);
		ProjectSummary summaryTwo = manager.getProjectsForPrinter(printerA).get(1);

		IProject projectOne = org.mockito.Mockito.mock(IProject.class);
		IProject projectTwo = org.mockito.Mockito.mock(IProject.class);
		when(projectReader.read(pathOne)).thenReturn(projectOne);
		when(projectReader.read(pathTwo)).thenReturn(projectTwo);

		ProjectSession sessionOne = manager.setActiveProject(printerA, summaryOne);
		assertThat(activeProject(manager, printerA)).isSameAs(projectOne);

		manager.setActiveProject(printerA, summaryTwo);
		assertThat(activeProject(manager, printerA)).isSameAs(projectTwo);

		// the previous project is no longer shown, but it stays live: still loaded, not re-read, not closed
		assertThat(sessionOne.isLoaded()).isTrue();
		assertThat(sessionOne.isClosed()).isFalse();
		assertThat(manager.getSession(summaryOne)).isSameAs(sessionOne);
		manager.setActiveProject(printerA, summaryOne);
		assertThat(activeProject(manager, printerA)).isSameAs(projectOne);
		verify(projectReader, org.mockito.Mockito.times(1)).read(pathOne);
	}

	@Test
	void setActiveProject_unreadableArchive_throwsAndKeepsPreviousActive() throws Exception {
		Path path = tempDir.resolve("good.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(path)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Good", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(path, printerA);
		ProjectSummary summary = manager.getProjectsForPrinter(printerA).get(0);
		when(projectReader.read(path)).thenReturn(project);
		manager.setActiveProject(printerA, summary);

		Path badPath = tempDir.resolve("bad.rbxproj");
		Files.createFile(badPath);
		when(projectReader.readMetadata(badPath)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Bad", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(badPath, printerA);
		ProjectSummary badSummary = manager.getProjectsForPrinter(printerA).get(1);
		when(projectReader.read(badPath)).thenReturn(null);

		assertThatThrownBy(() -> manager.setActiveProject(printerA, badSummary))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(activeProject(manager, printerA)).isSameAs(project);
	}

	@Test
	void closeProject_activatesNextEntry_andLeavesRegistryUntouched() throws Exception {
		Path pathOne = tempDir.resolve("one.rbxproj");
		Files.createFile(pathOne);
		Path pathTwo = tempDir.resolve("two.rbxproj");
		Files.createFile(pathTwo);
		when(projectReader.readMetadata(pathOne)).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		when(projectReader.readMetadata(pathTwo)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Two", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(pathOne, printerA);
		manager.registerExistingProject(pathTwo, printerA);
		ProjectSummary summaryOne = manager.getProjectsForPrinter(printerA).get(0);

		IProject projectOne = org.mockito.Mockito.mock(IProject.class);
		IProject projectTwo = org.mockito.Mockito.mock(IProject.class);
		when(projectReader.read(pathOne)).thenReturn(projectOne);
		when(projectReader.read(pathTwo)).thenReturn(projectTwo);
		ProjectSession sessionOne = manager.setActiveProject(printerA, summaryOne);

		manager.closeProject(sessionOne);

		assertThat(sessionOne.isClosed()).isTrue();
		assertThat(activeProject(manager, printerA)).isSameAs(projectTwo);
		assertThat(manager.getProjectsForPrinter(printerA)).hasSize(2); // registry untouched
	}

	@Test
	void closeProject_lastEntry_leavesNoActiveProject() throws Exception {
		Path path = tempDir.resolve("only.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(path)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Only", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(path, printerA);
		ProjectSummary summary = manager.getProjectsForPrinter(printerA).get(0);
		when(projectReader.read(path)).thenReturn(project);
		ProjectSession session = manager.setActiveProject(printerA, summary);

		manager.closeProject(session);

		assertThat(manager.getActiveSession(printerA)).isNull();
		assertThat(manager.getProjectsForPrinter(printerA)).hasSize(1); // registry untouched
	}

	@Test
	void forgetProject_onActiveProject_activatesNextEntry_andRemovesFromRegistry() throws Exception {
		Path pathOne = tempDir.resolve("one.rbxproj");
		Files.createFile(pathOne);
		Path pathTwo = tempDir.resolve("two.rbxproj");
		Files.createFile(pathTwo);
		when(projectReader.readMetadata(pathOne)).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		when(projectReader.readMetadata(pathTwo)).thenReturn(Optional.of(
				new ProjectMetadata(2, "Two", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(pathOne, printerA);
		manager.registerExistingProject(pathTwo, printerA);
		ProjectSummary summaryOne = manager.getProjectsForPrinter(printerA).get(0);

		IProject projectOne = org.mockito.Mockito.mock(IProject.class);
		IProject projectTwo = org.mockito.Mockito.mock(IProject.class);
		when(projectReader.read(pathOne)).thenReturn(projectOne);
		when(projectReader.read(pathTwo)).thenReturn(projectTwo);
		manager.setActiveProject(printerA, summaryOne);

		manager.forgetProject(summaryOne);

		assertThat(activeProject(manager, printerA)).isSameAs(projectTwo);
		assertThat(manager.getProjectsForPrinter(printerA)).hasSize(1);
	}

	@Test
	void forgetProject_closesItsSession() throws Exception {
		Path path = tempDir.resolve("one.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(path)).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(path, printerA);
		ProjectSummary summary = manager.getProjectsForPrinter(printerA).get(0);
		ProjectSession session = manager.getSession(summary);

		manager.forgetProject(summary);

		assertThat(session.isClosed()).isTrue();
		assertThat(manager.getSession(summary)).isNull();
	}

	@Test
	void registerExistingProject_alreadyOpen_keepsItsIdAndLiveSession() throws Exception {
		Path path = tempDir.resolve("one.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(path)).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(path, printerA);
		ProjectSummary first = manager.getProjectsForPrinter(printerA).get(0);
		ProjectSession session = manager.getSession(first);

		manager.registerExistingProject(path, printerA);

		assertThat(manager.getProjectsForPrinter(printerA)).hasSize(1);
		assertThat(manager.getProjectsForPrinter(printerA).get(0).getId()).isEqualTo(first.getId());
		assertThat(manager.getSession(first.getId())).isSameAs(session);
		assertThat(session.isClosed()).isFalse();
	}

	@Test
	void releasePrinter_closesItsSessions_keepsRegistry_andLeavesOtherPrintersAlone() throws Exception {
		Path pathA = tempDir.resolve("a.rbxproj");
		Files.createFile(pathA);
		Path pathB = tempDir.resolve("b.rbxproj");
		Files.createFile(pathB);
		when(projectReader.readMetadata(pathA)).thenReturn(Optional.of(
				new ProjectMetadata(2, "A", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		when(projectReader.readMetadata(pathB)).thenReturn(Optional.of(
				new ProjectMetadata(2, "B", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		manager.registerExistingProject(pathA, printerA);
		manager.registerExistingProject(pathB, printerB);
		when(projectReader.read(pathA)).thenReturn(project);
		when(projectReader.read(pathB)).thenReturn(org.mockito.Mockito.mock(IProject.class));
		ProjectSession sessionA = manager.setActiveProject(printerA, manager.getProjectsForPrinter(printerA).get(0));
		ProjectSession sessionB = manager.setActiveProject(printerB, manager.getProjectsForPrinter(printerB).get(0));

		manager.releasePrinter("printer-a");

		assertThat(sessionA.isClosed()).isTrue();
		assertThat(manager.getActiveSession(printerA)).isNull();
		assertThat(manager.getProjectsForPrinter(printerA)).hasSize(1); // list kept
		assertThat(sessionB.isClosed()).isFalse();
		assertThat(manager.getActiveSession(printerB)).isSameAs(sessionB);
	}

	@Test
	void registerExistingProject_onAnotherPrinter_movesTheFile_soItIsNeverListedTwice() throws Exception {
		Path path = tempDir.resolve("one.rbxproj");
		Files.createFile(path);
		when(projectReader.readMetadata(any())).thenReturn(Optional.of(
				new ProjectMetadata(2, "One", "2026-01-01T00:00:00Z", "RBX01", null, null, null)));
		when(projectReader.read(path)).thenReturn(project);
		manager.registerExistingProject(path, printerA);
		ProjectSession onA = manager.setActiveProject(printerA, manager.getProjectsForPrinter(printerA).get(0));
		Path link = createSymbolicLinkOrAbort(tempDir.resolve("link.rbxproj"), path);

		manager.registerExistingProject(link, printerB);

		assertThat(manager.getAllProjects()).extracting(ProjectSummary::getPrinterId).containsExactly("printer-b");
		assertThat(manager.findProject(path)).isPresent();
		assertThat(onA.isClosed()).isTrue();
		assertThat(manager.getActiveSession(printerA)).isNull();
	}

	@Test
	void restore_fileListedOnTwoPrinters_keepsOnlyTheActiveEntry() throws Exception {
		Path path = tempDir.resolve("twice.rbxproj");
		Files.createFile(path);
		FakeStore preloaded = new FakeStore();
		preloaded.saves.add(List.of(
				new PersistedProjectRef("printer-a", path.toString(), "Twice", "2026-01-01T00:00:00Z", false),
				new PersistedProjectRef("printer-b", path.toString(), "Twice", "2026-01-01T00:00:00Z", true)));
		when(projectReader.read(path)).thenReturn(project);

		ProjectManager restored = new ProjectManager(projectFactory, projectReader, projectWriter, preloaded);

		assertThat(restored.getAllProjects()).extracting(ProjectSummary::getPrinterId).containsExactly("printer-b");
		assertThat(activeProject(restored, printerB)).isSameAs(project);
	}

	/**
	 * Creates a symbolic link, aborting (skipping) the test where the OS refuses — Windows needs
	 * Developer Mode or an elevated process to create one.
	 */
	private static Path createSymbolicLinkOrAbort(Path link, Path target) throws Exception {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (FileSystemException | UnsupportedOperationException e) {
			return Assumptions.abort("Symbolic links unavailable here: " + e.getMessage());
		}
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
