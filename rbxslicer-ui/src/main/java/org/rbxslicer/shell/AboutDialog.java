package org.rbxslicer.shell;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefRequestHandlerAdapter;
import org.cef.network.CefRequest;
import org.rbxslicer.BuildInfo;
import org.rbxslicer.i18n.Messages;
import org.rbxslicer.settings.SettingsStore;

import com.jetbrains.JBR;
import com.jetbrains.WindowDecorations.CustomTitleBar;

/**
 * Native About window: a {@link JDialog} shell — the same JBR custom-title-bar treatment
 * {@link MainWindow} gives the primary frame, traffic lights included — hosting a small embedded
 * JCEF browser for its content, rather than hand-built Swing text components.
 *
 * <p><b>Why JCEF for the content, not Swing:</b> {@code about.html} (bundled at
 * {@code /about/about.html}) is adapted near-verbatim from the {@code rbxslicer Design system}'s
 * "About dialog.dc.html" — real Chromium CSS text layout, the same engine the rest of this app's
 * UI already renders with. An earlier Swing attempt (a {@code JLabel}/{@code JTextPane} content
 * panel) hit a genuine Swing HTML-view bug: a centered, width-constrained wrapped line's reported
 * preferred height disagreed with what the same view then actually painted, silently dropping a
 * line of the copyright text no matter how the wrap width was forced. Rendering the real CSS in a
 * real browser sidesteps that whole bug class. Light/dark follows the app's Appearance setting
 * ({@code SettingsStore#getTheme}), the same rule the main UI applies: Dark and Light force their
 * palette, Match system defers to {@code prefers-color-scheme}. The theme is read when the dialog
 * is built, so a change made while About is open shows on its next opening.
 *
 * <p>Reached from both platform entry points documented in {@code MenuBarFactory}'s class
 * Javadoc: macOS's app-menu About and win/linux's Help menu both call {@link MainWindow#showAbout()}, which calls
 * {@link #show(JFrame, CefApp, String)} here — Rule M-1's second carve-out alongside Quit: Java owns
 * *opening this native window*, even though its content happens to be web-rendered, the same way
 * {@link MainWindow} itself is a native shell around JCEF content.
 *
 * <p><b>Shown immediately, not hidden until loaded:</b> a windowed (non-OSR) CEF browser needs a
 * realized, visible native peer before it will even start navigating — confirmed empirically here:
 * keeping this dialog hidden and deferring {@code setVisible(true)} to the browser's first
 * {@code onLoadEnd} meant {@code onLoadEnd} never fired at all, since the browser never got a real
 * window to attach to. {@link MainWindow.LoadingOverlay}'s "hidden until loaded" look for the main
 * window works around exactly this: the frame (and its browser) are shown immediately, and a
 * separate opaque {@code JWindow} is layered *on top*, removed once loaded — the browser underneath
 * is realized and loading the whole time, never actually hidden. Reproducing that layered-overlay
 * shape here, or switching to OSR (which really can render off-screen before any window exists —
 * see {@code jcef-lit-architecture.md}'s "JCEF, not CEFFX" stack note for why this module is
 * windowed-only otherwise), would only be worth it if the load were slow; a local {@code data:} URL
 * with no network fetch completes in on the order of tens of milliseconds, so this dialog is simply
 * shown right away.
 */
public final class AboutDialog
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final float TITLE_BAR_HEIGHT = 38f;
	private static final int WIDTH = 300;
	private static final int HEIGHT = 300;

	private static final String REPOSITORY_FILES_URL = "https://github.com/Ovopyriform/rbxslicer/blob/master/";
	static final String LICENSE_URL = REPOSITORY_FILES_URL + "LICENSE";
	static final String RELEASE_NOTES_URL = REPOSITORY_FILES_URL + "RELEASE_NOTES.md";

	/** Reused across repeated menu hits so About never stacks a second window. */
	private static JDialog instance;

	/** Owns the About browser's {@code CefBrowser}; disposed alongside the dialog. */
	private static CefClient client;
	private static CefBrowser browser;

	private AboutDialog() {}

	/**
	 * Shows the About window, building it on first use and reusing it thereafter.
	 *
	 * @param theme the app's stored theme: {@code system}, {@code light} or {@code dark}
	 */
	public static void show(JFrame owner, CefApp cefApp, String theme)
	{
		if (instance != null)
		{
			instance.setVisible(true);
			instance.toFront();
			instance.requestFocus();
			return;
		}

		instance = build(owner, cefApp, theme);
		instance.setVisible(true);
	}

	private static JDialog build(JFrame owner, CefApp cefApp, String theme)
	{
		boolean customTitleBar = JBR.isWindowDecorationsSupported();

		JDialog dialog = new JDialog(owner, Messages.get("about.title"), false);
		dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		dialog.setResizable(false);
		dialog.setLayout(new BorderLayout());
		dialog.setSize(WIDTH, HEIGHT);

		if (customTitleBar)
		{
			CustomTitleBar titleBar = JBR.getWindowDecorations().createCustomTitleBar();
			titleBar.setHeight(TITLE_BAR_HEIGHT); // must be set before setCustomTitleBar
			JBR.getWindowDecorations().setCustomTitleBar(dialog, titleBar);
			Color chrome = owner.getContentPane().getBackground();
			titleBar.putProperty("controls.dark", chrome.getRed() + chrome.getGreen() + chrome.getBlue() < 384);
		}
		else
		{
			LOGGER.debug("WindowDecorations unsupported (not running on JBR) - system title bar kept for About");
		}

		// On macOS the page's own body padding reserves this space (see about.html) so its background
		// shares the strip's colour, with the traffic lights painted over it. Elsewhere the browser
		// must sit below the strip or it takes the caption buttons' mouse events (Rule J-10).
		boolean underStrip = MenuBarFactory.isMac();
		int topPad = customTitleBar && underStrip ? Math.round(TITLE_BAR_HEIGHT) : 0;
		if (customTitleBar && !underStrip)
		{
			JPanel strip = new JPanel();
			strip.setBackground(owner.getContentPane().getBackground());
			strip.setPreferredSize(new Dimension(0, Math.round(TITLE_BAR_HEIGHT)));
			dialog.add(strip, BorderLayout.NORTH);
		}
		String dataUrl = "data:text/html;base64,"
			+ Base64.getEncoder().encodeToString(renderHtml(topPad, theme).getBytes(StandardCharsets.UTF_8));

		client = cefApp.createClient();
		// Nothing is ever dropped here; without this a dropped file replaces the page (Rule J-8).
		client.addDragHandler((source, dragData, mask) -> true);
		client.addRequestHandler(new CefRequestHandlerAdapter()
		{
			@Override
			public boolean onBeforeBrowse(CefBrowser source, CefFrame frame, CefRequest request,
				boolean userGesture, boolean isRedirect)
			{
				return interceptNavigation(request.getURL(),
					uri -> SwingUtilities.invokeLater(() -> openInSystemBrowser(uri)));
			}
		});
		// A Cmd/Ctrl/middle-click on a link would otherwise open a bare Chromium window (Rule J-8).
		client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter()
		{
			@Override
			public boolean onBeforePopup(CefBrowser source, CefFrame frame, String targetUrl,
				String targetFrameName)
			{
				return true;
			}
		});
		browser = client.createBrowser(dataUrl, false, false);
		dialog.add(browser.getUIComponent(), BorderLayout.CENTER);

		dialog.addWindowListener(new WindowAdapter()
		{
			@Override
			public void windowClosed(WindowEvent e)
			{
				browser.close(true);
				client.dispose();
				browser = null;
				client = null;
				instance = null;
			}
		});

		installEscapeToClose(dialog);
		dialog.setLocationRelativeTo(owner);
		return dialog;
	}

	/**
	 * Keeps the About browser on its own {@code data:} page: the page's two external links go to
	 * {@code opener}, and every other navigation is refused (Rule S-1).
	 *
	 * @return {@code true} to cancel the navigation
	 */
	static boolean interceptNavigation(String url, Consumer<URI> opener)
	{
		if (url.startsWith("data:"))
			return false;

		if (LICENSE_URL.equals(url) || RELEASE_NOTES_URL.equals(url))
			opener.accept(URI.create(url));
		else
			LOGGER.warn("Navigation blocked: {}", url);
		return true;
	}

	private static void openInSystemBrowser(URI uri)
	{
		try
		{
			if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
				Desktop.getDesktop().browse(uri);
			else
				LOGGER.warn("Opening links in the system browser is not supported here: {}", uri);
		}
		catch (IOException e)
		{
			LOGGER.error("Could not open '{}'", uri, e);
		}
	}

	private static void installEscapeToClose(JDialog dialog)
	{
		KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(escape, "close");
		dialog.getRootPane().getActionMap().put("close", new AbstractAction()
		{
			@Override
			public void actionPerformed(ActionEvent e)
			{
				dialog.dispose();
			}
		});
	}

	/**
	 * Reads {@code /about/about.html} and substitutes its {@code {{placeholder}}}s with real
	 * values — {@code Messages}/{@code BuildInfo} for text (Rule I-2: dialog strings live in the
	 * Java resource bundle, not hardcoded in the HTML), {@code topPad} for the title-bar-height
	 * body padding, {@code theme} for the palette class. A missing/unreadable template is logged and falls back to a minimal inline
	 * page rather than throwing — About is decorative and must never be able to crash the app.
	 */
	static String renderHtml(int topPad, String theme)
	{
		String template = readTemplate();
		if (template == null)
			return "<html><body>" + Messages.get("about.appName") + " " + BuildInfo.version() + "</body></html>";

		return template
			.replace("{{title}}", Messages.get("about.title"))
			.replace("{{appName}}", Messages.get("about.appName"))
			.replace("{{versionLabel}}", Messages.get("about.version"))
			.replace("{{version}}", BuildInfo.version())
			.replace("{{build}}", BuildInfo.build())
			.replace("{{engineLabel}}", Messages.get("about.engine"))
			.replace("{{curaVersion}}", BuildInfo.curaEngineVersion())
			.replace("{{copyright}}", Messages.get("about.copyright"))
			.replace("{{licenseLabel}}", Messages.get("about.license"))
			.replace("{{licenseUrl}}", LICENSE_URL)
			.replace("{{releaseNotesUrl}}", RELEASE_NOTES_URL)
			.replace("{{releaseNotesLabel}}", Messages.get("about.releaseNotes"))
			.replace("{{topPad}}", Integer.toString(topPad))
			.replace("{{themeClass}}", themeClass(theme));
	}

	/**
	 * Root class {@code about.html} keys its palette on — the same mapping as the web UI's
	 * {@code theme.js}: {@code dark} forces dark, {@code light} has none, anything else is
	 * {@code auto} (follow the OS).
	 */
	static String themeClass(String theme)
	{
		if (SettingsStore.THEME_DARK.equals(theme))
			return "dark";
		if (SettingsStore.THEME_LIGHT.equals(theme))
			return "";
		return "auto";
	}

	private static String readTemplate()
	{
		try (InputStream in = AboutDialog.class.getResourceAsStream("/about/about.html"))
		{
			if (in == null)
			{
				LOGGER.warn("about.html not found on the classpath");
				return null;
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read about.html", e);
			return null;
		}
	}
}
