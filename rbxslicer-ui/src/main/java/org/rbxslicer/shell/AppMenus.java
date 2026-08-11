package org.rbxslicer.shell;

import java.util.Map;

import javax.swing.JMenuBar;
import javax.swing.JMenuItem;

/**
 * The built {@link JMenuBar} plus its items keyed by bridge command id (Rule M-3), so
 * {@link org.rbxslicer.browser.AppBridge#handleSetMenuState} can enable/disable items by
 * the same id the JS layer uses in {@code setMenuState}.
 *
 * @param bar   the menu bar to install on the frame
 * @param items menu items keyed by command id, e.g. {@code "file.openFile"}
 */
public record AppMenus(JMenuBar bar, Map<String, JMenuItem> items) {}
