package org.rbxslicer.printer.virtual;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.IPrinterConnection;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * Unit tests for {@link VirtualPrinterConnection} — verifies it answers the Robox command set
 * consistently with the configured {@link VirtualPrinterConfig} through the same
 * {@link IPrinterConnection} contract real hardware implements.
 */
class VirtualPrinterConnectionTest
{
	private static RbxMaterial pla()
	{
		return new RbxMaterial("RBX-PLA-NT001", "Robox PLA White", MaterialType.PLA, "Robox", "Generic",
				1.75f, 1.0f, 1.0f, 20, 55, 45, 210, 200, "FFFFFF", 24.5f, 240, false);
	}

	private static RbxPrintHead singleMaterialHead()
	{
		return new PrintHeadLibraryManager(null).findById("RBX01-SM").orElseThrow();
	}

	private static VirtualPrinterConfig configWith(RbxMaterial reel0, RbxMaterial reel1)
	{
		return configWith(singleMaterialHead(), reel0, reel1);
	}

	private static VirtualPrinterConfig configWith(RbxPrintHead head, RbxMaterial reel0, RbxMaterial reel1)
	{
		return new VirtualPrinterConfig("RBX01", "VP0001", "Test Virtual Printer", "FF8800",
				head, reel0, reel1);
	}

	private static VirtualPrinterConnection opened(VirtualPrinterConfig config) throws Exception
	{
		VirtualPrinterConnection conn = new VirtualPrinterConnection(config);
		conn.open();
		return conn;
	}

	@Test
	void getType_isVirtual()
	{
		assertThat(new VirtualPrinterConnection(configWith(null, null)).getType())
				.isEqualTo(ConnectionType.VIRTUAL);
	}

	private static void sendGCode(VirtualPrinterConnection conn, TxPacketTypeEnum type, String payload) throws Exception
	{
		var packet = RoboxTxPacketFactory.createPacket(type);
		packet.setMessagePayload(payload);
		conn.send(packet);
	}

	private static org.rbxslicer.printer.state.HeadPosition reportedPosition(VirtualPrinterConnection conn) throws Exception
	{
		var status = (StatusResponse) conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.STATUS_REQUEST));
		return new org.rbxslicer.printer.state.HeadPosition(status.getHeadXPosition(),
				status.getHeadYPosition(), status.getHeadZPosition());
	}

	@Test
	void aJog_movesTheReportedHeadPosition_andPushesTheNewState() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));
		var pushes = new java.util.ArrayList<org.rbxslicer.printer.manager.PrinterStateSnapshot>();
		conn.setStateListener(pushes::add);

		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G91\n");
		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G0 X10\n");
		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G90\n");

		assertThat(reportedPosition(conn)).isEqualTo(new org.rbxslicer.printer.state.HeadPosition(10, 0, 0));
		assertThat(pushes).hasSize(1);
	}

	@Test
	void aMacroJob_movesTheHeadOnInitiatePrint() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));
		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G0 X40 Y30 Z20\n");

		sendGCode(conn, TxPacketTypeEnum.START_OF_DATA_FILE, "M2--------------");
		sendGCode(conn, TxPacketTypeEnum.END_OF_DATA_FILE, "G28 Z\rG28 X\r");
		assertThat(reportedPosition(conn).x()).as("nothing runs before INITIATE_PRINT").isEqualTo(40f);
		sendGCode(conn, TxPacketTypeEnum.INITIATE_PRINT, "M2--------------");

		assertThat(reportedPosition(conn)).isEqualTo(new org.rbxslicer.printer.state.HeadPosition(0, 30, 0));
	}

	@Test
	void aPrintJob_startedWithSendPrintFileStart_runsOnInitiatePrintLikeAMacroJob() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));
		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G0 X40 Y30 Z20\n");

		sendGCode(conn, TxPacketTypeEnum.SEND_PRINT_FILE_START, "1234567890123456");
		sendGCode(conn, TxPacketTypeEnum.END_OF_DATA_FILE, "G28 Z\rG28 X\r");
		assertThat(reportedPosition(conn).x()).as("nothing runs before INITIATE_PRINT").isEqualTo(40f);
		sendGCode(conn, TxPacketTypeEnum.INITIATE_PRINT, "1234567890123456");

		assertThat(reportedPosition(conn)).isEqualTo(new org.rbxslicer.printer.state.HeadPosition(0, 30, 0));
	}

	@Test
	void theHeadStopsAtTheModelsPrintVolume() throws Exception
	{
		var robox = new org.rbxslicer.printer.definition.PrinterDefinitionLibrary().findByModel("RBX01").orElseThrow();
		VirtualPrinterConnection conn = new VirtualPrinterConnection(configWith(pla(), null), robox);
		conn.open();

		sendGCode(conn, TxPacketTypeEnum.EXECUTE_GCODE, "G0 X250 Y250 Z250\n");

		assertThat(reportedPosition(conn)).isEqualTo(new org.rbxslicer.printer.state.HeadPosition(210, 150, 100));
	}

	@Test
	void send_beforeOpen_throws()
	{
		VirtualPrinterConnection conn = new VirtualPrinterConnection(configWith(null, null));

		assertThatThrownBy(() -> conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.STATUS_REQUEST)))
				.isInstanceOf(PrinterConnectionException.class);
	}

	@Test
	void lightCommands_areAcknowledgedCleanly() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));

		var led = (org.rbxslicer.printer.protocol.packet.tx.SetAmbientLEDColour) RoboxTxPacketFactory
				.createPacket(TxPacketTypeEnum.SET_AMBIENT_LED_COLOUR);
		led.setLEDColour("FFFFFF");
		var gcode = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		gcode.setMessagePayload("M129\n");

		assertThat(conn.send(led)).isInstanceOf(AckResponse.class);
		assertThat(((AckResponse) conn.send(led)).isError()).isFalse();
		assertThat(conn.send(gcode)).isNotNull();
	}

	@Test
	void statusRequest_reflectsConfiguredReelPresence() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));

		RoboxRxPacket rx = conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.STATUS_REQUEST));

		assertThat(rx).isInstanceOf(StatusResponse.class);
		StatusResponse status = (StatusResponse) rx;
		assertThat(status.getReelEEPROMState(0)).isEqualTo(EEPROMState.PROGRAMMED);
		assertThat(status.getReelEEPROMState(1)).isEqualTo(EEPROMState.NOT_PRESENT);
		assertThat(status.isExtruderEPresent()).isTrue();
		assertThat(status.isExtruderDPresent()).isFalse();
		// a virtual reel is always fed, so its filament switch follows its presence
		assertThat(status.isFilament1SwitchStatus()).isTrue();
		assertThat(status.isFilament2SwitchStatus()).isFalse();
	}

	@Test
	void readReel0_returnsConfiguredMaterial() throws Exception
	{
		RbxMaterial material = pla();
		VirtualPrinterConnection conn = opened(configWith(material, null));

		RoboxRxPacket rx = conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_REEL_0_EEPROM));

		assertThat(rx).isInstanceOf(ReelEEPROMDataResponse.class);
		ReelEEPROMDataResponse reel = (ReelEEPROMDataResponse) rx;
		assertThat(reel.getFilamentID()).isEqualTo(material.getId());
		assertThat(reel.getMaterialType()).isEqualTo(MaterialType.PLA);
		assertThat(reel.getDisplayColourHex()).isEqualTo(material.getDisplayColourHex());
	}

	@Test
	void readReel1_whenEmpty_throws() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));

		assertThatThrownBy(() -> conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_REEL_1_EEPROM)))
				.isInstanceOf(PrinterConnectionException.class);
	}

	@Test
	void readHead_returnsConfiguredHead() throws Exception
	{
		RbxPrintHead head = singleMaterialHead();
		VirtualPrinterConnection conn = opened(configWith(head, pla(), null));

		RoboxRxPacket rx = conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_HEAD_EEPROM));

		assertThat(rx).isInstanceOf(HeadEEPROMDataResponse.class);
		assertThat(((HeadEEPROMDataResponse) rx).getHeadTypeCode()).isEqualTo(head.getId());
	}

	@Test
	void readHead_whenNoHead_throws() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(null, pla(), null));

		assertThatThrownBy(() -> conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_HEAD_EEPROM)))
				.isInstanceOf(PrinterConnectionException.class);
	}

	@Test
	void writeCommand_returnsCleanAck() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(pla(), null));

		RoboxRxPacket rx = conn.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_TEMPERATURES));

		assertThat(rx).isInstanceOf(AckResponse.class);
		assertThat(((AckResponse) rx).isError()).isFalse();
	}

	@Test
	void updateConfig_pushesSnapshotOfTheNewHeadAndReels() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(null, null));
		java.util.List<org.rbxslicer.printer.manager.PrinterStateSnapshot> pushed = new java.util.ArrayList<>();
		conn.setStateListener(pushed::add);

		conn.updateConfig(configWith(pla(), null));

		assertThat(pushed).hasSize(1);
		assertThat(pushed.get(0).head()).isNotNull();
		assertThat(pushed.get(0).reel0().getFilamentID()).isEqualTo("RBX-PLA-NT001");
		assertThat(pushed.get(0).reel1()).isNull();
		assertThat(pushed.get(0).status().getReelEEPROMState(0)).isEqualTo(EEPROMState.PROGRAMMED);
	}

	@Test
	void updateConfig_afterListenerCleared_pushesNothing() throws Exception
	{
		VirtualPrinterConnection conn = opened(configWith(null, null));
		java.util.List<org.rbxslicer.printer.manager.PrinterStateSnapshot> pushed = new java.util.ArrayList<>();
		conn.setStateListener(pushed::add);
		conn.setStateListener(null);

		conn.updateConfig(configWith(pla(), null));

		assertThat(pushed).isEmpty();
	}
}
