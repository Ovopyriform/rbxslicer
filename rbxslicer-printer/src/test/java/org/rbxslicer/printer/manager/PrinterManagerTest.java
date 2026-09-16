package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Unit tests for {@link PrinterManager}.
 *
 * <p>Uses an inline executor (runs submitted tasks immediately on the calling thread) and an
 * inline event dispatcher (runs runnables immediately inline). No real hardware is required.
 */
@ExtendWith(MockitoExtension.class)
class PrinterManagerTest
{
	@Mock private UsbPrinterMonitor usbMonitor;
	@Mock private PrinterConnectionFactory factory;
	@Mock private IPrinterConnection usbConn;
	@Mock private IPrinterConnection netConn;

	/** Runs submitted tasks synchronously on the calling thread. */
	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();

	/** Dispatches runnables immediately inline. */
	private static final java.util.function.Consumer<Runnable> INLINE_DISPATCHER = Runnable::run;

	private PrinterManager manager;

	@BeforeEach
	void setUp() throws Exception
	{
		// lenient: getType() is only called in tests that check absent-printer USB filtering;
		// not all tests trigger that code path.
		lenient().when(usbConn.getType()).thenReturn(ConnectionType.USB);
		lenient().when(netConn.getType()).thenReturn(ConnectionType.NETWORK);

		manager = new PrinterManager(usbMonitor, factory, new PrinterDefinitionLibrary(), new PrintHeadLibraryManager(null),
				(identity, conn) -> new PrinterCommsChannel(conn, INLINE_EXECUTOR), INLINE_DISPATCHER);
	}

	// -------------------------------------------------------------------------
	// USB auto-connect
	// -------------------------------------------------------------------------

	@Test
	void usbDiscovery_newPrinter_autoConnects() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));

		verify(usbConn).open();
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void usbDiscovery_openFails_statusIsError() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		org.mockito.Mockito.doThrow(new PrinterConnectionException("port busy"))
				.when(usbConn).open();

		manager.onUsbDiscovery(List.of(dp));

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.ERROR);
	}

	@Test
	void usbDiscovery_printerVanishes_markedDisconnectedAndKept() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);

		// Printer disappears
		manager.onUsbDiscovery(List.of());

		verify(usbConn).close();
		assertThat(manager.getRegisteredPrinters()).hasSize(1); // still present
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void usbDiscovery_printerReappears_reconnectsNoDuplicate() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));
		manager.onUsbDiscovery(List.of()); // vanish → DISCONNECTED
		manager.onUsbDiscovery(List.of(dp)); // reappear → reconnect

		verify(usbConn, times(2)).open(); // initial + reconnect
		assertThat(manager.getRegisteredPrinters()).hasSize(1); // no duplicate
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void usbDiscovery_knownModel_exposesDefinition() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001"); // model "RBX01" — bundled definition
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));

		assertThat(manager.getRegisteredPrinters().get(0).getDefinition())
				.isPresent()
				.get()
				.satisfies(def -> assertThat(def.getId()).isEqualTo("RBX01"));
	}

	@Test
	void usbDiscovery_unknownModel_definitionEmpty() throws Exception
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "NOPE", "sm",
				"0001", "D768", "My Robox", "FF8800");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));

		assertThat(manager.getRegisteredPrinters().get(0).getDefinition()).isEmpty();
	}

	@Test
	void usbDiscovery_printerStaysConnected_noExtraOpen() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));
		manager.onUsbDiscovery(List.of(dp)); // second tick — already CONNECTED
		manager.onUsbDiscovery(List.of(dp)); // third tick

		verify(usbConn, times(1)).open(); // open called only once
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
	}

	// -------------------------------------------------------------------------
	// Network — user-initiated connect
	// -------------------------------------------------------------------------

	@Test
	void connectNetwork_newPrinter_tracked() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		manager.connectNetwork(dp, null);

		verify(netConn).open();
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(manager.getRegisteredPrinters().get(0).getType())
				.isEqualTo(ConnectionType.NETWORK);
	}

	@Test
	void connectNetwork_alreadyConnected_noop() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		manager.connectNetwork(dp, null);
		manager.connectNetwork(dp, null); // second call while CONNECTED

		verify(netConn, times(1)).open();
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
	}

	@Test
	void connectNetwork_afterDisconnect_reconnects() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		manager.connectNetwork(dp, null);
		manager.disconnect(manager.getRegisteredPrinters().get(0));
		manager.connectNetwork(dp, null); // reconnect

		verify(netConn, times(2)).open();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void connectNetwork_storesConnectedVia() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		RegisteredServer root = mock(RegisteredServer.class);

		manager.connectNetwork(dp, root);

		assertThat(manager.getRegisteredPrinters().get(0).getConnectedVia()).isSameAs(root);
	}

	@Test
	void connectNetwork_readsPrinterIdPostConnect_resolvesDefinition() throws Exception
	{
		// Mirrors NetworkPrinterScanTask.parseNetworkPrinter: model unknown at discovery time,
		// the opaque Root connection handle is used as the serial.
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"RBX10\",\"edition\":\"sk\","
				+ "\"weekOfManufacture\":\"14\",\"yearOfManufacture\":\"26\","
				+ "\"poNumber\":\"RBX\",\"serialNumber\":\"0001\",\"checkByte\":\"C\","
				+ "\"electronicsVersion\":\"1\",\"printerFriendlyName\":\"My RoboxPRO\","
				+ "\"printerColour\":\"0xff8800ff\"}";
		PrinterIDResponse idResponse = (PrinterIDResponse) new CeltechCommandCodec().decode(json);
		when(netConn.send(any())).thenReturn(idResponse);

		manager.connectNetwork(dp, null);

		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getDiscoveredPrinter().getModel()).isEqualTo("RBX10");
		assertThat(p.getDiscoveredPrinter().getEdition()).isEqualTo("sk");
		assertThat(p.getDefinition()).isPresent();
		assertThat(p.getDefinition().get().getId()).isEqualTo("RBX10");

		// Real device identity/name/firmware replace the discovery-time Root-server placeholders
		assertThat(p.getIdentity()).isEqualTo("0001");
		assertThat(p.getDiscoveredPrinter().getSerialNumber()).isEqualTo("0001");
		assertThat(p.getDiscoveredPrinter().getFriendlyName()).isEqualTo("My RoboxPRO");
		assertThat(p.getDiscoveredPrinter().getFirmwareVersion()).isEqualTo("1");
	}

	@Test
	void connectNetwork_readPrinterIdFails_staysConnectedWithoutDefinitionOrReidentify() throws Exception
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenThrow(new PrinterConnectionException("timeout"));

		manager.connectNetwork(dp, null);

		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(p.getDefinition()).isEmpty();
		assertThat(p.getIdentity()).isEqualTo("cf70bb0799c849fe"); // unchanged — no reidentify on failure
	}

	@Test
	void connectNetwork_readPrinterId_collidesWithExistingUsbPrinter_keepsBothEntries() throws Exception
	{
		// Same physical printer already tracked via USB under its real serial "0001"
		DiscoveredPrinter usbDp = usbPrinter("0001");
		when(factory.create(usbDp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(usbDp));
		RegisteredPrinter usbEntry = manager.getRegisteredPrinters().get(0);

		DiscoveredPrinter netDp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"RBX01\",\"edition\":\"sm\","
				+ "\"weekOfManufacture\":\"14\",\"yearOfManufacture\":\"26\","
				+ "\"poNumber\":\"RBX\",\"serialNumber\":\"0001\",\"checkByte\":\"C\","
				+ "\"electronicsVersion\":\"1\",\"printerFriendlyName\":\"My Robox\","
				+ "\"printerColour\":\"0xff8800ff\"}";
		when(netConn.send(any())).thenReturn((PrinterIDResponse) new CeltechCommandCodec().decode(json));

		manager.connectNetwork(netDp, null);

		assertThat(manager.getRegisteredPrinters()).hasSize(2); // no entry lost or merged
		assertThat(usbEntry.getIdentity()).isEqualTo("0001"); // USB entry untouched
		RegisteredPrinter netEntry = manager.getRegisteredPrinters().stream()
				.filter(p -> p != usbEntry).findFirst().orElseThrow();
		assertThat(netEntry.getIdentity()).isEqualTo("cf70bb0799c849fe"); // kept apart, not overwritten
	}

	// -------------------------------------------------------------------------
	// disconnect()
	// -------------------------------------------------------------------------

	@Test
	void disconnect_closesConnectionAndKeepsEntry() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));

		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		manager.disconnect(p);

		verify(usbConn).close();
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	// -------------------------------------------------------------------------
	// Active printer
	// -------------------------------------------------------------------------

	@Test
	void activePrinterId_defaultsToNull()
	{
		assertThat(manager.activePrinterId()).isNull();
	}

	@Test
	void setActivePrinter_isReturnedByActivePrinterId()
	{
		manager.setActivePrinter("0001");

		assertThat(manager.activePrinterId()).isEqualTo("0001");
	}

	@Test
	void setActivePrinter_toleratesAnUntrackedIdentity()
	{
		// A value restored before restore() has run, or an identity that never shows up — either
		// way this must not throw; it's simply "whichever identity to prefer, if it's tracked."
		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> manager.setActivePrinter("does-not-exist"));
		assertThat(manager.activePrinterId()).isEqualTo("does-not-exist");
	}

	@Test
	void setActivePrinter_null_clearsSelection()
	{
		manager.setActivePrinter("0001");
		manager.setActivePrinter(null);

		assertThat(manager.activePrinterId()).isNull();
	}

	// -------------------------------------------------------------------------
	// Liveness (PrinterStatePollService.onResult — see PrinterStatePollServiceTest for how a
	// dead identity is actually derived; this covers only PrinterManager's own reaction to it)
	// -------------------------------------------------------------------------

	@Test
	void liveness_deadIdentity_marksDisconnectedAndCloses() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);

		// Simulate PrinterStatePollService declaring "0001" dead
		manager.onLivenessFailure(List.of("0001"));

		verify(usbConn).close();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void liveness_emptyResult_staysConnected() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));

		// No printer declared dead — empty list
		manager.onLivenessFailure(List.of());

		verify(usbConn, never()).close();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	// -------------------------------------------------------------------------
	// forgetNetwork
	// -------------------------------------------------------------------------

	@Test
	void forgetNetwork_removesEntryAndClosesConnection() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, null);
		assertThat(manager.getRegisteredPrinters()).hasSize(1);

		manager.forgetNetwork(manager.getRegisteredPrinters().get(0));

		verify(netConn).close();
		assertThat(manager.getRegisteredPrinters()).isEmpty();
	}

	@Test
	void forgetNetwork_usbPrinter_throws() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));

		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
				() -> manager.forgetNetwork(p));
	}

	@Test
	void liveness_ignoresAlreadyDisconnectedEntry() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));
		manager.disconnect(manager.getRegisteredPrinters().get(0)); // already DISCONNECTED

		// Stale liveness result for same identity (race between poll-tick snapshot and disconnect)
		manager.onLivenessFailure(List.of("0001"));

		// close() called once by disconnect(); onLivenessFailure skips non-CONNECTED entry
		verify(usbConn, times(1)).close();
	}

	// -------------------------------------------------------------------------
	// disconnectPrintersFromServer / forgetPrintersFromServer
	// -------------------------------------------------------------------------

	@Test
	void disconnectPrintersFromServer_disconnectsMatchingPrinters_keepsEntry() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, root);

		manager.disconnectPrintersFromServer(root);

		verify(netConn).close();
		assertThat(manager.getRegisteredPrinters()).hasSize(1); // retained
		assertThat(manager.getRegisteredPrinters().get(0).getStatus())
				.isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void disconnectPrintersFromServer_ignoresPrintersOnDifferentRoot() throws Exception
	{
		RegisteredServer root1 = mock(RegisteredServer.class);
		RegisteredServer root2 = mock(RegisteredServer.class);
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, root1);

		manager.disconnectPrintersFromServer(root2); // different Root — no effect

		verify(netConn, never()).close();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus())
				.isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void disconnectPrintersFromServer_ignoresUsbPrinters() throws Exception
	{
		// USB printers have connectedVia == null; a non-null root should never match
		RegisteredServer root = mock(RegisteredServer.class);
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp));

		manager.disconnectPrintersFromServer(root);

		// USB printer was never connected via root → no extra close
		verify(usbConn, never()).close();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus())
				.isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void forgetPrintersFromServer_removesMatchingPrinters() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, root);

		manager.forgetPrintersFromServer(root);

		assertThat(manager.getRegisteredPrinters()).isEmpty();
	}

	@Test
	void forgetPrintersFromServer_doesNotRemovePrintersOnDifferentRoot() throws Exception
	{
		RegisteredServer root1 = mock(RegisteredServer.class);
		RegisteredServer root2 = mock(RegisteredServer.class);
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, root1);

		manager.forgetPrintersFromServer(root2);

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
	}

	// -------------------------------------------------------------------------
	// Helpers
	// -------------------------------------------------------------------------

	private static DiscoveredPrinter usbPrinter(String serial)
	{
		return new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", serial, "D768", "My Robox", "FF8800");
	}

	private static DiscoveredPrinter netPrinter(String serial)
	{
		return new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX01", "sm", serial, "D768", "Root", "FF8800");
	}

	// -------------------------------------------------------------------------
	// Inline executor — runs submitted tasks synchronously on the calling thread
	// -------------------------------------------------------------------------

	private static final class InlineExecutor implements ExecutorService
	{
		@Override public void execute(Runnable command) { command.run(); }
		@Override public Future<?> submit(Runnable task) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(null); }
		@Override public <T> Future<T> submit(Callable<T> task) { try { return java.util.concurrent.CompletableFuture.completedFuture(task.call()); } catch (Exception e) { throw new RuntimeException(e); } }
		@Override public <T> Future<T> submit(Runnable task, T result) { task.run(); return java.util.concurrent.CompletableFuture.completedFuture(result); }
		@Override public void shutdown() {}
		@Override public List<Runnable> shutdownNow() { return List.of(); }
		@Override public boolean isShutdown() { return false; }
		@Override public boolean isTerminated() { return false; }
		@Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
		@Override public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(Collection<? extends Callable<T>> tasks) { throw new UnsupportedOperationException(); }
		@Override public <T> T invokeAny(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) { throw new UnsupportedOperationException(); }
	}
}
