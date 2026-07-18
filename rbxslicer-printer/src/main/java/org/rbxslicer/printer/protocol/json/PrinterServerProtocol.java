package org.rbxslicer.printer.protocol.json;

/**
 * Command wire protocol used by a network print server.
 *
 * <p>The protocol choice determines how {@link CommandCodec} serializes TX packets and
 * deserializes RX packets on the network path. USB connections are unaffected — they
 * always use the binary Robox serial protocol regardless of this value.
 *
 * <ul>
 *   <li>{@link #ROOT_LEGACY} — original Robox Root server. Jackson types TX/RX via a
 *       {@code @class} property containing the celtech fully-qualified class name.
 *       Wire bytes must be byte-identical to what the original Root expects.</li>
 *   <li>{@link #NATIVE} — future rbxslicer print server. No backward-compatibility
 *       constraints; uses clean rbxslicer types.</li>
 * </ul>
 */
public enum PrinterServerProtocol
{
	/**
	 * Original Robox Root server — celtech {@code @class} ABI.
	 * All {@link CommandCodec} instances for Root connections must emit and accept
	 * the original celtech FQCN wire format.
	 */
	ROOT_LEGACY,

	/**
	 * Future rbxslicer print server — no celtech ABI constraints.
	 * Protocol details are defined when the new server ships.
	 */
	NATIVE;

	/**
	 * Detects the protocol from a server version string reported by
	 * {@link org.rbxslicer.printer.network.discovery.WhoAreYouResponse#getServerVersion()}.
	 *
	 * <p>Currently all discovered servers are treated as {@link #ROOT_LEGACY}. When the new
	 * print server ships with a known version identifier, add a condition here.
	 *
	 * @param serverVersion version string from the server's discovery response; may be {@code null}
	 * @return the appropriate protocol for that server version
	 */
	public static PrinterServerProtocol detect(String serverVersion)
	{
		// TODO: add condition here when the native print server version is known
		return ROOT_LEGACY;
	}
}
