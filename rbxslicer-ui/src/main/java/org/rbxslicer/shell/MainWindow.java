package org.rbxslicer.shell;

import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.cef.CefApp;
import org.rbxslicer.browser.BrowserPanel;
import org.rbxslicer.i18n.Messages;

/**
 * Primary application window.
 *
 * <p>Owns the {@link JFrame}, the menu bar, the {@link BrowserPanel} that hosts the JCEF
 * browser, and the system tray icon (Rule J-3 / Rule M-1). A heavyweight loading overlay
 * (see {@link LoadingOverlay}) is shown until the browser fires {@code onLoadEnd} for the
 * first time (Rule J-9).
 *
 * <p>Window geometry is persisted/restored via {@link WindowStateStore} (Rule P-2). CEF is
 * disposed cleanly on close (Rule J-5).
 */
public class MainWindow
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final JFrame frame;
	private final CefApp cefApp;
	private final BrowserPanel browserPanel;
	private final TrayManager trayManager;
	private final WindowStateStore windowStateStore;

	public MainWindow(CefApp cefApp, String loadUrl, WindowStateStore windowStateStore)
	{
		this.cefApp = cefApp;
		this.windowStateStore = windowStateStore;
		this.frame = new JFrame(Messages.get("app.title"));
		frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		frame.setPreferredSize(new Dimension(1280, 800));

		// Loading overlay shown until the browser fires onLoadEnd (Rule J-9). Heavyweight —
		// a lightweight overlay would be painted behind the heavyweight windowed browser.
		LoadingOverlay loadingOverlay = new LoadingOverlay(frame);

		this.browserPanel = new BrowserPanel(cefApp, frame, loadUrl, loadingOverlay::hideOverlay);
		frame.getContentPane().add(browserPanel);

		AppMenus menus = MenuBarFactory.build(this, browserPanel);
		frame.setJMenuBar(menus.bar());
		browserPanel.setMenuItems(menus.items());

		installDesktopHandlers();

		this.trayManager = new TrayManager(frame);
		trayManager.install();

		frame.addWindowListener(new WindowAdapter()
		{
			@Override
			public void windowClosing(WindowEvent e)
			{
				onClose();
			}
		});

		// pack() first to establish default sizing from setPreferredSize above; restore()
		// then overwrites with saved bounds if a valid one exists, so it must run after —
		// otherwise pack() would clobber the restored geometry.
		frame.pack();
		windowStateStore.restore(frame);

		SwingUtilities.invokeLater(loadingOverlay::showRelativeTo);
	}

	public void show()
	{
		frame.setVisible(true);
	}

	/** Triggers the same close path as clicking the window's close button (Rule M-1's Quit action). */
	public void requestClose()
	{
		frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
	}

	/** Disposes CEF and the tray icon cleanly, then exits the JVM (Rule J-5). */
	private void onClose()
	{
		LOGGER.info("Window closing — disposing CEF");
		windowStateStore.save(frame);
		trayManager.uninstall();
		browserPanel.dispose();
		cefApp.dispose();
		System.exit(0);
	}

	/**
	 * On macOS, About/Quit live in the screen menu bar's application menu rather than in the
	 * File/Help menus (see {@link MenuBarFactory}).
	 */
	private void installDesktopHandlers()
	{
		if (!Desktop.isDesktopSupported())
			return;

		Desktop desktop = Desktop.getDesktop();
		if (desktop.isSupported(Desktop.Action.APP_ABOUT))
			desktop.setAboutHandler(e -> browserPanel.pushMenuAction("help.about"));
		if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER))
			desktop.setQuitHandler((e, response) -> {
				onClose();
				response.performQuit();
			});
	}

	// -------------------------------------------------------------------------
	// Loading overlay
	// -------------------------------------------------------------------------

	/**
	 * Borderless heavyweight window shown over the frame while the browser loads. A lightweight
	 * component cannot be used here — it would paint behind the heavyweight windowed CEF surface.
	 */
	private static final class LoadingOverlay extends javax.swing.JWindow
	{
		private static final long TIMEOUT_MS = 15_000;

		LoadingOverlay(JFrame owner)
		{
			super(owner);
			javax.swing.JLabel label = new javax.swing.JLabel(Messages.get("loading.message"));
			label.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
			javax.swing.JProgressBar spinner = new javax.swing.JProgressBar();
			spinner.setIndeterminate(true);

			javax.swing.Box content = javax.swing.Box.createVerticalBox();
			content.add(spinner);
			content.add(javax.swing.Box.createVerticalStrut(8));
			content.add(label);
			content.setBorder(javax.swing.BorderFactory.createEmptyBorder(24, 24, 24, 24));

			getContentPane().add(content);
			setSize(280, 100);

			// Failsafe: don't strand the overlay forever if the load never completes.
			new javax.swing.Timer((int) TIMEOUT_MS, e -> hideOverlay()).start();
		}

		void showRelativeTo()
		{
			setLocationRelativeTo(getOwner());
			setVisible(true);
		}

		void hideOverlay()
		{
			setVisible(false);
			dispose();
		}
	}
}
