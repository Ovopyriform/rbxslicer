package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;

/**
 * Told about each reel EEPROM a state poll actually read. The reel number is passed explicitly
 * because a parsed {@link ReelEEPROMDataResponse} doesn't carry it.
 */
@FunctionalInterface
interface ReelReadObserver
{
	void onReelRead(RegisteredPrinter printer, int reelNumber, ReelEEPROMDataResponse eeprom);
}
