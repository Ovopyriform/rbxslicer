package org.rbxslicer.workflow.settings;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;

/**
 * Sends a whole spiralised print through one chosen nozzle of a single-material head.
 *
 * <p>The single-material heads carry two nozzle sizes (fine and coarse) on one extruder, modelled
 * as two Cura extruders. A spiralised print is one continuous wall, so it makes sense to print
 * all of it — bottom, wall, skirt — with one nozzle; the Prepare view's "Wall nozzle" choice is
 * that nozzle, stored as the profile's {@code wall_extruder_nr}. Nothing else follows that setting
 * by itself, and two stages each read their own copy of the routing:
 *
 * <ul>
 *   <li>CuraEngine reads every per-feature {@code *_extruder_nr} (and each mesh's
 *       {@code extruder_nr});</li>
 *   <li>{@code rbxslicer-postprocessor} picks the tool from the profile's fill / perimeter /
 *       support nozzles and {@code firstLayerNozzle} — a single-material head's tool changes from
 *       Cura are not read at all.</li>
 * </ul>
 *
 * <p>So the choice has to land in both. Outside this case — another head type, a head with one
 * nozzle, or a print that isn't spiralised — nothing is rerouted and the profile's own
 * per-feature assignment stands.
 */
public final class WholePrintNozzle
{
	private WholePrintNozzle()
	{
	}

	/**
	 * @return the nozzle index the whole print uses, or empty when this print isn't routed to one
	 *         (see the class comment)
	 */
	public static OptionalInt of(RbxPrintProfile profile, RbxPrintHead head)
	{
		if (head.getType() != HeadType.SINGLE_MATERIAL_HEAD || head.getNozzles().size() < 2)
			return OptionalInt.empty();
		if (!Boolean.TRUE.equals(profile.getSettings().get("magic_spiralize")))
			return OptionalInt.empty();
		if (!(profile.getSettings().get("wall_extruder_nr") instanceof Number wall))
			return OptionalInt.empty();

		int nozzle = wall.intValue();
		return nozzle >= 0 && nozzle < head.getNozzles().size() ? OptionalInt.of(nozzle) : OptionalInt.empty();
	}

	/**
	 * @return {@code profile} with every extruder-typed setting it carries, and
	 *         {@code roboxSettings.firstLayerNozzle}, pointing at {@link #of}'s nozzle; {@code profile}
	 *         itself when there is no such nozzle
	 */
	public static RbxPrintProfile route(RbxPrintProfile profile, RbxPrintHead head)
	{
		OptionalInt nozzle = of(profile, head);
		if (nozzle.isEmpty())
			return profile;

		Map<String, Object> settings = new LinkedHashMap<>(profile.getSettings());
		for (Map.Entry<String, Object> entry : settings.entrySet())
			if (isExtruderSetting(entry.getKey()))
				entry.setValue(nozzle.getAsInt());

		Map<String, Object> robox = new LinkedHashMap<>(profile.getRoboxSettings());
		robox.put("firstLayerNozzle", nozzle.getAsInt());

		return new RbxPrintProfile(profile.getId(), profile.getName(), profile.getHeadType(), settings,
				profile.getExtruderSettings(), robox);
	}

	private static boolean isExtruderSetting(String id)
	{
		return CuraSettingSchema.get(id).map(CuraSettingDefinition::type)
				.filter(type -> "extruder".equals(type) || "optional_extruder".equals(type)).isPresent();
	}
}
