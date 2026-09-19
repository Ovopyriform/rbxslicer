package org.rbxslicer.project.manager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.RbxProjectFactory;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.project.api.IProjectWriter;
import org.rbxslicer.project.data.ProjectMetadata;

import jakarta.inject.Singleton;

/**
 * Opens, creates, and tracks {@code .rbxproj} projects in the context of a
 * {@link RegisteredPrinter}. Per the product brief: "Each printer has its own projects list.
 * Opening a project always happens in the context of a specific printer. Projects can't float
 * free."
 *
 * <p>Built entirely against {@link IProjectFactory}/{@link IProjectReader} — a caller wires in
 * {@link RbxProjectFactory}/{@link RbxprojReader} (this module's own concrete implementations) to
 * make {@link #createProject}/{@link #openProject} usable. {@link #registerExistingProject} works
 * regardless, since it only needs {@link IProjectReader#readMetadata}.
 *
 * <p><b>Open vs. active.</b> A project is <i>open</i> once it has a {@link ProjectSummary} in the
 * registry ({@link #getAllProjects()}/{@link #getProjectsForPrinter}) — metadata only, no archive
 * load. A printer's <i>active</i> project is its one fully loaded {@link IProject}
 * ({@link #getActiveProject}), the project whose models/print details a future viewport and
 * settings panel will show. At most one active project per printer, kept loaded for the life of
 * the app (or until it's deactivated) — see {@link #setActiveProject(RegisteredPrinter, ProjectSummary)}.
 *
 * <p>Not thread-safe — call from a single thread (e.g. the FX Application Thread), same
 * expectation {@link org.rbxslicer.project.RbxprojReader} already documents for its own I/O.
 */
@Singleton
public class ProjectManager {

	private static final Logger LOGGER = LogManager.getLogger();

	private final IProjectFactory projectFactory;
	private final IProjectReader projectReader;
	private final IProjectWriter projectWriter;
	private final ProjectRegistryStore store;

	private final List<ProjectSummary> projects = new CopyOnWriteArrayList<>();
	private final List<ProjectSummary> unmodifiableProjects = Collections.unmodifiableList(projects);

	/** Current summary for every in-memory {@link IProject} created/opened via this manager. */
	private final Map<IProject, ProjectSummary> liveProjects = new IdentityHashMap<>();

	/** Each printer's one loaded/active project, by {@link RegisteredPrinter#getIdentity()} —
	 *  see the class Javadoc's "Open vs. active" section. */
	private final Map<String, IProject> activeByPrinter = new LinkedHashMap<>();

	public ProjectManager(IProjectFactory projectFactory, IProjectReader projectReader,
			IProjectWriter projectWriter, ProjectRegistryStore store) {
		this.projectFactory = projectFactory;
		this.projectReader = projectReader;
		this.projectWriter = projectWriter;
		this.store = store;
		restore();
	}

	private void restore() {
		if (store == null)
			return;

		List<PersistedProjectRef> activeRefs = new ArrayList<>();
		for (PersistedProjectRef ref : store.load()) {
			Path path = Path.of(ref.getPath());
			if (!Files.exists(path)) {
				LOGGER.warn("Skipping persisted project ref — file no longer exists: {}", path);
				continue;
			}
			projects.add(new ProjectSummary(ref.getPrinterId(), path, ref.getProjectName(), ref.getLastModified()));
			if (ref.isActive())
				activeRefs.add(ref);
		}

		for (PersistedProjectRef ref : activeRefs) {
			Path path = Path.of(ref.getPath());
			IProject project = projectReader.read(path);
			if (project == null) {
				LOGGER.warn("Skipping persisted active project — archive failed to load: {}", path);
				continue;
			}
			ProjectSummary summary = findSummary(ref.getPrinterId(), path);
			if (summary == null)
				continue; // shouldn't happen — just added above — but never leave a dangling liveProjects entry
			liveProjects.put(project, summary);
			activeByPrinter.put(ref.getPrinterId(), project);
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
	 * or the file on disk. If {@code project} was its printer's active project, the next entry in
	 * that printer's list becomes active — see {@link #successorOf}.
	 */
	public void closeProject(IProject project) {
		ProjectSummary summary = liveProjects.remove(project);
		if (summary == null)
			return;

		String printerId = summary.getPrinterId();
		if (activeByPrinter.get(printerId) == project) {
			activeByPrinter.remove(printerId);
			activate(printerId, successorOf(summary));
			persist();
		}
	}

	/**
	 * Removes {@code summary} from its printer's project list. Never deletes the underlying file.
	 * If it was its printer's active project, the next entry in that printer's list becomes active
	 * — see {@link #successorOf}.
	 */
	public void forgetProject(ProjectSummary summary) {
		if (!projects.contains(summary))
			return;

		String printerId = summary.getPrinterId();
		IProject activeProject = activeByPrinter.get(printerId);
		boolean wasActive = activeProject != null && liveProjects.get(activeProject) == summary;
		ProjectSummary successor = wasActive ? successorOf(summary) : null;
		if (wasActive) {
			activeByPrinter.remove(printerId);
			liveProjects.remove(activeProject);
		}

		projects.remove(summary);
		if (wasActive)
			activate(printerId, successor);
		persist();
	}

	/** @return the entry immediately following {@code summary} in its own printer's project list
	 *  (registry order), or {@code null} if {@code summary} is the last (or only) entry. Computed
	 *  against the registry as it stands when called, so the caller must call this before removing
	 *  {@code summary} itself. */
	private ProjectSummary successorOf(ProjectSummary summary) {
		List<ProjectSummary> printerProjects = getProjectsForPrinter(summary.getPrinterId());
		int index = printerProjects.indexOf(summary);
		return (index >= 0 && index + 1 < printerProjects.size()) ? printerProjects.get(index + 1) : null;
	}

	/** Loads {@code candidate} and makes it {@code printerId}'s active project. A no-op — leaving
	 *  the printer with no active project — if {@code candidate} is {@code null}, has no path (an
	 *  unsaved project can't be loaded), or fails to load. Never falls back to any other entry. */
	private void activate(String printerId, ProjectSummary candidate) {
		if (candidate == null || candidate.getPath() == null)
			return;

		IProject project = projectReader.read(candidate.getPath());
		if (project == null) {
			LOGGER.warn("Could not activate successor project — archive failed to load: {}", candidate.getPath());
			return;
		}

		liveProjects.put(project, candidate);
		activeByPrinter.put(printerId, project);
	}

	private List<ProjectSummary> getProjectsForPrinter(String printerId) {
		return unmodifiableProjects.stream().filter(s -> printerId.equals(s.getPrinterId())).toList();
	}

	/**
	 * @param printer the printer whose active project to return
	 * @return the printer's currently loaded/active project, or {@code null} if none
	 */
	public IProject getActiveProject(RegisteredPrinter printer) {
		return activeByPrinter.get(printer.getIdentity());
	}

	/**
	 * @param printer the printer whose active project to return
	 * @return the summary of the printer's currently active project, or {@code null} if none
	 */
	public ProjectSummary getActiveProjectSummary(RegisteredPrinter printer) {
		IProject active = activeByPrinter.get(printer.getIdentity());
		return active == null ? null : liveProjects.get(active);
	}

	/**
	 * Loads {@code summary}'s archive and makes it {@code printer}'s active project, replacing
	 * (and closing) whichever project was previously active for that printer. On failure, the
	 * previous active project is left in place.
	 *
	 * @throws IllegalArgumentException if {@code summary} has no path, or the archive fails to load
	 */
	public IProject setActiveProject(RegisteredPrinter printer, ProjectSummary summary) {
		if (summary.getPath() == null)
			throw new IllegalArgumentException("Project has no path — can't load an unsaved project: " + summary.getProjectName());

		IProject project = projectReader.read(summary.getPath());
		if (project == null)
			throw new IllegalArgumentException("Failed to load project: " + summary.getPath());

		setActiveProject(printer, project, summary);
		return project;
	}

	/**
	 * Makes an already-live {@code project} (e.g. one just returned by {@link #createProject}
	 * or {@link #openProject}) {@code printer}'s active project, replacing (and closing) whichever
	 * project was previously active for that printer.
	 *
	 * @throws IllegalStateException if {@code project} was not created/opened via this manager
	 */
	public void setActiveProject(RegisteredPrinter printer, IProject project) {
		ProjectSummary summary = requireTracked(project);
		setActiveProject(printer, project, summary);
	}

	private void setActiveProject(RegisteredPrinter printer, IProject project, ProjectSummary summary) {
		String printerId = printer.getIdentity();
		IProject previous = activeByPrinter.get(printerId);
		if (previous == project)
			return;
		if (previous != null)
			liveProjects.remove(previous);

		liveProjects.put(project, summary);
		activeByPrinter.put(printerId, project);
		persist();
	}

	/** Deactivates (and closes) {@code printerId}'s active project, if any. */
	public void clearActiveProject(String printerId) {
		IProject active = activeByPrinter.remove(printerId);
		if (active != null) {
			liveProjects.remove(active);
			persist();
		}
	}

	/** @return identities of every printer that currently has an active project — a caller
	 *  reconciling against a printer set that changed (e.g. an ejected printer) uses this to find
	 *  which active projects, if any, need {@link #clearActiveProject} */
	public Set<String> activePrinterIds() {
		return Set.copyOf(activeByPrinter.keySet());
	}

	/** @return unmodifiable view of every known project, across all printers */
	public List<ProjectSummary> getAllProjects() {
		return unmodifiableProjects;
	}

	/** @return snapshot of {@code printer}'s known projects at the time of the call */
	public List<ProjectSummary> getProjectsForPrinter(RegisteredPrinter printer) {
		return getProjectsForPrinter(printer.getIdentity());
	}

	private ProjectSummary requireTracked(IProject project) {
		ProjectSummary summary = liveProjects.get(project);
		if (summary == null)
			throw new IllegalStateException("Project was not created or opened via this ProjectManager: " + project.getProjectName());
		return summary;
	}

	private ProjectSummary findSummary(String printerId, Path path) {
		return unmodifiableProjects.stream()
				.filter(s -> printerId.equals(s.getPrinterId()) && path.equals(s.getPath()))
				.findFirst()
				.orElse(null);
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

			boolean active = activeByPrinter.get(summary.getPrinterId()) != null
					&& liveProjects.get(activeByPrinter.get(summary.getPrinterId())) == summary;
			refs.add(new PersistedProjectRef(summary.getPrinterId(), summary.getPath().toString(),
					summary.getProjectName(), summary.getLastModified(), active));
		}
		store.save(refs);
	}
}
