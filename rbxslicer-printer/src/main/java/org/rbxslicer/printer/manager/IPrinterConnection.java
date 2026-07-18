package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Live transport session to a single Robox printer.
 *
 * <p>Implementations:
 * <ul>
 *   <li>{@link org.rbxslicer.printer.direct.UsbPrinterConnection} — serial port held open.</li>
 *   <li>{@link org.rbxslicer.printer.network.NetworkPrinterConnection} — logical HTTP session
 *       (no socket held; HTTP is stateless).</li>
 * </ul>
 *
 * <p>All blocking methods ({@code open}, {@code isAlive}) must be called on a worker thread,
 * never the JavaFX Application Thread.
 */
public interface IPrinterConnection
{
	/**
	 * Establish (or re-establish) the connection.
	 *
	 * <p>For USB: opens the serial port at 115200 baud and performs a firmware query to confirm
	 * the device speaks Robox. Leaves the port open.
	 * <p>For network: issues an HTTP GET to the Robox Root server to verify the printer is
	 * reachable. No persistent socket is held.
	 *
	 * <p>Safe to call again after {@link #close()} — implementations support reconnect.
	 *
	 * @throws PrinterConnectionException if the connection cannot be established
	 */
	void open() throws PrinterConnectionException;

	/**
	 * Tear down the connection. Idempotent — safe to call if already closed or never opened.
	 */
	void close();

	/**
	 * Lightweight liveness probe. Runs a minimal exchange to confirm the printer is still
	 * responding. Returns {@code false} on any failure rather than throwing.
	 *
	 * <p>Called by the {@link PrinterManager} heartbeat to detect silent disconnects.
	 *
	 * @return {@code true} if the printer responded normally; {@code false} otherwise
	 */
	boolean isAlive();

	/**
	 * Send a command to the printer and return its response.
	 *
	 * <p>For USB: serialises the TX packet to binary, writes it to the serial port, and reads
	 * the response using {@link org.rbxslicer.printer.direct.RoboxSerialExchange}.
	 * <p>For network: encodes the TX packet to JSON and POSTs it to the Root
	 * {@code printerControl/writeData} endpoint; the JSON response is decoded back into a
	 * typed RX packet using the server's {@link org.rbxslicer.printer.protocol.json.CommandCodec}.
	 *
	 * <p>Blocking — runs synchronous I/O. Must be called on a worker thread, never the JavaFX
	 * Application Thread.
	 *
	 * @param command the TX packet to send
	 * @return the printer's parsed response packet
	 * @throws PrinterConnectionException if the connection is not open, the I/O fails,
	 *                                    or the response cannot be decoded
	 */
	RoboxRxPacket send(RoboxTxPacket command) throws PrinterConnectionException;

	/**
	 * @return the transport type for this connection
	 */
	ConnectionType getType();
}
