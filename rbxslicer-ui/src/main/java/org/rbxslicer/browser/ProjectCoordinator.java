package org.rbxslicer.browser;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges {@link ProjectManager} to the JS layer for the printers panel's projects section — the
 * {@code ProjectManager} counterpart of {@link PrinterDiscoveryCoordinator}, and the only class in
 * this module that touches it. Its project list always follows
 * {@link PrinterDiscoveryCoordinator}'s active selection ({@link #start()} subscribes to
 * {@link PrinterDiscoveryCoordinator#addActivePrinterListener}), so nothing else needs to know
 * which printer is selected to keep this section in sync.
 *
 * <p><b>Read-only, deliberately.</b> No {@code IProjectFactory}/{@code IProjectReader} is
 * exercised by anything here — only {@link ProjectManager#getProjectsForPrinter} (a
 * metadata-only read) and {@link ProjectManager#forgetProject}. {@code createProject}/
 * {@code openProject}/{@code saveProject} are untouched; there is no Prepare screen yet to open a
 * project into.
 *
 * <p><b>"Close" means "forget."</b> {@link #closeProject} removes a list entry and never touches
 * the {@code .rbxproj} file on disk — matching {@code CMD_CLOSE_LIBRARY}'s convention for model
 * libraries, not the design source's "close an open editor tab" (nothing here can be open yet).
 *
 * <p><b>Threading.</b> {@link ProjectManager} documents itself as not thread-safe ("call from a
 * single thread"). Every call into it below must run on {@code AppBridge}'s {@code printer-io}
 * thread — the same thread every other printer-panel write already runs on, never the JCEF
 * callback thread directly.
 */
@Singleton
public class ProjectCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final ProjectManager projectManager;
	private final PrinterDiscoveryCoordinator printerDiscoveryCoordinator;

	/** Pushes a JSON state patch to the JS layer. No-op until {@link #setStateSink} is called. */
	private volatile Consumer<String> stateSink = json -> {};

	private final Runnable onActivePrinterChanged = this::pushProjects;

	@Inject
	public ProjectCoordinator(ProjectManager projectManager, PrinterDiscoveryCoordinator printerDiscoveryCoordinator)
	{
		this.projectManager = projectManager;
		this.printerDiscoveryCoordinator = printerDiscoveryCoordinator;
	}

	/** Subscribes to the active-printer selection. Call once, at app startup. */
	public void start()
	{
		printerDiscoveryCoordinator.addActivePrinterListener(onActivePrinterChanged);
		LOGGER.info("ProjectCoordinator started");
	}

	/** Unsubscribes. Call on window close. */
	public void stop()
	{
		printerDiscoveryCoordinator.removeActivePrinterListener(onActivePrinterChanged);
		LOGGER.info("ProjectCoordinator stopped");
	}

	/**
	 * Wires the sink pushes go through — {@code BrowserPanel::pushStateUpdate}, set once the
	 * browser exists. Safe to call from any thread; {@code null} restores the no-op default.
	 */
	public void setStateSink(Consumer<String> stateSink)
	{
		this.stateSink = stateSink != null ? stateSink : (json -> {});
	}

	/** The active printer's project list — {@code []} if none is selected or it has none. */
	public ArrayNode projectsArrayJson()
	{
		return ProjectJson.projectsArray(
				printerDiscoveryCoordinator.activePrinter().map(this::projectsForPrinter).orElseGet(List::of));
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
		RegisteredPrinter printer = printerDiscoveryCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		ProjectSummary summary = projectsForPrinter(printer).stream()
				.filter(s -> pathMatches(s, path))
				.findFirst()
				.orElseThrow(() -> new NoSuchElementException("Unknown project: " + path));
		projectManager.forgetProject(summary);
		pushProjects();
	}

	private List<ProjectSummary> projectsForPrinter(RegisteredPrinter printer)
	{
		return projectManager.getProjectsForPrinter(printer);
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
		stateSink.accept(patch.toString());
	}
}
