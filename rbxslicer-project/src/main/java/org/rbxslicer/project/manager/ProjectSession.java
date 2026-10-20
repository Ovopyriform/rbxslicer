package org.rbxslicer.project.manager;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.project.api.IProject;

/**
 * One open project's runtime: the loaded {@link IProject} plus the single thread every action on
 * it runs on — edits, saves, mesh and preview reads. Two sessions never share a thread, so one
 * project being busy never delays another; a session's own tasks run strictly in submission order,
 * which is what makes the (deliberately not thread-safe) {@link IProject} object graph safe.
 *
 * <p>The {@link IProject} is loaded lazily, as the first task on the session's own thread, so a
 * registry entry nobody touches costs neither memory nor a thread ({@code
 * newSingleThreadExecutor} starts its thread on first use). Once loaded it stays live until the
 * session is closed — switching to another project does not drop it.
 *
 * <p><b>Slicing.</b> A slice does not run on the session thread (it would hold the project for
 * minutes) but on a shared pool; the session only carries its state: {@link #beginSlice} /
 * {@link #endSlice}, and a cancel flag the running slice polls. While a slice is running,
 * {@link #callEdit}/{@link #runEdit} refuse with {@link IllegalStateException} — checked at
 * <i>submit</i> time on the calling thread. Checking inside the task would be too late: the edit
 * would queue behind nothing (the slice isn't on this thread) and silently apply to a project whose
 * slice is already reading it.
 *
 * <p>Calls made from the session's own thread run inline, so a task may call back into its
 * session without deadlocking on itself. Never call into a session while holding a lock a session
 * task might need.
 */
public final class ProjectSession {

	private static final Logger LOGGER = LogManager.getLogger();

	private final String id;
	private final Supplier<IProject> loader;
	private final ExecutorService executor;

	private volatile ProjectSummary summary;
	private volatile Thread thread;
	private volatile IProject project;
	private volatile boolean closed;

	private final AtomicBoolean slicing = new AtomicBoolean();
	private volatile boolean sliceCancelled;

	/**
	 * A session over a project that is already in memory (just created, or just opened).
	 * {@link ProjectManager} makes these; public so a test can stand one up under a mocked manager.
	 */
	public ProjectSession(ProjectSummary summary, IProject loaded) {
		this(summary, null, loaded);
	}

	/** A session whose project loads on first use via {@code loader} (returns {@code null} on failure). */
	ProjectSession(ProjectSummary summary, Supplier<IProject> loader) {
		this(summary, loader, null);
	}

	private ProjectSession(ProjectSummary summary, Supplier<IProject> loader, IProject loaded) {
		this.id = summary.getId();
		this.summary = summary;
		this.loader = loader;
		this.project = loaded;
		this.executor = Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "project-" + shortName(summary) + "-" + id.substring(0, 4));
			t.setDaemon(true);
			thread = t;
			return t;
		});
	}

	private static String shortName(ProjectSummary summary) {
		String name = summary.getProjectName();
		if (name == null || name.isBlank())
			return "untitled";
		return name.length() > 24 ? name.substring(0, 24) : name;
	}

	/** @return this project's stable id — see {@link ProjectSummary#getId()} */
	public String getId() {
		return id;
	}

	/** @return the project's current registry entry; replaced (same id) whenever the project is saved */
	public ProjectSummary getSummary() {
		return summary;
	}

	void setSummary(ProjectSummary summary) {
		this.summary = summary;
	}

	/** @return {@code true} once the project's archive has been read into memory (or it was created in memory) */
	public boolean isLoaded() {
		return project != null;
	}

	/**
	 * Loads the project now if it isn't yet, on the session thread.
	 *
	 * @return {@code false} if the archive could not be loaded
	 */
	public boolean tryLoad() {
		try {
			call(p -> Boolean.TRUE);
			return true;
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

	/**
	 * Runs {@code task} against the project on the session thread and returns its result, blocking
	 * the caller. A {@link RuntimeException} thrown by the task is rethrown as is, so callers'
	 * existing {@code catch} blocks (e.g. for {@link java.util.NoSuchElementException}) still see it.
	 *
	 * @throws IllegalArgumentException if the project's archive fails to load
	 * @throws IllegalStateException    if the session is closed
	 */
	public <T> T call(Function<IProject, T> task) {
		if (Thread.currentThread() == thread)
			return task.apply(requireLoaded());
		return await(submit(task));
	}

	/** As {@link #call}, for a task with no result. */
	public void run(Consumer<IProject> task) {
		call(p -> {
			task.accept(p);
			return null;
		});
	}

	/**
	 * As {@link #call}, for a task that changes the project.
	 *
	 * @throws IllegalStateException if the project is being sliced (rejected without queueing), or the session is closed
	 */
	public <T> T callEdit(Function<IProject, T> task) {
		requireNotSlicing();
		return call(task);
	}

	/** As {@link #callEdit}, for a task with no result. */
	public void runEdit(Consumer<IProject> task) {
		requireNotSlicing();
		run(task);
	}

	/** Queues {@code task} without waiting. The future carries the task's exception, if any. */
	public <T> CompletableFuture<T> submit(Function<IProject, T> task) {
		try {
			return CompletableFuture.supplyAsync(() -> task.apply(requireLoaded()), executor);
		}
		catch (RejectedExecutionException e) {
			throw new IllegalStateException("Project is closed: " + summary.getProjectName(), e);
		}
	}

	/** Queues {@code task} fire-and-forget; a closed session or a failing task is logged, never thrown. */
	public void execute(Consumer<IProject> task) {
		try {
			executor.execute(() -> {
				try {
					task.accept(requireLoaded());
				}
				catch (RuntimeException e) {
					LOGGER.warn("Background task on project '{}' failed", summary.getProjectName(), e);
				}
			});
		}
		catch (RejectedExecutionException e) {
			LOGGER.debug("Project '{}' already closed; dropping background task", summary.getProjectName());
		}
	}

	/** Must run on the session thread. */
	private IProject requireLoaded() {
		IProject loaded = project;
		if (loaded != null)
			return loaded;
		if (loader != null)
			loaded = loader.get();
		if (loaded == null)
			throw new IllegalArgumentException("Failed to load project: " + summary.getPath());
		project = loaded;
		return loaded;
	}

	private static <T> T await(CompletableFuture<T> future) {
		try {
			return future.get();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof RuntimeException re)
				throw re;
			throw new IllegalStateException(cause);
		}
	}

	private void requireNotSlicing() {
		if (slicing.get())
			throw new IllegalStateException("Project is being sliced: " + summary.getProjectName());
	}

	/**
	 * Marks a slice as starting.
	 *
	 * @return {@code false} if one is already running on this project
	 */
	public boolean beginSlice() {
		if (!slicing.compareAndSet(false, true))
			return false;
		sliceCancelled = false;
		return true;
	}

	/** Marks the slice as over; edits are accepted again. */
	public void endSlice() {
		slicing.set(false);
	}

	public boolean isSlicing() {
		return slicing.get();
	}

	/** Asks the running slice (if any) to stop at its next checkpoint. */
	public void cancelSlice() {
		sliceCancelled = true;
	}

	/** @return whether the running slice has been asked to stop; the slice's {@code isCancelled} supplier */
	public boolean isSliceCancelled() {
		return sliceCancelled;
	}

	/**
	 * Cancels any running slice and stops accepting tasks; tasks already queued (e.g. a save)
	 * still run. A slice that is mid-flight holds its own copy of the project and finishes or
	 * cancels on its own.
	 */
	void close() {
		closed = true;
		sliceCancelled = true;
		executor.shutdown();
	}

	public boolean isClosed() {
		return closed;
	}
}
