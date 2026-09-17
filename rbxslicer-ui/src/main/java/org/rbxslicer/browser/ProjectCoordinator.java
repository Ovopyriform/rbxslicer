package org.rbxslicer.browser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges {@link ProjectManager} to the JS layer for the printers panel's projects section — the
 * {@code ProjectManager} counterpart of {@link PrinterPanelCoordinator}, and the only class in
 * this module that touches it. Its project list always follows
 * {@link PrinterPanelCoordinator}'s active selection ({@link #start()} subscribes to
 * {@link PrinterPanelCoordinator#addActivePrinterListener}), so nothing else needs to know
 * which printer is selected to keep this section in sync.
 *
 * <p><b>Metadata-only, deliberately.</b> {@link #createProject} reaches
 * {@link ProjectManager#createProject}/{@link ProjectManager#saveProjectAs} to write a new archive
 * immediately (via {@code IProjectFactory}/{@code IProjectWriter}), and {@link #openProject}
 * reaches {@link ProjectManager#registerExistingProject} to register one already on disk — but
 * {@code IProjectReader#read} (a full archive load) is still never exercised here, since there is
 * no Prepare screen yet to open a project into.
 *
 * <p><b>"Close" means "forget."</b> {@link #closeProject} removes a list entry and never touches
 * the {@code .rbxproj} file on disk — matching {@code CMD_CLOSE_LIBRARY}'s convention for model
 * libraries, not the design source's "close an open editor tab" (nothing here can be open yet).
 *
 * <p><b>Threading.</b> {@link ProjectManager} documents itself as not thread-safe ("call from a
 * single thread"). This class serialises every call into it onto its own dedicated
 * {@code project-io} thread (see {@link #projectIo}) — the same pattern {@code AppBridge} uses
 * for {@code MaterialLibraryManager}/{@code ModelLibraryManager} — rather than relying on every
 * caller to already be on some particular thread: {@link #pushProjects} is called both from
 * {@code AppBridge}'s {@code printer-io} thread (via {@link #closeProject}) and, via
 * {@link #onActivePrinterChanged}, synchronously on whatever thread
 * {@link PrinterPanelCoordinator}'s active-printer selection changed on — which is not always
 * {@code printer-io} (e.g. a background {@code PrinterState} poll reconciling an ejected
 * selection).
 */
@Singleton
public class ProjectCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final ProjectManager projectManager;
	private final PrinterPanelCoordinator panelCoordinator;

	private final Runnable onActivePrinterChanged = this::pushProjects;

	/** Serialises all {@link ProjectManager} reads and writes onto one thread (see class Javadoc's
	 *  "Threading" section). Daemon, so a missed {@link #stop()} can never wedge JVM exit. */
	private final ExecutorService projectIo =
		Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, "project-io");
			t.setDaemon(true);
			return t;
		});

	@Inject
	public ProjectCoordinator(ProjectManager projectManager, PrinterPanelCoordinator panelCoordinator)
	{
		this.projectManager = projectManager;
		this.panelCoordinator = panelCoordinator;
	}

	/** Subscribes to the active-printer selection. Call once, at app startup. */
	public void start()
	{
		panelCoordinator.addActivePrinterListener(onActivePrinterChanged);
		LOGGER.info("ProjectCoordinator started");
	}

	/** Unsubscribes and shuts down the {@code project-io} thread. Call on window close. */
	public void stop()
	{
		panelCoordinator.removeActivePrinterListener(onActivePrinterChanged);
		projectIo.shutdown();
		LOGGER.info("ProjectCoordinator stopped");
	}

	/** The active printer's project list — {@code []} if none is selected or it has none. */
	public ArrayNode projectsArrayJson()
	{
		return ProjectJson.projectsArray(
				panelCoordinator.activePrinter().map(this::projectsForPrinter).orElseGet(List::of));
	}

	/**
	 * Closes one project on the active printer's list — see the class Javadoc on why "close"
	 * means "forget."
	 *
	 * @throws NoSuchElementException if no printer is active, or it has no project matching
	 *         {@code path}
	 */
	public void closeProject(String path)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		ProjectSummary summary = projectsForPrinter(printer).stream()
				.filter(s -> pathMatches(s, path))
				.findFirst()
				.orElseThrow(() -> new NoSuchElementException("Unknown project: " + path));
		runOnProjectIo(() -> projectManager.forgetProject(summary));
		pushProjects();
	}

	/**
	 * Creates a new project against the active printer and saves it immediately to
	 * {@code targetPath} — the "Create new project" branch of the "Add project" sidebar footer
	 * action. See {@link BridgeContract#CMD_CREATE_PROJECT}.
	 *
	 * @throws NoSuchElementException  if no printer is active
	 * @throws IllegalArgumentException if {@code targetPath} already exists — an existing archive
	 *         is never overwritten, {@link #openProject} is the way to open it
	 */
	public void createProject(Path targetPath, String projectName)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		if (Files.exists(targetPath))
			throw new IllegalArgumentException("A project already exists at " + targetPath);

		runOnProjectIo(() -> {
			IProject project = projectManager.createProject(printer, projectName);
			project.setPrinterModelId(printer.getDefinition().map(RbxPrinter::getId).orElse(null));
			try
			{
				projectManager.saveProjectAs(project, targetPath, printer);
			}
			catch (IOException e)
			{
				throw new UncheckedIOException(e);
			}
			projectManager.closeProject(project);
		});
		pushProjects();
	}

	/**
	 * Registers an existing {@code .rbxproj} archive on the active printer's project list, without
	 * loading it — the "Open existing project" branch of the "Add project" sidebar footer action.
	 * See {@link BridgeContract#CMD_OPEN_PROJECT}.
	 *
	 * @throws NoSuchElementException  if no printer is active
	 * @throws IllegalArgumentException if {@code rbxprojPath} isn't a readable {@code .rbxproj}
	 */
	public void openProject(Path rbxprojPath)
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		boolean registered = callOnProjectIo(() -> projectManager.registerExistingProject(rbxprojPath, printer));
		if (!registered)
			throw new IllegalArgumentException("Not a readable .rbxproj: " + rbxprojPath);
		pushProjects();
	}

	private List<ProjectSummary> projectsForPrinter(RegisteredPrinter printer)
	{
		return callOnProjectIo(() -> projectManager.getProjectsForPrinter(printer));
	}

	/** Runs {@code task} on {@link #projectIo} and blocks for its result, unwrapping a thrown
	 *  {@link RuntimeException} (e.g. {@link NoSuchElementException}) so callers' existing
	 *  {@code catch} blocks still see it directly. */
	private <T> T callOnProjectIo(Callable<T> task)
	{
		try
		{
			return projectIo.submit(task).get();
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		catch (ExecutionException e)
		{
			Throwable cause = e.getCause();
			if (cause instanceof RuntimeException re)
				throw re;
			throw new IllegalStateException(cause);
		}
	}

	private void runOnProjectIo(Runnable task)
	{
		callOnProjectIo(() -> {
			task.run();
			return null;
		});
	}

	private static boolean pathMatches(ProjectSummary summary, String path)
	{
		if (summary.getPath() == null)
			return path == null;
		return summary.getPath().toString().equals(path);
	}

	/** Fires whenever the active printer changes (selection, or an ejected selection's fallback —
	 *  see {@link PrinterDiscoveryCoordinator#addActivePrinterListener}) and after every
	 *  {@link #closeProject} — the only two ways this section's data can change, since
	 *  {@link ProjectManager} has no change-listener of its own to subscribe to instead. */
	private void pushProjects()
	{
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("projects", projectsArrayJson());
		push(patch.toString());
	}
}
