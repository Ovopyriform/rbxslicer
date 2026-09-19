package org.rbxslicer.browser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mocks every constructor collaborator ({@link ProjectManager}, {@link PrinterPanelCoordinator},
 * {@link PrinterSubsystem}) rather than wiring real instances — {@link RegisteredPrinter}'s
 * constructors are package-private to {@code org.rbxslicer.printer.manager} (same constraint
 * {@link PrinterPanelCoordinatorTest} works around), and this shape sidesteps the cross-package
 * test-constructor friction the {@code PrinterSubsystemTest} precedent already documents.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProjectCoordinatorTest
{
	@Mock private ProjectManager projectManager;
	@Mock private PrinterPanelCoordinator panelCoordinator;
	@Mock private PrinterSubsystem subsystem;
	@Mock private RegisteredPrinter printer;
	@Mock private IProject project;

	private ProjectCoordinator coordinator;
	private final List<String> pushes = new ArrayList<>();

	@BeforeEach
	void setUp()
	{
		when(printer.getIdentity()).thenReturn("printer-a");
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));

		coordinator = new ProjectCoordinator(projectManager, panelCoordinator, subsystem);
		coordinator.setStateSink(pushes::add);
		coordinator.start();
	}

	private static ProjectSummary summary(String path)
	{
		return new ProjectSummary("printer-a", Path.of(path), "name", null);
	}

	@Test
	void start_registersActivePrinterAndPrinterSetListeners()
	{
		verify(panelCoordinator).addActivePrinterListener(any());
		verify(subsystem).addPrinterChangeListener(any());
	}

	@Test
	void stop_unregistersBothListeners()
	{
		coordinator.stop();

		verify(panelCoordinator).removeActivePrinterListener(any());
		verify(subsystem).removePrinterChangeListener(any());
	}

	@Test
	void setActiveProject_resolvesSummaryByPath_andActivatesIt()
	{
		ProjectSummary summary = summary("/tmp/a.rbxproj");
		when(projectManager.getProjectsForPrinter(printer)).thenReturn(List.of(summary));

		coordinator.setActiveProject("/tmp/a.rbxproj");

		verify(projectManager).setActiveProject(printer, summary);
		assertThat(pushes).isNotEmpty();
	}

	@Test
	void setActiveProject_unknownPath_throws()
	{
		when(projectManager.getProjectsForPrinter(printer)).thenReturn(List.of());

		assertThatThrownBy(() -> coordinator.setActiveProject("/tmp/missing.rbxproj"))
				.isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void setActiveProject_noActivePrinter_throws()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.setActiveProject("/tmp/a.rbxproj"))
				.isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void createProject_activatesTheNewProject_ratherThanClosingIt() throws IOException
	{
		when(projectManager.createProject(printer, "My Project")).thenReturn(project);

		coordinator.createProject(Path.of("/tmp/new.rbxproj"), "My Project");

		verify(projectManager).saveProjectAs(project, Path.of("/tmp/new.rbxproj"), printer);
		verify(projectManager).setActiveProject(printer, project);
		verify(projectManager, never()).closeProject(any());
	}

	@Test
	void openProject_registersAndActivatesTheProject()
	{
		Path path = Path.of("/tmp/existing.rbxproj");
		ProjectSummary summary = new ProjectSummary("printer-a", path, "Existing", null);
		when(projectManager.registerExistingProject(path, printer)).thenReturn(true);
		when(projectManager.getProjectsForPrinter(printer)).thenReturn(List.of(summary));

		coordinator.openProject(path);

		verify(projectManager).setActiveProject(printer, summary);
	}

	@Test
	void openProject_unreadableArchive_throwsAndNeverActivates()
	{
		Path path = Path.of("/tmp/broken.rbxproj");
		when(projectManager.registerExistingProject(path, printer)).thenReturn(false);

		assertThatThrownBy(() -> coordinator.openProject(path))
				.isInstanceOf(IllegalArgumentException.class);
		verify(projectManager, never()).setActiveProject(eq(printer), any(ProjectSummary.class));
	}

	@Test
	void ejectingAPrinterWithAnActiveProject_clearsIt()
	{
		ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
		verify(subsystem).addPrinterChangeListener(captor.capture());
		Runnable onPrinterSetChanged = captor.getValue();

		when(subsystem.registeredPrinters()).thenReturn(List.of()); // printer-a no longer tracked
		when(projectManager.activePrinterIds()).thenReturn(Set.of("printer-a"));

		onPrinterSetChanged.run();

		verify(projectManager).clearActiveProject("printer-a");
	}

	@Test
	void printerSetChange_withNoActiveProjectsAffected_clearsNothing()
	{
		ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
		verify(subsystem).addPrinterChangeListener(captor.capture());
		Runnable onPrinterSetChanged = captor.getValue();

		when(subsystem.registeredPrinters()).thenReturn(List.of(printer)); // still tracked
		when(projectManager.activePrinterIds()).thenReturn(Set.of("printer-a"));

		onPrinterSetChanged.run();

		verify(projectManager, never()).clearActiveProject(any());
	}
}
