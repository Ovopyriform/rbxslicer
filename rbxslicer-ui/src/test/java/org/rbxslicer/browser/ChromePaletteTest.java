package org.rbxslicer.browser;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChromePaletteTest
{
	private static ChromePalette withFont(String stack)
	{
		return new ChromePalette(Color.WHITE, Color.WHITE, Color.BLACK, Color.BLACK, Color.RED, Color.WHITE,
			Color.GRAY, Color.GRAY, stack);
	}

	@Test
	void aPalette_survivesBeingStoredAndRead()
	{
		ChromePalette palette = new ChromePalette(new Color(0x353532), new Color(0x44443F), new Color(0xF0EEE8),
			new Color(0xB4B2A9), new Color(0xE66A40), new Color(0x2C2C29), new Color(0x3C3C39),
			new Color(0x88857D), "\"Segoe UI\", sans-serif");

		assertThat(ChromePalette.fromJson(palette.toJson())).isEqualTo(palette);
	}

	@Test
	void somethingThatIsNotAPalette_readsAsNone()
	{
		assertThat(ChromePalette.fromJson(null)).isNull();
		assertThat(ChromePalette.fromJson("not json")).isNull();
		assertThat(ChromePalette.fromJson("{\"surface3\":\"#353532\"}")).isNull();
		assertThat(ChromePalette.fromJson(ChromePalette.guess(Color.WHITE).toJson()
			.replace("\"#", "\"red#"))).isNull();
	}

	@Test
	void theFontStackIsOptional()
	{
		String json = ChromePalette.guess(new Color(0x353532)).toJson().replace(",\"font\":\"\"", "");

		assertThat(ChromePalette.fromJson(json).fontStack()).isEmpty();
	}

	@Test
	void theFont_skipsCssKeywordsAndFamiliesThatAreNotInstalled_thenFallsBackToTheDialogFont()
	{
		Font font = withFont("-apple-system, BlinkMacSystemFont, \"No Such Family\", system-ui, sans-serif")
			.font(12);

		assertThat(font.getFamily()).isEqualTo(Font.DIALOG);
		assertThat(font.getSize2D()).isEqualTo(12f);
	}

	@Test
	void theFont_isTheFirstInstalledFamilyOfTheStack()
	{
		String installed = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()[0];

		assertThat(withFont("\"No Such Family\", \"" + installed + "\", Dialog").font(13).getFamily())
			.isEqualTo(installed);
	}

	@Test
	void darkIsJudgedByTheBackground()
	{
		assertThat(ChromePalette.guess(new Color(0x353532)).dark()).isTrue();
		assertThat(ChromePalette.guess(new Color(0xECEAE2)).dark()).isFalse();
	}
}
