package org.rbxslicer.printer.network.discovery;

/**
 * An authenticated Root server target — the address and PIN needed to call authenticated
 * endpoints such as {@code /api/discovery/listPrinters}.
 *
 * <p>Produced by {@link ServerManager#connectedTargets()} and consumed by
 * {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}.
 *
 * @param serverAddress IP address of the Root server, e.g. {@code "192.168.1.5"}
 * @param pin           PIN for HTTP Basic auth, e.g. {@code "0000"}
 */
public record ServerTarget(String serverAddress, String pin) {}
