package org.rbxslicer.shell;

import java.util.Map;

import javax.swing.Action;
import javax.swing.JMenuBar;

/**
 * The built menu, keyed by bridge command id (Rule M-3): {@code bar} is the real macOS screen
 * menu bar, {@code null} on win/linux, where {@link MenuBarFactory#installAccelerators} binds
 * the same {@link Action}s' keystrokes directly onto the frame instead and the visible menu
 * lives in the Lit UI's {@code menu-bar.js} (see {@code jcef-lit-architecture.md} Rule M-1).
 *
 * <p>One {@link Action} per command id, not a {@code JMenuItem}, so
 * {@link org.rbxslicer.browser.AppBridge#handleSetMenuState} has a single enable/disable target
 * that works on every platform — a mac {@code JMenuItem} built from an {@code Action} stays in
 * sync with its enabled state automatically.
 *
 * @param bar   the macOS screen menu bar to install on the frame; {@code null} on win/linux
 * @param items menu actions keyed by command id, e.g. {@code "file.openProject"}
 */
public record AppMenus(JMenuBar bar, Map<String, Action> items) {}
