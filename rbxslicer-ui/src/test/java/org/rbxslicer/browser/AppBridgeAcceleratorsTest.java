package org.rbxslicer.browser;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.KeyStroke;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Why this exists: the page can only run a shortcut if the handshake tells it the binding, and a wrong
 * key or modifier here means the shortcut silently does nothing (or fires on the wrong press).
 */
class AppBridgeAcceleratorsTest
{
	private static Action action(Integer keyCode, int modifiers)
	{
		AbstractAction action = new AbstractAction("x")
		{
			@Override
			public void actionPerformed(java.awt.event.ActionEvent e)
			{
			}
		};
		if (keyCode != null)
			action.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(keyCode, modifiers));
		return action;
	}

	@Test
	void describesEachBindingWithItsKeyAndModifiers()
	{
		Map<String, Action> items = new LinkedHashMap<>();
		items.put("file.newProject", action(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK));
		items.put("project.ungroup", action(KeyEvent.VK_G, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
		items.put("view.library", action(KeyEvent.VK_2, InputEvent.CTRL_DOWN_MASK));
		items.put("app.settings", action(KeyEvent.VK_COMMA, InputEvent.CTRL_DOWN_MASK));

		JsonNode table = AppBridge.acceleratorsJson(items);

		assertThat(table).hasSize(4);
		assertThat(table.get(0).toString()).isEqualTo(
			"{\"id\":\"file.newProject\",\"key\":\"N\",\"ctrl\":true,\"shift\":false,\"alt\":false,\"meta\":false}");
		assertThat(table.get(1).path("key").asText()).isEqualTo("G");
		assertThat(table.get(1).path("shift").asBoolean()).isTrue();
		assertThat(table.get(2).path("key").asText()).isEqualTo("2");
		assertThat(table.get(3).path("key").asText()).isEqualTo(",");
	}

	@Test
	void leavesOutActionsWithNoAcceleratorAndKeysThePageCannotMatch()
	{
		Map<String, Action> items = new LinkedHashMap<>();
		items.put("edit.delete", action(null, 0));
		items.put("odd.key", action(KeyEvent.VK_F5, 0));
		items.put("file.openProject", action(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK));

		JsonNode table = AppBridge.acceleratorsJson(items);

		assertThat(table).hasSize(1);
		assertThat(table.get(0).path("id").asText()).isEqualTo("file.openProject");
	}
}
