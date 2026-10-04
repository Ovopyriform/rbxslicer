package org.rbxslicer.printer.state;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.ColourHex;
import org.rbxslicer.printer.protocol.domain.EEPROMState;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable snapshot of a loaded material reel, as last read from
 * {@code StatusResponse.getReelEEPROMState(int)} (presence) and, on a presence transition,
 * {@code ReelEEPROMDataResponse} (identity).
 */
public final class ReelState
{
	private final int reelNumber;
	private final EEPROMState eepromState;
	private final String filamentId;
	private final MaterialType materialType;
	private final String friendlyName;
	private final String colourHex;
	private final float remainingFilamentMm;

	/** No reel loaded, or its EEPROM is not present/programmed. */
	public static ReelState absent(int reelNumber)
	{
		return new ReelState(reelNumber, EEPROMState.NOT_PRESENT, "", null, "", "", 0f);
	}

	@JsonCreator
	public ReelState(
			@JsonProperty("reelNumber") int reelNumber,
			@JsonProperty("eepromState") EEPROMState eepromState,
			@JsonProperty("filamentId") String filamentId,
			@JsonProperty("materialType") MaterialType materialType,
			@JsonProperty("friendlyName") String friendlyName,
			@JsonProperty("colourHex") String colourHex,
			@JsonProperty("remainingFilamentMm") float remainingFilamentMm)
	{
		this.reelNumber = reelNumber;
		this.eepromState = eepromState;
		this.filamentId = filamentId;
		this.materialType = materialType;
		this.friendlyName = friendlyName;
		this.colourHex = ColourHex.normalise(colourHex);
		this.remainingFilamentMm = remainingFilamentMm;
	}

	public int getReelNumber() { return reelNumber; }
	public EEPROMState getEepromState() { return eepromState; }

	/** Filament id, e.g. {@code "RBX-PLA-NT001"}; empty if absent. */
	public String getFilamentId() { return filamentId; }

	public MaterialType getMaterialType() { return materialType; }
	public String getFriendlyName() { return friendlyName; }
	/** Bare {@code RRGGBB}, no leading {@code #}; empty if absent. */
	public String getColourHex() { return colourHex; }

	/** Filament left on the reel in millimetres, as stored in its EEPROM; 0 if absent or unread. */
	public float getRemainingFilamentMm() { return remainingFilamentMm; }

	@Override
	public String toString()
	{
		return "ReelState{reelNumber=" + reelNumber
				+ ", eepromState=" + eepromState
				+ ", filamentId='" + filamentId + '\''
				+ ", materialType=" + materialType
				+ ", friendlyName='" + friendlyName + '\''
				+ ", colourHex='" + colourHex + '\''
				+ ", remainingFilamentMm=" + remainingFilamentMm
				+ '}';
	}
}
