package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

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
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

/**
 * Unit tests for {@link ServerManager}'s persistence hooks: {@link RegisteredServerStore} writes
 * on membership/pin changes and {@link ServerManager#restore}.
 *
 * <p>Same inline-executor / inline-dispatcher / {@code createConnection}-override setup as
 * {@link ServerManagerTest}, plus a {@link FakeStore} recording every {@code save} call.
 */
@ExtendWith(MockitoExtension.class)
class ServerManagerPersistenceTest
{
	@Mock private ServerConnection conn;

	private static final ExecutorService INLINE = new InlineExecutor();
	private static final java.util.function.Consumer<Runnable> INLINE_DISPATCH = Runnable::run;

	private FakeStore store;
	private TestableRootServerManager manager;

	@BeforeEach
	void setUp()
	{
		store = new FakeStore();
		manager = new TestableRootServerManager(conn, store);
	}

	private static DiscoveredServer root(String uuid, String addr)
	{
		return new DiscoveredServer(addr, "Root", "1.0", uuid, 0, "");
	}

	// -------------------------------------------------------------------------
	// Persist on membership/pin change
	// -------------------------------------------------------------------------

	@Test
	void connectRoot_newRoot_persists() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");

		assertThat(store.saves).hasSize(1);
		assertThat(store.saves.get(0)).hasSize(1);
		assertThat(store.saves.get(0).get(0).getPin()).isEqualTo("0000");
		assertThat(store.saves.get(0).get(0).getDiscovered().getRootUUID()).isEqualTo("uuid-1");
	}

	@Test
	void heartbeatAndDisconnect_doNotPersist() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000"); // 1 save (add)
		assertThat(store.saves).hasSize(1);

		manager.disconnect(manager.getRegisteredRoots().get(0)); // status-only — must not persist
		assertThat(store.saves).hasSize(1);

		manager.onHeartbeatResult(new HeartbeatResult(List.of(), List.of("uuid-1"))); // recovered — status-only
		assertThat(store.saves).hasSize(1);
	}

	@Test
	void connectRoot_reconnectWithNewPin_persistsUpdatedPin() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.disconnect(manager.getRegisteredRoots().get(0));
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "9999");

		assertThat(store.saves).hasSize(2);
		assertThat(store.saves.get(1).get(0).getPin()).isEqualTo("9999");
	}

	@Test
	void forgetRoot_persists_emptySnapshot() throws Exception
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		manager.forgetRoot(manager.getRegisteredRoots().get(0));

		assertThat(store.saves).hasSize(2);
		assertThat(store.saves.get(1)).isEmpty();
	}

	// -------------------------------------------------------------------------
	// restore()
	// -------------------------------------------------------------------------

	@Test
	void restore_addsDisconnectedEntry()
	{
		PersistedServer ps = new PersistedServer(root("uuid-1", "192.168.1.5"), "0000",
				PrinterServerProtocol.ROOT_LEGACY);

		manager.restore(List.of(ps));

		assertThat(manager.getRegisteredRoots()).hasSize(1);
		RegisteredServer restored = manager.getRegisteredRoots().get(0);
		assertThat(restored.getStatus()).isEqualTo(ConnectionStatus.DISCONNECTED);
		assertThat(restored.getPin()).isEqualTo("0000");
		assertThat(restored.getIdentity()).isEqualTo("uuid-1");
	}

	@Test
	void restore_thenHeartbeatRecovered_reconnectsWithStoredPin() throws Exception
	{
		PersistedServer ps = new PersistedServer(root("uuid-1", "192.168.1.5"), "1234",
				PrinterServerProtocol.ROOT_LEGACY);
		manager.restore(List.of(ps));

		manager.onHeartbeatResult(new HeartbeatResult(List.of(), List.of("uuid-1")));

		verify(conn, times(1)).open();
		assertThat(manager.getRegisteredRoots().get(0).getStatus()).isEqualTo(ConnectionStatus.CONNECTED);
	}

	@Test
	void restore_doesNotDuplicate_alreadyTrackedIdentity()
	{
		manager.connectRoot(root("uuid-1", "192.168.1.5"), "0000");
		PersistedServer ps = new PersistedServer(root("uuid-1", "192.168.1.5"), "0000",
				PrinterServerProtocol.ROOT_LEGACY);

		manager.restore(List.of(ps));

		assertThat(manager.getRegisteredRoots()).hasSize(1);
	}

	// =========================================================================
	// TestableRootServerManager — overrides createConnection to inject mock
	// =========================================================================

	private static final class TestableRootServerManager extends ServerManager
	{
		private final ServerConnection mockConn;

		TestableRootServerManager(ServerConnection mockConn, RegisteredServerStore store)
		{
			super(INLINE, INLINE_DISPATCH, store);
			this.mockConn = mockConn;
		}

		@Override
		ServerConnection createConnection(String serverAddress, String pin)
		{
			return mockConn;
		}
	}

	/** Records every {@link #save} call verbatim, for assertion. */
	private static final class FakeStore implements RegisteredServerStore
	{
		final List<List<PersistedServer>> saves = new ArrayList<>();

		@Override
		public List<PersistedServer> load()
		{
			return List.of();
		}

		@Override
		public void save(List<PersistedServer> servers)
		{
			saves.add(List.copyOf(servers));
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
