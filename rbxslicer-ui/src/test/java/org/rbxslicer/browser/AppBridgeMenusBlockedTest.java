package org.rbxslicer.browser;

import java.util.List;
import java.util.Map;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Why this exists: the menu items must go dead behind a scrim and come back exactly as the page left
 * them. The {@link JMenu} itself must never be disabled: on macOS, a disabled menu followed by a
 * native file dialog or an app switch leaves the whole menu bar dead for good.
 */
class AppBridgeMenusBlockedTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final AppBridge bridge = new AppBridge(null, mock(BrowserPanel.class), null, null, null, null, null, null,
		null, null, null, null, null, null);

	private final Action available = action();
	private final Action unavailable = action();
	private final JMenu menu = new JMenu("File");
	private final JMenuItem availableItem;
	private final JMenuItem unavailableItem;

	AppBridgeMenusBlockedTest()
	{
		unavailable.setEnabled(false);
		availableItem = menu.add(new JMenuItem(available));
		menu.addSeparator();
		unavailableItem = menu.add(new JMenuItem(unavailable));
		bridge.setMenuItems(Map.of("app.available", available, "project.slice", unavailable));
		bridge.setBlockableMenus(List.of(menu));
	}

	@Test
	void blockingDisablesEveryItem_andUnblockingRestoresEachItemsOwnState() throws Exception
	{
		block(true);
		assertThat(availableItem.isEnabled()).isFalse();
		assertThat(unavailableItem.isEnabled()).isFalse();
		assertThat(menu.isEnabled()).isTrue();

		block(false);
		assertThat(availableItem.isEnabled()).isTrue();
		assertThat(unavailableItem.isEnabled()).isFalse();
	}

	@Test
	void menuStateArrivingWhileBlockedOnlyShowsOnceUnblocked() throws Exception
	{
		block(true);

		bridge.handleSetMenuState(MAPPER.readTree("{\"state\":{\"project.slice\":true}}"), mock(CefQueryCallback.class));
		SwingUtilities.invokeAndWait(() -> {});
		assertThat(unavailableItem.isEnabled()).isFalse();

		block(false);
		assertThat(unavailableItem.isEnabled()).isTrue();
	}

	private static Action action()
	{
		return new AbstractAction("x")
		{
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e)
			{
			}
		};
	}

	private void block(boolean blocked) throws Exception
	{
		bridge.handleSetMenusBlocked(MAPPER.readTree("{\"blocked\":" + blocked + "}"), mock(CefQueryCallback.class));
		SwingUtilities.invokeAndWait(() -> {});
	}
}
