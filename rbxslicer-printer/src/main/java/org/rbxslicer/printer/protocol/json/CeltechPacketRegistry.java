package org.rbxslicer.printer.protocol.json;

import java.util.HashMap;
import java.util.Map;

import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.DebugDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.FirmwareResponse;
import org.rbxslicer.printer.protocol.packet.rx.GCodeDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.HoursCounterResponse;
import org.rbxslicer.printer.protocol.packet.rx.ListFilesResponseImpl;
import org.rbxslicer.printer.protocol.packet.rx.NullPacket;
import org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse;
import org.rbxslicer.printer.protocol.packet.rx.PrinterNotFound;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM1DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.SendFile;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printer.protocol.packet.tx.AbortPrint;
import org.rbxslicer.printer.protocol.packet.tx.FormatHeadEEPROM;
import org.rbxslicer.printer.protocol.packet.tx.FormatReel0EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.FormatReel1EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.InitiatePrint;
import org.rbxslicer.printer.protocol.packet.tx.ListFiles;
import org.rbxslicer.printer.protocol.packet.tx.PausePrint;
import org.rbxslicer.printer.protocol.packet.tx.QueryFirmwareVersion;
import org.rbxslicer.printer.protocol.packet.tx.ReadDebugData;
import org.rbxslicer.printer.protocol.packet.tx.ReadHeadEEPROM;
import org.rbxslicer.printer.protocol.packet.tx.ReadHoursCounter;
import org.rbxslicer.printer.protocol.packet.tx.ReadPrinterID;
import org.rbxslicer.printer.protocol.packet.tx.ReadReel0EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.ReadReel1EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.ReadSendFileReport;
import org.rbxslicer.printer.protocol.packet.tx.ReportErrors;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.SendDataFileChunk;
import org.rbxslicer.printer.protocol.packet.tx.SendDataFileEnd;
import org.rbxslicer.printer.protocol.packet.tx.SendDataFileStart;
import org.rbxslicer.printer.protocol.packet.tx.SendGCodeRequest;
import org.rbxslicer.printer.protocol.packet.tx.SendPrintFileStart;
import org.rbxslicer.printer.protocol.packet.tx.SendResetErrors;
import org.rbxslicer.printer.protocol.packet.tx.SetAmbientLEDColour;
import org.rbxslicer.printer.protocol.packet.tx.SetDFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetDFilamentInfo;
import org.rbxslicer.printer.protocol.packet.tx.SetEFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetEFilamentInfo;
import org.rbxslicer.printer.protocol.packet.tx.SetReelLEDColour;
import org.rbxslicer.printer.protocol.packet.tx.SetTemperatures;
import org.rbxslicer.printer.protocol.packet.tx.StatusRequest;
import org.rbxslicer.printer.protocol.packet.tx.UpdateFirmware;
import org.rbxslicer.printer.protocol.packet.tx.WriteHeadEEPROM;
import org.rbxslicer.printer.protocol.packet.tx.WritePrinterID;
import org.rbxslicer.printer.protocol.packet.tx.WriteReel0EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.WriteReel1EEPROM;

/**
 * Bidirectional mapping between rbxslicer concrete packet classes and the legacy celtech
 * fully-qualified class names used as the {@code @class} property on the Robox Root wire format.
 *
 * <p>Root's Jackson {@code @JsonTypeInfo(use = Id.CLASS)} serializes the concrete celtech class
 * name verbatim (e.g. {@code "celtech.roboxbase.comms.tx.QueryFirmwareVersion"}).
 * rbxslicer's equivalent types live under {@code org.rbxslicer.printer.protocol.*}. This
 * registry bridges the two namespaces so the {@link CeltechPacketTypeIdResolver} can translate
 * in both directions without relying on {@code Class.forName}.
 *
 * <h3>Extending the registry</h3>
 * Add a new {@code register(...)} call in {@link #build()} for each new concrete TX or RX
 * packet class. The celtech FQCN must exactly match the class name the Root server emits —
 * verify against the original AutoMaker {@code celtech.roboxbase.comms.tx} / {@code .rx}
 * packages. Unknown types on read or write produce a clear {@link IllegalArgumentException}
 * naming the missing mapping.
 */
public final class CeltechPacketRegistry
{
	private static final String CELTECH_TX_PACKAGE = "celtech.roboxbase.comms.tx.";
	private static final String CELTECH_RX_PACKAGE = "celtech.roboxbase.comms.rx.";

	/** celtech FQCN → rbxslicer concrete class */
	private final Map<String, Class<?>> byFqcn = new HashMap<>();

	/** rbxslicer concrete class → celtech FQCN */
	private final Map<Class<?>, String> byClass = new HashMap<>();

	private static final CeltechPacketRegistry INSTANCE = build();

	private CeltechPacketRegistry() {}

	/** @return the shared singleton registry */
	public static CeltechPacketRegistry get()
	{
		return INSTANCE;
	}

	// -------------------------------------------------------------------------
	// Lookup
	// -------------------------------------------------------------------------

	/**
	 * Returns the rbxslicer concrete class for the given celtech FQCN.
	 *
	 * @param celtechFqcn the {@code @class} value from the Root wire format
	 * @return the corresponding rbxslicer concrete class
	 * @throws IllegalArgumentException if the FQCN has no registered mapping
	 */
	public Class<?> toClass(String celtechFqcn)
	{
		Class<?> cls = byFqcn.get(celtechFqcn);
		if (cls == null)
			throw new IllegalArgumentException(
					"No rbxslicer class registered for celtech FQCN: " + celtechFqcn
					+ " — add an entry to CeltechPacketRegistry.build()");
		return cls;
	}

	/**
	 * Returns the celtech FQCN wire string for the given rbxslicer concrete class.
	 *
	 * @param rbxslicerClass the concrete TX or RX packet class
	 * @return the celtech FQCN to emit as the {@code @class} property
	 * @throws IllegalArgumentException if the class has no registered mapping
	 */
	public String toCeltechFqcn(Class<?> rbxslicerClass)
	{
		String fqcn = byClass.get(rbxslicerClass);
		if (fqcn == null)
			throw new IllegalArgumentException(
					"No celtech FQCN registered for class: " + rbxslicerClass.getName()
					+ " — add an entry to CeltechPacketRegistry.build()");
		return fqcn;
	}

	// -------------------------------------------------------------------------
	// Registry construction
	// -------------------------------------------------------------------------

	private static CeltechPacketRegistry build()
	{
		CeltechPacketRegistry r = new CeltechPacketRegistry();

		// TX packets (host → printer)
		r.registerTx(AbortPrint.class, "AbortPrint");
		r.registerTx(FormatHeadEEPROM.class, "FormatHeadEEPROM");
		r.registerTx(FormatReel0EEPROM.class, "FormatReel0EEPROM");
		r.registerTx(FormatReel1EEPROM.class, "FormatReel1EEPROM");
		r.registerTx(InitiatePrint.class, "InitiatePrint");
		r.registerTx(ListFiles.class, "ListFiles");
		r.registerTx(PausePrint.class, "PausePrint");
		r.registerTx(QueryFirmwareVersion.class, "QueryFirmwareVersion");
		r.registerTx(ReadDebugData.class, "ReadDebugData");
		r.registerTx(ReadHeadEEPROM.class, "ReadHeadEEPROM");
		r.registerTx(ReadHoursCounter.class, "ReadHoursCounter");
		r.registerTx(ReadPrinterID.class, "ReadPrinterID");
		r.registerTx(ReadReel0EEPROM.class, "ReadReel0EEPROM");
		r.registerTx(ReadReel1EEPROM.class, "ReadReel1EEPROM");
		r.registerTx(ReadSendFileReport.class, "ReadSendFileReport");
		r.registerTx(ReportErrors.class, "ReportErrors");
		r.registerTx(SendDataFileChunk.class, "SendDataFileChunk");
		r.registerTx(SendDataFileEnd.class, "SendDataFileEnd");
		r.registerTx(SendDataFileStart.class, "SendDataFileStart");
		r.registerTx(SendGCodeRequest.class, "SendGCodeRequest");
		r.registerTx(SendPrintFileStart.class, "SendPrintFileStart");
		r.registerTx(SendResetErrors.class, "SendResetErrors");
		r.registerTx(SetAmbientLEDColour.class, "SetAmbientLEDColour");
		r.registerTx(SetDFeedRateMultiplier.class, "SetDFeedRateMultiplier");
		r.registerTx(SetDFilamentInfo.class, "SetDFilamentInfo");
		r.registerTx(SetEFeedRateMultiplier.class, "SetEFeedRateMultiplier");
		r.registerTx(SetEFilamentInfo.class, "SetEFilamentInfo");
		r.registerTx(SetReelLEDColour.class, "SetReelLEDColour");
		r.registerTx(SetTemperatures.class, "SetTemperatures");
		r.registerTx(StatusRequest.class, "StatusRequest");
		r.registerTx(UpdateFirmware.class, "UpdateFirmware");
		r.registerTx(WriteHeadEEPROM.class, "WriteHeadEEPROM");
		r.registerTx(WritePrinterID.class, "WritePrinterID");
		r.registerTx(WriteReel0EEPROM.class, "WriteReel0EEPROM");
		r.registerTx(WriteReel1EEPROM.class, "WriteReel1EEPROM");

		// RX packets (printer → host)
		r.registerRx(AckResponse.class, "AckResponse");
		r.registerRx(DebugDataResponse.class, "DebugDataResponse");
		r.registerRx(FirmwareResponse.class, "FirmwareResponse");
		r.registerRx(GCodeDataResponse.class, "GCodeDataResponse");
		r.registerRx(HeadEEPROMDataResponse.class, "HeadEEPROMDataResponse");
		r.registerRx(HoursCounterResponse.class, "HoursCounterResponse");
		r.registerRx(ListFilesResponseImpl.class, "ListFilesResponseImpl");
		r.registerRx(NullPacket.class, "NullPacket");
		r.registerRx(PrinterIDResponse.class, "PrinterIDResponse");
		r.registerRx(PrinterNotFound.class, "PrinterNotFound");
		r.registerRx(ReelEEPROM0DataResponse.class, "ReelEEPROM0DataResponse");
		r.registerRx(ReelEEPROM1DataResponse.class, "ReelEEPROM1DataResponse");
		r.registerRx(SendFile.class, "SendFile");
		r.registerRx(StatusResponse.class, "StatusResponse");

		// Add further mappings here as additional concrete TX/RX packet classes are introduced.
		// Match the simple class name exactly as it appears in celtech.roboxbase.comms.{tx,rx}.

		return r;
	}

	private void registerTx(Class<? extends RoboxTxPacket> rbxClass, String celtechSimpleName)
	{
		String fqcn = CELTECH_TX_PACKAGE + celtechSimpleName;
		byFqcn.put(fqcn, rbxClass);
		byClass.put(rbxClass, fqcn);
	}

	private void registerRx(Class<? extends RoboxRxPacket> rbxClass, String celtechSimpleName)
	{
		String fqcn = CELTECH_RX_PACKAGE + celtechSimpleName;
		byFqcn.put(fqcn, rbxClass);
		byClass.put(rbxClass, fqcn);
	}
}
