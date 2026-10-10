package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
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
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

/**
 * Unit tests for {@link PrinterManager}'s persistence hooks: {@link RegisteredPrinterStore}
 * writes on membership changes (not status-only ticks) and {@link PrinterManager#restore}.
 *
 * <p>Same inline-executor / inline-dispatcher setup as {@link PrinterManagerTest}, plus a
 * {@link FakeStore} recording every {@link RegisteredPrinterStore#save} call.
 */
@ExtendWith(MockitoExtension.class)
class PrinterManagerPersistenceTest
{
	@Mock private UsbPrinterMonitor usbMonitor;
	@Mock private PrinterConnectionFactory factory;
	@Mock private IPrinterConnection usbConn;
	@Mock private IPrinterConnection netConn;
	@Mock private IPrinterConnection virtualConn;

	private static final ExecutorService INLINE_EXECUTOR = new InlineExecutor();
	private static final java.util.function.Consumer<Runnable> INLINE_DISPATCHER = Runnable::run;

	private FakeStore store;
	private PrinterManager manager;

	@BeforeEach
	void setUp()
	{
		lenient().when(usbConn.getType()).thenReturn(ConnectionType.USB);
		lenient().when(netConn.getType()).thenReturn(ConnectionType.NETWORK);
		lenient().when(virtualConn.getType()).thenReturn(ConnectionType.VIRTUAL);

		store = new FakeStore();
		manager = new PrinterManager(usbMonitor, factory, new PrinterDefinitionLibrary(),
				new PrintHeadLibraryManager(null),
				(identity, conn) -> new PrinterCommsChannel(conn, INLINE_EXECUTOR), INLINE_DISPATCHER,
				new MaterialLibraryManager(null), store);
	}

	// -------------------------------------------------------------------------
	// Persist on membership change, not on status-only ticks
	// -------------------------------------------------------------------------

	@Test
	void usbDiscovery_newPrinter_persists()
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.onUsbDiscovery(List.of(dp));

		assertThat(store.saves).hasSize(1);
		assertThat(store.saves.get(0)).hasSize(1);
		assertThat(store.saves.get(0).get(0).getType()).isEqualTo(ConnectionType.USB);
		assertThat(store.saves.get(0).get(0).getDiscovered().getSerialNumber()).isEqualTo("0001");
	}

	@Test
	void livenessAndDisconnect_doNotPersist() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp)); // 1 save (add)
		assertThat(store.saves).hasSize(1);

		manager.onLivenessFailure(List.of("0001")); // status-only — must not persist
		assertThat(store.saves).hasSize(1);

		manager.disconnect(manager.getRegisteredPrinters().get(0)); // status-only — must not persist
		assertThat(store.saves).hasSize(1);
	}

	@Test
	void usbDiscovery_reappearReconnect_doesNotDoubleAddPersist()
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp)); // add → persist #1
		manager.onUsbDiscovery(List.of()); // vanish → status-only, no persist
		manager.onUsbDiscovery(List.of(dp)); // reappear/reconnect → status-only, no persist

		assertThat(store.saves).hasSize(1);
	}

	@Test
	void connectNetwork_persists_withOwningServerIdentity()
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-uuid-1");

		manager.connectNetwork(dp, root);

		assertThat(store.saves).hasSize(1);
		PersistedPrinter saved = store.saves.get(0).get(0);
		assertThat(saved.getType()).isEqualTo(ConnectionType.NETWORK);
		assertThat(saved.getOwningServerIdentity()).isEqualTo("root-uuid-1");
	}

	@Test
	void connectVirtual_persists_withConfigFields()
	{
		when(factory.createVirtual(any(), any())).thenReturn(virtualConn);
		VirtualPrinterConfig config = new VirtualPrinterConfig("RBX01", "VP0001", "My Virtual", "FF8800",
				null, null, null);

		manager.connectVirtual(config);

		assertThat(store.saves).hasSize(1);
		PersistedPrinter saved = store.saves.get(0).get(0);
		assertThat(saved.getType()).isEqualTo(ConnectionType.VIRTUAL);
		assertThat(saved.getVirtualModel()).isEqualTo("RBX01");
		assertThat(saved.getVirtualSerialNumber()).isEqualTo("VP0001");
		assertThat(saved.getVirtualFriendlyName()).isEqualTo("My Virtual");
	}

	@Test
	void forgetNetwork_persists_emptySnapshot()
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, null);
		assertThat(store.saves).hasSize(1);

		manager.forgetNetwork(manager.getRegisteredPrinters().get(0));

		assertThat(store.saves).hasSize(2);
		assertThat(store.saves.get(1)).isEmpty();
	}

	/**
	 * {@link PrinterManager#fireChange} runs from inside {@link PrinterManager#removeFromRegistered},
	 * which {@link PrinterManager#forgetNetwork}/{@link PrinterManager#forgetVirtual} call *before*
	 * {@code persistPrinters()} — a throwing host change-listener must not stop that persist from
	 * running (the bug behind the eject failing to stick — see root CLAUDE.md's printers-panel
	 * fix), nor stop any well-behaved listener registered alongside it.
	 */
	@Test
	void forgetNetwork_persists_evenWhenAChangeListenerThrows()
	{
		DiscoveredPrinter dp = netPrinter("0002");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		manager.connectNetwork(dp, null);
		assertThat(store.saves).hasSize(1);

		manager.addChangeListener(() -> { throw new RuntimeException("boom"); });
		java.util.concurrent.atomic.AtomicInteger wellBehavedCalls = new java.util.concurrent.atomic.AtomicInteger();
		manager.addChangeListener(wellBehavedCalls::incrementAndGet);

		manager.forgetNetwork(manager.getRegisteredPrinters().get(0));

		assertThat(store.saves).hasSize(2);
		assertThat(store.saves.get(1)).isEmpty();
		assertThat(wellBehavedCalls.get()).isEqualTo(1);
	}

	@Test
	void reidentify_persistsOnce_withRealSerialNotPlaceholder() throws Exception
	{
		// Mirrors PrinterManagerTest.connectNetwork_readsPrinterIdPostConnect_resolvesDefinition:
		// discovery-time placeholder identity, reidentified to the real serial post-connect.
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

		// connectNetwork's own persist (placeholder identity) + reidentify's persist (real identity)
		assertThat(store.saves).hasSize(2);
		PersistedPrinter finalSave = store.saves.get(store.saves.size() - 1).get(0);
		assertThat(finalSave.getDiscovered().getSerialNumber()).isEqualTo("0001"); // not the placeholder
	}

	@Test
	void persist_networkPrinterNeverReidentified_isNotPersisted() throws Exception
	{
		// READ_PRINTER_ID fails — the entry stays keyed by its discovery-time Root session handle
		// forever (see PrinterManagerTest.connectNetwork_readPrinterIdFails_...). Persisting it would
		// restore a dead handle next session; skip it instead.
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenThrow(new PrinterConnectionException("timeout"));

		manager.connectNetwork(dp, null);

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // still tracked, just not persisted
		assertThat(store.saves).hasSize(1);
		assertThat(store.saves.get(0)).isEmpty();
	}

	// -------------------------------------------------------------------------
	// restore()
	// -------------------------------------------------------------------------

	@Test
	void restore_usb_addsDisconnectedEntry()
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);

		manager.restore(List.of(PersistedPrinter.forUsb(dp)));

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(p.getType()).isEqualTo(ConnectionType.USB);
		assertThat(p.getChannel()).isNotNull();
	}

	@Test
	void restore_notifiesChangeListenersOnlyOnce_afterEveryPrinterIsTracked()
	{
		DiscoveredPrinter a = usbPrinter("0001");
		DiscoveredPrinter b = usbPrinter("0002");
		when(factory.create(a)).thenReturn(usbConn);
		when(factory.create(b)).thenReturn(usbConn);
		List<Integer> trackedAtNotify = new ArrayList<>();
		manager.addChangeListener(() -> trackedAtNotify.add(manager.getRegisteredPrinters().size()));

		manager.restore(List.of(PersistedPrinter.forUsb(a), PersistedPrinter.forUsb(b)));

		assertThat(trackedAtNotify).containsExactly(2);
	}

	@Test
	void restore_usb_withRememberedHeadAndReels_exposesThemWhileOffline_butUnverified()
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		PrinterState remembered = PrinterState.UNKNOWN
				.withHead(new HeadState(EEPROMState.PROGRAMMED, "RBX01-SM", "HEAD-1", true, null))
				.withReel0(new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001", MaterialType.PLA, "PLA", "FFFFFF", 0f));

		manager.restore(List.of(PersistedPrinter.forUsb(dp, remembered)));

		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(p.getState().getHead().getTypeCode()).isEqualTo("RBX01-SM");
		assertThat(p.getState().getHead().getHead()).isPresent(); // re-resolved from the library
		assertThat(p.getState().getReel0().getFilamentId()).isEqualTo("RBX-PLA-NT001");
		assertThat(p.getState().getReel1().getFilamentId()).isEmpty();
		// Must not be trusted as "already read" by the next poll — the user may have swapped them.
		assertThat(p.isLoadedUnverified()).isTrue();
	}

	@Test
	void loadedHeadOrReelChange_persists_otherStateChangesDoNot()
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		when(factory.create(dp)).thenReturn(usbConn);
		manager.onUsbDiscovery(List.of(dp)); // save #1
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);

		PrinterState withReel = PrinterState.UNKNOWN
				.withReel0(new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001", MaterialType.PLA, "PLA", "FFFFFF", 0f));
		p.updateState(withReel, 1L);
		assertThat(store.saves).hasSize(2);
		assertThat(store.saves.get(1).get(0).getLoadedReel0().getFilamentId()).isEqualTo("RBX-PLA-NT001");
		assertThat(p.isLoadedUnverified()).isFalse();

		p.updateState(withReel, 2L); // same hardware again — a routine poll tick
		assertThat(store.saves).hasSize(2);
	}

	@Test
	void persistedPrinter_loadedHardware_roundTripsThroughJson() throws Exception
	{
		DiscoveredPrinter dp = usbPrinter("0001");
		PrinterState state = PrinterState.UNKNOWN
				.withHead(new HeadState(EEPROMState.PROGRAMMED, "RBX01-SM", "HEAD-1", true, null))
				.withReel1(new ReelState(1, EEPROMState.PROGRAMMED, "RBX-ABS-NT001", MaterialType.ABS, "ABS", "000000", 0f));
		com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

		PersistedPrinter back = mapper.readValue(
				mapper.writeValueAsString(PersistedPrinter.forUsb(dp, state)), PersistedPrinter.class);

		assertThat(back.getLoadedHeadTypeCode()).isEqualTo("RBX01-SM");
		assertThat(back.getLoadedHeadUniqueId()).isEqualTo("HEAD-1");
		assertThat(back.getLoadedReel1().getMaterialType()).isEqualTo(MaterialType.ABS);
		assertThat(back.getLoadedReel0().getFilamentId()).isEmpty();
	}

	@Test
	void restore_network_addsDetachedEntry_withNullChannel()
	{
		DiscoveredPrinter dp = netPrinter("0002");

		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-uuid-1")));

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(p.getType()).isEqualTo(ConnectionType.NETWORK);
		assertThat(p.getChannel()).isNull(); // detached — no live Root yet
	}

	@Test
	void restore_network_thenServerReconnects_adoptsDetachedPrinter() throws Exception
	{
		// dp's own printerID ("") is what the live listing must match for this to be the "exact
		// handle" path rather than the ambiguous-rebind one — see reconnectFromServer_rebind_* below
		// for the case where the handle actually moved.
		DiscoveredPrinter dp = netPrinter("0002");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-uuid-1")));
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getChannel()).isNull();

		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-uuid-1");
		when(factory.create(any(DiscoveredPrinter.class), eq(root))).thenReturn(netConn);

		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(root, List.of(dp));

		verify(netConn).open();
		assertThat(p.getChannel()).isNotNull();
		assertThat(p.getConnectedVia()).isSameAs(root);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(unclaimed).isEmpty();
	}

	@Test
	void restore_network_ignoredByDifferentServerReconnect() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-uuid-1")));
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);

		RegisteredServer otherRoot = mock(RegisteredServer.class);
		lenient().when(otherRoot.getIdentity()).thenReturn("root-uuid-DIFFERENT");

		manager.reconnectPrintersFromServer(otherRoot, List.of(dp));

		assertThat(p.getChannel()).isNull(); // still detached — wrong Root reconnected
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	/**
	 * The headline regression: a persisted network printer's Root connection handle
	 * ({@code printerID}) is only valid for the Root session that minted it (see
	 * {@code NetworkPrinterScanTask}) — a live listing bearing a different handle for the Root this
	 * entry is pending must rebind the existing entry rather than ever being dialled through the
	 * stale one, and rather than a second entry being registered for it.
	 */
	@Test
	void reconnectFromServer_liveHandleDiffersFromPersistedHandle_rebindsExistingEntry_noSecondEntry() throws Exception
	{
		DiscoveredPrinter persisted = new DiscoveredPrinter("NETWORK", "", "192.168.1.65", "RBX10", "sk",
				"0003", "2", "RoboxPro", "0000FF", "stale-handle");
		manager.restore(List.of(PersistedPrinter.forNetwork(persisted, "root-uuid-1")));
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getIdentity()).isEqualTo("0003");

		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-uuid-1");
		when(factory.create(any(DiscoveredPrinter.class), eq(root))).thenReturn(netConn);

		DiscoveredPrinter live = new DiscoveredPrinter("NETWORK", "", "192.168.1.65", "", "",
				"live-handle", "4.02.00", "RoboxPro", "0000FF", "live-handle");
		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(root, List.of(live));

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // no second entry
		assertThat(p.getIdentity()).isEqualTo("0003"); // real identity untouched by the rebind
		assertThat(p.getDiscoveredPrinter().getPrinterID()).isEqualTo("live-handle");
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(unclaimed).isEmpty();
		verify(factory, never()).create(argThat(dp -> "stale-handle".equals(dp.getPrinterID())), any());
	}

	@Test
	void reconnectFromServer_rebind_persistsTheLiveHandle_keepingTheRealSerial() throws Exception
	{
		DiscoveredPrinter persisted = new DiscoveredPrinter("NETWORK", "", "192.168.1.65", "RBX10", "sk",
				"0003", "2", "RoboxPro", "0000FF", "stale-handle");
		manager.restore(List.of(PersistedPrinter.forNetwork(persisted, "root-uuid-1")));

		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-uuid-1");
		when(factory.create(any(DiscoveredPrinter.class), eq(root))).thenReturn(netConn);

		DiscoveredPrinter live = new DiscoveredPrinter("NETWORK", "", "192.168.1.65", "", "",
				"live-handle", "4.02.00", "RoboxPro", "0000FF", "live-handle");
		manager.reconnectPrintersFromServer(root, List.of(live));

		PersistedPrinter finalSave = store.saves.get(store.saves.size() - 1).get(0);
		assertThat(finalSave.getDiscovered().getSerialNumber()).isEqualTo("0003");
		assertThat(finalSave.getDiscovered().getPrinterID()).isEqualTo("live-handle");
	}

	@Test
	void reconnectFromServer_emptyListing_leavesEntryDisconnected_neverConnects_doesNotPersist() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-uuid-1")));
		assertThat(store.saves).isEmpty(); // restore() itself never persists

		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-uuid-1");

		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(root, List.of());

		verify(netConn, never()).open();
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(unclaimed).isEmpty();
		assertThat(store.saves).isEmpty();
	}

	@Test
	void restore_virtual_reconnectsImmediately()
	{
		when(factory.createVirtual(any(), any())).thenReturn(virtualConn);

		manager.restore(List.of(PersistedPrinter.forVirtual(
				new VirtualPrinterConfig("RBX01", "VP0001", "My Virtual", "FF8800", null, null, null))));

		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getType()).isEqualTo(ConnectionType.VIRTUAL);
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED); // no hardware to wait for
	}

	@Test
	void stop_skipsDetachedNetworkPrinter_withoutThrowing()
	{
		DiscoveredPrinter dp = netPrinter("0002");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-uuid-1")));

		// Must not NPE on the still-null channel of the detached entry.
		manager.stop();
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

	/** Records every {@link #save} call verbatim, for assertion. */
	private static final class FakeStore implements RegisteredPrinterStore
	{
		final List<List<PersistedPrinter>> saves = new ArrayList<>();

		@Override
		public List<PersistedPrinter> load()
		{
			return List.of();
		}

		@Override
		public void save(List<PersistedPrinter> printers)
		{
			saves.add(List.copyOf(printers));
		}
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
