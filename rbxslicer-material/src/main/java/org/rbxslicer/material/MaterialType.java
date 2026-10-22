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
	ABS("ABS", 1.05, new MaterialCooling(true, 15, 40, 60, 3)),
	/** Acrylonitrile Styrene Acrylate */
	ASA("ASA", 1.11, new MaterialCooling(true, 15, 40, 60, 3)),
	/** Methyl Methacrylate Acrylonitrile Butadiene Styrene */
	MBS("mABS", 1.08, new MaterialCooling(true, 15, 40, 60, 3)),
	/** Polylactic Acid */
	PLA("PLA", 1.24, new MaterialCooling(true, 100, 100, 100, 2)),
	/** Polyamide 12 */
	P12("PA12", 1.01, new MaterialCooling(true, 0, 30, 50, 3)),
	/** Polyamide 6 */
	PA6("PA6", 1.01, new MaterialCooling(true, 0, 30, 50, 3)),
	/** Polyamide 6/66 Copolymer */
	N66("PA6/66", 1.12, new MaterialCooling(true, 0, 30, 50, 3)),
	/** High-Impact Polystyrene */
	HIP("HIPS", 1.04, new MaterialCooling(true, 15, 40, 60, 3)),
	/** Special */
	SPC("Special", 1.0, new MaterialCooling(true, 60, 100, 100, 0)),
	/** Co-Polyester */
	CPE("CO-PET", 1.23, new MaterialCooling(true, 30, 60, 100, 3)),
	/** Butenediol Vinyl Alcohol */
	BVA("BVOH", 1.14, new MaterialCooling(true, 50, 100, 100, 3)),
	/** Thermoplastic Polyurethane */
	TPU("TPU", 1.24, new MaterialCooling(true, 40, 80, 100, 3)),
	/** Polycarbonate */
	PCP("PC", 1.20, new MaterialCooling(true, 0, 30, 50, 3)),
	/** Polycarbonate/ABS Alloy */
	PCB("PC-ABS", 1.15, new MaterialCooling(true, 0, 30, 50, 3)),
	/** Polyvinyl Butyral */
	PVB("PVB", 1.16, new MaterialCooling(true, 60, 100, 100, 2)),
	/** Polycaprolactone */
	PCL("PCL", 1.20, new MaterialCooling(true, 100, 100, 100, 2)),
	/** Polyethylene Terephthalate (glycol-modified) */
	PTG("PETG", 1.27, new MaterialCooling(true, 30, 60, 100, 3)),
	/** Polyvinyl Alcohol */
	PVA("PVOH", 1.19, new MaterialCooling(true, 50, 100, 100, 3)),
	/** Polylactic Acid/Polyhydroxyalkanoate Alloy */
	PHA("PLA/PHA", 1.31, new MaterialCooling(true, 100, 100, 100, 2)),
	/** Polypropylene */
	PPR("PP", 0.90, new MaterialCooling(true, 10, 30, 50, 3)),
	/** Polyether Ether Ketone */
	PEK("PEEK", 1.30, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polyether Ketone Ketone */
	PKK("PEKK", 1.27, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polyphenylsulfone */
	PSF("PPSU", 1.29, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polyphenylene Sulfide */
	PPS("PPS", 1.34, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polysulfone */
	PSU("PSU", 1.24, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polyetherimide */
	PEI("PEI", 1.30, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Polyvinylidene Fluoride */
	PVD("PVDF", 1.78, new MaterialCooling(false, 0, 0, 0, 3)),
	/** Thermoplastic Co-Polyester */
	TPC("TPC", 1.13, new MaterialCooling(true, 30, 60, 100, 3));

	private static final Logger LOGGER = LogManager.getLogger();

	private final String friendlyName;

	/** Approximate material density in g/cm^3. */
	private final double density;

	/** Default part-cooling fan settings for this family; see {@link MaterialCooling}. */
	private final MaterialCooling defaultCooling;

	MaterialType(String friendlyName, double density, MaterialCooling defaultCooling)
	{
		this.friendlyName = friendlyName;
		this.density = density;
		this.defaultCooling = defaultCooling;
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
	 * The part-cooling fan settings a material of this family uses unless it overrides them. The
	 * values are slicer-side only — a reel's EEPROM has no fan field.
	 */
	public MaterialCooling getDefaultCooling()
	{
		return defaultCooling;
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
