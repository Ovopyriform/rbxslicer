package org.rbxslicer.printer.definition;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A regional/market SKU variant of a printer model, e.g. {@code "BK"} → "Robox (UK)". Purely
 * descriptive metadata carried alongside {@link RbxPrinter#getEditions()}; the printer's
 * hardware behaviour does not vary by edition.
 */
public final class RbxPrinterEdition
{
	private final String typeCode;
	private final String name;

	@JsonCreator
	public RbxPrinterEdition(
			@JsonProperty("typeCode") String typeCode,
			@JsonProperty("name") String name)
	{
		this.typeCode = typeCode;
		this.name = name;
	}

	/** Two-letter edition code, e.g. {@code "BK"}, {@code "KS"}. */
	public String getTypeCode() { return typeCode; }

	/** Human-friendly name, e.g. {@code "Robox (UK)"}. */
	public String getName() { return name; }

	@Override
	public String toString()
	{
		return "RbxPrinterEdition{typeCode='" + typeCode + '\'' + ", name='" + name + '\'' + '}';
	}
}
