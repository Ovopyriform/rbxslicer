package org.rbxslicer.project.manager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.RbxprojWriter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.data.ProjectMetadata;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;

/**
 * Opens, creates, and tracks {@code .rbxproj} projects in the context of a
 * {@link RegisteredPrinter}. Per the product brief: "Each printer has its own projects list.
 * Opening a project always happens in the context of a specific printer. Projects can't float
 * free."
 *
 * <p>Built entirely against {@link IProjectFactory}/{@link IProjectReader} — no implementation of
 * either exists yet anywhere in rbxslicer (see {@code rbxslicer-project}'s {@code CLAUDE.md}), so
 * {@link #createProject}/{@link #openProject} become usable once a caller wires in real ones.
 * {@link #registerExistingProject} works today regardless, since it only needs
 * {@link IProjectReader#readMetadata}.
 *
 * <p>Not thread-safe — call from a single thread (e.g. the FX Application Thread), same
 * expectation {@link org.rbxslicer.project.RbxprojReader} already documents for its own I/O.
 */
public class ProjectManager {

	private static final Logger LOGGER = LogManager.getLogger();

	private final IProjectFactory projectFactory;
	private final IProjectReader projectReader;
	private final RbxprojWriter projectWriter;
	private final ProjectRegistryStore store;

	private final ObservableList<ProjectSummary> projects = FXCollections.observableArrayList();
	private final ObservableList<ProjectSummary> unmodifiableProjects = FXCollections.unmodifiableObservableList(projects);

	/** Current summary for every in-memory {@link IProject} created/opened via this manager. */
	private final Map<IProject, ProjectSummary> liveProjects = new IdentityHashMap<>();

	public ProjectManager(IProjectFactory projectFactory, IProjectReader projectReader,
			RbxprojWriter projectWriter, ProjectRegistryStore store) {
		this.projectFactory = projectFactory;
		this.projectReader = projectReader;
		this.projectWriter = projectWriter;
		this.store = store;
		restore();
	}

	private void restore() {
		if (store == null)
			return;

		for (PersistedProjectRef ref : store.load()) {
			Path path = Path.of(ref.getPath());
			if (!Files.exists(path)) {
				LOGGER.warn("Skipping persisted project ref — file no longer exists: {}", path);
				continue;
			}
			projects.add(new ProjectSummary(ref.getPrinterId(), path, ref.getProjectName(), ref.getLastModified()));
		}
	}

	/**
	 * Creates a new, unsaved project in the context of {@code printer}. Shows up immediately in
	 * {@link #getProjectsForPrinter(RegisteredPrinter)} with a {@code null} path, matching the
	 * "unsaved" project state the UI shows before the first save.
	 *
	 * @param printer     the printer this project belongs to
	 * @param projectName initial display name
	 * @return the new project — {@link IProject#getProjectPath()} is {@code null} until the first {@link #saveProject}
	 */
	public IProject createProject(RegisteredPrinter printer, String projectName) {
		IProject project = projectFactory.create();
		project.setProjectName(projectName);
		track(project, printer.getIdentity(), null, projectName, null);
		return project;
	}

	/**
	 * Loads a {@code .rbxproj} archive in the context of {@code printer} and registers it in that
	 * printer's project list.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @param printer     the printer this project is being opened against
	 * @return the loaded project, or {@code null} if loading failed (see {@link IProjectReader#read})
	 */
	public IProject openProject(Path rbxprojPath, RegisteredPrinter printer) {
		IProject project = projectReader.read(rbxprojPath);
		if (project == null)
			return null;

		track(project, printer.getIdentity(), rbxprojPath, project.getProjectName(), Instant.now().toString());
		return project;
	}

	/**
	 * Adds a known {@code .rbxproj} file to {@code printer}'s project list without fully loading
	 * it — reads only {@code project.json} via {@link IProjectReader#readMetadata}. Useful for
	 * populating a printer's project list before an {@link IProjectFactory}/model-loading
	 * pipeline exists.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @param printer     the printer this project belongs to
	 * @return {@code true} if the file's metadata was read and registered
	 */
	public boolean registerExistingProject(Path rbxprojPath, RegisteredPrinter printer) {
		Optional<ProjectMetadata> metadata = projectReader.readMetadata(rbxprojPath);
		if (metadata.isEmpty())
			return false;

		String printerId = printer.getIdentity();
		removeStaleEntry(printerId, rbxprojPath);
		projects.add(new ProjectSummary(printerId, rbxprojPath, metadata.get().projectName, metadata.get().lastModified));
		persist();
		return true;
	}

	/**
	 * Saves {@code project} to its current {@link IProject#getProjectPath()}.
	 *
	 * @param project a project previously returned by {@link #createProject} or {@link #openProject}
	 * @throws IllegalStateException if {@code project} was not created/opened via this manager, or has no path yet
	 * @throws IOException           if the write fails
	 */
	public void saveProject(IProject project) throws IOException {
		ProjectSummary current = requireTracked(project);

		Path path = project.getProjectPath();
		if (path == null)
			throw new IllegalStateException("Project has no path — use saveProjectAs for a new project: " + project.getProjectName());

		projectWriter.write(project, path);
		track(project, current.getPrinterId(), path, project.getProjectName(), Instant.now().toString());
	}

	/**
	 * Saves {@code project} to {@code newPath}, associating it with {@code printer} going forward
	 * (may differ from whichever printer it was originally created/opened against).
	 *
	 * @throws IOException if the write fails
	 */
	public void saveProjectAs(IProject project, Path newPath, RegisteredPrinter printer) throws IOException {
		project.setProjectPath(newPath);
		projectWriter.write(project, newPath);
		track(project, printer.getIdentity(), newPath, project.getProjectName(), Instant.now().toString());
	}

	/**
	 * Stops tracking {@code project} as open. Does not touch the persisted project-list registry
	 * or the file on disk.
	 */
	public void closeProject(IProject project) {
		liveProjects.remove(project);
	}

	/**
	 * Removes {@code summary} from its printer's project list. Never deletes the underlying file.
	 */
	public void forgetProject(ProjectSummary summary) {
		if (projects.remove(summary))
			persist();
	}

	/** @return unmodifiable view of every known project, across all printers */
	public ObservableList<ProjectSummary> getAllProjects() {
		return unmodifiableProjects;
	}

	/** @return live-filtered view of {@code printer}'s known projects */
	public FilteredList<ProjectSummary> getProjectsForPrinter(RegisteredPrinter printer) {
		String printerId = printer.getIdentity();
		return new FilteredList<>(unmodifiableProjects, summary -> summary.getPrinterId().equals(printerId));
	}

	private ProjectSummary requireTracked(IProject project) {
		ProjectSummary summary = liveProjects.get(project);
		if (summary == null)
			throw new IllegalStateException("Project was not created or opened via this ProjectManager: " + project.getProjectName());
		return summary;
	}

	/** Replaces {@code project}'s current summary (if any) and any stale non-live entry at the same path. */
	private void track(IProject project, String printerId, Path path, String projectName, String lastModified) {
		ProjectSummary old = liveProjects.get(project);
		if (old != null)
			projects.remove(old);
		if (path != null)
			removeStaleEntry(printerId, path);

		ProjectSummary summary = new ProjectSummary(printerId, path, projectName, lastModified);
		projects.add(summary);
		liveProjects.put(project, summary);
		persist();
	}

	private void removeStaleEntry(String printerId, Path path) {
		projects.removeIf(s -> path.equals(s.getPath()) && printerId.equals(s.getPrinterId()));
	}

	private void persist() {
		if (store == null)
			return;

		List<PersistedProjectRef> refs = new ArrayList<>();
		for (ProjectSummary summary : projects) {
			if (summary.getPath() == null)
				continue; // nothing to point at after restart until the first save

			refs.add(new PersistedProjectRef(summary.getPrinterId(), summary.getPath().toString(),
					summary.getProjectName(), summary.getLastModified()));
		}
		store.save(refs);
	}
}
