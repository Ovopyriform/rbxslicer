package org.rbxslicer.browser;

import java.awt.Color;
import java.util.prefs.Preferences;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.settings.SettingsStore;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;

/** The native window follows the page's chrome colour, now and at the next launch. */
class AppBridgeWindowBackgroundTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final Preferences node = Preferences.userRoot().node("/org/rbxslicer/test/windowBackground");
	private final SettingsStore settings = new SettingsStore(node);
	private final BrowserPanel panel = mock(BrowserPanel.class);
	private final CefQueryCallback callback = mock(CefQueryCallback.class);

	@AfterEach
	void removeNode() throws Exception
	{
		node.removeNode();
	}

	private AppBridge bridge()
	{
		return new AppBridge(null, panel, null, null, null, null, null, null, null, null, null, null, null, null, settings);
	}

	@Test
	void aReportedColour_isShownAndRemembered() throws Exception
	{
		bridge().handleSetWindowBackground(MAPPER.readTree("{\"colour\":\"#353532\"}"), callback);

		verify(panel).setWindowBackground(new Color(0x353532));
		verify(callback).success("{}");
		assertThat(new SettingsStore(node).getWindowBackground()).isEqualTo("#353532");
	}

	private static final String DARK_PALETTE = "{\"surface3\":\"#353532\",\"surface4\":\"#44443F\","
		+ "\"text\":\"#F0EEE8\",\"text2\":\"#B4B2A9\",\"brand\":\"#E66A40\",\"surface2\":\"#2C2C29\","
		+ "\"border\":\"#3C3C39\",\"text3\":\"#88857D\",\"font\":\"Segoe UI\"}";

	private static final ChromePalette DARK = new ChromePalette(new Color(0x353532), new Color(0x44443F),
		new Color(0xF0EEE8), new Color(0xB4B2A9), new Color(0xE66A40), new Color(0x2C2C29),
		new Color(0x3C3C39), new Color(0x88857D), "Segoe UI");

	@Test
	void aCompletePalette_coloursTheShellsChrome_andIsRemembered() throws Exception
	{
		bridge().handleSetWindowBackground(
			MAPPER.readTree("{\"colour\":\"#353532\",\"palette\":" + DARK_PALETTE + "}"), callback);

		verify(panel).applyChromePalette(DARK);
		assertThat(ChromePalette.fromJson(new SettingsStore(node).getChromePalette())).isEqualTo(DARK);
	}

	@Test
	void aPaletteLackingTheMenuTokens_isIgnored() throws Exception
	{
		bridge().handleSetWindowBackground(MAPPER.readTree("{\"colour\":\"#353532\",\"palette\":{"
			+ "\"surface3\":\"#353532\",\"surface4\":\"#44443F\",\"text\":\"#F0EEE8\","
			+ "\"text2\":\"#B4B2A9\",\"brand\":\"#E66A40\"}}"), callback);

		verify(panel, never()).applyChromePalette(any());
		assertThat(new SettingsStore(node).getChromePalette()).isNull();
	}

	@Test
	void anIncompletePalette_stillSetsTheBackground_andLeavesTheChromeAlone() throws Exception
	{
		bridge().handleSetWindowBackground(
			MAPPER.readTree("{\"colour\":\"#353532\",\"palette\":{\"surface3\":\"#353532\"}}"), callback);

		verify(panel).setWindowBackground(new Color(0x353532));
		verify(panel, never()).applyChromePalette(any());
		verify(callback).success("{}");
	}

	@Test
	void anythingButAHexColour_isRefused() throws Exception
	{
		for (String payload : new String[] {"{}", "{\"colour\":\"red\"}", "{\"colour\":\"#fff\"}"})
			bridge().handleSetWindowBackground(MAPPER.readTree(payload), callback);

		verify(callback, times(3)).failure(eq(400), anyString());
		verify(panel, never()).setWindowBackground(any());
	}
}
