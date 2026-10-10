package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;

/**
 * A printer's whole runtime state as the raw packets a poll would have collected — what an
 * {@link IStatePushSource} pushes, so a pushed state and a polled one are built by the same code.
 *
 * @param status the status packet
 * @param head   the head EEPROM, or {@code null} if no head is fitted
 * @param reel0  reel 0's EEPROM, or {@code null} if that reel is empty
 * @param reel1  reel 1's EEPROM, or {@code null} if that reel is empty
 */
public record PrinterStateSnapshot(StatusResponse status, HeadEEPROMDataResponse head,
		ReelEEPROMDataResponse reel0, ReelEEPROMDataResponse reel1)
{
}
