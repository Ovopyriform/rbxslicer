package org.rbxslicer.printer;

/**
 * Lifecycle status of a tracked connection managed by the manager layer.
 */
public enum ConnectionStatus
{
	/** No live session — known but not reachable. */
	DISCONNECTED,

	/** {@code open()} submitted but not yet complete. */
	CONNECTING,

	/** Session established and last heartbeat confirmed alive. */
	CONNECTED,

	/** {@code open()} threw a connection exception. */
	ERROR
}
