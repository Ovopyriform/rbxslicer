package org.rbxslicer.browser;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.settings.SettingsStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link RegisteredPrinter}'s constructors are package-private to
 * {@code org.rbxslicer.printer.manager} (see {@link PrinterJsonTest}'s own note on the same
 * constraint) — every printer fixture here is a Mockito mock rather than a real instance.
 *
 * <p>Drives {@link PrinterPanelCoordinator} the same way {@link PrinterSubsystem} really does:
 * captures the {@code Runnable} passed to {@link PrinterSubsystem#addPrinterChangeListener}
 * during {@link PrinterPanelCoordinator#start()}, then re-stubs {@code registeredPrinters()} and
 * invokes it to simulate a printer-set change. {@link PrinterSubsystem} now also owns the active
 * printer id itself (see {@link PrinterPanelCoordinator}'s own class Javadoc) — since
 * {@code subsystem} here is a bare mock rather than a real instance, {@code setUp} stubs
 * {@code activePrinterId()}/{@code setActivePrinter(String)} against one shared mutable slot so the
 * mock actually behaves like the real thing for the duration of a test, instead of every call to
 * {@code activePrinterId()} returning {@code null} regardless of what was set.
 */
@ExtendWith(MockitoExtension.class)
class PrinterPanelCoordinatorTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Mock
	private PrinterSubsystem subsystem;

	@Mock
	private SettingsStore settingsStore;

	private PrinterPanelCoordinator coordinator;

	/** The listener {@code PrinterPanelCoordinator.start()} registered — really the whole
	 *  {@code pushPrinters()} method, fired the way {@code PrinterSubsystem} really fires it on
	 *  every add/remove/status-change. */
	private Runnable onPrinterManagerChanged;

	private final List<String> pushes = new ArrayList<>();

	@BeforeEach
	void setUp()
	{
		lenient().when(subsystem.registeredPrinters()).thenReturn(List.of());

		// See class Javadoc — backs subsystem.activePrinterId()/setActivePrinter(String) with a
		// single mutable slot so the mock carries state the way the real PrinterSubsystem does.
		String[] activeSlot = { null };
		lenient().when(subsystem.activePrinterId()).thenAnswer(inv -> activeSlot[0]);
		lenient().doAnswer(inv ->
		{
			activeSlot[0] = inv.getArgument(0, String.class);
			return null;
		}).when(subsystem).setActivePrinter(nullable(String.class));

		coordinator = new PrinterPanelCoordinator(subsystem, settingsStore, null);
		coordinator.setStateSink(pushes::add);
		coordinator.start();

		ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
		verify(subsystem).addPrinterChangeListener(captor.capture());
		onPrinterManagerChanged = captor.getValue();
	}

	/**
	 * A fully-stubbed mock — every field {@link PrinterJson#printerSummaryJson} reads, since
	 * {@code pushPrinters()} serializes the whole tracked set on every simulated change, not just
	 * the printer(s) a given test cares about.
	 */
	private static RegisteredPrinter printer(String identity)
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("VIRTUAL", "", "", "RBX01", "",
				identity, "1.0", "Printer " + identity, "FF8800");

		RegisteredPrinter p = mock(RegisteredPrinter.class);
		lenient().when(p.getIdentity()).thenReturn(identity);
		lenient().when(p.getStatus()).thenReturn(ConnectionStatus.DISCONNECTED);
		lenient().when(p.getType()).thenReturn(ConnectionType.VIRTUAL);
		lenient().when(p.getDiscoveredPrinter()).thenReturn(dp);
		lenient().when(p.getState()).thenReturn(PrinterState.UNKNOWN);
		return p;
	}

	private void trackedSetIs(RegisteredPrinter... printers)
	{
		when(subsystem.registeredPrinters()).thenReturn(List.of(printers));
		onPrinterManagerChanged.run();
	}

	/**
	 * The regression this coordinator shipped with: a tracked printer dropping out of the set (an
	 * eject) must detach its {@code PrinterState} listener without throwing
	 * {@code IllegalStateException("Entry was removed")} — see
	 * {@code PrinterPanelCoordinator#reconcileStateListeners}'s own note on
	 * {@code IdentityHashMap}'s live-entry iterator.
	 */
	@Test
	void aPrinterDisappearingFromTheTrackedSetIsReconciledWithoutThrowing()
	{
		RegisteredPrinter a = printer("0001");
		trackedSetIs(a);

		assertThatCode(() -> trackedSetIs()).doesNotThrowAnyException();

		verify(a).removeStateListener(any());
		assertThat(coordinator.printersArrayJson().size()).isZero();
		assertThat(pushes).isNotEmpty();

		JsonNode lastPatch = parse(pushes.get(pushes.size() - 1));
		assertThat(lastPatch.get("printers").size()).isZero();
	}

	@Test
	void ejectingTheActivePrinterSelectsTheFirstRemainingPrinter()
	{
		RegisteredPrinter a = printer("0001");
		RegisteredPrinter b = printer("0002");
		RegisteredPrinter c = printer("0003");
		trackedSetIs(a, b, c);
		coordinator.selectPrinter("0001");
		assertThat(coordinator.activePrinterId()).isEqualTo("0001");

		trackedSetIs(b, c);

		assertThat(coordinator.activePrinterId()).isEqualTo("0002");
	}

	@Test
	void ejectingTheOnlyPrinterLeavesNothingSelected()
	{
		RegisteredPrinter a = printer("0001");
		trackedSetIs(a);
		assertThat(coordinator.activePrinterId()).isEqualTo("0001");

		trackedSetIs();

		assertThat(coordinator.activePrinterId()).isNull();
	}

	@Test
	void ejectingAnInactivePrinterKeepsTheSelection()
	{
		RegisteredPrinter a = printer("0001");
		RegisteredPrinter b = printer("0002");
		RegisteredPrinter c = printer("0003");
		trackedSetIs(a, b, c);
		coordinator.selectPrinter("0003");

		trackedSetIs(a, c);

		assertThat(coordinator.activePrinterId()).isEqualTo("0003");
	}

	@Test
	void aSoleTrackedPrinterIsAutoSelected()
	{
		RegisteredPrinter a = printer("0001");
		assertThat(coordinator.activePrinterId()).isNull();

		trackedSetIs(a);

		assertThat(coordinator.activePrinterId()).isEqualTo("0001");
	}

	@Test
	void aSecondTrackedPrinterDoesNotStealTheSelection()
	{
		RegisteredPrinter a = printer("0001");
		RegisteredPrinter b = printer("0002");
		trackedSetIs(a);
		assertThat(coordinator.activePrinterId()).isEqualTo("0001");

		trackedSetIs(a, b);

		assertThat(coordinator.activePrinterId()).isEqualTo("0001");
	}

	/**
	 * S4: {@code pushPrinters}'s dedup key must cover {@code activePrinterId} as well as the
	 * serialized {@code printers} array. Selects a printer (its own standalone push, unconditional),
	 * then re-fires the tracked-set-changed listener with the printers array unchanged from what
	 * {@code pushPrinters} itself last sent — simulating an unrelated status tick. If the dedup key
	 * were the printers array alone (the bug), this second push would be swallowed even though
	 * {@code activePrinterId} now differs from what that last {@code pushPrinters} patch carried.
	 */
	@Test
	void anActivePrinterIdOnlyChangeStillPushes()
	{
		RegisteredPrinter a = printer("0001");
		RegisteredPrinter b = printer("0002");
		trackedSetIs(a, b); // pushPrinters(): activePrinterId=null, printers=[a,b]
		int pushesAfterFirstSet = pushes.size();

		coordinator.selectPrinter("0001"); // its own standalone push, unconditional
		int pushesAfterSelect = pushes.size();
		assertThat(pushesAfterSelect).isGreaterThan(pushesAfterFirstSet);

		onPrinterManagerChanged.run(); // unrelated re-fire; registeredPrinters() stub unchanged

		assertThat(pushes.size()).isGreaterThan(pushesAfterSelect);
		JsonNode lastPatch = parse(pushes.get(pushes.size() - 1));
		assertThat(lastPatch.get("printers")).isNotNull();
		assertThat(lastPatch.get("activePrinterId").asText()).isEqualTo("0001");
	}

	private static JsonNode parse(String json)
	{
		try
		{
			return MAPPER.readTree(json);
		}
		catch (Exception e)
		{
			throw new AssertionError("Not valid JSON: " + json, e);
		}
	}
}
