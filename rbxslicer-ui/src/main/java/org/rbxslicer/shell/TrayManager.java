package org.rbxslicer.shell;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.browser.NotificationCoordinator;
import org.rbxslicer.i18n.Messages;

/**
 * Manages the system tray icon.
 *
 * <p>Guards on {@link SystemTray#isSupported()} rather than throwing — the platform tray is
 * absent on some Linux setups (notably GNOME 3.26+ without a shell extension), and that must
 * degrade quietly rather than break the app.
 *
 * <p>No icon asset exists yet in {@code src/main/resources}, so the icon is drawn
 * programmatically, sized from {@link SystemTray#getTrayIconSize()}.
 */
public class TrayManager implements NotificationCoordinator.NativeSink
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final Frame ownerFrame;
	private TrayIcon trayIcon;

	public TrayManager(Frame ownerFrame)
	{
		this.ownerFrame = ownerFrame;
	}

	/** Installs the tray icon. No-op if the platform tray is unavailable. */
	public void install()
	{
		if (!SystemTray.isSupported())
		{
			LOGGER.info("System tray not supported on this platform — skipping");
			return;
		}

		SystemTray tray = SystemTray.getSystemTray();

		PopupMenu menu = new PopupMenu();

		MenuItem show = new MenuItem(Messages.get("tray.show"));
		show.addActionListener(e -> restoreFrame());
		menu.add(show);

		MenuItem quit = new MenuItem(Messages.get("menu.file.quit"));
		quit.addActionListener(e -> SwingUtilities.invokeLater(
			() -> ownerFrame.dispatchEvent(new java.awt.event.WindowEvent(
				ownerFrame, java.awt.event.WindowEvent.WINDOW_CLOSING))));
		menu.add(quit);

		trayIcon = new TrayIcon(buildIcon(tray.getTrayIconSize()), Messages.get("app.title"), menu);
		trayIcon.setImageAutoSize(true);
		trayIcon.addActionListener(e -> restoreFrame()); // double-click / single click on supported platforms

		try
		{
			tray.add(trayIcon);
			LOGGER.debug("Tray icon installed");
		}
		catch (Exception e)
		{
			LOGGER.warn("Failed to add tray icon", e);
			trayIcon = null;
		}
	}

	/** Whether the tray icon is installed, which is what a system notification needs to be shown from. */
	@Override
	public boolean isAvailable()
	{
		return trayIcon != null;
	}

	/**
	 * Shows a system notification from the tray icon. No-op if the icon is not installed.
	 *
	 * @param tone {@code danger}, {@code warning}, {@code success} or {@code info}
	 */
	@Override
	public void show(String title, String body, String tone)
	{
		TrayIcon icon = trayIcon;
		if (icon == null)
			return;
		TrayIcon.MessageType type = switch (tone)
		{
			case "danger" -> TrayIcon.MessageType.ERROR;
			case "warning" -> TrayIcon.MessageType.WARNING;
			default -> TrayIcon.MessageType.INFO;
		};
		SwingUtilities.invokeLater(() -> icon.displayMessage(title, body, type));
	}

	/** Removes the tray icon. No-op if it was never installed. */
	public void uninstall()
	{
		if (trayIcon == null)
			return;
		SystemTray.getSystemTray().remove(trayIcon);
		trayIcon = null;
		LOGGER.debug("Tray icon removed");
	}

	private void restoreFrame()
	{
		SwingUtilities.invokeLater(() -> {
			ownerFrame.setVisible(true);
			ownerFrame.setExtendedState(ownerFrame.getExtendedState() & ~Frame.ICONIFIED);
			ownerFrame.toFront();
			ownerFrame.requestFocus();
		});
	}

	/** Draws a simple placeholder glyph — replace once a real app icon asset exists. */
	private static BufferedImage buildIcon(Dimension size)
	{
		int w = Math.max(size.width, 16);
		int h = Math.max(size.height, 16);
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0x2E, 0x86, 0xDE));
		g.fillOval(1, 1, w - 2, h - 2);
		g.dispose();
		return image;
	}
}
