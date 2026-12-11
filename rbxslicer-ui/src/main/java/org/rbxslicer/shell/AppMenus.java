package org.rbxslicer.shell;

import java.util.Map;

import javax.swing.Action;
import javax.swing.JMenuBar;

/**
 * The built menu, keyed by bridge command id (Rule M-3).
 *
 * <p>One {@link Action} per command id, not a {@code JMenuItem}, so
 * {@link org.rbxslicer.browser.AppBridge#handleSetMenuState} has a single enable/disable target —
 * a {@code JMenuItem} built from an {@code Action} stays in sync with its enabled state.
 *
 * @param bar   the menu bar: the macOS screen menu bar, or the one in {@link TitleStrip}
 * @param items menu actions keyed by command id, e.g. {@code "file.openProject"}
 */
public record AppMenus(JMenuBar bar, Map<String, Action> items) {}
