package org.rbxslicer.printer.direct;

import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.protocol.exceptions.InvalidCommandByteException;
import org.rbxslicer.printer.protocol.exceptions.InvalidResponseException;
import org.rbxslicer.printer.protocol.exceptions.LowLevelInterfaceException;
import org.rbxslicer.printer.protocol.exceptions.UnableToGenerateRoboxPacketException;
import org.rbxslicer.printer.protocol.exceptions.UnknownPacketTypeException;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.rx.RxPacketTypeEnum;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Synchronous single-command request/response exchange over a Robox serial port.
 *
 * Re-implementation of the write/read loop from
 * {@code celtech.roboxbase.comms.HardwareCommandInterface.writeToPrinterImpl},
 * decoupled from Guice and the {@code CommandInterface} thread hierarchy.
 *
 * <p>Protocol (per robox-serial-protocol.md §"Request/Response Flow"):
 * <ol>
 *   <li>Serialise TX packet to bytes; write + verify all bytes sent.</li>
 *   <li>Read 1 RX command byte; assert MSB set (else not a Robox response).</li>
 *   <li>Resolve {@link RxPacketTypeEnum}; assert it equals the expected response
 *       for the sent command (else this port is not behaving as a Robox).</li>
 *   <li>Read payload: for length-prefixed types read the ASCII-hex length field then
 *       {@code decodedLength * lengthUnitBytes} payload bytes (the length field is kept in
 *       the reassembled buffer, since the RX parsers expect it at offset 1); for
 *       fixed-length types read {@code packetLength(fwVersion) - 1} bytes.</li>
 *   <li>Reassemble full buffer (cmd byte + payload, or cmd byte + length field + payload);
 *       drain any leftovers.</li>
 *   <li>Delegate to {@link RoboxRxPacketFactory#createPacket(byte[], float)} for parsing.</li>
 * </ol>
 */
public final class RoboxSerialExchange
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final SerialPortManager portManager;

	/**
	 * @param portManager an already-connected {@link SerialPortManager}
	 */
	public RoboxSerialExchange(SerialPortManager portManager)
	{
		this.portManager = portManager;
	}

	/**
	 * Send a TX packet and read the corresponding RX response.
	 *
	 * @param tx                      the command to send
	 * @param requiredFirmwareVersion firmware version float; pass
	 *                                {@link RoboxRxPacketFactory#USE_LATEST_FIRMWARE_VERSION}
	 *                                when the version is not yet known (e.g. during QUERY_FIRMWARE_VERSION)
	 * @return the parsed response packet
	 * @throws LowLevelInterfaceException          on port I/O errors or timeouts
	 * @throws InvalidCommandByteException         if the response byte has MSB clear
	 * @throws UnknownPacketTypeException          if the response command byte is unrecognised
	 * @throws InvalidResponseException            if the response type does not match what the command expects
	 * @throws UnableToGenerateRoboxPacketException if packet population fails
	 */
	public RoboxRxPacket exchange(RoboxTxPacket tx, float requiredFirmwareVersion)
			throws LowLevelInterfaceException, InvalidCommandByteException, UnknownPacketTypeException,
			InvalidResponseException, UnableToGenerateRoboxPacketException
	{
		// 1. Send
		byte[] outBytes = tx.toByteArray();
		LOGGER.debug("Sending command 0x{}", String.format("%02X", tx.getPacketType().getCommandByte()));
		portManager.writeAndWaitForData(outBytes);

		// 2. Read response command byte
		byte[] cmdBuf = portManager.readSerialPort(1);
		byte cmdByte = cmdBuf[0];

		// 3a. Validate MSB
		if ((cmdByte & RoboxRxPacketFactory.COMMAND_BYTE_MASK) != RoboxRxPacketFactory.COMMAND_BYTE_MASK)
		{
			throw new InvalidCommandByteException(
					"RX byte 0x" + String.format("%02X", cmdByte) + " has MSB clear — not a Robox response");
		}

		// 3b. Resolve type and assert expected
		RxPacketTypeEnum rxType = RxPacketTypeEnum.getEnumForCommand(cmdByte);
		if (rxType == null)
		{
			throw new UnknownPacketTypeException("Unknown RX command byte: 0x" + String.format("%02X", cmdByte));
		}

		RxPacketTypeEnum expected = tx.getPacketType().getExpectedResponse();
		if (rxType != expected)
		{
			throw new InvalidResponseException(
					"Expected " + expected + " for command " + tx.getPacketType()
					+ " but received " + rxType + " (0x" + String.format("%02X", cmdByte) + ")");
		}

		// 4. Read payload and reassemble
		byte[] inputBuffer;
		if (rxType.containsLengthField())
		{
			// Variable-length: read ASCII-hex length prefix, then that many payload units.
			// The parsers expect the length field itself still present in the buffer at
			// offset 1, so it is kept rather than stripped. The decoded length value is a
			// count of getLengthUnitBytes()-byte units (1 for GCODE_RESPONSE, 16 for
			// LIST_FILES_RESPONSE) — not necessarily a raw byte count.
			int lenFieldSize = rxType.getLengthFieldSize();
			byte[] lenBytes = portManager.readSerialPort(lenFieldSize);
			int lengthValue = Integer.parseInt(new String(lenBytes, StandardCharsets.US_ASCII), 16);
			byte[] data = portManager.readSerialPort(lengthValue * rxType.getLengthUnitBytes());

			inputBuffer = new byte[1 + lenFieldSize + data.length];
			inputBuffer[0] = cmdByte;
			System.arraycopy(lenBytes, 0, inputBuffer, 1, lenFieldSize);
			System.arraycopy(data, 0, inputBuffer, 1 + lenFieldSize, data.length);
		}
		else
		{
			// Fixed-length: use template packet to get total length, then read remaining bytes
			RoboxRxPacket template = RoboxRxPacketFactory.createPacket(rxType);
			if (template == null)
				throw new UnknownPacketTypeException("No factory support for type: " + rxType);
			int totalLen = template.packetLength(requiredFirmwareVersion);
			byte[] payload = portManager.readSerialPort(totalLen - 1); // -1 because cmd byte already read

			inputBuffer = new byte[1 + payload.length];
			inputBuffer[0] = cmdByte;
			System.arraycopy(payload, 0, inputBuffer, 1, payload.length);
		}

		// Drain any leftover bytes
		portManager.readAllDataOnBuffer();

		// 5. Parse and return
		LOGGER.debug("Received response {} ({} bytes)", rxType, inputBuffer.length);
		return RoboxRxPacketFactory.createPacket(inputBuffer, requiredFirmwareVersion);
	}
}
