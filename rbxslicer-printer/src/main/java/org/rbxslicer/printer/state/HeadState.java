package org.rbxslicer.printer.state;

import org.rbxslicer.printer.protocol.domain.EEPROMState;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable snapshot of the attached print head, as last read from
 * {@code StatusResponse.getHeadEEPROMState()} (presence) and, on a presence transition,
 * {@code HeadEEPROMDataResponse} (identity).
 *
 * <p>{@link #isCompatible()} is computed by {@code PrinterStatePoll} against the owning printer's
 * {@code RbxPrinter.getCompatibleHeads()} — the raw head type code alone doesn't say whether it
 * belongs on this printer.
 */
public final class HeadState
{
	/** No head attached, or its EEPROM is not present/programmed. */
	public static final HeadState ABSENT = new HeadState(EEPROMState.NOT_PRESENT, "", "", false);

	private final EEPROMState eepromState;
	private final String typeCode;
	private final String uniqueId;
	private final boolean compatible;

	@JsonCreator
	public HeadState(
			@JsonProperty("eepromState") EEPROMState eepromState,
			@JsonProperty("typeCode") String typeCode,
			@JsonProperty("uniqueId") String uniqueId,
			@JsonProperty("compatible") boolean compatible)
	{
		this.eepromState = eepromState;
		this.typeCode = typeCode;
		this.uniqueId = uniqueId;
		this.compatible = compatible;
	}

	public EEPROMState getEepromState() { return eepromState; }

	/** Head type code, e.g. {@code "RBX01-SM"}; empty if absent. */
	public String getTypeCode() { return typeCode; }

	public String getUniqueId() { return uniqueId; }

	/** Whether {@link #getTypeCode()} appears in the owning printer's compatible-heads list. */
	public boolean isCompatible() { return compatible; }

	@Override
	public String toString()
	{
		return "HeadState{eepromState=" + eepromState
				+ ", typeCode='" + typeCode + '\''
				+ ", uniqueId='" + uniqueId + '\''
				+ ", compatible=" + compatible
				+ '}';
	}
}
