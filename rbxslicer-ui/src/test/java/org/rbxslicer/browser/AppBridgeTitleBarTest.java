package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@code CMD_SET_TITLE_BAR_HOTSPOTS}: the page reports where its clickable parts in the custom title
 * bar strip are, because the native title bar takes every press there and the page never hears it.
 */
class AppBridgeTitleBarTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final CefQueryCallback callback = mock(CefQueryCallback.class);
	private final BrowserPanel panel = mock(BrowserPanel.class);

	private AppBridge bridge()
	{
		return new AppBridge(null, panel, null, null, null, null, null, null, null, null, null, null, null, null, null);
	}

	@Test
	void reportedHotspots_reachTheBrowserPanel() throws Exception
	{
		bridge().handleSetTitleBarHotspots(MAPPER.readTree(
			"{\"hotspots\":[{\"id\":\"notifications\",\"x\":900,\"y\":5,\"width\":28,\"height\":28}]}"), callback);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<TitleBarHotspots.Hotspot>> sent = ArgumentCaptor.forClass(List.class);
		verify(panel).setTitleBarHotspots(sent.capture());
		assertThat(sent.getValue()).containsExactly(new TitleBarHotspots.Hotspot("notifications", 900, 5, 28, 28));
		verify(callback).success("{}");
	}

	@Test
	void anEmptyArray_clearsTheHotspots() throws Exception
	{
		bridge().handleSetTitleBarHotspots(MAPPER.readTree("{\"hotspots\":[]}"), callback);

		verify(panel).setTitleBarHotspots(List.of());
		verify(callback).success("{}");
	}

	@Test
	void aMalformedPayload_isRefusedAndChangesNothing() throws Exception
	{
		for (String payload : new String[] {
			"{}",
			"{\"hotspots\":\"no\"}",
			"{\"hotspots\":[{\"x\":1,\"y\":1,\"width\":1,\"height\":1}]}",
			"{\"hotspots\":[{\"id\":\"a\",\"x\":\"1\",\"y\":1,\"width\":1,\"height\":1}]}",
			"{\"hotspots\":[{\"id\":\"a\",\"x\":1,\"y\":1,\"width\":1}]}" })
			bridge().handleSetTitleBarHotspots(MAPPER.readTree(payload), callback);

		verify(callback, times(5)).failure(eq(400), anyString());
		verify(callback, never()).success(anyString());
		verify(panel, never()).setTitleBarHotspots(anyList());
	}
}
