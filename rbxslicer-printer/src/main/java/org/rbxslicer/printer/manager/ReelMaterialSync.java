package org.rbxslicer.printer.manager;

import java.io.IOException;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialOrigin;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;

/**
 * Reconciles a freshly read reel EEPROM against the {@link MaterialLibraryManager}, so a reel the
 * library doesn't know (or knows only in its bundled form) can still be sliced for.
 *
 * <ul>
 * <li>Unknown filament id → a new {@code USER} material under the reel's own id.</li>
 * <li>Bundled {@code DEFAULT} id whose EEPROM values differ → an override under the same id.</li>
 * <li>An id already backed by a user file ({@code OVERRIDDEN}/{@code USER}) → left alone: the
 *     user's own file wins over whatever a reel says.</li>
 * </ul>
 *
 * <p>Compares every material field the EEPROM carries — except remaining length (belongs to the
 * reel, not the material) and name (see {@code matches}). An override keeps the base's name. Fields the EEPROM doesn't carry (brand, category, cost,
 * default length, filled, cooling overrides) come from the bundled base for an override, and are
 * left blank/zero/inherited for a new material.
 *
 * <p>Not thread-safe — {@link MaterialLibraryManager} is single-writer, so call from the one
 * event-dispatch thread.
 */
final class ReelMaterialSync
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** EEPROM floats are fixed-decimal text, so anything finer than this is round-trip noise. */
	private static final float FLOAT_TOLERANCE = 0.0005f;

	private final MaterialLibraryManager materials;

	/** @param materials the library to reconcile against; {@code null} disables syncing */
	ReelMaterialSync(MaterialLibraryManager materials)
	{
		this.materials = materials;
	}

	/**
	 * @return the event describing what was saved, or empty if nothing needed saving (or saving failed)
	 */
	Optional<ReelMaterialEvent> reconcile(String printerIdentity, int reelNumber, ReelEEPROMDataResponse eeprom)
	{
		if (materials == null || eeprom == null)
			return Optional.empty();

		String id = eeprom.getFilamentID();
		if (id == null || id.isBlank())
			return Optional.empty();

		MaterialOrigin origin = materials.classify(id);
		if (origin == MaterialOrigin.OVERRIDDEN || origin == MaterialOrigin.USER)
			return Optional.empty();

		try
		{
			if (origin == null)
			{
				RbxMaterial created = fromEeprom(id, eeprom.getFriendlyName(), eeprom, "", "", 0f, 0, false);
				materials.saveUserMaterial(created);
				LOGGER.info("Reel {} on {} carries unknown material {} - created user material",
						reelNumber, printerIdentity, id);
				return Optional.of(new ReelMaterialEvent(printerIdentity, reelNumber,
						ReelMaterialEvent.Kind.CREATED, id, created.getName()));
			}

			RbxMaterial base = materials.findById(id).orElseThrow();
			// the EEPROM has no fan field, so the base's own cooling overrides must survive the resync
			RbxMaterial overridden = fromEeprom(id, base.getName(), eeprom, base.getBrand(), base.getCategory(),
					base.getCostGbpPerKg(), base.getDefaultLengthM(), base.isFilled())
					.withCooling(base.getFanEnabledOverride(), base.getFanSpeedMinPctOverride(),
							base.getFanSpeedMaxPctOverride(), base.getBridgeFanSpeedPctOverride(),
							base.getFanFullLayerOverride());
			if (matches(base, overridden))
				return Optional.empty();

			materials.saveUserMaterial(overridden);
			LOGGER.info("Reel {} on {} carries modified values for {} - created override",
					reelNumber, printerIdentity, id);
			return Optional.of(new ReelMaterialEvent(printerIdentity, reelNumber,
					ReelMaterialEvent.Kind.OVERRIDDEN, id, overridden.getName()));
		}
		catch (IOException | IllegalArgumentException ex)
		{
			LOGGER.warn("Could not save material {} from reel {} on {}: {}", id, reelNumber, printerIdentity,
					ex.getMessage());
			return Optional.empty();
		}
	}

	private static RbxMaterial fromEeprom(String id, String name, ReelEEPROMDataResponse eeprom, String brand, String category,
			float costGbpPerKg, int defaultLengthM, boolean filled)
	{
		return new RbxMaterial(id, name, eeprom.getMaterialType(), brand, category,
				eeprom.getFilamentDiameter(), eeprom.getFilamentMultiplier(), eeprom.getFeedRateMultiplier(),
				eeprom.getAmbientTemperature(), eeprom.getFirstLayerBedTemperature(), eeprom.getBedTemperature(),
				eeprom.getFirstLayerNozzleTemperature(), eeprom.getNozzleTemperature(),
				eeprom.getDisplayColourHex(), costGbpPerKg, defaultLengthM, filled);
	}

	/**
	 * Compares the material fields the EEPROM carries, except the name: it is display-only and
	 * the EEPROM's encoded, length-limited copy can differ from the bundled name on a stock reel,
	 * which would otherwise create a spurious override for every one.
	 */
	private static boolean matches(RbxMaterial a, RbxMaterial b)
	{
		return a.getMaterial() == b.getMaterial()
				&& equalsNullSafe(a.getDisplayColourHex(), b.getDisplayColourHex())
				&& close(a.getDiameterMm(), b.getDiameterMm())
				&& close(a.getFilamentMultiplier(), b.getFilamentMultiplier())
				&& close(a.getFeedRateMultiplier(), b.getFeedRateMultiplier())
				&& a.getAmbientTemperatureC() == b.getAmbientTemperatureC()
				&& a.getFirstLayerBedTemperatureC() == b.getFirstLayerBedTemperatureC()
				&& a.getBedTemperatureC() == b.getBedTemperatureC()
				&& a.getFirstLayerNozzleTemperatureC() == b.getFirstLayerNozzleTemperatureC()
				&& a.getNozzleTemperatureC() == b.getNozzleTemperatureC();
	}

	private static boolean close(float a, float b)
	{
		return Math.abs(a - b) <= FLOAT_TOLERANCE;
	}

	private static boolean equalsNullSafe(String a, String b)
	{
		return (a == null ? "" : a).equalsIgnoreCase(b == null ? "" : b);
	}
}
