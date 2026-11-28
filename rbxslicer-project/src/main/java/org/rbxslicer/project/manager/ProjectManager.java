package org.rbxslicer.project.manager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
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
 * load. Each open project is run by a {@link ProjectSession}, created on first use, which loads the
 * archive lazily and owns the one thread all actions on that project run on; a loaded project
 * stays live (in its session) until it is closed, forgotten, or its printer is released. A
 * printer's <i>active</i> project ({@link #getActiveSession}) is simply the one currently
 * <i>shown</i> — the project whose models/print details the viewport and settings panel display.
 * At most one per printer, and always loaded; making another active leaves the previous one live,
 * so it can keep slicing while the user prepares a different project.
 *
 * <p><b>One entry per file.</b> A {@code .rbxproj} file is on at most one printer's list, so it can
 * never be open on two printers at once ({@link #findProject} says where it is). Adding it to a
 * printer's list removes any entry another printer had for it.
 *
 * <p><b>Threading.</b> This class is thread-safe, but only its registry: the project list, the
 * session map and the active selection, guarded by this object's monitor. That monitor is never
 * held across archive I/O or while waiting on a session thread. Everything that touches an
 * {@link IProject} goes through its {@link ProjectSession}; the {@code save*} methods do their
 * write on the session's thread.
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

	/** The session of every project that has been touched, by {@link ProjectSummary#getId()}. Guarded by {@code this}. */
	private final Map<String, ProjectSession> sessions = new LinkedHashMap<>();

	/** Each printer's one shown project, as a session id, by {@link RegisteredPrinter#getIdentity()}. Guarded by {@code this}. */
	private final Map<String, String> activeByPrinter = new LinkedHashMap<>();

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

		List<ProjectSummary> activeSummaries = new ArrayList<>();
		for (PersistedProjectRef ref : store.load()) {
			Path path = Path.of(ref.getPath());
			if (!Files.exists(path)) {
				LOGGER.warn("Skipping persisted project ref — file no longer exists: {}", path);
				continue;
			}
			ProjectSummary duplicate = findProject(path).orElse(null);
			if (duplicate != null) {
				// one entry per file: the first listed wins, unless a later one is a printer's active project
				if (!ref.isActive() || activeSummaries.contains(duplicate)) {
					LOGGER.warn("Skipping persisted project ref — file is already listed on another entry: {}", path);
					continue;
				}
				projects.remove(duplicate);
			}
			ProjectSummary summary = new ProjectSummary(ref.getPrinterId(), path, ref.getProjectName(), ref.getLastModified());
			projects.add(summary);
			if (ref.isActive())
				activeSummaries.add(summary);
		}

		for (ProjectSummary summary : activeSummaries) {
			ProjectSession session = sessionFor(summary);
			if (!session.tryLoad()) {
				// a failed load just leaves that printer with no active project, rather than throwing from the constructor
				LOGGER.warn("Skipping persisted active project — archive failed to load: {}", summary.getPath());
				continue;
			}
			synchronized (this) {
				activeByPrinter.put(summary.getPrinterId(), session.getId());
			}
		}
	}

	/**
	 * Creates a new, unsaved project in the context of {@code printer}. Shows up immediately in
	 * {@link #getProjectsForPrinter(RegisteredPrinter)} with a {@code null} path, matching the
	 * "unsaved" project state the UI shows before the first save.
	 *
	 * @param printer     the printer this project belongs to
	 * @param projectName initial display name
	 * @return the new project's session — its project's {@link IProject#getProjectPath()} is {@code null} until the first {@link #saveProjectAs}
	 */
	public ProjectSession createProject(RegisteredPrinter printer, String projectName) {
		IProject project = projectFactory.create();
		project.setProjectName(projectName);
		return register(new ProjectSession(new ProjectSummary(printer.getIdentity(), null, projectName, null), project));
	}

	/**
	 * Loads a {@code .rbxproj} archive in the context of {@code printer} and registers it in that
	 * printer's project list. The load happens on the calling thread.
	 *
	 * @param rbxprojPath path on the base filesystem to the {@code .rbxproj} file
	 * @param printer     the printer this project is being opened against
	 * @return the loaded project's session, or {@code null} if loading failed (see {@link IProjectReader#read})
	 */
	public ProjectSession openProject(Path rbxprojPath, RegisteredPrinter printer) {
		IProject project = projectReader.read(rbxprojPath);
		if (project == null)
			return null;

		return register(new ProjectSession(new ProjectSummary(printer.getIdentity(), rbxprojPath,
				project.getProjectName(), Instant.now().toString()), project));
	}

	/**
	 * Adds a known {@code .rbxproj} file to {@code printer}'s project list without fully loading
	 * it — reads only {@code project.json} via {@link IProjectReader#readMetadata}. Useful for
	 * populating a printer's project list before an {@link IProjectFactory}/model-loading
	 * pipeline exists. A file already on the printer's list keeps its entry (and its live session,
	 * if any); only its name and timestamp are refreshed. A file on another printer's list moves to
	 * this one, closing the session it had there.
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
		List<ProjectSession> displaced;
		synchronized (this) {
			ProjectSummary existing = findSummary(printerId, rbxprojPath);
			displaced = removeStaleEntry(rbxprojPath, existing == null ? null : existing.getId());
			ProjectSummary refreshed = existing == null
					? new ProjectSummary(printerId, rbxprojPath, metadata.get().projectName, metadata.get().lastModified)
					: new ProjectSummary(existing.getId(), printerId, rbxprojPath, metadata.get().projectName, metadata.get().lastModified);
			if (existing != null) {
				projects.remove(existing);
				ProjectSession live = sessions.get(existing.getId());
				if (live != null)
					live.setSummary(refreshed);
			}
			projects.add(refreshed);
			persist();
		}
		displaced.forEach(ProjectSession::close);
		return true;
	}

	/**
	 * Saves {@code session}'s project to its current {@link IProject#getProjectPath()}, on the
	 * session's thread.
	 *
	 * @param session a session previously returned by this manager
	 * @throws IllegalStateException if {@code session} was not created/opened via this manager, or has no path yet
	 * @throws IOException           if the write fails
	 */
	public void saveProject(ProjectSession session) throws IOException {
		requireTracked(session);
		runWriting(session, project -> {
			Path path = project.getProjectPath();
			if (path == null)
				throw new IllegalStateException("Project has no path — use saveProjectAs for a new project: " + project.getProjectName());

			projectWriter.write(project, path);
			track(session, session.getSummary().getPrinterId(), path, project.getProjectName(), Instant.now().toString());
		});
	}

	/**
	 * Saves {@code session}'s project to {@code newPath}, associating it with {@code printer} going
	 * forward (may differ from whichever printer it was originally created/opened against).
	 *
	 * @throws IOException if the write fails
	 */
	public void saveProjectAs(ProjectSession session, Path newPath, RegisteredPrinter printer) throws IOException {
		requireTracked(session);
		runWriting(session, project -> {
			project.setProjectPath(newPath);
			projectWriter.write(project, newPath);
			track(session, printer.getIdentity(), newPath, project.getProjectName(), Instant.now().toString());
		});
	}

	/** A write against a session's project; may throw {@link IOException}. */
	@FunctionalInterface
	private interface ProjectWrite {
		void accept(IProject project) throws IOException;
	}

	/** Runs a write on {@code session}'s thread, handing its {@link IOException} back as itself. */
	private static void runWriting(ProjectSession session, ProjectWrite write) throws IOException {
		try {
			session.run(project -> {
				try {
					write.accept(project);
				}
				catch (IOException e) {
					throw new UncheckedIOException(e);
				}
			});
		}
		catch (UncheckedIOException e) {
			throw e.getCause();
		}
	}

	/**
	 * Stops running {@code session}'s project: cancels any slice, closes its thread, and drops its
	 * in-memory state. Does not touch the persisted project-list registry or the file on disk. If it
	 * was its printer's active project, the next entry in that printer's list becomes active — see
	 * {@link #successorOf}.
	 */
	public void closeProject(ProjectSession session) {
		ProjectSummary summary = session.getSummary();
		String printerId = summary.getPrinterId();
		ProjectSummary successor = null;
		synchronized (this) {
			if (sessions.remove(session.getId()) == null)
				return;
			if (session.getId().equals(activeByPrinter.get(printerId))) {
				activeByPrinter.remove(printerId);
				successor = successorOf(summary);
				persist();
			}
		}
		session.close();
		activate(printerId, successor);
	}

	/**
	 * Removes {@code summary} from its printer's project list, closing its session if it has one.
	 * Never deletes the underlying file. If it was its printer's active project, the next entry in
	 * that printer's list becomes active — see {@link #successorOf}.
	 */
	public void forgetProject(ProjectSummary requested) {
		String printerId = requested.getPrinterId();
		ProjectSession session;
		ProjectSummary successor = null;
		synchronized (this) {
			// by id: a save since the caller listed the project has replaced its summary object
			ProjectSummary summary = findById(requested.getId());
			if (summary == null)
				return;
			session = sessions.remove(summary.getId());
			if (summary.getId().equals(activeByPrinter.get(printerId))) {
				successor = successorOf(summary);
				activeByPrinter.remove(printerId);
			}
			projects.remove(summary);
			persist();
		}
		if (session != null)
			session.close();
		activate(printerId, successor);
	}

	/** @return the entry immediately following {@code summary} in its own printer's project list
	 *  (registry order), or {@code null} if {@code summary} is the last (or only) entry. Computed
	 *  against the registry as it stands when called, so the caller must call this before removing
	 *  {@code summary} itself. Caller holds the monitor. */
	private ProjectSummary successorOf(ProjectSummary summary) {
		List<ProjectSummary> printerProjects = getProjectsForPrinter(summary.getPrinterId());
		int index = printerProjects.indexOf(summary);
		return (index >= 0 && index + 1 < printerProjects.size()) ? printerProjects.get(index + 1) : null;
	}

	/** Loads {@code candidate} and makes it {@code printerId}'s active project. A no-op — leaving
	 *  the printer with no active project — if {@code candidate} is {@code null}, has no path (an
	 *  unsaved project can't be loaded), or fails to load. Never falls back to any other entry.
	 *  Must not be called holding the monitor. */
	private void activate(String printerId, ProjectSummary candidate) {
		if (candidate == null)
			return;

		ProjectSession session = sessionFor(candidate);
		if (session == null || !session.tryLoad()) {
			LOGGER.warn("Could not activate successor project — archive failed to load: {}", candidate.getPath());
			return;
		}
		synchronized (this) {
			activeByPrinter.put(printerId, session.getId());
			persist();
		}
	}

	/** Registry order, caller holds the monitor or tolerates a snapshot. */
	private List<ProjectSummary> getProjectsForPrinter(String printerId) {
		return unmodifiableProjects.stream().filter(s -> printerId.equals(s.getPrinterId())).toList();
	}

	/**
	 * @param printer the printer whose active project to return
	 * @return the session of the printer's currently shown project, or {@code null} if none
	 */
	public synchronized ProjectSession getActiveSession(RegisteredPrinter printer) {
		String id = activeByPrinter.get(printer.getIdentity());
		return id == null ? null : sessions.get(id);
	}

	/**
	 * @param printer the printer whose active project to return
	 * @return the summary of the printer's currently shown project, or {@code null} if none
	 */
	public ProjectSummary getActiveProjectSummary(RegisteredPrinter printer) {
		ProjectSession session = getActiveSession(printer);
		return session == null ? null : session.getSummary();
	}

	/**
	 * @param id a {@link ProjectSummary#getId()}
	 * @return that project's session, creating it on first use, or {@code null} if no such project is open
	 */
	public synchronized ProjectSession getSession(String id) {
		for (ProjectSummary summary : projects)
			if (summary.getId().equals(id))
				return sessionFor(summary);
		return null;
	}

	/**
	 * @return the session of {@code summary}'s project, creating it on first use (it loads lazily),
	 *         or {@code null} if that project is no longer on the list
	 */
	public synchronized ProjectSession getSession(ProjectSummary summary) {
		return getSession(summary.getId());
	}

	private synchronized ProjectSession sessionFor(ProjectSummary summary) {
		ProjectSession existing = sessions.get(summary.getId());
		if (existing != null)
			return existing;
		if (findById(summary.getId()) == null)
			return null;

		ProjectSession session = new ProjectSession(summary, () -> {
			Path path = summary.getPath();
			return path == null ? null : projectReader.read(path);
		});
		sessions.put(summary.getId(), session);
		return session;
	}

	/**
	 * Makes {@code summary}'s project {@code printer}'s active (shown) project, loading it first if
	 * needed. Whichever project was active stays live — it is no longer dropped. On failure the
	 * previous active project is left in place.
	 *
	 * @throws IllegalArgumentException if {@code summary} has no path and isn't in memory, or the archive fails to load
	 */
	public ProjectSession setActiveProject(RegisteredPrinter printer, ProjectSummary summary) {
		ProjectSession session = getSession(summary);
		if (session == null)
			throw new IllegalArgumentException("Unknown project: " + summary.getProjectName());
		if (!session.isLoaded() && summary.getPath() == null)
			throw new IllegalArgumentException("Project has no path — can't load an unsaved project: " + summary.getProjectName());
		if (!session.tryLoad())
			throw new IllegalArgumentException("Failed to load project: " + summary.getPath());

		setActiveProject(printer, session);
		return session;
	}

	/**
	 * Makes an already-live {@code session} (e.g. one just returned by {@link #createProject} or
	 * {@link #openProject}) {@code printer}'s active project.
	 *
	 * @throws IllegalStateException if {@code session} was not created/opened via this manager
	 */
	public void setActiveProject(RegisteredPrinter printer, ProjectSession session) {
		requireTracked(session);
		synchronized (this) {
			if (session.getId().equals(activeByPrinter.get(printer.getIdentity())))
				return;
			activeByPrinter.put(printer.getIdentity(), session.getId());
			persist();
		}
	}

	/**
	 * Releases everything in memory for {@code printerId}'s projects — cancelling their slices and
	 * closing their threads — and leaves it with no active project. The project list itself is kept,
	 * so the projects can be reopened if the printer returns. The caller invokes this when a printer
	 * goes away ({@code ProjectManager} itself never observes the printer set).
	 */
	public void releasePrinter(String printerId) {
		List<ProjectSession> released = new ArrayList<>();
		synchronized (this) {
			for (ProjectSummary summary : getProjectsForPrinter(printerId)) {
				ProjectSession session = sessions.remove(summary.getId());
				if (session != null)
					released.add(session);
			}
			if (activeByPrinter.remove(printerId) != null)
				persist();
		}
		released.forEach(ProjectSession::close);
	}

	/** @return identities of every printer that currently has an active project — a caller
	 *  reconciling against a printer set that changed (e.g. an ejected printer) uses this to find
	 *  which printers, if any, need {@link #releasePrinter} */
	public synchronized Set<String> activePrinterIds() {
		return Set.copyOf(activeByPrinter.keySet());
	}

	/** @return unmodifiable view of every known project, across all printers */
	public List<ProjectSummary> getAllProjects() {
		return unmodifiableProjects;
	}

	/**
	 * @param rbxprojPath path on the base filesystem to a {@code .rbxproj} file
	 * @return the entry for that file on whichever printer's list holds it — matched by file, not
	 *         by path spelling, so a symlink or differently-cased path finds it too
	 */
	public Optional<ProjectSummary> findProject(Path rbxprojPath) {
		return unmodifiableProjects.stream().filter(s -> sameFile(rbxprojPath, s.getPath())).findFirst();
	}

	/** @return snapshot of {@code printer}'s known projects at the time of the call */
	public List<ProjectSummary> getProjectsForPrinter(RegisteredPrinter printer) {
		return getProjectsForPrinter(printer.getIdentity());
	}

	/** @return a snapshot of the sessions that currently exist (a project nobody has touched has none yet) */
	public synchronized List<ProjectSession> getLiveSessions() {
		return List.copyOf(sessions.values());
	}

	private synchronized void requireTracked(ProjectSession session) {
		if (sessions.get(session.getId()) != session)
			throw new IllegalStateException("Project was not created or opened via this ProjectManager: " + session.getSummary().getProjectName());
	}

	private ProjectSummary findSummary(String printerId, Path path) {
		return unmodifiableProjects.stream()
				.filter(s -> printerId.equals(s.getPrinterId()) && sameFile(path, s.getPath()))
				.findFirst()
				.orElse(null);
	}

	private static boolean sameFile(Path path, Path other) {
		if (other == null)
			return false;
		if (path.equals(other))
			return true;
		try {
			return Files.isSameFile(path, other);
		}
		catch (IOException e) {
			return false; // one of them doesn't exist
		}
	}

	private ProjectSummary findById(String id) {
		return unmodifiableProjects.stream().filter(s -> s.getId().equals(id)).findFirst().orElse(null);
	}

	/** Adds a brand-new session and its summary, displacing any stale entry (and session) for the same file. */
	private ProjectSession register(ProjectSession session) {
		List<ProjectSession> displaced;
		synchronized (this) {
			ProjectSummary summary = session.getSummary();
			displaced = removeStaleEntry(summary.getPath(), session.getId());
			projects.add(summary);
			sessions.put(session.getId(), session);
			persist();
		}
		displaced.forEach(ProjectSession::close);
		return session;
	}

	/** Replaces {@code session}'s current summary (keeping its id) and any stale entry for the same file. */
	private void track(ProjectSession session, String printerId, Path path, String projectName, String lastModified) {
		List<ProjectSession> displaced;
		synchronized (this) {
			ProjectSummary old = session.getSummary();
			projects.remove(old);
			displaced = removeStaleEntry(path, session.getId());

			ProjectSummary summary = new ProjectSummary(session.getId(), printerId, path, projectName, lastModified);
			session.setSummary(summary);
			projects.add(summary);
			persist();
		}
		displaced.forEach(ProjectSession::close);
	}

	/** Removes every entry for the file at {@code path}, on any printer, other than {@code keepId}, returning the sessions to close. Caller holds the monitor. */
	private List<ProjectSession> removeStaleEntry(Path path, String keepId) {
		List<ProjectSession> displaced = new ArrayList<>();
		if (path == null)
			return displaced;
		for (ProjectSummary other : List.copyOf(projects)) {
			if (other.getId().equals(keepId) || !sameFile(path, other.getPath()))
				continue;
			projects.remove(other);
			ProjectSession stale = sessions.remove(other.getId());
			if (stale != null)
				displaced.add(stale);
			activeByPrinter.remove(other.getPrinterId(), other.getId());
		}
		return displaced;
	}

	/** Caller holds the monitor. */
	private void persist() {
		if (store == null)
			return;

		List<PersistedProjectRef> refs = new ArrayList<>();
		for (ProjectSummary summary : projects) {
			if (summary.getPath() == null)
				continue; // nothing to point at after restart until the first save

			boolean active = summary.getId().equals(activeByPrinter.get(summary.getPrinterId()));
			refs.add(new PersistedProjectRef(summary.getPrinterId(), summary.getPath().toString(),
					summary.getProjectName(), summary.getLastModified(), active));
		}
		store.save(refs);
	}
}
