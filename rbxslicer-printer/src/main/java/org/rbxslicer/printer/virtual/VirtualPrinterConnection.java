package org.rbxslicer.printer.virtual;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.IPrinterConnection;
import org.rbxslicer.printer.manager.IStatePushSource;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.manager.PrinterStateSnapshot;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.protocol.domain.PrinterIDDataStructure;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;

/**
 * In-process stand-in for a directly-connected Robox printer. Answers the Robox command set from
 * a held {@link VirtualPrinterState} instead of real hardware — no serial port, no handshake.
 *
 * <p>No behaviour is simulated: every read/query command answers with the current held state;
 * every other command (writes, sets, actions) returns a clean {@link AckResponse}, matching
 * {@link TxPacketTypeEnum#getExpectedResponse()} for those types.
 *
 * <p>Thread-safety follows the same expectation as {@link org.rbxslicer.printer.direct.UsbPrinterConnection}:
 * callers only ever reach this through a {@link org.rbxslicer.printer.manager.PrinterCommsChannel},
 * which already serializes all I/O to one dedicated thread per printer — no internal locking needed
 * here.
 */
public class VirtualPrinterConnection implements IPrinterConnection, IStatePushSource
{
	/** Reported firmware revision — high enough to take the latest {@code StatusResponse} layout. */
	private static final String FIRMWARE_REVISION = "D999";

	private final VirtualPrinterState state;
	private final String serialNumber;
	private boolean open = false;
	/** Macro-job data sent since {@code START_OF_DATA_FILE}, run through the motion model on {@code INITIATE_PRINT}. */
	private final StringBuilder dataFile = new StringBuilder();
	private volatile Consumer<PrinterStateSnapshot> stateListener;

	/**
	 * @param config the printer model and reel materials to present as
	 */
	public VirtualPrinterConnection(VirtualPrinterConfig config)
	{
		this(config, null);
	}

	/**
	 * @param config     the printer model and reel materials to present as
	 * @param definition the model's hardware definition, whose print volume bounds the simulated
	 *                   head; {@code null} falls back to the largest Robox travel
	 */
	public VirtualPrinterConnection(VirtualPrinterConfig config, RbxPrinter definition)
	{
		this.state = new VirtualPrinterState(config, definition);
		this.serialNumber = config.getSerialNumber();
	}

	/**
	 * Swaps the config this printer presents as (its head and reels) and pushes the resulting
	 * state to the {@linkplain #setStateListener listener}. Safe to call from any thread; the next
	 * command answered sees the new config.
	 */
	public void updateConfig(VirtualPrinterConfig config)
	{
		state.setConfig(config);
		Consumer<PrinterStateSnapshot> listener = stateListener;
		if (listener != null)
			listener.accept(state.snapshot());
	}

	@Override
	public PrinterStateSnapshot snapshot()
	{
		return state.snapshot();
	}

	@Override
	public void setStateListener(Consumer<PrinterStateSnapshot> listener)
	{
		this.stateListener = listener;
	}

	@Override
	public void open()
	{
		open = true;
	}

	@Override
	public void close()
	{
		open = false;
	}

	@Override
	public boolean isAlive()
	{
		return open;
	}

	@Override
	public RoboxRxPacket send(RoboxTxPacket command) throws PrinterConnectionException
	{
		if (!open)
			throw new PrinterConnectionException(
					"Cannot send command on virtual printer " + serialNumber + " — connection not open");

		TxPacketTypeEnum type = command.getPacketType();
		return switch (type)
		{
			case STATUS_REQUEST -> state.status();
			case READ_REEL_0_EEPROM -> readReel(0);
			case READ_REEL_1_EEPROM -> readReel(1);
			case READ_HEAD_EEPROM -> readHead();
			case QUERY_FIRMWARE_VERSION -> firmwareResponse();
			case READ_PRINTER_ID -> printerIDResponse();
			case EXECUTE_GCODE -> ack(state.applyGCode(command.getMessagePayload()));
			case START_OF_DATA_FILE, SEND_PRINT_FILE_START -> { dataFile.setLength(0); yield new AckResponse(); }
			case DATA_FILE_CHUNK, END_OF_DATA_FILE ->
			{
				if (command.getMessagePayload() != null)
					dataFile.append(command.getMessagePayload());
				yield new AckResponse();
			}
			case INITIATE_PRINT ->
			{
				boolean moved = state.applyGCode(dataFile.toString());
				dataFile.setLength(0);
				yield ack(moved);
			}
			default -> new AckResponse();
		};
	}

	/** Acks a command, first pushing the new state when it moved the head. */
	private RoboxRxPacket ack(boolean moved)
	{
		Consumer<PrinterStateSnapshot> listener = stateListener;
		if (moved && listener != null)
			listener.accept(state.snapshot());
		return new AckResponse();
	}

	@Override
	public ConnectionType getType()
	{
		return ConnectionType.VIRTUAL;
	}

	private RoboxRxPacket readReel(int reelNumber) throws PrinterConnectionException
	{
		var config = state.getConfig();
		boolean present = reelNumber == 0 ? config.getReel0() != null : config.getReel1() != null;
		if (!present)
			throw new PrinterConnectionException("Reel " + reelNumber + " EEPROM not present");
		return state.reel(reelNumber);
	}

	private RoboxRxPacket readHead() throws PrinterConnectionException
	{
		if (state.getConfig().getHead() == null)
			throw new PrinterConnectionException("Head EEPROM not present");
		return state.head();
	}

	// -------------------------------------------------------------------------
	// Decode-only RX types — built as a raw byte frame and decoded via the real parser
	// -------------------------------------------------------------------------

	private FirmwareResponse firmwareResponse()
	{
		byte[] frame = new byte[9];
		frame[0] = (byte) 0xE4;
		writeField(frame, 1, FIRMWARE_REVISION, 8);

		FirmwareResponse response = new FirmwareResponse();
		response.populatePacket(frame, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
		return response;
	}

	private PrinterIDResponse printerIDResponse()
	{
		var config = state.getConfig();
		String model = config.getModel();
		String edition = "vp";
		String week = "01";
		String year = "26";
		String poNumber = "RBX";
		String serial = serialNumber != null ? serialNumber : "0000";
		String electronicsVersion = "1";
		char checkByte = PrinterIDResponse.upsModulo10Checksum(model + edition + week + year + poNumber + serial);

		byte[] frame = new byte[257];
		frame[0] = (byte) 0xE5;
		int offset = 1;
		offset = writeField(frame, offset, model, PrinterIDDataStructure.modelBytes);
		offset = writeField(frame, offset, edition, PrinterIDDataStructure.editionBytes);
		offset = writeField(frame, offset, week, PrinterIDDataStructure.weekOfManufactureBytes);
		offset = writeField(frame, offset, year, PrinterIDDataStructure.yearOfManufactureBytes);
		offset = writeField(frame, offset, poNumber, PrinterIDDataStructure.poNumberBytes);
		offset = writeField(frame, offset, serial, PrinterIDDataStructure.serialNumberBytes);
		offset = writeField(frame, offset, String.valueOf(checkByte), PrinterIDDataStructure.checkByteBytes);
		offset = writeField(frame, offset, electronicsVersion, PrinterIDDataStructure.electronicsVersionBytes);
		offset += PrinterIDDataStructure.firstPadBytes;
		offset = writeField(frame, offset, config.getFriendlyName(), PrinterIDDataStructure.printerFriendlyNameBytes);
		offset += PrinterIDDataStructure.secondPadBytes;
		writeField(frame, offset, config.getColourHex(), PrinterIDDataStructure.colourBytes);

		PrinterIDResponse response = new PrinterIDResponse();
		response.populatePacket(frame, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
		return response;
	}

	/**
	 * Writes {@code value} into {@code frame} at {@code offset} as space-padded (or truncated)
	 * US-ASCII, {@code width} bytes wide.
	 *
	 * @return {@code offset + width}, for chaining across consecutive fields
	 */
	private static int writeField(byte[] frame, int offset, String value, int width)
	{
		String v = value != null ? value : "";
		StringBuilder padded = new StringBuilder(width);
		padded.append(v.length() > width ? v.substring(0, width) : v);
		while (padded.length() < width)
			padded.append(' ');

		System.arraycopy(padded.toString().getBytes(StandardCharsets.US_ASCII), 0, frame, offset, width);
		return offset + width;
	}
}
