package org.rbxslicer.printer.network.discovery;

import java.util.List;

/**
 * Result of one {@link ServerHeartbeatTask} tick.
 *
 * @param failed    identities of CONNECTED roots that did not respond (a miss — see
 *                  {@link ServerManager#HEARTBEAT_MISSES_BEFORE_DISCONNECT})
 * @param recovered identities of DISCONNECTED roots that are now reachable (should reconnect)
 * @param slow      identities of CONNECTED roots that answered, but slower than
 *                  {@link ServerHeartbeatTask#SLOW_RESPONSE_MILLIS}
 * @param healthy   identities of CONNECTED roots that answered promptly
 */
record HeartbeatResult(List<String> failed, List<String> recovered, List<String> slow, List<String> healthy)
{
	/** A result carrying only failures and recoveries — no liveness-quality information. */
	HeartbeatResult(List<String> failed, List<String> recovered)
	{
		this(failed, recovered, List.of(), List.of());
	}
}
