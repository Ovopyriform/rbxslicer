package org.rbxslicer;

import java.io.File;

import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.cef.CefApp;
import org.cef.callback.CefSchemeRegistrar;
import org.rbxslicer.shell.MainWindow;

import me.friwi.jcefmaven.CefAppBuilder;
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter;

/**
 * Swing application entry point.
 *
 * <p>{@link CefAppBuilder#build()} drives the whole JCEF init sequence — install (download/cache
 * the CEF framework at {@code ~/.cache/jcef-bundle} if not already present), native-library load,
 * {@code CefApp.startup()}, {@code CefApp.getInstance()} — internally and in the order it requires.
 * Do not call {@code CefApp.startup()} manually first; that throws {@code UnsatisfiedLinkError}
 * because the natives are not loaded yet at that point.
 */
public class App
{
	private static final Logger LOGGER = LogManager.getLogger();

	public static void main(String[] args) throws Exception
	{
		System.setProperty("apple.laf.useScreenMenuBar", "true");
		System.setProperty("apple.awt.application.name", "rbxslicer");

		UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());

		// Required: lightweight Swing popups (menus, tooltips) draw *behind* the
		// heavyweight windowed CEF surface unless popups are forced heavyweight.
		JPopupMenu.setDefaultLightWeightPopupEnabled(false);

		LOGGER.info("Building CefApp");
		CefAppBuilder builder = new CefAppBuilder();
		builder.setInstallDir(new File(System.getProperty("user.home"), ".cache/jcef-bundle"));
		builder.getCefSettings().windowless_rendering_enabled = false;
		builder.setAppHandler(new MavenCefAppHandlerAdapter()
		{
			@Override
			public void onRegisterCustomSchemes(CefSchemeRegistrar registrar)
			{
				// Register app:// as standard + secure so Chromium treats it like https:
				// fetch(), CORS, and secure-context APIs all work (Rule J-4).
				registrar.addCustomScheme("app", true, false, false, true, true, false, true);
				LOGGER.debug("Custom scheme 'app' registered");
			}

			@Override
			public void stateHasChanged(CefApp.CefAppState state)
			{
				LOGGER.info("CefApp state → {}", state);
			}
		});

		CefApp cefApp = builder.build();
		LOGGER.info("CefApp startup complete");

		boolean isDev = System.getProperty("dev.ui.url") != null;
		String loadUrl = isDev ? System.getProperty("dev.ui.url") : "app://ui/index.html";

		SwingUtilities.invokeLater(() -> new MainWindow(cefApp, loadUrl).show());
	}
}
