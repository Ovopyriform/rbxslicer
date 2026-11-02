package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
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
import org.rbxslicer.printer.ConnectionStatus;

/**
 * Unit tests for {@link ServerManager}.
 *
 * <p>Uses a {@link TestableRootServerManager} that overrides {@code createConnection()} to return
 * a mock, an inline executor, and an inline event dispatcher — all synchronous.
 * Heartbeat is driven directly via {@link ServerManager#onHeartbeatResult(HeartbeatResult)}.
 */
@ExtendWith(MockitoExtension.class)
class ServerManagerTest
{
	@Mock private ServerConnection conn;

	private TestableRootServerManager manager;

	private static final ExecutorService INLINE = new InlineExecutor();
	private static final java.util.function.Consumer<Runnable> INLINE_DISPATCH = Runnable::run;

	@BeforeEach
	void setUp()
	{
		manager = new TestableRootServerManager(conn);
	}

	// -------------------------------------------------------------------------
	// Helpers
	// -------------------------------------------------------------------------

	private static DiscoveredServer root(String uuid, String addr)
	{
		return new DiscoveredServer(addr, "Root", "1.0", uuid, 0, "");
	}

	private static HeartbeatResult empty()
	{
		return new HeartbeatResult(List.of(), List.of());
	}

	private static HeartbeatResult failed(String... ids)
	{
		return new HeartbeatResult(List.of(ids), List.of());
	}

	private static HeartbeatResult recovered(String... ids)
	{
		return new HeartbeatResult(List.of(), List.of(ids));
	}

	private static HeartbeatResult slow(String... ids)
	{
		return new HeartbeatResult(List.of(), List.of(), List.of(ids), List.of());
	}

	private static HeartbeatResult healthy(String... ids)
	{
		return new HeartbeatResult(List.of(), List.of(), List.of(), List.of(ids));
	}

	private RegisteredServer connectedRoot() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		return manager.getRegisteredRoots().get(0);
	}

	// -------------------------------------------------------------------------
	// identityFor
	// -------------------------------------------------------------------------

	@Test
	void identityFor_prefersUUID()
	{
		assertThat(ServerManager.identityFor(root("uuid-1", "192.168.1.5")))
				.isEqualTo("uuid-1");
	}

	@Test
	void identityFor_fallsBackToAddress_whenUUIDBlank()
	{
		DiscoveredServer dr = new DiscoveredServer("192.168.1.5", "Root", "1.0", "", 0, "");
		assertThat(ServerManager.identityFor(dr)).isEqualTo("192.168.1.5");
	}

	// -------------------------------------------------------------------------
	// connectRoot
	// -------------------------------------------------------------------------

	@Test
	void connectRoot_newRoot_CONNECTED() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		verify(conn).open();
		assertThat(manager.getRegisteredRoots()).hasSize(1);
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void connectRoot_pinRejected_statusIsError() throws Exception
	{
		doThrow(new ServerConnectionException("wrong PIN", true)).when(conn).open();
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "bad");

		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.ERROR);
	}

	@Test
	void connectRoot_unreachable_statusIsDisconnected_soHeartbeatCanRetry() throws Exception
	{
		doThrow(new ServerConnectionException("Root unreachable: Connect timed out")).when(conn).open();
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		// ERROR would be skipped by the heartbeat forever; DISCONNECTED is what its recovery path retries.
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void connectRoot_alreadyConnected_noop() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000"); // second call

		verify(conn, times(1)).open();
		assertThat(manager.getRegisteredRoots()).hasSize(1);
	}

	@Test
	void connectRoot_afterDisconnect_reconnects() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		verify(conn, times(2)).open();
		assertThat(manager.getRegisteredRoots()).hasSize(1);
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void connectRoot_reconnectWithNewPin_rebuildsConnection() throws Exception
	{
		// First connect with "0000"; then disconnect; then reconnect with "9999".
		// createConnection must be called a second time with the new PIN so the new
		// ServerConnection uses it — not the stale "0000" from the original instance.
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "9999");

		assertThat(manager.createConnectionCalls).hasSize(2);
		assertThat(manager.createConnectionCalls.get(0)[1]).isEqualTo("0000");
		assertThat(manager.createConnectionCalls.get(1)[1]).isEqualTo("9999");
	}

	// -------------------------------------------------------------------------
	// disconnect / forgetRoot
	// -------------------------------------------------------------------------

	@Test
	void disconnect_marksDisconnectedAndKeepsEntry() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));

		verify(conn).close();
		assertThat(manager.getRegisteredRoots()).hasSize(1);
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void forgetRoot_removesEntry() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.forgetRoot(manager.getRegisteredRoots().get(0));

		assertThat(manager.getRegisteredRoots()).isEmpty();
	}

	// -------------------------------------------------------------------------
	// pinFor / connectedTargets
	// -------------------------------------------------------------------------

	@Test
	void pinFor_returnsPin_whenConnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "1234");
		assertThat(manager.pinFor("192.168.1.5")).isEqualTo("1234");
	}

	@Test
	void pinFor_returnsNull_whenDisconnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "1234");
		manager.disconnect(manager.getRegisteredRoots().get(0));
		assertThat(manager.pinFor("192.168.1.5")).isNull();
	}

	@Test
	void connectedTargets_returnsConnectedRootsOnly() throws Exception
	{
		// Need two separate mock connections for two roots
		TestableRootServerManager mgr = new TestableRootServerManager(conn);
		mgr.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		mgr.connectRoot(root("uuid-2", "192.168.1.6"), "1111");
		mgr.disconnect(mgr.getRegisteredRoots().stream()
				.filter(r -> r.getIdentity().equals("uuid-2")).findFirst().get());

		List<ServerTarget> targets = mgr.connectedTargets();
		assertThat(targets).hasSize(1);
		assertThat(targets.get(0).serverAddress()).isEqualTo("192.168.1.5");
		assertThat(targets.get(0).pin()).isEqualTo("0000");
	}

	// -------------------------------------------------------------------------
	// Heartbeat
	// -------------------------------------------------------------------------

	@Test
	void heartbeat_threeConsecutiveMisses_marksDisconnected() throws Exception
	{
		RegisteredServer root = connectedRoot();
		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);

		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
	}

	@Test
	void heartbeat_singleMiss_staysConnectedButFlagsUnstable() throws Exception
	{
		RegisteredServer root = connectedRoot();

		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(root.isNetworkUnstable()).isTrue();
	}

	@Test
	void networkStabilityListener_firesOnlyWhenTheFlagFlips() throws Exception
	{
		connectedRoot();
		List<RegisteredServer> flips = new java.util.ArrayList<>();
		manager.addNetworkStabilityListener(flips::add);

		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(slow("uuid-1"));
		assertThat(flips).as("set once, not per bad beat").hasSize(1);

		for (int i = 0; i < ServerManager.HEALTHY_BEATS_TO_CLEAR_UNSTABLE; i++)
			manager.onHeartbeatResult(healthy("uuid-1"));
		assertThat(flips).as("cleared").hasSize(2);
	}

	@Test
	void heartbeat_missesMustBeConsecutive() throws Exception
	{
		RegisteredServer root = connectedRoot();

		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(healthy("uuid-1")); // resets the miss count
		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void heartbeat_slowResponse_staysConnectedFlagsUnstableAndResetsMisses() throws Exception
	{
		RegisteredServer root = connectedRoot();

		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(slow("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
		assertThat(root.isNetworkUnstable()).isTrue();
	}

	@Test
	void heartbeat_unstableClearsOnlyAfterTwelveConsecutiveHealthyBeats() throws Exception
	{
		RegisteredServer root = connectedRoot();
		manager.onHeartbeatResult(failed("uuid-1"));

		for (int i = 0; i < ServerManager.HEALTHY_BEATS_TO_CLEAR_UNSTABLE - 1; i++)
			manager.onHeartbeatResult(healthy("uuid-1"));
		assertThat(root.isNetworkUnstable()).isTrue();

		manager.onHeartbeatResult(healthy("uuid-1"));
		assertThat(root.isNetworkUnstable()).isFalse();
	}

	@Test
	void heartbeat_badBeatRestartsTheHealthyRun() throws Exception
	{
		RegisteredServer root = connectedRoot();
		manager.onHeartbeatResult(failed("uuid-1"));

		for (int i = 0; i < ServerManager.HEALTHY_BEATS_TO_CLEAR_UNSTABLE - 1; i++)
			manager.onHeartbeatResult(healthy("uuid-1"));
		manager.onHeartbeatResult(slow("uuid-1"));
		manager.onHeartbeatResult(healthy("uuid-1"));

		assertThat(root.isNetworkUnstable()).isTrue();
	}

	@Test
	void heartbeat_healthyRoot_isNeverFlagged() throws Exception
	{
		RegisteredServer root = connectedRoot();

		for (int i = 0; i < 20; i++)
			manager.onHeartbeatResult(healthy("uuid-1"));

		assertThat(root.isNetworkUnstable()).isFalse();
	}

	@Test
	void heartbeat_aliveListener_firesForHealthyAndSlowButNotFailed() throws Exception
	{
		RegisteredServer root = connectedRoot();
		List<RegisteredServer> alive = new ArrayList<>();
		manager.addRootAliveListener(alive::add);

		manager.onHeartbeatResult(healthy("uuid-1"));
		manager.onHeartbeatResult(slow("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(alive).containsExactly(root, root);
	}

	@Test
	void heartbeat_emptyResult_staysConnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.onHeartbeatResult(empty());

		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void heartbeat_ignoresAlreadyDisconnectedEntry() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));

		// Stale failure for an already-DISCONNECTED entry — must not close again
		manager.onHeartbeatResult(failed("uuid-1"));

		// close() called once by disconnect; heartbeat should NOT call it again
		verify(conn, times(1)).close();
	}

	@Test
	void heartbeat_recoveredId_reconnectsDisconnectedRoot() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);

		manager.onHeartbeatResult(recovered("uuid-1"));

		verify(conn, times(2)).open(); // initial connect + reconnect
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void heartbeat_recoveredId_ignoresConnectedRoot() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		// Root is CONNECTED — recovery entry for same ID should be a no-op
		manager.onHeartbeatResult(recovered("uuid-1"));

		verify(conn, times(1)).open(); // no second open
	}

	@Test
	void heartbeat_recoveredId_ignoresUnknownRoot() throws Exception
	{
		// Unknown ID in recovered list — no exception, no effect
		manager.onHeartbeatResult(recovered("uuid-unknown"));
		assertThat(manager.getRegisteredRoots()).isEmpty();
	}

	// -------------------------------------------------------------------------
	// onRootDisconnected callback
	// -------------------------------------------------------------------------

	@Test
	void disconnect_firesOnRootDisconnected_withCorrectRoot() throws Exception
	{
		List<RegisteredServer> fired = new ArrayList<>();
		manager.addRootDisconnectedListener(fired::add);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		RegisteredServer tracked = manager.getRegisteredRoots().get(0);

		manager.disconnect(tracked);

		assertThat(fired).hasSize(1);
		assertThat(fired.get(0)).isSameAs(tracked);
	}

	@Test
	void heartbeat_failedId_firesOnRootDisconnected() throws Exception
	{
		List<RegisteredServer> fired = new ArrayList<>();
		manager.addRootDisconnectedListener(fired::add);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		RegisteredServer tracked = manager.getRegisteredRoots().get(0);

		manager.onHeartbeatResult(failed("uuid-1"));
		manager.onHeartbeatResult(failed("uuid-1"));
		assertThat(fired).isEmpty(); // tolerated — printers must not cascade offline on a short stall

		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(fired).hasSize(1);
		assertThat(fired.get(0)).isSameAs(tracked);
	}

	@Test
	void onRootDisconnected_notFiredWhenAlreadyDisconnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));

		List<RegisteredServer> fired = new ArrayList<>();
		manager.addRootDisconnectedListener(fired::add);

		// Stale heartbeat — already DISCONNECTED, callback must not fire again
		manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(fired).isEmpty();
	}

	@Test
	void addRootDisconnectedListener_bothRegisteredListenersFire() throws Exception
	{
		List<RegisteredServer> firedA = new ArrayList<>();
		List<RegisteredServer> firedB = new ArrayList<>();
		manager.addRootDisconnectedListener(firedA::add);
		manager.addRootDisconnectedListener(firedB::add);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		RegisteredServer tracked = manager.getRegisteredRoots().get(0);

		manager.disconnect(tracked);

		assertThat(firedA).containsExactly(tracked);
		assertThat(firedB).containsExactly(tracked);
	}

	@Test
	void removeRootDisconnectedListener_stopsFiring() throws Exception
	{
		List<RegisteredServer> fired = new ArrayList<>();
		java.util.function.Consumer<RegisteredServer> listener = fired::add;
		manager.addRootDisconnectedListener(listener);
		manager.removeRootDisconnectedListener(listener);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		manager.disconnect(manager.getRegisteredRoots().get(0));

		assertThat(fired).isEmpty();
	}

	// -------------------------------------------------------------------------
	// onRootForgotten callback
	// -------------------------------------------------------------------------

	@Test
	void forgetRoot_firesOnRootForgotten_withCorrectRoot() throws Exception
	{
		List<RegisteredServer> fired = new ArrayList<>();
		manager.addRootForgottenListener(fired::add);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		RegisteredServer tracked = manager.getRegisteredRoots().get(0);

		manager.forgetRoot(tracked);

		assertThat(fired).hasSize(1);
		assertThat(fired.get(0)).isSameAs(tracked);
	}

	@Test
	void forgetRoot_doesNotFireDisconnectedCallback() throws Exception
	{
		List<RegisteredServer> disconnectedFired = new ArrayList<>();
		manager.addRootDisconnectedListener(disconnectedFired::add);
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		manager.forgetRoot(manager.getRegisteredRoots().get(0));

		// forgetRoot fires forgotten, not disconnected
		assertThat(disconnectedFired).isEmpty();
	}

	// -------------------------------------------------------------------------
	// connectedRootForAddress
	// -------------------------------------------------------------------------

	@Test
	void connectedRootForAddress_returnsRoot_whenConnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		RegisteredServer tracked = manager.getRegisteredRoots().get(0);

		assertThat(manager.connectedRootForAddress("192.168.1.5")).isSameAs(tracked);
	}

	@Test
	void connectedRootForAddress_returnsNull_whenDisconnected() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));

		assertThat(manager.connectedRootForAddress("192.168.1.5")).isNull();
	}

	@Test
	void connectedRootForAddress_returnsNull_forUnknownAddress() throws Exception
	{
		assertThat(manager.connectedRootForAddress("10.0.0.99")).isNull();
	}

	// -------------------------------------------------------------------------
	// Cameras
	// -------------------------------------------------------------------------

	private static final CameraInfo CAMERA = new CameraInfo("video-by-id-0", "Chamber cam", 0, "192.168.1.5");

	@Test
	void connectRoot_keepsTheCamerasTheRootReported_andHasThemBeforeTheConnectedEvent() throws Exception
	{
		when(conn.listCameras()).thenReturn(List.of(CAMERA));
		List<List<CameraInfo>> seenByListener = new ArrayList<>();
		manager.addRootConnectedListener(r -> seenByListener.add(r.getCameras()));

		RegisteredServer root = connectedRoot();

		assertThat(root.getCameras()).containsExactly(CAMERA);
		// A Root-connected listener (PrinterSubsystem's reconcile) goes on to push printer
		// summaries; they must already see the cameras or the first push says "no camera".
		assertThat(seenByListener).containsExactly(List.of(CAMERA));
	}

	@Test
	void connectRoot_aRootWithNoCamerasHasNone() throws Exception
	{
		assertThat(connectedRoot().getCameras()).isEmpty();
	}

	@Test
	void cameras_areDroppedWhenTheRootLeavesConnected() throws Exception
	{
		when(conn.listCameras()).thenReturn(List.of(CAMERA));
		RegisteredServer root = connectedRoot();
		assertThat(root.getCameras()).isNotEmpty();

		for (int i = 0; i < ServerManager.HEARTBEAT_MISSES_BEFORE_DISCONNECT; i++)
			manager.onHeartbeatResult(failed("uuid-1"));

		assertThat(root.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(root.getCameras()).isEmpty();
	}

	@Test
	void takeCameraSnapshot_asksTheRootsOwnConnection() throws Exception
	{
		byte[] jpeg = { 1, 2, 3 };
		when(conn.takeSnapshot(CAMERA, 1920, 1080)).thenReturn(jpeg);

		assertThat(manager.takeCameraSnapshot(connectedRoot(), CAMERA, 1920, 1080)).isSameAs(jpeg);
	}

	// =========================================================================
	// TestableRootServerManager — overrides createConnection to inject mock
	// =========================================================================

	private static final class TestableRootServerManager extends ServerManager
	{
		private final ServerConnection mockConn;

		/** Records each (address, pin) pair passed to {@link #createConnection}. */
		final List<String[]> createConnectionCalls = new ArrayList<>();

		TestableRootServerManager(ServerConnection mockConn)
		{
			super(INLINE, INLINE_DISPATCH);
			this.mockConn = mockConn;
		}

		@Override
		ServerConnection createConnection(String serverAddress, String pin)
		{
			createConnectionCalls.add(new String[] { serverAddress, pin });
			return mockConn;
		}
	}

	// =========================================================================
	// Inline executor
	// =========================================================================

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
