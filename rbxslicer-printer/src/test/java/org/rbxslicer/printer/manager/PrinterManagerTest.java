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

		// Real device identity/name/firmware replace the discovery-time Root-server placeholders.
		// Identity is the composite uniqueId (model-edition-manufactureDate-po-serial-checkByte),
		// not the bare serial alone — see PrinterManager#identityFor's own Javadoc for why.
		assertThat(p.getIdentity()).isEqualTo("RBX10-sk-1426-RBX-0001-C");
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
		// Same physical printer already tracked via USB, already carrying the composite unique id
		// its own ID handshake would have reported (mirrors UsbPrinterScanTask — see identityFor's
		// own Javadoc for why the composite, not the bare serial, is what collides here).
		DiscoveredPrinter usbDp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "My Robox", "FF8800", "", "RBX01-sm-1426-RBX-0001-C");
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
		assertThat(usbEntry.getIdentity()).isEqualTo("RBX01-sm-1426-RBX-0001-C"); // USB entry untouched
		RegisteredPrinter netEntry = manager.getRegisteredPrinters().stream()
				.filter(p -> p != usbEntry).findFirst().orElseThrow();
		assertThat(netEntry.getIdentity()).isEqualTo("cf70bb0799c849fe"); // kept apart, not overwritten
	}

	// -------------------------------------------------------------------------
	// Network — re-discovery under the same session handle / a new Root session handle
	//
	// A network printer's discovery-time identity is the Root listPrinters ID — an opaque
	// per-session connection handle (see NetworkPrinterScanTask), stable only within one Root
	// session. PrinterManager.reidentify re-keys the tracked entry to the real device serial
	// post-connect but preserves the discovered printerID, so a later discovery snapshot bearing
	// that same printerID must still resolve to the already-registered entry.
	// -------------------------------------------------------------------------

	@Test
	void connectNetwork_afterReidentify_sameDiscoveryEntry_doesNotDuplicate() throws Exception
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenReturn(realPrinterIdResponse("0001"));

		manager.connectNetwork(dp, null); // discovers under the placeholder handle, reidentifies
		assertThat(manager.getRegisteredPrinters().get(0).getIdentity()).isEqualTo("RBX10-sk-1426-RBX-0001-C");

		manager.connectNetwork(dp, null); // same live discovery snapshot, offered again

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // no duplicate
		verify(netConn, times(1)).open(); // second call was a no-op — already CONNECTED
	}

	@Test
	void isRegistered_networkPrinter_trueAfterReidentify() throws Exception
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"cf70bb0799c849fe", "2.01.00", "Workshop Root", "FF8800", "cf70bb0799c849fe");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenReturn(realPrinterIdResponse("0001"));

		assertThat(manager.isRegistered(dp)).isFalse();
		manager.connectNetwork(dp, null);

		assertThat(manager.isRegistered(dp)).isTrue();
	}

	@Test
	void connectNetwork_newPrinterIdSameSerial_mergesIntoExistingEntry() throws Exception
	{
		DiscoveredPrinter dpA = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"handle-A", "2.01.00", "Workshop Root", "FF8800", "handle-A");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenReturn(realPrinterIdResponse("0001"));

		manager.connectNetwork(dpA, null);
		RegisteredPrinter original = manager.getRegisteredPrinters().get(0);
		assertThat(original.getIdentity()).isEqualTo("RBX10-sk-1426-RBX-0001-C");
		manager.disconnect(original);
		assertThat(original.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);

		// Root restarted since — same physical printer rediscovered under a new session handle
		DiscoveredPrinter dpB = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"handle-B", "2.01.00", "Workshop Root", "FF8800", "handle-B");
		manager.connectNetwork(dpB, null);

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // merged, not a second entry
		RegisteredPrinter survivor = manager.getRegisteredPrinters().get(0);
		assertThat(survivor.getIdentity()).isEqualTo("RBX10-sk-1426-RBX-0001-C"); // still keyed by the real identity
		assertThat(survivor.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(survivor.getDiscoveredPrinter().getPrinterID()).isEqualTo("handle-B"); // latest session's handle
	}

	/** Builds a {@code READ_PRINTER_ID} response reporting {@code serial} as the real device serial. */
	private static PrinterIDResponse realPrinterIdResponse(String serial) throws Exception
	{
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"RBX10\",\"edition\":\"sk\","
				+ "\"weekOfManufacture\":\"14\",\"yearOfManufacture\":\"26\","
				+ "\"poNumber\":\"RBX\",\"serialNumber\":\"" + serial + "\",\"checkByte\":\"C\","
				+ "\"electronicsVersion\":\"1\",\"printerFriendlyName\":\"My RoboxPRO\","
				+ "\"printerColour\":\"0xff8800ff\"}";
		return (PrinterIDResponse) new CeltechCommandCodec().decode(json);
	}

	/** A {@code READ_PRINTER_ID} response with every field blank — a malformed/empty reply. */
	private static PrinterIDResponse blankPrinterIdResponse() throws Exception
	{
		String json = "{\"@class\":\"celtech.roboxbase.comms.rx.PrinterIDResponse\","
				+ "\"model\":\"\",\"edition\":\"\","
				+ "\"weekOfManufacture\":\"\",\"yearOfManufacture\":\"\","
				+ "\"poNumber\":\"\",\"serialNumber\":\"\",\"checkByte\":\"\","
				+ "\"electronicsVersion\":\"\",\"printerFriendlyName\":\"\","
				+ "\"printerColour\":\"\"}";
		return (PrinterIDResponse) new CeltechCommandCodec().decode(json);
	}

	// -------------------------------------------------------------------------
	// Network — Root reconcile (reconnectPrintersFromServer)
	//
	// A network printer's Root connection handle (printerID) is only valid for the Root session
	// that minted it — reconnectPrintersFromServer reconciles the tracked set against a fresh
	// listPrinters result *before* connecting anything, so a stale handle is never dialled and a
	// handle that moved never produces a second tracked entry for the same printer.
	// -------------------------------------------------------------------------

	@Test
	void reconnectFromServer_liveHandleMatches_reusesChannelWithoutRebuilding() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");
		DiscoveredPrinter dp = netPrinter("0002"); // blank printerID via the 9-arg convenience ctor
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		manager.connectNetwork(dp, root);
		manager.disconnect(manager.getRegisteredPrinters().get(0));
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);

		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(root, List.of(dp));

		verify(factory, times(1)).create(any(DiscoveredPrinter.class), any()); // channel never rebuilt
		verify(netConn, times(2)).open(); // initial connect + reconnect, same channel
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(unclaimed).isEmpty();
	}

	@Test
	void reconnectFromServer_twoUnclaimedHandlesTwoStaleEntries_connectsNeither_returnsBoth() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		DiscoveredPrinter dpA = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX01", "sm",
				"0001", "D768", "Root", "FF8800", "handle-A-old");
		DiscoveredPrinter dpB = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX10", "sk",
				"0002", "D768", "Root", "FF8800", "handle-B-old");
		manager.connectNetwork(dpA, root);
		manager.connectNetwork(dpB, root);
		manager.disconnect(manager.getRegisteredPrinters().get(0));
		manager.disconnect(manager.getRegisteredPrinters().get(1));

		DiscoveredPrinter liveA = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"handle-A-new", "", "Root", "FF8800", "handle-A-new");
		DiscoveredPrinter liveB = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"handle-B-new", "", "Root", "FF8800", "handle-B-new");

		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(root, List.of(liveA, liveB));

		assertThat(unclaimed).containsExactlyInAnyOrder(liveA, liveB);
		assertThat(manager.getRegisteredPrinters()).hasSize(2);
		for (RegisteredPrinter p : manager.getRegisteredPrinters())
			assertThat(p.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		verify(netConn, times(2)).open(); // only the two initial connects — neither reconnect attempted
	}

	@Test
	void reconnectFromServer_rebind_preservesModelEditionFirmwareAndFriendlyName() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX10", "sk",
				"0003", "4.02.00", "RoboxPro", "0000FF", "stale-handle");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-1")));

		DiscoveredPrinter live = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"fresh-handle", "", "RoboxPro", "0000FF", "fresh-handle");
		manager.reconnectPrintersFromServer(root, List.of(live));

		DiscoveredPrinter merged = manager.getRegisteredPrinters().get(0).getDiscoveredPrinter();
		assertThat(merged.getModel()).isEqualTo("RBX10");
		assertThat(merged.getEdition()).isEqualTo("sk");
		assertThat(merged.getFirmwareVersion()).isEqualTo("4.02.00");
		assertThat(merged.getFriendlyName()).isEqualTo("RoboxPro");
		assertThat(merged.getPrinterID()).isEqualTo("fresh-handle");
	}

	@Test
	void reconnectFromServer_rebind_closesAndShutsDownTheStaleChannel() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");
		IPrinterConnection staleConn = mock(IPrinterConnection.class);
		lenient().when(staleConn.getType()).thenReturn(ConnectionType.NETWORK);
		IPrinterConnection freshConn = mock(IPrinterConnection.class);
		lenient().when(freshConn.getType()).thenReturn(ConnectionType.NETWORK);

		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX10", "sk",
				"0003", "4.02.00", "RoboxPro", "0000FF", "old-handle");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(staleConn);
		manager.connectNetwork(dp, root); // CONNECTED, still on "old-handle"

		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(freshConn);
		DiscoveredPrinter live = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"new-handle", "", "RoboxPro", "0000FF", "new-handle");
		manager.reconnectPrintersFromServer(root, List.of(live)); // Root now reports a different handle

		verify(staleConn).close();
		verify(freshConn).open();
		assertThat(manager.getRegisteredPrinters()).hasSize(1);
	}

	@Test
	void reconnectFromServer_ownershipMatchesOnRootIdentityNotObjectReference() throws Exception
	{
		DiscoveredPrinter dp = netPrinter("0002");
		manager.restore(List.of(PersistedPrinter.forNetwork(dp, "root-1")));

		// A freshly re-created RegisteredServer instance for the same Root — never the object that
		// pendingServerIdentity was recorded from.
		RegisteredServer recreatedRoot = mock(RegisteredServer.class);
		lenient().when(recreatedRoot.getIdentity()).thenReturn("root-1");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);

		List<DiscoveredPrinter> unclaimed = manager.reconnectPrintersFromServer(recreatedRoot, List.of(dp));

		assertThat(manager.getRegisteredPrinters().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(manager.getRegisteredPrinters().get(0).getConnectedVia()).isSameAs(recreatedRoot);
		assertThat(unclaimed).isEmpty();
	}

	// -------------------------------------------------------------------------
	// Network — absorbing a provisional (never-identified) entry
	// -------------------------------------------------------------------------

	@Test
	void connectNetwork_blankSerial_absorbsIntoTheSameRootsUnboundEntry() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");

		// Already-identified sibling, unbound (detached, DISCONNECTED) — the merge candidate.
		DiscoveredPrinter sibling = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "RBX10", "sk",
				"0003", "4.02.00", "RoboxPro", "0000FF", "old-handle-sibling");
		manager.restore(List.of(PersistedPrinter.forNetwork(sibling, "root-1")));

		// A brand-new discovery, connected, but its READ_PRINTER_ID reply is blank.
		DiscoveredPrinter newDp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"new-handle", "", "RoboxPro", "0000FF", "new-handle");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenReturn(blankPrinterIdResponse());

		manager.connectNetwork(newDp, root);

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // merged, not a second entry
		RegisteredPrinter survivor = manager.getRegisteredPrinters().get(0);
		assertThat(survivor.getIdentity()).isEqualTo("0003"); // kept the real identity, not the handle
		assertThat(survivor.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(survivor.getDiscoveredPrinter().getPrinterID()).isEqualTo("new-handle");
		verify(netConn).open();
	}

	@Test
	void connectNetwork_blankSerial_noCandidate_keepsTheProvisionalEntry() throws Exception
	{
		RegisteredServer root = mock(RegisteredServer.class);
		lenient().when(root.getIdentity()).thenReturn("root-1");

		DiscoveredPrinter newDp = new DiscoveredPrinter("NETWORK", "", "192.168.1.5", "", "",
				"new-handle", "", "RoboxPro", "0000FF", "new-handle");
		when(factory.create(any(DiscoveredPrinter.class), any())).thenReturn(netConn);
		when(netConn.send(any())).thenReturn(blankPrinterIdResponse());

		manager.connectNetwork(newDp, root);

		assertThat(manager.getRegisteredPrinters()).hasSize(1); // nothing to merge into — kept as-is
		RegisteredPrinter p = manager.getRegisteredPrinters().get(0);
		assertThat(p.getIdentity()).isEqualTo("new-handle"); // still provisional
		assertThat(p.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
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
