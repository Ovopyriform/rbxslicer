package org.rbxslicer.printer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.tx.SetAmbientLEDColour;
import org.rbxslicer.printer.protocol.packet.tx.SetReelLEDColour;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Pins the one colour spelling rbxslicer uses — bare uppercase {@code RRGGBB} — so a stray
 * {@code #}/{@code 0x} from a foreign source can neither reach the bridge nor go out on the wire.
 */
class ColourHexTest
{
	@Test
	void normalise_everyForeignSpelling_becomesBareUpperRgb()
	{
		assertThat(ColourHex.normalise("ff8800")).isEqualTo("FF8800");
		assertThat(ColourHex.normalise("#ff8800")).isEqualTo("FF8800");
		assertThat(ColourHex.normalise("0x0000ffff")).isEqualTo("0000FF"); // JavaFX Color#toString: RRGGBBAA
		assertThat(ColourHex.normalise("  #FF8800 ")).isEqualTo("FF8800");
	}

	@Test
	void normalise_notAColour_isEmptyNotGarbage()
	{
		assertThat(ColourHex.normalise(null)).isEmpty();
		assertThat(ColourHex.normalise("")).isEmpty();
		assertThat(ColourHex.normalise("#FFF")).isEmpty();
		assertThat(ColourHex.normalise("GG0000")).isEmpty();
	}

	@Test
	void requireBare_rejectsAnythingThatWouldCorruptAPacket()
	{
		assertThat(ColourHex.requireBare("ff8000")).isEqualTo("FF8000");
		assertThatThrownBy(() -> ColourHex.requireBare("#FF8000")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ColourHex.requireBare("FF80")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ColourHex.requireBare(null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void ledPackets_refuseAHashPrefixedColour()
	{
		assertThatThrownBy(() -> new SetAmbientLEDColour().setLEDColour("#FF8000"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SetReelLEDColour().setLEDColour("#FF8000"))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void discoveredPrinter_normalisesWhateverColourItIsGiven()
	{
		DiscoveredPrinter p = new DiscoveredPrinter("NETWORK", "", "1.2.3.4", "", "", "", "", "", "0xff8800ff", "id", "");
		assertThat(p.getColourHex()).isEqualTo("FF8800");
	}

	@Test
	void reelEeprom_networkJsonWithCssColour_isHeldBare() throws Exception
	{
		ReelEEPROM0DataResponse reel = new ObjectMapper().readValue(
				"{\"displayColourString\":\"#639922\"}", ReelEEPROM0DataResponse.class);
		assertThat(reel.getDisplayColourHex()).isEqualTo("639922");
	}
}
