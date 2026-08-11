package org.rbxslicer.shell;

import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.browser.BrowserPanel;
import org.rbxslicer.i18n.Messages;

/**
 * Constructs the application menu bar.
 *
 * <p>{@code JMenuBar} is used on all platforms (not {@code java.awt.MenuBar}): with
 * {@code apple.laf.useScreenMenuBar=true} (set in {@code App.java}) it becomes a genuine
 * AppKit screen menu bar on macOS; on Windows/Linux it renders under the system look and
 * feel. This gives one code path with a real enable/disable API for Rule M-3, which a
 * {@code java.awt.MenuBar} does not have.
 *
 * <p>Menu item handlers push actions to the JS layer via the bridge
 * (Rule M-1); they do not directly invoke business logic.
 * All keyboard accelerators are defined here on {@link JMenuItem}s —
 * never in JS {@code keydown} listeners (Rule M-2).
 */
public final class MenuBarFactory
{
	private static final Logger LOGGER = LogManager.getLogger();

	private MenuBarFactory() {}

	/**
	 * Builds the menu bar for the given frame and browser panel.
	 *
	 * @param frame        the primary frame (for the close-request fired by Quit)
	 * @param browserPanel used to push menu actions to the JS layer
	 * @return the built {@link JMenuBar} plus its items keyed by command id (Rule M-3)
	 */
	public static AppMenus build(MainWindow frame, BrowserPanel browserPanel)
	{
		Map<String, JMenuItem> items = new LinkedHashMap<>();

		JMenuBar bar = new JMenuBar();
		bar.add(buildFileMenu(frame, browserPanel, items));

		JMenu helpMenu = buildHelpMenu(browserPanel, items);
		if (helpMenu.getItemCount() > 0)
			bar.add(helpMenu);

		return new AppMenus(bar, items);
	}

	// -------------------------------------------------------------------------
	// File menu
	// -------------------------------------------------------------------------

	private static JMenu buildFileMenu(MainWindow frame, BrowserPanel browserPanel,
		Map<String, JMenuItem> items)
	{
		int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

		JMenuItem newProject = new JMenuItem(Messages.get("menu.file.newProject"));
		newProject.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, shortcutMask));
		newProject.addActionListener(e -> browserPanel.pushMenuAction("file.newProject"));

		JMenuItem openFile = new JMenuItem(Messages.get("menu.file.openFile"));
		openFile.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcutMask));
		openFile.addActionListener(e -> browserPanel.pushMenuAction("file.openFile"));

		items.put("file.newProject", newProject);
		items.put("file.openFile", openFile);

		JMenu menu = new JMenu(Messages.get("menu.file"));
		menu.add(newProject);
		menu.add(openFile);

		// On macOS, Quit lives in the screen menu bar's application menu (java.awt.Desktop
		// quit handler, wired in MainWindow); adding a second Quit item here would duplicate it.
		if (!isMac())
		{
			JMenuItem quit = new JMenuItem(Messages.get("menu.file.quit"));
			quit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, shortcutMask));
			quit.addActionListener(e -> {
				LOGGER.debug("Quit triggered from menu");
				frame.requestClose();
			});
			menu.addSeparator();
			menu.add(quit);
			items.put("file.quit", quit);
		}

		return menu;
	}

	// -------------------------------------------------------------------------
	// Help menu
	// -------------------------------------------------------------------------

	private static JMenu buildHelpMenu(BrowserPanel browserPanel, Map<String, JMenuItem> items)
	{
		JMenu menu = new JMenu(Messages.get("menu.help"));

		// On macOS, About lives in the screen menu bar's application menu (java.awt.Desktop
		// about handler, wired in MainWindow).
		if (!isMac())
		{
			JMenuItem about = new JMenuItem(Messages.get("menu.help.about"));
			about.addActionListener(e -> browserPanel.pushMenuAction("help.about"));
			menu.add(about);
			items.put("help.about", about);
		}

		return menu;
	}

	private static boolean isMac()
	{
		return System.getProperty("os.name", "").toLowerCase().contains("mac");
	}
}
