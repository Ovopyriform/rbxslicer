package org.rbxslicer.printer.manager;

/**
 * A material the library gained because a reel's EEPROM described something it didn't already
 * have — see {@link ReelMaterialSync}.
 *
 * @param printerIdentity {@link RegisteredPrinter#getIdentity()} of the printer the reel was read from
 * @param reelNumber      0 or 1
 * @param kind            whether a new user material or an override of a bundled default was saved
 * @param materialId      id of the saved material (the reel's own filament id)
 * @param materialName    the saved material's display name
 */
public record ReelMaterialEvent(String printerIdentity, int reelNumber, Kind kind, String materialId,
		String materialName)
{
	public enum Kind
	{
		/** The reel's id was unknown; a new user material was created. */
		CREATED,
		/** The reel's id is a bundled default whose values differ; an override was created. */
		OVERRIDDEN
	}
}
