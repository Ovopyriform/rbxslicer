package org.rbxslicer.printer.protocol.packet.tx;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.packet.tx.AbortPrint;
import org.rbxslicer.printer.protocol.packet.tx.ListFiles;
import org.rbxslicer.printer.protocol.packet.tx.PausePrint;
import org.rbxslicer.printer.protocol.packet.tx.ReadHoursCounter;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.SendGCodeRequest;
import org.rbxslicer.printer.protocol.packet.tx.SetAmbientLEDColour;
import org.rbxslicer.printer.protocol.packet.tx.SetEFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetTemperatures;
import org.rbxslicer.printer.protocol.packet.tx.StatusRequest;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.protocol.packet.tx.WriteHeadEEPROM;
import org.rbxslicer.printer.protocol.packet.tx.WritePrinterID;
import org.rbxslicer.printer.protocol.packet.tx.WriteReel0EEPROM;
import org.rbxslicer.printer.protocol.packet.tx.WriteReel1EEPROM;

/**
 * Verifies that {@link RoboxTxPacketFactory} returns the correct concrete class for every
 * wired TX type and that the serialised command byte matches the enum declaration.
 */
class RoboxTxPacketFactoryTest
{
	@Test
	void statusRequest_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.STATUS_REQUEST);
		assertThat(packet).isInstanceOf(StatusRequest.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.STATUS_REQUEST.getCommandByte());
	}

	@Test
	void executeGCode_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.EXECUTE_GCODE);
		assertThat(packet).isInstanceOf(SendGCodeRequest.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.EXECUTE_GCODE.getCommandByte());
	}

	@Test
	void abortPrint_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.ABORT_PRINT);
		assertThat(packet).isInstanceOf(AbortPrint.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.ABORT_PRINT.getCommandByte());
	}

	@Test
	void pauseResumePrint_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.PAUSE_RESUME_PRINT);
		assertThat(packet).isInstanceOf(PausePrint.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.PAUSE_RESUME_PRINT.getCommandByte());
	}

	@Test
	void setTemperatures_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_TEMPERATURES);
		assertThat(packet).isInstanceOf(SetTemperatures.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.SET_TEMPERATURES.getCommandByte());
	}

	@Test
	void writeHeadEEPROM_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.WRITE_HEAD_EEPROM);
		assertThat(packet).isInstanceOf(WriteHeadEEPROM.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.WRITE_HEAD_EEPROM.getCommandByte());
	}

	@Test
	void listFiles_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.LIST_FILES);
		assertThat(packet).isInstanceOf(ListFiles.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.LIST_FILES.getCommandByte());
	}

	@Test
	void readHoursCounter_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_HOURS_COUNTER);
		assertThat(packet).isInstanceOf(ReadHoursCounter.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.READ_HOURS_COUNTER.getCommandByte());
	}

	@Test
	void setAmbientLEDColour_payloadEncoded()
	{
		SetAmbientLEDColour packet = new SetAmbientLEDColour();
		packet.setLEDColour("FF8000");
		byte[] bytes = packet.toByteArray();
		assertThat(bytes[0]).isEqualTo(TxPacketTypeEnum.SET_AMBIENT_LED_COLOUR.getCommandByte());
		String payload = new String(bytes, 1, bytes.length - 1, java.nio.charset.StandardCharsets.US_ASCII);
		assertThat(payload).isEqualTo("FF8000");
	}

	@Test
	void setEFeedRateMultiplier_payloadLength()
	{
		SetEFeedRateMultiplier packet = new SetEFeedRateMultiplier();
		packet.setFeedRateMultiplier(1.0);
		byte[] bytes = packet.toByteArray();
		// command byte (1) + 8-char fixed decimal
		assertThat(bytes.length).isEqualTo(9);
	}

	@Test
	void writePrinterID_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.WRITE_PRINTER_ID);
		assertThat(packet).isInstanceOf(WritePrinterID.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.WRITE_PRINTER_ID.getCommandByte());
	}

	@Test
	void writeReel0EEPROM_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.WRITE_REEL_0_EEPROM);
		assertThat(packet).isInstanceOf(WriteReel0EEPROM.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.WRITE_REEL_0_EEPROM.getCommandByte());
	}

	@Test
	void writeReel1EEPROM_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.WRITE_REEL_1_EEPROM);
		assertThat(packet).isInstanceOf(WriteReel1EEPROM.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.WRITE_REEL_1_EEPROM.getCommandByte());
	}

	// ── commands added to reach parity with Robox-Firmware/src/command.h ────────

	@Test
	void showSDCardState_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SHOW_SD_CARD_STATE);
		assertThat(packet).isInstanceOf(ShowSDCardState.class);
		assertThat(packet.toByteArray()[0]).isEqualTo(TxPacketTypeEnum.SHOW_SD_CARD_STATE.getCommandByte());
		assertThat(packet.toByteArray()[0]).isEqualTo((byte) 0xBB);
	}

	@Test
	void writeHoursCounter_payloadEncoded()
	{
		WriteHoursCounter packet = new WriteHoursCounter();
		packet.setHours(1234.5f);
		byte[] bytes = packet.toByteArray();

		assertThat(bytes[0]).isEqualTo((byte) 0xC6);
		// command byte (1) + 8-char fixed decimal, matching HoursCounterResponse's read format
		assertThat(bytes.length).isEqualTo(9);
	}

	@Test
	void setHeadPower_onAndOffPayloads()
	{
		SetHeadPower on = new SetHeadPower();
		on.setOn();
		assertThat(on.toByteArray()).isEqualTo(new byte[] { (byte) 0xCA, '1' });

		SetHeadPower off = new SetHeadPower();
		off.setOff();
		assertThat(off.toByteArray()).isEqualTo(new byte[] { (byte) 0xCA, '0' });
	}

	@Test
	void memoryReadWrite_encodesAddrLenData()
	{
		MemoryReadWrite packet = new MemoryReadWrite();
		packet.setAddressAndData(0x1000, "ABCD");
		byte[] bytes = packet.toByteArray();

		String payload = new String(bytes, 1, bytes.length - 1, java.nio.charset.StandardCharsets.US_ASCII);
		assertThat(bytes[0]).isEqualTo((byte) 0xF0);
		assertThat(payload).isEqualTo("000010000004ABCD");
	}

	@Test
	void resetPrinter_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.RESET);
		assertThat(packet).isInstanceOf(ResetPrinter.class);
		assertThat(packet.toByteArray()[0]).isEqualTo((byte) 0xFD);
	}

	@Test
	void formatSDCard_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.FORMAT_SD_CARD);
		assertThat(packet).isInstanceOf(FormatSDCard.class);
		assertThat(packet.toByteArray()[0]).isEqualTo((byte) 0xFE);
	}

	@Test
	void readBensInfo_factoryAndCommandByte()
	{
		RoboxTxPacket packet = RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_BENS_INFO);
		assertThat(packet).isInstanceOf(ReadBensInfo.class);
		assertThat(packet.toByteArray()[0]).isEqualTo((byte) 0xFB);
	}
}
