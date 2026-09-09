package org.rbxslicer.material;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Filament material family. Each constant carries a short wire code (matching the legacy
 * {@code material} key in {@code .roboxfilament} files, e.g. {@code "PLA"}, {@code "PTG"}),
 * a human-friendly name, and an approximate density in g/cm^3 used for weight/cost estimates.
 *
 * <p><b>Constant declaration order is a wire contract.</b> {@code rbxslicer-printer}'s
 * {@code ReelEEPROMDataResponse} decodes a reel's material by ordinal index
 * ({@code MaterialType.values()[intMaterialType]}). New materials must only ever be appended;
 * never reorder or remove existing constants.
 */
public enum MaterialType
{
	/** Acrylonitrile Butadiene Styrene */
	ABS("ABS", 1.05),
	/** Acrylonitrile Styrene Acrylate */
	ASA("ASA", 1.11),
	/** Methyl Methacrylate Acrylonitrile Butadiene Styrene */
	MBS("mABS", 1.08),
	/** Polylactic Acid */
	PLA("PLA", 1.24),
	/** Polyamide 12 */
	P12("PA12", 1.01),
	/** Polyamide 6 */
	PA6("PA6", 1.01),
	/** Polyamide 6/66 Copolymer */
	N66("PA6/66", 1.12),
	/** High-Impact Polystyrene */
	HIP("HIPS", 1.04),
	/** Special */
	SPC("Special", 1.0),
	/** Co-Polyester */
	CPE("CO-PET", 1.23),
	/** Butenediol Vinyl Alcohol */
	BVA("BVOH", 1.14),
	/** Thermoplastic Polyurethane */
	TPU("TPU", 1.24),
	/** Polycarbonate */
	PCP("PC", 1.20),
	/** Polycarbonate/ABS Alloy */
	PCB("PC-ABS", 1.15),
	/** Polyvinyl Butyral */
	PVB("PVB", 1.16),
	/** Polycaprolactone */
	PCL("PCL", 1.20),
	/** Polyethylene Terephthalate (glycol-modified) */
	PTG("PETG", 1.27),
	/** Polyvinyl Alcohol */
	PVA("PVOH", 1.19),
	/** Polylactic Acid/Polyhydroxyalkanoate Alloy */
	PHA("PLA/PHA", 1.31),
	/** Polypropylene */
	PPR("PP", 0.90),
	/** Polyether Ether Ketone */
	PEK("PEEK", 1.30),
	/** Polyether Ketone Ketone */
	PKK("PEKK", 1.27),
	/** Polyphenylsulfone */
	PSF("PPSU", 1.29),
	/** Polyphenylene Sulfide */
	PPS("PPS", 1.34),
	/** Polysulfone */
	PSU("PSU", 1.24),
	/** Polyetherimide */
	PEI("PEI", 1.30),
	/** Polyvinylidene Fluoride */
	PVD("PVDF", 1.78),
	/** Thermoplastic Co-Polyester */
	TPC("TPC", 1.13);

	private static final Logger LOGGER = LogManager.getLogger();

	private final String friendlyName;

	/** Approximate material density in g/cm^3. */
	private final double density;

	MaterialType(String friendlyName, double density)
	{
		this.friendlyName = friendlyName;
		this.density = density;
	}

	public String getFriendlyName()
	{
		return friendlyName;
	}

	public double getDensity()
	{
		return density;
	}

	/**
	 * Resolve a material wire code (e.g. {@code "PTG"}) to its {@link MaterialType}, matching
	 * legacy {@code FilamentContainer} behaviour: an unrecognized or blank code falls back to
	 * {@link #SPC} rather than throwing.
	 *
	 * @param code the wire code to resolve
	 * @return the matching {@link MaterialType}, or {@link #SPC} if {@code code} is unrecognized
	 */
	public static MaterialType fromCode(String code)
	{
		if (code == null)
			return SPC;

		try
		{
			return MaterialType.valueOf(code.trim());
		}
		catch (IllegalArgumentException e)
		{
			LOGGER.warn("Unrecognized material code '{}', falling back to SPC", code);
			return SPC;
		}
	}

	@Override
	public String toString()
	{
		return friendlyName;
	}
}
