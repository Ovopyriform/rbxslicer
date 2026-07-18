package org.rbxslicer.printer.protocol.json;

import java.io.IOException;

import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Encodes TX packets to JSON for the network write-data endpoint and decodes the JSON
 * RX response back into typed packet objects.
 *
 * <p>Implementations are bound to a specific {@link PrinterServerProtocol}:
 * <ul>
 *   <li>{@link CeltechCommandCodec} — {@link PrinterServerProtocol#ROOT_LEGACY}: uses the
 *       celtech {@code @class} FQCN wire format required by the original Robox Root server.</li>
 *   <li>{@link NativeCommandCodec} — {@link PrinterServerProtocol#NATIVE}: uses clean
 *       rbxslicer types for the future print server.</li>
 * </ul>
 *
 * <p>The USB path bypasses this interface entirely — it uses the binary Robox serial
 * protocol via {@link org.rbxslicer.printer.direct.RoboxSerialExchange}.
 */
public interface CommandCodec
{
	/**
	 * Serializes a TX packet to the JSON string to be POST-ed to the print server's
	 * {@code writeData} endpoint.
	 *
	 * @param tx the command to send
	 * @return JSON body for the POST request
	 * @throws IOException if serialization fails
	 */
	String encode(RoboxTxPacket tx) throws IOException;

	/**
	 * Deserializes the JSON response body from the print server's {@code writeData}
	 * endpoint into a typed RX packet.
	 *
	 * @param json the response body from the server
	 * @return the parsed response packet
	 * @throws IOException if the JSON cannot be parsed or the packet type is unrecognised
	 */
	RoboxRxPacket decode(String json) throws IOException;
}
