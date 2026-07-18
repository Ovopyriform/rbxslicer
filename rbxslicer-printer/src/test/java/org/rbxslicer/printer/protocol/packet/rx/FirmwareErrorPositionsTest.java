package org.rbxslicer.printer.protocol.packet.rx;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Locks {@link FirmwareError#getBytePosition()} against the {@code ERROR_*} bit ordering in
 * {@code Robox-Firmware/src/command.h} (positions 0–41). Cross-checked directly against firmware
 * source when {@code robox-serial-protocol.md}'s ACK error-bitmap table was found to have drifted
 * from it — this test guards against the two silently diverging again.
 */
class FirmwareErrorPositionsTest
{
	@Test
	void bytePositionsMatchFirmwareCommandHeader()
	{
		assertThat(FirmwareError.SD_CARD.getBytePosition()).isZero();
		assertThat(FirmwareError.CHUNK_SEQUENCE.getBytePosition()).isEqualTo(1);
		assertThat(FirmwareError.FILE_TOO_LARGE.getBytePosition()).isEqualTo(2);
		assertThat(FirmwareError.GCODE_LINE_TOO_LONG.getBytePosition()).isEqualTo(3);
		assertThat(FirmwareError.USB_RX.getBytePosition()).isEqualTo(4);
		assertThat(FirmwareError.USB_TX.getBytePosition()).isEqualTo(5);
		assertThat(FirmwareError.BAD_COMMAND.getBytePosition()).isEqualTo(6);
		assertThat(FirmwareError.HEAD_EEPROM.getBytePosition()).isEqualTo(7);
		assertThat(FirmwareError.BAD_FIRMWARE_FILE.getBytePosition()).isEqualTo(8);
		assertThat(FirmwareError.FLASH_CHECKSUM.getBytePosition()).isEqualTo(9);
		assertThat(FirmwareError.GCODE_BUFFER_OVERRUN.getBytePosition()).isEqualTo(10);
		assertThat(FirmwareError.FILE_READ_CLOBBERED.getBytePosition()).isEqualTo(11);
		assertThat(FirmwareError.MAX_GANTRY_ADJUSTMENT.getBytePosition()).isEqualTo(12);
		assertThat(FirmwareError.REEL0_EEPROM.getBytePosition()).isEqualTo(13);
		// Positions 14-20 are where the doc's table had drifted before correction.
		assertThat(FirmwareError.E_FILAMENT_SLIP.getBytePosition()).isEqualTo(14);
		assertThat(FirmwareError.D_FILAMENT_SLIP.getBytePosition()).isEqualTo(15);
		assertThat(FirmwareError.NOZZLE_FLUSH_NEEDED.getBytePosition()).isEqualTo(16);
		assertThat(FirmwareError.Z_TOP_SWITCH.getBytePosition()).isEqualTo(17);
		assertThat(FirmwareError.B_STUCK.getBytePosition()).isEqualTo(18);
		assertThat(FirmwareError.REEL1_EEPROM.getBytePosition()).isEqualTo(19);
		assertThat(FirmwareError.HEAD_POWER_EEPROM.getBytePosition()).isEqualTo(20);
		assertThat(FirmwareError.HEAD_POWER_OVERTEMP.getBytePosition()).isEqualTo(21);
		assertThat(FirmwareError.BED_THERMISTOR.getBytePosition()).isEqualTo(22);
		assertThat(FirmwareError.NOZZLE0_THERMISTOR.getBytePosition()).isEqualTo(23);
		assertThat(FirmwareError.NOZZLE1_THERMISTOR.getBytePosition()).isEqualTo(24);
		assertThat(FirmwareError.B_POSITION_LOST.getBytePosition()).isEqualTo(25);
		assertThat(FirmwareError.E_LOAD_ERROR.getBytePosition()).isEqualTo(26);
		assertThat(FirmwareError.D_LOAD_ERROR.getBytePosition()).isEqualTo(27);
		assertThat(FirmwareError.E_UNLOAD_ERROR.getBytePosition()).isEqualTo(28);
		assertThat(FirmwareError.D_UNLOAD_ERROR.getBytePosition()).isEqualTo(29);
		assertThat(FirmwareError.ERROR_POWEROFF_WHILST_HOT.getBytePosition()).isEqualTo(30);
		assertThat(FirmwareError.ERROR_E_NO_FILAMENT.getBytePosition()).isEqualTo(31);
		assertThat(FirmwareError.ERROR_D_NO_FILAMENT.getBytePosition()).isEqualTo(32);
		assertThat(FirmwareError.B_POSITION_WARNING.getBytePosition()).isEqualTo(33);
		assertThat(FirmwareError.ERROR_HEAD_SHORTED.getBytePosition()).isEqualTo(34);
		assertThat(FirmwareError.ERROR_X_DRIVER.getBytePosition()).isEqualTo(35);
		assertThat(FirmwareError.ERROR_Y_DRIVER.getBytePosition()).isEqualTo(36);
		assertThat(FirmwareError.ERROR_ZA_DRIVER.getBytePosition()).isEqualTo(37);
		assertThat(FirmwareError.ERROR_ZB_DRIVER.getBytePosition()).isEqualTo(38);
		assertThat(FirmwareError.ERROR_E_DRIVER.getBytePosition()).isEqualTo(39);
		assertThat(FirmwareError.ERROR_D_DRIVER.getBytePosition()).isEqualTo(40);
		assertThat(FirmwareError.ERROR_BED_TEMPERATURE_DROOP.getBytePosition()).isEqualTo(41);
	}

	@Test
	void fromBytePosition_resolvesCorrectedPositions()
	{
		// These are the positions where the doc's (now-corrected) table previously mismatched code.
		assertThat(FirmwareError.fromBytePosition(14)).isEqualTo(FirmwareError.E_FILAMENT_SLIP);
		assertThat(FirmwareError.fromBytePosition(19)).isEqualTo(FirmwareError.REEL1_EEPROM);
		assertThat(FirmwareError.fromBytePosition(26)).isEqualTo(FirmwareError.E_LOAD_ERROR);
		assertThat(FirmwareError.fromBytePosition(27)).isEqualTo(FirmwareError.D_LOAD_ERROR);
		assertThat(FirmwareError.fromBytePosition(41)).isEqualTo(FirmwareError.ERROR_BED_TEMPERATURE_DROOP);
	}
}
