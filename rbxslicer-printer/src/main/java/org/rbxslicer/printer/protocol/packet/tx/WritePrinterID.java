package org.rbxslicer.printer.protocol.packet.tx;

import java.io.UnsupportedEncodingException;

import org.rbxslicer.printer.ColourHex;
import org.rbxslicer.printer.protocol.domain.PrinterIDDataStructure;
import org.rbxslicer.printer.protocol.util.StringToBase64Encoder;

/**
 * TX command to write printer identity fields to EEPROM.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.WritePrinterID}.
 * The {@code populatePacket(PrinterIdentity)} overload that depends on JavaFX properties
 * is not ported; use {@link #setIDAndColour} directly.
 */
public class WritePrinterID extends RoboxTxPacket
{
	public static final int BYTES_FOR_NAME = PrinterIDDataStructure.printerFriendlyNameBytes;
	public static final int BYTES_FOR_FIRST_PAD = PrinterIDDataStructure.firstPadBytes;
	public static final int BYTES_FOR_SECOND_PAD = PrinterIDDataStructure.secondPadBytes;

	private final char[] firstPad = new char[BYTES_FOR_FIRST_PAD];
	private final char[] secondPad = new char[BYTES_FOR_SECOND_PAD];

	public WritePrinterID()
	{
		super(TxPacketTypeEnum.WRITE_PRINTER_ID, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	private String model;
	private String edition;
	private String weekOfManufacture;
	private String yearOfManufacture;
	private String poNumber;
	private String serialNumber;
	private String checkByte;
	private String electronicsVersion;
	private String printerFriendlyName;
	private String colourWebString = "";

	/**
	 * Set all printer identity fields and build the wire payload.
	 *
	 * @param model                 5-char model code
	 * @param edition               2-char edition
	 * @param weekOfManufacture     2-char week
	 * @param yearOfManufacture     2-char year
	 * @param poNumber              7-char PO number
	 * @param serialNumber          4-char serial number
	 * @param checkByte             1-char check byte
	 * @param electronicsVersion    1-char electronics version
	 * @param printerFriendlyName   human-readable name (Base64-encoded on wire)
	 * @param printerColourWebString 6-char hex RGB colour string (e.g. {@code "FF0080"})
	 */
	public void setIDAndColour(String model, String edition,
			String weekOfManufacture, String yearOfManufacture, String poNumber,
			String serialNumber, String checkByte, String electronicsVersion,
			String printerFriendlyName, String printerColourWebString)
	{
		this.model = model;
		this.edition = edition;
		this.weekOfManufacture = weekOfManufacture;
		this.yearOfManufacture = yearOfManufacture;
		this.poNumber = poNumber;
		this.serialNumber = serialNumber;
		this.checkByte = checkByte;
		this.electronicsVersion = electronicsVersion;
		this.printerFriendlyName = printerFriendlyName;
		this.colourWebString = ColourHex.requireBare(printerColourWebString);

		try
		{
			printerFriendlyName = StringToBase64Encoder.encode(printerFriendlyName, BYTES_FOR_NAME);
		}
		catch (UnsupportedEncodingException ex)
		{
			LOGGER.error("Couldn't encode printer name: " + printerFriendlyName);
			printerFriendlyName = "";
		}

		StringBuffer payload = new StringBuffer();
		payload.append(String.format("%1$-5s", model));
		payload.append(String.format("%1$-2s", edition));
		payload.append(String.format("%1$-2s", weekOfManufacture));
		payload.append(String.format("%1$-2s", yearOfManufacture));
		payload.append(String.format("%1$-7s", poNumber));
		payload.append(String.format("%1$-4s", serialNumber));
		payload.append(String.format("%1$1s", checkByte));
		payload.append(String.format("%1$1s", electronicsVersion));
		payload.append(firstPad);
		payload.append(String.format("%1$" + BYTES_FOR_NAME + "s", printerFriendlyName));
		payload.append(secondPad);
		payload.append(colourWebString);

		LOGGER.debug("Outputting string of length " + payload.length());
		this.setMessagePayload(payload.toString());
	}

	public void populatePacket(
			String printerUniqueIDIn,
			String printermodelIn,
			String printereditionIn,
			String printerweekOfManufactureIn,
			String printeryearOfManufactureIn,
			String printerpoNumberIn,
			String printerserialNumberIn,
			String printercheckByteIn,
			String printerElectronicsVersionIn,
			String printerFriendlyNameIn,
			String printerColourWebString,
			String firmwareVersionIn)
	{
		setIDAndColour(printermodelIn,
				printereditionIn,
				printerweekOfManufactureIn,
				printeryearOfManufactureIn,
				printerpoNumberIn,
				printerserialNumberIn,
				printercheckByteIn,
				printerElectronicsVersionIn,
				printerFriendlyNameIn,
				printerColourWebString);
	}

	public String getModel() { return model; }
	public void setModel(String model) { this.model = model; }

	public String getEdition() { return edition; }
	public void setEdition(String edition) { this.edition = edition; }

	public String getWeekOfManufacture() { return weekOfManufacture; }
	public void setWeekOfManufacture(String weekOfManufacture) { this.weekOfManufacture = weekOfManufacture; }

	public String getYearOfManufacture() { return yearOfManufacture; }
	public void setYearOfManufacture(String yearOfManufacture) { this.yearOfManufacture = yearOfManufacture; }

	public String getPoNumber() { return poNumber; }
	public void setPoNumber(String poNumber) { this.poNumber = poNumber; }

	public String getSerialNumber() { return serialNumber; }
	public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }

	public String getCheckByte() { return checkByte; }
	public void setCheckByte(String checkByte) { this.checkByte = checkByte; }

	public String getElectronicsVersion() { return electronicsVersion; }
	public void setElectronicsVersion(String electronicsVersion) { this.electronicsVersion = electronicsVersion; }

	public String getPrinterFriendlyName() { return printerFriendlyName; }
	public void setPrinterFriendlyName(String printerFriendlyName) { this.printerFriendlyName = printerFriendlyName; }

	public String getColourWebString() { return colourWebString; }
	public void setPrinterColourWebString(String printerColourWebString) { this.colourWebString = printerColourWebString; }
}
