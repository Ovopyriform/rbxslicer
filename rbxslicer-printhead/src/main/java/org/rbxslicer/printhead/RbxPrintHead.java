package org.rbxslicer.printhead;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object for a single print head definition — the in-memory and on-disk (JSON,
 * {@code .rbxprinthead}) representation.
 *
 * <p>JSON field names are a stable wire contract for {@link RbxPrintHeadCodec} and the bundled
 * default set under {@code src/main/resources/printheads}; renaming a field is a breaking change.
 *
 * <p>{@code mutable} is deliberately not a field here: whether a print head is user-editable is
 * derived from its load source (bundled classpath resource vs. user directory file) by
 * {@link PrintHeadLibraryManager}, not from any convention in {@link #getId()}.
 */
public final class RbxPrintHead
{
	private final String id;
	private final String name;
	private final String description;
	private final HeadType type;
	private final ValveType valves;
	private final boolean hardened;
	private final float zReductionMm;
	private final List<NozzleHeater> nozzleHeaters;
	private final List<Nozzle> nozzles;

	@JsonCreator
	public RbxPrintHead(
			@JsonProperty("id") String id,
			@JsonProperty("name") String name,
			@JsonProperty("description") String description,
			@JsonProperty("type") HeadType type,
			@JsonProperty("valves") ValveType valves,
			@JsonProperty("hardened") boolean hardened,
			@JsonProperty("zReductionMm") float zReductionMm,
			@JsonProperty("nozzleHeaters") List<NozzleHeater> nozzleHeaters,
			@JsonProperty("nozzles") List<Nozzle> nozzles)
	{
		this.id = id;
		this.name = name;
		this.description = description;
		this.type = type;
		this.valves = valves;
		this.hardened = hardened;
		this.zReductionMm = zReductionMm;
		this.nozzleHeaters = nozzleHeaters == null ? List.of() : List.copyOf(nozzleHeaters);
		this.nozzles = nozzles == null ? List.of() : List.copyOf(nozzles);
	}

	/** Unique head type code, e.g. {@code "RBX01-SM"} or a {@code "U..."} user ID. */
	public String getId() { return id; }

	/** Human-friendly name, e.g. {@code "Single Material 0.3mm 0.8mm"}. */
	public String getName() { return name; }

	/** One-paragraph description shown in the print head library, or {@code null} if none. */
	public String getDescription() { return description; }

	public HeadType getType() { return type; }
	public ValveType getValves() { return valves; }

	/** Whether the nozzles are hardened steel, i.e. safe for abrasive (carbon/glass-filled) filaments. */
	public boolean isHardened() { return hardened; }

	/**
	 * Explicit {@code @JsonProperty} because Jackson's legacy getter-name mangling collapses a
	 * leading two-capital run ({@code "ZReductionMm"} -> {@code "zreductionmm"}), which would
	 * otherwise diverge from the {@code "zReductionMm"} name declared on the constructor param.
	 */
	@JsonProperty("zReductionMm")
	public float getZReductionMm() { return zReductionMm; }
	public List<NozzleHeater> getNozzleHeaters() { return nozzleHeaters; }
	public List<Nozzle> getNozzles() { return nozzles; }

	/**
	 * Index into {@link #getNozzles()} of the nozzle fed by the given extruder letter (e.g.
	 * {@code "D"}, {@code "E"}), or empty if this head has no such nozzle.
	 */
	@JsonIgnore
	public Optional<Integer> getNozzleIndexForExtruder(String extruderLetter)
	{
		if (extruderLetter == null)
			return Optional.empty();

		for (int i = 0; i < nozzles.size(); i++)
			if (extruderLetter.equalsIgnoreCase(nozzles.get(i).getAssociatedExtruder()))
				return Optional.of(i);

		return Optional.empty();
	}

	/** A copy of this print head with a new id and name, all other fields unchanged. */
	public RbxPrintHead copy(String newId, String newName)
	{
		return new RbxPrintHead(newId, newName, description, type, valves, hardened, zReductionMm, nozzleHeaters, nozzles);
	}

	@Override
	public String toString()
	{
		return "RbxPrintHead{"
				+ "id='" + id + '\''
				+ ", name='" + name + '\''
				+ ", type=" + type
				+ ", valves=" + valves
				+ ", hardened=" + hardened
				+ ", zReductionMm=" + zReductionMm
				+ ", nozzles=" + nozzles.size()
				+ '}';
	}
}
