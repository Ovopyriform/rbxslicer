package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.CameraInfo;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;
import org.rbxslicer.printer.network.discovery.ServerTarget;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareError;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.Heater;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.HeadPosition;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Unit tests for {@link PrinterSubsystem}. Every collaborator is a Mockito mock — this class
 * exercises the wiring/orchestration {@link PrinterSubsystem} itself owns, not
 * {@link PrinterManager}/{@link ServerManager}'s own internals (already covered by
 * {@code PrinterManagerTest}/{@code ServerManagerTest}).
 */
@ExtendWith(MockitoExtension.class)
class PrinterSubsystemTest
{
	@Mock private PrinterManager printerManager;
	@Mock private ServerManager serverManager;
	@Mock private ServerDiscoveryService serverDiscoveryService;
	@Mock private NetworkPrinterDiscoveryService networkPrinterDiscoveryService;
	@Mock private RegisteredPrinterStore printerStore;
	@Mock private RegisteredServerStore serverStore;
	@Mock private ConnectivityPreferences connectivityPreferences;

	/** Runs {@link ExecutorService#execute(Runnable)} synchronously on the calling thread. */
	@Mock private ExecutorService rootReconcileExecutor;

	private PrinterSubsystem subsystem;

	@BeforeEach
	void setUp()
	{
		lenient().when(serverStore.load()).thenReturn(List.of());
		lenient().when(printerStore.load()).thenReturn(List.of());
		lenient().when(connectivityPreferences.isAutoConnectSolePrinter()).thenReturn(true);
		lenient().when(networkPrinterDiscoveryService.scanOnce(any())).thenReturn(List.of());
		lenient().when(printerManager.reconnectPrintersFromServer(any(), any())).thenReturn(List.of());
		lenient().doAnswer(invocation ->
		{
			((Runnable) invocation.getArgument(0)).run();
			return null;
		}).when(rootReconcileExecutor).execute(any());

		subsystem = new PrinterSubsystem(printerManager, serverManager, serverDiscoveryService,
				networkPrinterDiscoveryService, printerStore, serverStore, connectivityPreferences,
				rootReconcileExecutor);
		// Deterministic single scan attempt — see the field's own Javadoc.
		subsystem.reconcileScanRetryMillis = 0;
	}

	// -------------------------------------------------------------------------
	// App lifetime
	// -------------------------------------------------------------------------

	@Test
	void start_restoresServersBeforePrinters_thenStartsBothManagers()
	{
		subsystem.start();

		InOrder order = Mockito.inOrder(serverManager, printerManager);
		order.verify(serverManager).restore(List.of());
		order.verify(printerManager).restore(List.of());
		order.verify(serverManager).start();
		order.verify(printerManager).start();
	}

	@Test
	void start_wiresAllThreeCascadeListeners()
	{
		subsystem.start();

		// One root-connected listener now — scan-then-reconcile-then-auto-connect, unified so the
		// old two-listener race (reconnect from a stale handle vs. scan-then-auto-connect) can't
		// happen — see PrinterSubsystem#onRootConnected's own Javadoc.
		verify(serverManager, times(1)).addRootConnectedListener(any());
		verify(serverManager).addRootDisconnectedListener(any());
		verify(serverManager).addRootForgottenListener(any());
	}

	@Test
	void start_isIdempotent()
	{
		subsystem.start();
		subsystem.start();

		verify(serverManager, times(1)).restore(any());
		verify(serverManager, times(1)).start();
		verify(printerManager, times(1)).start();
		verify(serverManager, times(1)).addRootConnectedListener(any());
	}

	@Test
	void cascade_rootConnected_reconnectsPrinters()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer server = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(server);

		listener.accept(server);

		verify(printerManager).reconnectPrintersFromServer(same(server), eq(List.of()));
	}

	@Test
	void cascade_rootDisconnected_disconnectsPrinters()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootDisconnectedListener();

		RegisteredServer server = mock(RegisteredServer.class);
		listener.accept(server);

		verify(printerManager).disconnectPrintersFromServer(server);
	}

	@Test
	void cascade_rootForgotten_forgetsPrinters()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootForgottenListener();

		RegisteredServer server = mock(RegisteredServer.class);
		listener.accept(server);

		verify(printerManager).forgetPrintersFromServer(server);
	}

	@Test
	void stop_beforeStart_isNoOp()
	{
		subsystem.stop();

		verify(serverManager, never()).stop();
		verify(printerManager, never()).stop();
		verify(serverManager, never()).removeRootConnectedListener(any());
	}

	@Test
	void stop_detachesTheExactListenerInstancesStartAdded()
	{
		subsystem.start();
		Consumer<RegisteredServer> connected = captureRootConnectedListener();
		Consumer<RegisteredServer> disconnected = captureRootDisconnectedListener();
		Consumer<RegisteredServer> forgotten = captureRootForgottenListener();

		subsystem.stop();

		verify(serverManager).removeRootConnectedListener(same(connected));
		verify(serverManager).removeRootDisconnectedListener(same(disconnected));
		verify(serverManager).removeRootForgottenListener(same(forgotten));
		verify(serverManager).stop();
		verify(printerManager).stop();
	}

	@Test
	void stop_isIdempotent()
	{
		subsystem.start();
		subsystem.stop();
		subsystem.stop();

		verify(serverManager, times(1)).stop();
		verify(printerManager, times(1)).stop();
	}

	// -------------------------------------------------------------------------
	// Registered-set reads / subscriptions
	// -------------------------------------------------------------------------

	@Test
	void registeredPrinters_delegatesToPrinterManager()
	{
		RegisteredPrinter p = mock(RegisteredPrinter.class);
		when(printerManager.getRegisteredPrinters()).thenReturn(List.of(p));

		assertThat(subsystem.registeredPrinters()).containsExactly(p);
	}

	@Test
	void registeredRoots_delegatesToServerManager()
	{
		RegisteredServer s = mock(RegisteredServer.class);
		when(serverManager.getRegisteredRoots()).thenReturn(List.of(s));

		assertThat(subsystem.registeredRoots()).containsExactly(s);
	}

	@Test
	void addPrinterChangeListener_delegatesDirectlyToPrinterManager()
	{
		Runnable listener = () -> {};
		subsystem.addPrinterChangeListener(listener);
		verify(printerManager).addChangeListener(listener);

		subsystem.removePrinterChangeListener(listener);
		verify(printerManager).removeChangeListener(listener);
	}

	@Test
	void activePrinterId_delegatesToPrinterManager()
	{
		when(printerManager.activePrinterId()).thenReturn("0001");

		assertThat(subsystem.activePrinterId()).isEqualTo("0001");
	}

	@Test
	void setActivePrinter_delegatesToPrinterManager()
	{
		subsystem.setActivePrinter("0001");

		verify(printerManager).setActivePrinter("0001");
	}

	// -------------------------------------------------------------------------
	// Dialog-scoped discovery
	// -------------------------------------------------------------------------

	@Test
	void startDiscovery_wiresAndStartsBothServices()
	{
		subsystem.startDiscovery();

		verify(serverDiscoveryService).setOnResult(any());
		verify(networkPrinterDiscoveryService).setOnResult(any());
		verify(serverDiscoveryService).start();
		verify(networkPrinterDiscoveryService).start();
		assertThat(subsystem.isDiscovering()).isTrue();
	}

	@Test
	void startDiscovery_isIdempotent()
	{
		subsystem.startDiscovery();
		subsystem.startDiscovery();

		verify(serverDiscoveryService, times(1)).start();
	}

	@Test
	void stopDiscovery_beforeStart_isNoOp()
	{
		subsystem.stopDiscovery();

		verify(serverDiscoveryService, never()).cancel();
	}

	@Test
	void stopDiscovery_cancelsDetachesClearsAndNotifies()
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredServer>> onRoots = captureOnResult(serverDiscoveryService);
		onRoots.accept(List.of(server("uuid-1", "10.0.0.1")));
		assertThat(subsystem.discoveredRoots()).isNotEmpty();

		boolean[] notified = { false };
		subsystem.addDiscoveryListener(() -> notified[0] = true);

		subsystem.stopDiscovery();

		verify(serverDiscoveryService).cancel();
		verify(networkPrinterDiscoveryService).cancel();
		verify(serverDiscoveryService).setOnResult(isNull());
		verify(networkPrinterDiscoveryService).setOnResult(isNull());
		assertThat(subsystem.discoveredRoots()).isEmpty();
		assertThat(subsystem.discoveredPrinters()).isEmpty();
		assertThat(subsystem.isDiscovering()).isFalse();
		assertThat(notified[0]).as("discovery listener notified of the clear").isTrue();
	}

	@Test
	void discoveryTick_updatesSnapshotAndNotifiesListener()
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredServer>> onRoots = captureOnResult(serverDiscoveryService);

		boolean[] notified = { false };
		subsystem.addDiscoveryListener(() -> notified[0] = true);

		DiscoveredServer found = server("uuid-1", "10.0.0.1");
		onRoots.accept(List.of(found));

		assertThat(subsystem.discoveredRoots()).containsExactly(found);
		assertThat(notified[0]).isTrue();
	}

	@Test
	void probe_notFound_throwsNoSuchElementException() throws Exception
	{
		when(serverDiscoveryService.probe("10.0.0.9")).thenReturn(null);

		assertThatThrownBy(() -> subsystem.probe("10.0.0.9"))
				.isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void probe_mergesFoundServerIntoSnapshot() throws Exception
	{
		DiscoveredServer found = server("uuid-9", "10.0.0.9");
		when(serverDiscoveryService.probe("10.0.0.9")).thenReturn(found);

		DiscoveredServer result = subsystem.probe("10.0.0.9");

		assertThat(result).isSameAs(found);
		assertThat(subsystem.discoveredRoots()).containsExactly(found);
	}

	/**
	 * Regression test for the read-modify-write race {@link PrinterSubsystem#probe} used to be
	 * exposed to: a scan tick's result landing between {@link ServerDiscoveryService#probe}
	 * returning and the merge into {@code discoveredRoots} used to be built from a snapshot taken
	 * <em>before</em> the blocking probe call, so a concurrent scan result was silently clobbered
	 * rather than merged with. Firing the "concurrent" scan result from inside the mocked
	 * {@code probe()} call — the exact instant the original bug's window was open — reproduces the
	 * interleaving deterministically without a real race.
	 */
	@Test
	void probe_scanResultLandingDuringTheProbeCall_neitherIsLost() throws Exception
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredServer>> onRoots = captureOnResult(serverDiscoveryService);

		DiscoveredServer scanned = server("scan-uuid", "10.0.0.5");
		DiscoveredServer probed = server("probe-uuid", "10.0.0.9");

		when(serverDiscoveryService.probe("10.0.0.9")).thenAnswer(invocation ->
		{
			onRoots.accept(List.of(scanned));
			return probed;
		});

		DiscoveredServer result = subsystem.probe("10.0.0.9");

		assertThat(result).isSameAs(probed);
		assertThat(subsystem.discoveredRoots()).containsExactlyInAnyOrder(scanned, probed);
	}

	// -------------------------------------------------------------------------
	// pairRoot / addNetworkPrinter
	// -------------------------------------------------------------------------

	@Test
	void pairRoot_resolvesAddressAgainstSnapshot_andConnects()
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredServer>> onRoots = captureOnResult(serverDiscoveryService);
		DiscoveredServer found = server("uuid-1", "10.0.0.1");
		onRoots.accept(List.of(found));

		subsystem.pairRoot("10.0.0.1", "1234");

		verify(serverManager).connectRoot(same(found), eq("1234"));
	}

	@Test
	void pairRoot_unknownAddress_throwsNoSuchElementException()
	{
		assertThatThrownBy(() -> subsystem.pairRoot("10.0.0.1", "1234"))
				.isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void addNetworkPrinter_resolvesAgainstSnapshot_andConnects()
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredPrinter>> onPrinters = captureOnResult(networkPrinterDiscoveryService);
		DiscoveredPrinter printer = networkPrinter("printer-1", "10.0.0.1");
		onPrinters.accept(List.of(printer));

		RegisteredServer via = mock(RegisteredServer.class);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(via);

		subsystem.addNetworkPrinter("printer-1", "10.0.0.1");

		verify(printerManager).connectNetwork(same(printer), same(via));
	}

	@Test
	void addNetworkPrinter_unknownPrinter_throwsNoSuchElementException()
	{
		assertThatThrownBy(() -> subsystem.addNetworkPrinter("printer-1", "10.0.0.1"))
				.isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void addNetworkPrinter_rootNotConnected_throwsNoSuchElementException()
	{
		subsystem.startDiscovery();
		Consumer<List<DiscoveredPrinter>> onPrinters = captureOnResult(networkPrinterDiscoveryService);
		onPrinters.accept(List.of(networkPrinter("printer-1", "10.0.0.1")));

		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(null);

		assertThatThrownBy(() -> subsystem.addNetworkPrinter("printer-1", "10.0.0.1"))
				.isInstanceOf(NoSuchElementException.class);
	}

	// -------------------------------------------------------------------------
	// Root-connected: scan, reconcile, auto-connect
	// -------------------------------------------------------------------------

	@Test
	void rootConnected_scansBeforeReconciling()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		List<DiscoveredPrinter> live = List.of(networkPrinter("printer-1", "10.0.0.1"));
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234"))).thenReturn(live);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);

		InOrder order = Mockito.inOrder(networkPrinterDiscoveryService, printerManager);
		listener.accept(root);

		order.verify(networkPrinterDiscoveryService).scanOnce(new ServerTarget("10.0.0.1", "1234"));
		order.verify(printerManager).reconnectPrintersFromServer(same(root), eq(live));
	}

	@Test
	void rootConnected_neverConnectsWithoutALiveListing()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);

		listener.accept(root);

		verify(printerManager).reconnectPrintersFromServer(same(root), eq(List.of()));
		verify(printerManager, never()).connectNetwork(any(), any());
	}

	@Test
	void rootConnected_soleUnclaimedPrinter_autoConnects()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		DiscoveredPrinter printer = networkPrinter("printer-1", "10.0.0.1");
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234")))
				.thenReturn(List.of(printer));
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);
		// The reconcile claimed nothing — this printer is genuinely new/unbound.
		when(printerManager.reconnectPrintersFromServer(same(root), any())).thenReturn(List.of(printer));

		listener.accept(root);

		verify(printerManager).connectNetwork(same(printer), same(root));
	}

	@Test
	void rootConnected_solePrinterAlreadyClaimedByTheRebind_doesNotAlsoConnectIt()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		DiscoveredPrinter printer = networkPrinter("printer-1", "10.0.0.1");
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234")))
				.thenReturn(List.of(printer));
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);
		// The reconcile already rebound/reconnected the sole printer — nothing left unclaimed.
		when(printerManager.reconnectPrintersFromServer(same(root), any())).thenReturn(List.of());

		listener.accept(root);

		verify(printerManager, never()).connectNetwork(any(), any());
	}

	@Test
	void rootConnected_twoPrintersListed_doesNotAutoConnect()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		List<DiscoveredPrinter> live = List.of(
				networkPrinter("printer-1", "10.0.0.1"),
				networkPrinter("printer-2", "10.0.0.1"));
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234"))).thenReturn(live);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);
		when(printerManager.reconnectPrintersFromServer(same(root), any())).thenReturn(live);

		listener.accept(root);

		verify(printerManager, never()).connectNetwork(any(), any());
	}

	@Test
	void rootConnected_preferenceDisabled_stillReconciles_butDoesNotAutoConnect()
	{
		when(connectivityPreferences.isAutoConnectSolePrinter()).thenReturn(false);
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		DiscoveredPrinter printer = networkPrinter("printer-1", "10.0.0.1");
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234")))
				.thenReturn(List.of(printer));
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);
		when(printerManager.reconnectPrintersFromServer(same(root), any())).thenReturn(List.of(printer));

		listener.accept(root);

		// The scan/reconcile is correctness, not a convenience — it still runs with the preference
		// off. Only the sole-printer auto-connect itself is gated.
		verify(printerManager).reconnectPrintersFromServer(same(root), any());
		verify(printerManager, never()).connectNetwork(any(), any());
	}

	@Test
	void rootConnected_rootDroppedBeforeScanReturns_doesNotReconcile()
	{
		subsystem.start();
		Consumer<RegisteredServer> listener = captureRootConnectedListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234")))
				.thenReturn(List.of(networkPrinter("printer-1", "10.0.0.1")));
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(null);

		listener.accept(root);

		verify(printerManager, never()).reconnectPrintersFromServer(any(), any());
		verify(printerManager, never()).connectNetwork(any(), any());
	}

	// -------------------------------------------------------------------------
	// Root-alive: retry printers declared dead while the Root itself stayed connected
	// -------------------------------------------------------------------------

	@Test
	void rootAlive_withDisconnectedOwnedPrinter_rescansAndReconnects_withoutAutoConnect()
	{
		subsystem.start();
		Consumer<RegisteredServer> alive = captureRootAliveListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		List<DiscoveredPrinter> live = List.of(networkPrinter("printer-1", "10.0.0.1"));
		when(printerManager.hasDisconnectedPrintersFrom(root)).thenReturn(true);
		when(networkPrinterDiscoveryService.scanOnce(new ServerTarget("10.0.0.1", "1234"))).thenReturn(live);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);
		when(printerManager.reconnectPrintersFromServer(same(root), eq(live))).thenReturn(live);

		alive.accept(root);

		verify(printerManager).reconnectPrintersFromServer(same(root), eq(live));
		// A retry restores tracked printers only — a sole unclaimed printer is not auto-connected.
		verify(printerManager, never()).connectNetwork(any(), any());
	}

	@Test
	void rootAlive_nothingDisconnected_doesNotScan()
	{
		subsystem.start();
		Consumer<RegisteredServer> alive = captureRootAliveListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(printerManager.hasDisconnectedPrintersFrom(root)).thenReturn(false);

		alive.accept(root);

		verify(networkPrinterDiscoveryService, never()).scanOnce(any());
	}

	@Test
	void rootAlive_retriesAreThrottledPerRoot()
	{
		subsystem.start();
		Consumer<RegisteredServer> alive = captureRootAliveListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(printerManager.hasDisconnectedPrintersFrom(root)).thenReturn(true);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);

		alive.accept(root);
		alive.accept(root); // next heartbeat, well inside deadPrinterRetryMillis

		verify(networkPrinterDiscoveryService, times(1)).scanOnce(any());
	}

	@Test
	void rootAlive_retriesAgainOnceTheThrottleHasElapsed()
	{
		subsystem.deadPrinterRetryMillis = 0;
		subsystem.start();
		Consumer<RegisteredServer> alive = captureRootAliveListener();

		RegisteredServer root = registeredServer("uuid-1", "10.0.0.1", "1234");
		when(printerManager.hasDisconnectedPrintersFrom(root)).thenReturn(true);
		when(serverManager.connectedRootForAddress("10.0.0.1")).thenReturn(root);

		alive.accept(root);
		alive.accept(root);

		verify(networkPrinterDiscoveryService, times(2)).scanOnce(any());
	}

	@Test
	void stop_removesTheRootAliveListener()
	{
		subsystem.start();
		Consumer<RegisteredServer> alive = captureRootAliveListener();

		subsystem.stop();

		verify(serverManager).removeRootAliveListener(same(alive));
	}

	@Test
	void isAutoConnectSolePrinter_delegatesToPreferences()
	{
		when(connectivityPreferences.isAutoConnectSolePrinter()).thenReturn(false);

		assertThat(subsystem.isAutoConnectSolePrinter()).isFalse();
	}

	@Test
	void setAutoConnectSolePrinter_delegatesToPreferences()
	{
		subsystem.setAutoConnectSolePrinter(false);

		verify(connectivityPreferences).setAutoConnectSolePrinter(false);
	}

	// -------------------------------------------------------------------------
	// Helpers
	// -------------------------------------------------------------------------

	private static DiscoveredServer server(String uuid, String address)
	{
		return new DiscoveredServer(address, "Root", "1.0", uuid, 0, "");
	}

	private static DiscoveredPrinter networkPrinter(String printerId, String serverAddress)
	{
		return new DiscoveredPrinter("NETWORK", "", serverAddress, "", "", printerId, "", "Root", "FF8800", printerId);
	}

	/** A mocked, CONNECTED {@link RegisteredServer} at {@code address} with the given identity/pin. */
	private static RegisteredServer registeredServer(String identity, String address, String pin)
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn(identity);
		lenient().when(root.getPin()).thenReturn(pin);
		lenient().when(root.getDiscoveredRoot()).thenReturn(server(identity, address));
		return root;
	}

	/** Returns the single root-connected listener {@link PrinterSubsystem#start()} registers. */
	@SuppressWarnings("unchecked")
	private Consumer<RegisteredServer> captureRootConnectedListener()
	{
		ArgumentCaptor<Consumer<RegisteredServer>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(serverManager).addRootConnectedListener(captor.capture());
		return captor.getValue();
	}

	@SuppressWarnings("unchecked")
	private Consumer<RegisteredServer> captureRootAliveListener()
	{
		ArgumentCaptor<Consumer<RegisteredServer>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(serverManager).addRootAliveListener(captor.capture());
		return captor.getValue();
	}

	@SuppressWarnings("unchecked")
	private Consumer<RegisteredServer> captureRootDisconnectedListener()
	{
		ArgumentCaptor<Consumer<RegisteredServer>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(serverManager).addRootDisconnectedListener(captor.capture());
		return captor.getValue();
	}

	@SuppressWarnings("unchecked")
	private Consumer<RegisteredServer> captureRootForgottenListener()
	{
		ArgumentCaptor<Consumer<RegisteredServer>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(serverManager).addRootForgottenListener(captor.capture());
		return captor.getValue();
	}

	@SuppressWarnings("unchecked")
	private static Consumer<List<DiscoveredServer>> captureOnResult(ServerDiscoveryService service)
	{
		ArgumentCaptor<Consumer<List<DiscoveredServer>>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(service).setOnResult(captor.capture());
		return captor.getValue();
	}

	@SuppressWarnings("unchecked")
	private static Consumer<List<DiscoveredPrinter>> captureOnResult(NetworkPrinterDiscoveryService service)
	{
		ArgumentCaptor<Consumer<List<DiscoveredPrinter>>> captor = ArgumentCaptor.forClass(Consumer.class);
		verify(service).setOnResult(captor.capture());
		return captor.getValue();
	}

	// -------------------------------------------------------------------------
	// Light commands
	// -------------------------------------------------------------------------

	/** A CONNECTED USB printer whose connection records every packet sent and answers with a clean ack. */
	private static final class LightRig
	{
		final IPrinterConnection connection = mock(IPrinterConnection.class);
		final java.util.concurrent.ExecutorService executor = Executors.newSingleThreadExecutor();
		final List<RoboxTxPacket> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
		final RegisteredPrinter printer;

		LightRig(String colourHex) throws Exception
		{
			when(connection.getType()).thenReturn(ConnectionType.USB);
			lenient().when(connection.send(any())).thenAnswer(inv ->
			{
				sent.add(inv.getArgument(0));
				return new AckResponse();
			});
			DiscoveredPrinter info = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm", "0001",
					"D768", "My Robox", colourHex);
			printer = new RegisteredPrinter("0001", info, new PrinterCommsChannel(connection, executor), null);
			printer.setStatus(ConnectionStatus.CONNECTED);
		}
	}

	private LightRig rig;

	@AfterEach
	void shutDownRig()
	{
		if (rig != null)
			rig.executor.shutdownNow();
	}

	@Test
	void setChamberLight_on_usesThePrintersOwnColour_andRecordsIt() throws Exception
	{
		rig = new LightRig("FF8800");

		LightState state = subsystem.setChamberLight(rig.printer, true, false).join();

		assertThat(rig.sent).hasSize(1);
		assertThat(rig.sent.get(0).getPacketType()).isEqualTo(TxPacketTypeEnum.SET_AMBIENT_LED_COLOUR);
		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo("FF8800");
		assertThat(state).isEqualTo(new LightState(true, false, false));
		assertThat(rig.printer.getLights()).contains(state);
	}

	@Test
	void setChamberLight_daylight_sendsWhite()  throws Exception
	{
		rig = new LightRig("FF8800");

		LightState state = subsystem.setChamberLight(rig.printer, true, true).join();

		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo("FFFFFF");
		assertThat(state).isEqualTo(new LightState(true, true, false));
	}

	@Test
	void setChamberLight_off_sendsBlack_andDropsDaylight() throws Exception
	{
		rig = new LightRig("FF8800");
		subsystem.setChamberLight(rig.printer, true, true).join();

		LightState state = subsystem.setChamberLight(rig.printer, false, true).join();

		assertThat(rig.sent.get(1).getMessagePayload()).isEqualTo("000000");
		assertThat(state).isEqualTo(new LightState(false, false, false));
	}

	@Test
	void setChamberLight_withNoReportedPrinterColour_fallsBackToWhite() throws Exception
	{
		rig = new LightRig("");

		subsystem.setChamberLight(rig.printer, true, false).join();

		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo("FFFFFF");
	}

	@Test
	void setHeadLight_sendsM129ThenM128_asNewlineTerminatedGcode() throws Exception
	{
		rig = new LightRig("FF8800");

		LightState on = subsystem.setHeadLight(rig.printer, true).join();
		LightState off = subsystem.setHeadLight(rig.printer, false).join();

		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType)
				.containsOnly(TxPacketTypeEnum.EXECUTE_GCODE);
		assertThat(rig.sent).extracting(RoboxTxPacket::getMessagePayload).containsExactly("M129\n", "M128\n");
		assertThat(on.head()).isTrue();
		assertThat(off.head()).isFalse();
	}

	@Test
	void chamberAndHeadLights_keepEachOthersState() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.setChamberLight(rig.printer, true, true).join();
		LightState state = subsystem.setHeadLight(rig.printer, true).join();

		assertThat(state).isEqualTo(new LightState(true, true, true));
	}

	@Test
	void lightCommands_onAPrinterThatIsNotConnected_failFastAndSendNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.setChamberLight(rig.printer, true, false))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> subsystem.setHeadLight(rig.printer, true))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void aFailedSend_leavesTheRecordedStateUntouched() throws Exception
	{
		rig = new LightRig("FF8800");
		when(rig.connection.send(any())).thenThrow(new PrinterConnectionException("port gone"));

		assertThatThrownBy(() -> subsystem.setHeadLight(rig.printer, true).join())
				.isInstanceOf(CompletionException.class);
		assertThat(rig.printer.getLights()).isEmpty();
	}

	@Test
	void aFirmwareErrorAck_isRejected_andLeavesTheRecordedStateUntouched() throws Exception
	{
		rig = new LightRig("FF8800");
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		when(rig.connection.send(any())).thenReturn(error);

		assertThatThrownBy(() -> subsystem.setChamberLight(rig.printer, true, false).join())
				.isInstanceOf(CompletionException.class)
				.hasRootCauseInstanceOf(IllegalStateException.class);
		assertThat(rig.printer.getLights()).isEmpty();
	}

	@Test
	void disconnecting_forgetsTheRecordedLightState() throws Exception
	{
		rig = new LightRig("FF8800");
		subsystem.setHeadLight(rig.printer, true).join();

		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThat(rig.printer.getLights()).isEmpty();
	}

	// -------------------------------------------------------------------------
	// Filament eject
	// -------------------------------------------------------------------------

	/** An otherwise-idle state with both extruders fitted and the given filament switches. */
	private static PrinterState stateWithFilament(boolean e, boolean d, boolean switch1, boolean switch2)
	{
		PrinterState u = PrinterState.UNKNOWN;
		return new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), e, d, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"", 0, false, false, false, switch1, switch2);
	}

	@Test
	void ejectFilament_extruder0_sendsM121E() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithFilament(true, true, true, true), System.currentTimeMillis());

		subsystem.ejectFilament(rig.printer, 0).join();

		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType).containsExactly(TxPacketTypeEnum.EXECUTE_GCODE);
		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo("M121 E\n");
	}

	@Test
	void ejectFilament_extruder1_sendsM121D() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithFilament(true, true, true, true), System.currentTimeMillis());

		subsystem.ejectFilament(rig.printer, 1).join();

		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo("M121 D\n");
	}

	@Test
	void ejectFilament_onTheExtruderWhoseSwitchIsOpen_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		// extruder D has filament, extruder E's switch is open
		rig.printer.updateState(stateWithFilament(true, true, false, true), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 0))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("No filament");
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void ejectFilament_onAnExtruderThatIsNotFitted_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		// the switch reads closed but the extruder isn't present
		rig.printer.updateState(stateWithFilament(true, false, true, true), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 1))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void ejectFilament_onAPrinterThatIsNotIdle_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		PrinterState u = stateWithFilament(true, true, true, true);
		rig.printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), true, true, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"M13-------------", 0, false, false, false, true, true), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 0))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not idle");
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void ejectFilament_onAPrinterThatIsNotConnected_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithFilament(true, true, true, true), System.currentTimeMillis());
		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 0))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void ejectFilament_withAnExtruderOtherThan0Or1_isRejectedBeforeAnythingIsSent() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithFilament(true, true, true, true), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 2))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, -1))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void ejectFilament_aFirmwareErrorAck_failsTheFuture() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithFilament(true, true, true, true), System.currentTimeMillis());
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		doAnswer(inv ->
		{
			rig.sent.add(inv.getArgument(0));
			return error;
		}).when(rig.connection).send(any());

		assertThatThrownBy(() -> subsystem.ejectFilament(rig.printer, 0).join())
				.isInstanceOf(CompletionException.class)
				.hasRootCauseInstanceOf(IllegalStateException.class);
	}

	// -------------------------------------------------------------------------
	// Axis jog
	// -------------------------------------------------------------------------

	private List<String> sentGCode()
	{
		return rig.sent.stream().map(p -> p.getMessagePayload().trim()).toList();
	}

	@Test
	void jogAxis_switchesToRelative_moves_thenBackToAbsolute() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.jogAxis(rig.printer, 'x', 10).join();

		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType)
				.containsOnly(TxPacketTypeEnum.EXECUTE_GCODE);
		assertThat(sentGCode()).containsExactly("G91", "G0 X10", "G90");
	}

	@Test
	void jogAxis_formatsNegativeAndFractionalDistances() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.jogAxis(rig.printer, 'Z', -2.5).join();

		assertThat(sentGCode()).containsExactly("G91", "G0 Z-2.5", "G90");
	}

	@Test
	void jogAxis_aRejectedMove_stillRestoresAbsoluteMode_andFailsTheFuture() throws Exception
	{
		rig = new LightRig("FF8800");
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		doAnswer(inv ->
		{
			RoboxTxPacket packet = inv.getArgument(0);
			rig.sent.add(packet);
			return packet.getMessagePayload().startsWith("G0 ") ? error : new AckResponse();
		}).when(rig.connection).send(any());

		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'y', 10).join())
				.isInstanceOf(CompletionException.class)
				.hasRootCauseInstanceOf(IllegalStateException.class);
		assertThat(sentGCode()).containsExactly("G91", "G0 Y10", "G90");
	}

	@Test
	void jogAxis_onAPrinterThatIsNotIdle_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		PrinterState u = PrinterState.UNKNOWN;
		rig.printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"M13-------------", 0, false, false, false, false, false), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'x', 10))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not idle");
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void jogAxis_onAPrinterThatIsNotConnected_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'x', 10))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void jogAxis_withABadAxisOrDistance_isRejectedBeforeAnythingIsSent() throws Exception
	{
		rig = new LightRig("FF8800");

		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'e', 10)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'x', 0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'x', Double.NaN)).isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	// -------------------------------------------------------------------------
	// Macro jobs
	// -------------------------------------------------------------------------

	// -------------------------------------------------------------------------
	// Commanded state — a command's result reaches getState() on the ack, not the next poll
	// -------------------------------------------------------------------------

	@Test
	void setHeaterTarget_onAck_appearsInStateAndNotifiesListeners_withoutAPoll() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 200), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.OFF, 0));
		List<PrinterState> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
		rig.printer.addStateListener(seen::add);

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();

		assertThat(rig.printer.getState().getNozzle0().getTargetTemperature()).isEqualTo(215);
		assertThat(rig.printer.getState().getNozzle0().getMode()).isEqualTo(HeaterMode.NORMAL);
		assertThat(seen).hasSize(1);
	}

	@Test
	void setHeaterTarget_inFirstLayerMode_changesTheFirstLayerTarget_andTheChamberItsOwn() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.FIRST_LAYER, 200), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.OFF, 0));

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		subsystem.setHeaterTarget(rig.printer, Heater.AMBIENT, 35).join();

		assertThat(rig.printer.getState().getNozzle0().getFirstLayerTargetTemperature()).isEqualTo(215);
		assertThat(rig.printer.getState().getNozzle0().getTargetTemperature()).isEqualTo(200);
		assertThat(rig.printer.getState().getAmbientTargetTemperature()).isEqualTo(35);
	}

	@Test
	void setHeaterOn_onAck_showsTheModeAndTarget_andOffClearsThem() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");

		subsystem.setHeaterOn(rig.printer, Heater.BED, true, 80).join();
		assertThat(rig.printer.getState().getBed().getMode()).isEqualTo(HeaterMode.NORMAL);
		assertThat(rig.printer.getState().getBed().getTargetTemperature()).isEqualTo(80);

		subsystem.setHeaterOn(rig.printer, Heater.BED, false, 0).join();
		assertThat(rig.printer.getState().getBed().getMode()).isEqualTo(HeaterMode.OFF);
		assertThat(rig.printer.getState().getBed().getTargetTemperature()).isZero();
	}

	@Test
	void jogAxis_onAck_leavesThePositionAloneAndMarksThePrinterBusyUntilItSettles() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.jogAxis(rig.printer, 'x', 10).join();

		// The head hasn't been seen to move yet — only the printer's own report moves it.
		assertThat(rig.printer.getState().getHeadPosition()).isEqualTo(HeadPosition.ORIGIN);
		assertThat(rig.printer.getState().isCommandPending()).isTrue();
		assertThat(rig.printer.getState().isIdle()).isFalse();
	}

	@Test
	void jogAxis_aRejectedMove_leavesThePositionAlone() throws Exception
	{
		rig = new LightRig("FF8800");
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		doAnswer(inv ->
		{
			RoboxTxPacket packet = inv.getArgument(0);
			rig.sent.add(packet);
			return packet.getMessagePayload().startsWith("G0 ") ? error : new AckResponse();
		}).when(rig.connection).send(any());

		assertThatThrownBy(() -> subsystem.jogAxis(rig.printer, 'y', 10).join())
				.isInstanceOf(CompletionException.class);

		assertThat(rig.printer.getState().getHeadPosition()).isEqualTo(HeadPosition.ORIGIN);
	}

	@Test
	void runMacroJob_onAck_makesThePrinterNotIdleAtOnce() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.runMacroJob(rig.printer, "M2--------------", List.of("G28")).join();

		assertThat(rig.printer.getState().getRunningPrintJobID()).isEqualTo("M2--------------");
		assertThat(rig.printer.getState().isIdle()).isFalse();
	}

	@Test
	void aPollThatBeganBeforeACommand_isDroppedRatherThanRollingTheCommandBack() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 200), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.OFF, 0));
		long epochAtPollStart = rig.printer.commandEpoch();
		PrinterState staleReading = rig.printer.getState();

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		rig.printer.updateState(staleReading, System.currentTimeMillis(), epochAtPollStart);

		assertThat(rig.printer.getState().getNozzle0().getTargetTemperature()).isEqualTo(215);
	}

	@Test
	void aPollThatBeganAfterACommand_isApplied() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 200), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.OFF, 0));
		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		long epochAtPollStart = rig.printer.commandEpoch();

		rig.printer.updateState(stateWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 214), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.OFF, 0), 0), System.currentTimeMillis(), epochAtPollStart);

		assertThat(rig.printer.getState().getNozzle0().getTargetTemperature()).isEqualTo(214);
	}

	private static final String JOB_ID = "M24-------------";

	@Test
	void runMacroJob_sendsStartChunkEndThenInitiate_inOrder() throws Exception
	{
		rig = new LightRig("FF8800");

		subsystem.runMacroJob(rig.printer, JOB_ID, List.of(";Home", "G90 ;absolute", "", "G28 Y")).join();

		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType).containsExactly(
				TxPacketTypeEnum.START_OF_DATA_FILE,
				TxPacketTypeEnum.END_OF_DATA_FILE,
				TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(rig.sent.get(0).getMessagePayload()).isEqualTo(JOB_ID);
		assertThat(rig.sent.get(1).getMessagePayload()).isEqualTo("G90\rG28 Y\r");
		assertThat(rig.sent.get(1).getSequenceNumber()).isZero();
		assertThat(rig.sent.get(2).getMessagePayload()).isEqualTo(JOB_ID);
	}

	@Test
	void runMacroJob_splitsLongGcodeIntoNumberedChunks_withTheRemainderInTheEnd() throws Exception
	{
		rig = new LightRig("FF8800");
		// 100 x "G1 X10 Y10\r" (10 chars + CR = 11) = 1100 chars -> 512 + 512 + 76
		List<String> lines = java.util.Collections.nCopies(100, "G1 X10 Y10");

		subsystem.runMacroJob(rig.printer, JOB_ID, lines).join();

		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType).containsExactly(
				TxPacketTypeEnum.START_OF_DATA_FILE,
				TxPacketTypeEnum.DATA_FILE_CHUNK,
				TxPacketTypeEnum.DATA_FILE_CHUNK,
				TxPacketTypeEnum.END_OF_DATA_FILE,
				TxPacketTypeEnum.INITIATE_PRINT);
		assertThat(rig.sent.subList(1, 4)).extracting(RoboxTxPacket::getSequenceNumber).containsExactly(0, 1, 2);
		assertThat(rig.sent.subList(1, 4)).extracting(p -> p.getMessagePayload().length())
				.containsExactly(512, 512, 76);
		String reassembled = rig.sent.subList(1, 4).stream().map(RoboxTxPacket::getMessagePayload)
				.collect(java.util.stream.Collectors.joining());
		assertThat(reassembled).isEqualTo("G1 X10 Y10\r".repeat(100));
	}

	@Test
	void runMacroJob_aFirmwareErrorAckMidSequence_failsAndNeverInitiatesTheJob() throws Exception
	{
		rig = new LightRig("FF8800");
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		// start acked cleanly, the first chunk answered with an error
		doAnswer(inv ->
		{
			RoboxTxPacket packet = inv.getArgument(0);
			rig.sent.add(packet);
			return packet.getPacketType() == TxPacketTypeEnum.START_OF_DATA_FILE ? new AckResponse() : error;
		}).when(rig.connection).send(any());

		assertThatThrownBy(() -> subsystem.runMacroJob(rig.printer, JOB_ID, List.of("G28 Y")).join())
				.isInstanceOf(CompletionException.class)
				.hasRootCauseInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).extracting(RoboxTxPacket::getPacketType)
				.doesNotContain(TxPacketTypeEnum.INITIATE_PRINT);
	}

	@Test
	void runMacroJob_onAPrinterThatIsNotConnected_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.runMacroJob(rig.printer, JOB_ID, List.of("G28 Y")))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void runMacroJob_onAPrinterThatIsAlreadyRunningAJob_failsFastAndSendsNothing() throws Exception
	{
		rig = new LightRig("FF8800");
		PrinterState u = PrinterState.UNKNOWN;
		rig.printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"M13-------------", 0, false, false, false, false, false), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.runMacroJob(rig.printer, JOB_ID, List.of("G28 Y")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not idle");
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void runMacroJob_withNoExecutableGcode_isRejectedBeforeAnythingIsSent() throws Exception
	{
		rig = new LightRig("FF8800");

		assertThatThrownBy(() -> subsystem.runMacroJob(rig.printer, JOB_ID, List.of(";only a comment", "  ")))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	// -------------------------------------------------------------------------
	// Heaters
	// -------------------------------------------------------------------------

	private static final PrintHeadLibraryManager HEADS = new PrintHeadLibraryManager(null);

	/** An otherwise-idle state with the given bundled head fitted and the given heater modes/targets. */
	private static PrinterState stateWithHeaters(String headId, HeaterState nozzle0, HeaterState nozzle1,
			HeaterState bed, int ambientTarget)
	{
		PrinterState u = PrinterState.UNKNOWN;
		HeadState head = new HeadState(EEPROMState.PROGRAMMED, headId, "UID", true, HEADS.findById(headId).orElseThrow());
		return new PrinterState(nozzle0, nozzle1, bed, 20, ambientTarget, false,
				head, u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"", 0, false, false, false, false, false);
	}

	private static HeaterState heater(HeaterMode mode, int target)
	{
		return new HeaterState(mode, 20, target, 0);
	}

	private void riggedWithHeaters(String headId, HeaterState nozzle0, HeaterState nozzle1, HeaterState bed)
			throws Exception
	{
		rig = new LightRig("FF8800");
		rig.printer.updateState(stateWithHeaters(headId, nozzle0, nozzle1, bed, 0), System.currentTimeMillis());
	}

	private void riggedWithOffHeaters(String headId) throws Exception
	{
		riggedWithHeaters(headId, heater(HeaterMode.OFF, 0), heater(HeaterMode.OFF, 0), heater(HeaterMode.OFF, 0));
	}

	@Test
	void setHeaterTarget_eachHeater_sendsItsOwnGCode() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_1, 220).join();
		subsystem.setHeaterTarget(rig.printer, Heater.BED, 80).join();
		subsystem.setHeaterTarget(rig.printer, Heater.AMBIENT, 35).join();

		assertThat(sentGCode()).containsExactly("M104 S215", "M104 T220", "M140 S80", "M170 S35");
	}

	@Test
	void setHeaterTarget_whileAHeaterIsInFirstLayerMode_editsTheFirstLayerTarget() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.FIRST_LAYER, 200), heater(HeaterMode.FIRST_LAYER, 200),
				heater(HeaterMode.FIRST_LAYER, 90));

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_1, 216).join();
		subsystem.setHeaterTarget(rig.printer, Heater.BED, 85).join();

		// legacy sent M140 for the bed even here, silently editing the wrong target
		assertThat(sentGCode()).containsExactly("M103 S215", "M103 T216", "M139 S85");
	}

	@Test
	void setHeaterOn_off_zeroesTheTarget() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 200), heater(HeaterMode.NORMAL, 200),
				heater(HeaterMode.NORMAL, 80));

		subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_0, false, 0).join();
		subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_1, false, 0).join();
		subsystem.setHeaterOn(rig.printer, Heater.BED, false, 0).join();

		assertThat(sentGCode()).containsExactly("M104 S0", "M104 T0", "M140 S0");
	}

	@Test
	void setHeaterOn_on_setsTheTargetBeforeTheBareOnCommand_soItNeverHeatsToZero() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");

		subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_0, true, 215).join();
		subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_1, true, 220).join();
		subsystem.setHeaterOn(rig.printer, Heater.BED, true, 80).join();

		assertThat(sentGCode()).containsExactly("M104 S215", "M104 S", "M104 T220", "M104 T", "M140 S80", "M140");
	}

	@Test
	void aPositiveTarget_isRemembered_aZeroTarget_isNot() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");

		subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 215).join();
		subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_0, false, 0).join();

		assertThat(rig.printer.getLastHeaterTarget(Heater.NOZZLE_0)).hasValue(215);
		assertThat(rig.printer.getLastHeaterTarget(Heater.BED)).isEmpty();
	}

	@Test
	void aTargetTheStatusReportsIsRemembered_andForgottenOnDisconnect() throws Exception
	{
		riggedWithHeaters("RBX01-DM", heater(HeaterMode.NORMAL, 200), heater(HeaterMode.OFF, 0),
				heater(HeaterMode.NORMAL, 80));

		assertThat(rig.printer.getLastHeaterTarget(Heater.NOZZLE_0)).hasValue(200);
		assertThat(rig.printer.getLastHeaterTarget(Heater.NOZZLE_1)).isEmpty();
		assertThat(rig.printer.getLastHeaterTarget(Heater.BED)).hasValue(80);

		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThat(rig.printer.getLastHeaterTarget(Heater.NOZZLE_0)).isEmpty();
	}

	@Test
	void aFailedSend_doesNotRecordTheTarget() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");
		AckResponse error = new AckResponse();
		error.setFirmwareErrors(List.of(FirmwareError.values()[0]));
		when(rig.connection.send(any())).thenReturn(error);

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.BED, 80).join())
				.isInstanceOf(CompletionException.class)
				.hasRootCauseInstanceOf(IllegalStateException.class);
		assertThat(rig.printer.getLastHeaterTarget(Heater.BED)).isEmpty();
	}

	@Test
	void heaterCommands_onAPrinterThatIsNotIdle_failFastAndSendNothing() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");
		PrinterState u = PrinterState.UNKNOWN;
		rig.printer.updateState(new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), false, false, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"M13-------------", 0, false, false, false, false, false), System.currentTimeMillis());

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.BED, 80))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
		assertThatThrownBy(() -> subsystem.setHeaterOn(rig.printer, Heater.BED, false, 0))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void heaterCommands_onAPrinterThatIsNotConnected_failFastAndSendNothing() throws Exception
	{
		riggedWithOffHeaters("RBX01-DM");
		rig.printer.setStatus(ConnectionStatus.DISCONNECTED);

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.BED, 80))
				.isInstanceOf(IllegalStateException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void setHeaterTarget_aSecondNozzleOnASingleHeaterHead_isRejected() throws Exception
	{
		riggedWithOffHeaters("RBX01-SM");

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_1, 200))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void setHeaterTarget_outOfRangeTargets_areRejectedBeforeAnythingIsSent() throws Exception
	{
		riggedWithOffHeaters("RBX01-SM"); // nozzle maximum 260

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 261))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, -1))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.BED, 151))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.AMBIENT, 61))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void setHeaterOn_theChamberAndAZeroOnTarget_areRejected() throws Exception
	{
		riggedWithOffHeaters("RBX01-SM");

		assertThatThrownBy(() -> subsystem.setHeaterOn(rig.printer, Heater.AMBIENT, true, 30))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> subsystem.setHeaterOn(rig.printer, Heater.NOZZLE_0, true, 0))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(rig.sent).isEmpty();
	}

	@Test
	void setHeaterTarget_withNoKnownHead_isRejectedForNozzlesButNotTheBed() throws Exception
	{
		rig = new LightRig("FF8800"); // PrinterState.UNKNOWN: no head

		assertThatThrownBy(() -> subsystem.setHeaterTarget(rig.printer, Heater.NOZZLE_0, 200))
				.isInstanceOf(IllegalStateException.class);
		subsystem.setHeaterTarget(rig.printer, Heater.BED, 80).join();

		assertThat(sentGCode()).containsExactly("M140 S80");
	}

	// -------------------------------------------------------------------------
	// Camera
	// -------------------------------------------------------------------------

	private static final CameraInfo CAMERA = new CameraInfo("video-by-id-0", "Chamber cam", 1, "192.168.1.5");

	@Test
	void camera_isTheFirstOneItsRootReported()
	{
		RegisteredServer root = mock(RegisteredServer.class);
		when(root.getCameras()).thenReturn(List.of(CAMERA, new CameraInfo("video-by-id-1", "Second", 2, "")));
		RegisteredPrinter printer = mock(RegisteredPrinter.class);
		when(printer.getConnectedVia()).thenReturn(root);

		assertThat(subsystem.camera(printer)).containsSame(CAMERA);
	}

	@Test
	void camera_isEmptyForAPrinterWithNoRoot_andForARootWithNoCamera()
	{
		// USB and virtual printers have no owning Root.
		RegisteredPrinter direct = mock(RegisteredPrinter.class);
		when(direct.getConnectedVia()).thenReturn(null);
		RegisteredServer cameraless = mock(RegisteredServer.class);
		when(cameraless.getCameras()).thenReturn(List.of());
		RegisteredPrinter networked = mock(RegisteredPrinter.class);
		when(networked.getConnectedVia()).thenReturn(cameraless);

		assertThat(subsystem.camera(direct)).isEmpty();
		assertThat(subsystem.camera(networked)).isEmpty();
	}

	@Test
	void takeCameraSnapshot_goesThroughTheServerManagerWithTheRootAndCamera() throws Exception
	{
		byte[] jpeg = { 9, 8, 7 };
		RegisteredServer root = mock(RegisteredServer.class);
		when(root.getCameras()).thenReturn(List.of(CAMERA));
		RegisteredPrinter printer = mock(RegisteredPrinter.class);
		when(printer.getConnectedVia()).thenReturn(root);
		when(serverManager.takeCameraSnapshot(root, CAMERA, 1920, 1080)).thenReturn(jpeg);

		assertThat(subsystem.takeCameraSnapshot(printer, 1920, 1080)).isSameAs(jpeg);
	}

	@Test
	void takeCameraSnapshot_withoutACamera_failsFastAndAsksNoRoot()
	{
		RegisteredPrinter printer = mock(RegisteredPrinter.class);
		when(printer.getConnectedVia()).thenReturn(null);
		when(printer.getIdentity()).thenReturn("usb-1");

		assertThatThrownBy(() -> subsystem.takeCameraSnapshot(printer, 1920, 1080))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("usb-1");
		Mockito.verifyNoInteractions(serverManager);
	}
}
