package org.rbxslicer.printer.network.discovery;

import java.util.List;

/**
 * Result of one {@link ServerHeartbeatTask} tick.
 *
 * @param failed    identities of CONNECTED roots that did not respond (should disconnect)
 * @param recovered identities of DISCONNECTED roots that are now reachable (should reconnect)
 */
record HeartbeatResult(List<String> failed, List<String> recovered) {}
