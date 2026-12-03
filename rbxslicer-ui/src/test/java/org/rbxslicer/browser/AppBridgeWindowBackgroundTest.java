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

	@Test
	void anythingButAHexColour_isRefused() throws Exception
	{
		for (String payload : new String[] {"{}", "{\"colour\":\"red\"}", "{\"colour\":\"#fff\"}"})
			bridge().handleSetWindowBackground(MAPPER.readTree(payload), callback);

		verify(callback, times(3)).failure(eq(400), anyString());
		verify(panel, never()).setWindowBackground(any());
	}
}
