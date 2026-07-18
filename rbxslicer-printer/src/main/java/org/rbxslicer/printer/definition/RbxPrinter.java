package org.rbxslicer.printer.definition;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object for a single printer hardware definition — the in-memory and on-disk
 * (JSON, {@code .rbxprinter}) representation of a printer model (e.g. "RBX01" / Robox).
 *
 * <p>JSON field names are a stable wire contract for {@link RbxPrinterCodec} and the bundled
 * default set under {@code src/main/resources/printerdefinitions}; renaming a field is a
 * breaking change.
 *
 * <p>Unlike {@code RbxMaterial} / {@code RbxPrintHead} in the sibling libraries, this model has
 * no user-override layer — printer hardware definitions are immutable, bundled-only data.
 */
public final class RbxPrinter
{
	private final String id;
	private final String name;
	private final List<RbxPrinterEdition> editions;
	private final List<String> compatibleHeads;
	private final int printVolumeWidthMm;
	private final int printVolumeDepthMm;
	private final int printVolumeHeightMm;

	@JsonCreator
	public RbxPrinter(
			@JsonProperty("id") String id,
			@JsonProperty("name") String name,
			@JsonProperty("editions") List<RbxPrinterEdition> editions,
			@JsonProperty("compatibleHeads") List<String> compatibleHeads,
			@JsonProperty("printVolumeWidthMm") int printVolumeWidthMm,
			@JsonProperty("printVolumeDepthMm") int printVolumeDepthMm,
			@JsonProperty("printVolumeHeightMm") int printVolumeHeightMm)
	{
		this.id = id;
		this.name = name;
		this.editions = editions;
		this.compatibleHeads = compatibleHeads;
		this.printVolumeWidthMm = printVolumeWidthMm;
		this.printVolumeDepthMm = printVolumeDepthMm;
		this.printVolumeHeightMm = printVolumeHeightMm;
	}

	/** Printer model code, e.g. {@code "RBX01"}. Matches {@code DiscoveredPrinter.getModel()}. */
	public String getId() { return id; }

	/** Human-friendly model name, e.g. {@code "Robox"}. */
	public String getName() { return name; }

	/** Regional/market SKU variants of this model. */
	public List<RbxPrinterEdition> getEditions() { return editions; }

	/** Print head type codes this printer accepts, e.g. {@code "RBX01-SM"}. */
	public List<String> getCompatibleHeads() { return compatibleHeads; }

	public int getPrintVolumeWidthMm() { return printVolumeWidthMm; }
	public int getPrintVolumeDepthMm() { return printVolumeDepthMm; }
	public int getPrintVolumeHeightMm() { return printVolumeHeightMm; }

	@Override
	public String toString()
	{
		return "RbxPrinter{"
				+ "id='" + id + '\''
				+ ", name='" + name + '\''
				+ ", printVolumeMm=" + printVolumeWidthMm + "x" + printVolumeDepthMm + "x" + printVolumeHeightMm
				+ ", editions=" + editions.size()
				+ ", compatibleHeads=" + compatibleHeads.size()
				+ '}';
	}
}
