package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;

/**
 * Pins how {@link ServerHeartbeatTask} classifies a CONNECTED Root's probe: no answer is a miss,
 * an answer slower than the threshold is {@code slow}, any other answer {@code healthy}.
 */
class ServerHeartbeatTaskTest
{
	private static RegisteredServer root(String identity, ServerConnection connection)
	{
		DiscoveredServer info = new DiscoveredServer("10.0.0.1", "Root", "1.0", identity, 0, "");
		RegisteredServer root = new RegisteredServer(identity, info, "0000", connection,
				PrinterServerProtocol.ROOT_LEGACY);
		root.setStatus(ConnectionStatus.CONNECTED);
		return root;
	}

	private static ServerConnection answeringAfter(long delayMillis, boolean alive)
	{
		ServerConnection conn = mock(ServerConnection.class);
		when(conn.isAlive()).thenAnswer(invocation ->
		{
			Thread.sleep(delayMillis);
			return alive;
		});
		return conn;
	}

	@Test
	void promptAnswer_isHealthy()
	{
		RegisteredServer root = root("uuid-1", answeringAfter(0, true));

		HeartbeatResult result = new ServerHeartbeatTask(List.of(root), 500).call(() -> false);

		assertThat(result.healthy()).containsExactly("uuid-1");
		assertThat(result.slow()).isEmpty();
		assertThat(result.failed()).isEmpty();
	}

	@Test
	void answerSlowerThanThreshold_isSlowNotFailed()
	{
		RegisteredServer root = root("uuid-1", answeringAfter(150, true));

		HeartbeatResult result = new ServerHeartbeatTask(List.of(root), 50).call(() -> false);

		assertThat(result.slow()).containsExactly("uuid-1");
		assertThat(result.healthy()).isEmpty();
		assertThat(result.failed()).isEmpty();
	}

	@Test
	void noAnswer_isFailed()
	{
		RegisteredServer root = root("uuid-1", answeringAfter(0, false));

		HeartbeatResult result = new ServerHeartbeatTask(List.of(root), 500).call(() -> false);

		assertThat(result.failed()).containsExactly("uuid-1");
		assertThat(result.slow()).isEmpty();
		assertThat(result.healthy()).isEmpty();
	}
}
