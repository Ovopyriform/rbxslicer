package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialOrigin;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;

/**
 * A reel the library can't slice for (unknown id) or slices wrongly for (bundled id, tuned
 * values) must be captured into the user library — but a reel matching what the library already
 * has, or a user's own file, must never be touched or prompt.
 */
class ReelMaterialSyncTest
{
	private static final String BUNDLED_ID = "RBX-PLA-NT001";

	@TempDir
	Path userDir;

	private MaterialLibraryManager library;
	private ReelMaterialSync sync;

	@BeforeEach
	void setUp()
	{
		library = new MaterialLibraryManager(userDir);
		sync = new ReelMaterialSync(library);
	}

	@Test
	void unknownId_createsUserMaterialFromEeprom()
	{
		ReelEEPROMDataResponse eeprom = eepromFrom(base(), "UNKNOWN-REEL-1", 215);

		var event = sync.reconcile("printer-1", 1, eeprom);

		assertThat(event).isPresent();
		assertThat(event.get().kind()).isEqualTo(ReelMaterialEvent.Kind.CREATED);
		assertThat(event.get().reelNumber()).isEqualTo(1);
		assertThat(library.classify("UNKNOWN-REEL-1")).isEqualTo(MaterialOrigin.USER);
		assertThat(library.findById("UNKNOWN-REEL-1").get().getNozzleTemperatureC()).isEqualTo(215);
	}

	@Test
	void bundledIdWithChangedValues_createsOverrideKeepingBaseOnlyFields()
	{
		RbxMaterial base = base();
		ReelEEPROMDataResponse eeprom = eepromFrom(base, BUNDLED_ID, base.getNozzleTemperatureC() + 10);

		var event = sync.reconcile("printer-1", 0, eeprom);

		assertThat(event).isPresent();
		assertThat(event.get().kind()).isEqualTo(ReelMaterialEvent.Kind.OVERRIDDEN);
		assertThat(library.classify(BUNDLED_ID)).isEqualTo(MaterialOrigin.OVERRIDDEN);
		RbxMaterial saved = library.findById(BUNDLED_ID).get();
		assertThat(saved.getNozzleTemperatureC()).isEqualTo(base.getNozzleTemperatureC() + 10);
		assertThat(saved.getName()).isEqualTo(base.getName());
		assertThat(saved.getBrand()).isEqualTo(base.getBrand());
	}

	@Test
	void bundledIdMatchingValues_savesNothing()
	{
		RbxMaterial base = base();

		var event = sync.reconcile("printer-1", 0, eepromFrom(base, BUNDLED_ID, base.getNozzleTemperatureC()));

		assertThat(event).isEmpty();
		assertThat(library.classify(BUNDLED_ID)).isEqualTo(MaterialOrigin.DEFAULT);
	}

	@Test
	void differentName_aloneIsNotAnOverride()
	{
		RbxMaterial base = base();
		ReelEEPROMDataResponse eeprom = eepromFrom(base, BUNDLED_ID, base.getNozzleTemperatureC());
		eeprom.setFriendlyName("Truncated Nam");

		assertThat(sync.reconcile("printer-1", 0, eeprom)).isEmpty();
	}

	@Test
	void floatNoiseWithinFixedDecimalPrecision_isNotAnOverride()
	{
		RbxMaterial base = base();
		ReelEEPROMDataResponse eeprom = eepromFrom(base, BUNDLED_ID, base.getNozzleTemperatureC());
		eeprom.setFilamentMultiplier(base.getFilamentMultiplier() + 0.0001f);

		assertThat(sync.reconcile("printer-1", 0, eeprom)).isEmpty();
	}

	@Test
	void existingOverride_isLeftAlone() throws Exception
	{
		RbxMaterial base = base();
		RbxMaterial mine = new RbxMaterial(BUNDLED_ID, base.getName(), base.getMaterial(), base.getBrand(),
				base.getCategory(), base.getDiameterMm(), base.getFilamentMultiplier(),
				base.getFeedRateMultiplier(), base.getAmbientTemperatureC(), base.getFirstLayerBedTemperatureC(),
				base.getBedTemperatureC(), base.getFirstLayerNozzleTemperatureC(), 199,
				base.getDisplayColourHex(), base.getCostGbpPerKg(), base.getDefaultLengthM(), base.isFilled());
		library.saveUserMaterial(mine);

		var event = sync.reconcile("printer-1", 0, eepromFrom(base, BUNDLED_ID, 230));

		assertThat(event).isEmpty();
		assertThat(library.findById(BUNDLED_ID).get().getNozzleTemperatureC()).isEqualTo(199);
	}

	@Test
	void coolingEditOnAMaterial_survivesAReelRead() throws Exception
	{
		// the reel EEPROM has no fan field, so reading it must never reset a user's cooling choice
		RbxMaterial base = base();
		library.saveUserMaterial(base.withCooling(null, null, 35, null, null));

		var event = sync.reconcile("printer-1", 0, eepromFrom(base, BUNDLED_ID, base.getNozzleTemperatureC() + 10));

		assertThat(event).isEmpty();
		assertThat(library.findById(BUNDLED_ID).get().getCooling().fanSpeedMaxPct()).isEqualTo(35);
	}

	@Test
	void secondReadOfSameReel_isNoOp()
	{
		ReelEEPROMDataResponse eeprom = eepromFrom(base(), "UNKNOWN-REEL-1", 215);

		assertThat(sync.reconcile("printer-1", 0, eeprom)).isPresent();
		assertThat(sync.reconcile("printer-1", 0, eeprom)).isEmpty();
	}

	@Test
	void blankFilamentId_isIgnored()
	{
		assertThat(sync.reconcile("printer-1", 0, eepromFrom(base(), "  ", 200))).isEmpty();
	}

	@Test
	void noLibrary_isDisabled()
	{
		var disabled = new ReelMaterialSync(null);

		assertThat(disabled.reconcile("printer-1", 0, eepromFrom(base(), "UNKNOWN-REEL-1", 200))).isEmpty();
	}

	private RbxMaterial base()
	{
		return library.findById(BUNDLED_ID).orElseThrow();
	}

	/** An EEPROM carrying {@code base}'s values under {@code id}, with the nozzle temperature replaced. */
	private static ReelEEPROMDataResponse eepromFrom(RbxMaterial base, String id, int nozzleTemperature)
	{
		ReelEEPROMDataResponse eeprom = new ReelEEPROM0DataResponse();
		MaterialType type = base.getMaterial();
		eeprom.updateContents(id, base.getFirstLayerNozzleTemperatureC(), nozzleTemperature,
				base.getFirstLayerBedTemperatureC(), base.getBedTemperatureC(), base.getAmbientTemperatureC(),
				base.getDiameterMm(), base.getFilamentMultiplier(), base.getFeedRateMultiplier(), 100f, type,
				base.getDisplayColourHex(), base.getName());
		return eeprom;
	}
}
