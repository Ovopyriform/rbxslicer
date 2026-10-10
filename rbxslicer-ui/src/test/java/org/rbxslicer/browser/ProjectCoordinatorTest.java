package org.rbxslicer.browser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.fasterxml.jackson.databind.JsonNode;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.data.ProfileRef;
import org.rbxslicer.project.manager.ProjectManager;
import org.rbxslicer.project.manager.ProjectSummary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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
	@Mock private PrinterState printerState;

	/** The real bundled library: every bundled head has draft/normal/fine. */
	private final PrintProfileLibraryManager profileLibrary = new PrintProfileLibraryManager(null);

	private ProjectCoordinator coordinator;
	private final List<String> pushes = new ArrayList<>();

	@BeforeEach
	void setUp()
	{
		when(printer.getIdentity()).thenReturn("printer-a");
		when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));

		coordinator = new ProjectCoordinator(projectManager, panelCoordinator, subsystem, profileLibrary);
		coordinator.setStateSink(pushes::add);
		coordinator.start();
	}

	private static ProjectSummary summary(String path)
	{
		return new ProjectSummary("printer-a", Path.of(path), "name", null);
	}

	@Test
	void start_registersActivePrinterPrinterSetAndPrinterStateListeners()
	{
		verify(panelCoordinator).addActivePrinterListener(any());
		verify(subsystem).addPrinterChangeListener(any());
		verify(panelCoordinator).addPrinterStateListener(any());
	}

	@Test
	void stop_unregistersAllListeners()
	{
		coordinator.stop();

		verify(panelCoordinator).removeActivePrinterListener(any());
		verify(subsystem).removePrinterChangeListener(any());
		verify(panelCoordinator).removePrinterStateListener(any());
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

	// -------------------------------------------------------------------------
	// Print profile (Prepare view's Quality picker)
	// -------------------------------------------------------------------------

	private void fitHead(String typeCode)
	{
		when(printer.getState()).thenReturn(printerState);
		when(printerState.getHead()).thenReturn(new HeadState(EEPROMState.PROGRAMMED, typeCode, "uid", true, null));
	}

	private void withActiveProject(ProfileRef selected, Path path)
	{
		when(projectManager.getActiveProject(printer)).thenReturn(project);
		when(project.getSelectedProfile()).thenReturn(selected);
		when(project.getProjectPath()).thenReturn(path);
	}

	private static List<String> optionIds(JsonNode json)
	{
		List<String> ids = new ArrayList<>();
		json.get("options").forEach(o -> ids.add(o.get("id").asText()));
		return ids;
	}

	/** Runs the active-printer listener — one real way a push (and so a reconcile) happens. */
	private void firePush()
	{
		ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
		verify(panelCoordinator).addActivePrinterListener(captor.capture());
		captor.getValue().run();
	}

	@Test
	void printProfiles_offersTheFittedHeadsProfiles_withoutTheBaseProfile()
	{
		fitHead("RBX01-DM");
		withActiveProject(new ProfileRef("RBX01-DM", "fine"), null);

		JsonNode json = coordinator.printProfilesJson();

		assertThat(json.get("unavailable").isNull()).isTrue();
		assertThat(json.get("headType").asText()).isEqualTo("RBX01-DM");
		assertThat(optionIds(json)).containsExactlyInAnyOrder("draft", "normal", "fine");
		assertThat(json.get("selectedId").asText()).isEqualTo("fine");
	}

	@Test
	void printProfiles_saysWhyItIsUnavailable()
	{
		when(projectManager.getActiveProject(printer)).thenReturn(null);
		assertThat(coordinator.printProfilesJson().get("unavailable").asText()).isEqualTo("noProject");

		withActiveProject(null, null); // a project, but no programmed head
		assertThat(coordinator.printProfilesJson().get("unavailable").asText()).isEqualTo("noHead");

		fitHead("NOT-A-HEAD");
		assertThat(coordinator.printProfilesJson().get("unavailable").asText()).isEqualTo("noProfiles");

		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());
		assertThat(coordinator.printProfilesJson().get("unavailable").asText()).isEqualTo("noPrinter");
	}

	@Test
	void aHeadSwap_keepsTheSameQuality_andSavesTheProject() throws IOException
	{
		fitHead("RBXDV-S1"); // project still points at the previous head's "fine"
		withActiveProject(new ProfileRef("RBX01-DM", "fine"), Path.of("/tmp/a.rbxproj"));

		firePush();

		verify(project).setSelectedProfile(new ProfileRef("RBXDV-S1", "fine"));
		verify(projectManager).saveProject(project);
	}

	@Test
	void aHeadSwap_toAHeadLackingTheSelectedProfile_fallsBackToNormal() throws IOException
	{
		fitHead("RBXDV-S1");
		withActiveProject(new ProfileRef("RBX01-DM", "U123456789ABCDE"), Path.of("/tmp/a.rbxproj"));

		firePush();

		verify(project).setSelectedProfile(new ProfileRef("RBXDV-S1", "normal"));
	}

	@Test
	void aProjectWithNoSelectedProfile_getsNormalForTheFittedHead() throws IOException
	{
		fitHead("RBX01-DM");
		withActiveProject(null, Path.of("/tmp/a.rbxproj"));

		firePush();

		verify(project).setSelectedProfile(new ProfileRef("RBX01-DM", "normal"));
	}

	@Test
	void aSelectionAlreadyValidForTheHead_isLeftAloneAndNotSaved() throws IOException
	{
		fitHead("RBX01-DM");
		withActiveProject(new ProfileRef("RBX01-DM", "draft"), Path.of("/tmp/a.rbxproj"));

		firePush();

		verify(project, never()).setSelectedProfile(any());
		verify(projectManager, never()).saveProject(any());
	}

	@Test
	void anUnsavedProject_isReconciledInMemoryWithoutSaving() throws IOException
	{
		fitHead("RBX01-DM");
		withActiveProject(null, null);

		firePush();

		verify(project).setSelectedProfile(new ProfileRef("RBX01-DM", "normal"));
		verify(projectManager, never()).saveProject(any());
	}

	@Test
	void setPrintProfile_selectsAndSavesAProfileOfTheFittedHead() throws IOException
	{
		fitHead("RBX01-DM");
		withActiveProject(new ProfileRef("RBX01-DM", "normal"), Path.of("/tmp/a.rbxproj"));

		coordinator.setPrintProfile("fine");

		verify(project).setSelectedProfile(new ProfileRef("RBX01-DM", "fine"));
		verify(projectManager).saveProject(project);
		assertThat(pushes).isNotEmpty();
	}

	@Test
	void setPrintProfile_rejectsAProfileTheFittedHeadDoesNotHave()
	{
		fitHead("RBX01-DM");
		withActiveProject(new ProfileRef("RBX01-DM", "normal"), null);

		assertThatThrownBy(() -> coordinator.setPrintProfile("nope"))
				.isInstanceOf(IllegalArgumentException.class);
		verify(project, never()).setSelectedProfile(any());
	}

	@Test
	void setPrintProfile_withoutAProject_orAHead_failsDistinctly()
	{
		when(projectManager.getActiveProject(printer)).thenReturn(null);
		assertThatThrownBy(() -> coordinator.setPrintProfile("fine")).isInstanceOf(NoSuchElementException.class);

		withActiveProject(null, null);
		assertThatThrownBy(() -> coordinator.setPrintProfile("fine")).isInstanceOf(IllegalStateException.class);
	}

	/**
	 * The real {@code PrinterPanelCoordinator#selectPrinter} is {@code synchronized} and runs the
	 * active-printer listeners while holding its monitor, and {@code activePrinter()} takes the
	 * same monitor. The listener's work on {@code project-io} must therefore never call back into
	 * it, or selecting a printer deadlocks the app.
	 */
	@Test
	void selectingAPrinter_whileItsCoordinatorLockIsHeld_doesNotDeadlock()
	{
		Object lock = new Object();
		when(panelCoordinator.activePrinter()).thenAnswer(inv -> {
			synchronized (lock)
			{
				return Optional.of(printer);
			}
		});
		ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
		verify(panelCoordinator).addActivePrinterListener(captor.capture());

		assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
			synchronized (lock)
			{
				captor.getValue().run();
			}
		});
		assertThat(pushes).isNotEmpty();
	}
}
