package org.rbxslicer;

import java.awt.Toolkit;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.cef.CefApp;
import org.cef.CefSettings;
import org.cef.callback.CefSchemeRegistrar;
import org.cef.handler.CefAppHandlerAdapter;
import org.rbxslicer.browser.MonitorCoordinator;
import org.rbxslicer.browser.PrintJobCoordinator;
import org.rbxslicer.browser.PrinterDiscoveryCoordinator;
import org.rbxslicer.browser.PrinterPanelCoordinator;
import org.rbxslicer.browser.ProjectCoordinator;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelLibraryRegistryStore;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.shell.MainWindow;
import org.rbxslicer.shell.WindowStateStore;

import com.jetbrains.cef.JCefAppConfig;

import io.avaje.inject.BeanScope;

/**
 * Swing application entry point.
 *
 * <p>JCEF is a runtime module bundled with JetBrains Runtime — no download, no native-library
 * load step. {@link JCefAppConfig#getInstance()} supplies the app args and {@link CefSettings}
 * JBR wants; {@code CefApp.addAppHandler} must be called before the first
 * {@code CefApp.getInstance()} (it throws {@code IllegalStateException} afterwards), then
 * {@code CefApp.startup(args)} initialises the natives, then {@code CefApp.getInstance(settings)}
 * returns the singleton.
 */
public class App
{
	private static final Logger LOGGER = LogManager.getLogger();

	public static void main(String[] args) throws Exception
	{
		configureSwing();

		boolean isDev = System.getProperty("dev.ui.url") != null;
		String loadUrl = isDev ? System.getProperty("dev.ui.url") : "app://ui/index.html";

		BeanScope beanScope = BeanScope.builder().build();
		registerShutdownHook(beanScope);

		// CefApp.startup()/getInstance() pin CEF's internal UI-thread identity to whichever
		// thread calls them. Building on the Swing EDT (rather than main) keeps that identity
		// aligned with the thread that later creates the browser and disposes CEF in
		// MainWindow.onClose() — a mismatch there crashes macOS on shutdown: CEF's native
		// TempWindowMac cleanup (entered from CefApp.dispose()) closes an NSWindow directly on
		// whichever thread called dispose(), and Cocoa traps (SIGTRAP) if that isn't the
		// thread CEF's UI-thread was pinned to at startup.
		SwingUtilities.invokeLater(() ->
		{
			CefApp cefApp = buildCefApp();
			createWindow(cefApp, loadUrl, beanScope);
		});
	}

	private static void configureSwing() throws Exception
	{
		System.setProperty("apple.laf.useScreenMenuBar", "true");
		System.setProperty("apple.awt.application.name", "rbxslicer");

		UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());

		// Without this, AWT only re-lays-out (and thus only re-sizes the heavyweight JCEF
		// browser surface) once a live window resize drag ends, so the content visibly "pops"
		// to its new size instead of tracking the drag. Forcing it on makes containers
		// re-layout on every native resize event during the drag, same as the chrome around it.
		// This fixes only the AWT-side half of the live-resize gap — CEF's own compositor still
		// doesn't repaint at intermediate sizes on macOS, and stays that way; see Rule J-11 in
		// jcef-lit-architecture.md for that upstream defect and why a workaround was tried and
		// reverted rather than kept.
		Toolkit.getDefaultToolkit().setDynamicLayout(true);

		// Required: lightweight Swing popups (menus, tooltips) draw *behind* the
		// heavyweight windowed CEF surface unless popups are forced heavyweight.
		JPopupMenu.setDefaultLightWeightPopupEnabled(false);
	}

	private static void registerShutdownHook(BeanScope beanScope)
	{
		// MainWindow#onClose is the normal quit path (window close, macOS Quit, Lit menu-bar Exit)
		// and already stops the printer subsystem before System.exit(0) — but a SIGTERM/kill bypasses
		// that path entirely, and its comms channels/executors would otherwise leak until process
		// death. PrinterSubsystem#stop() is idempotent (see its class Javadoc), so running it again
		// here on the normal quit path too is harmless.
		Runtime.getRuntime().addShutdownHook(new Thread(() ->
		{
			LOGGER.info("Shutdown hook — stopping printer subsystem");
			beanScope.get(PrinterSubsystem.class).stop();
		}, "shutdown-printer-subsystem"));
	}

	private static CefApp buildCefApp()
	{
		LOGGER.info("Building CefApp");
		JCefAppConfig config = JCefAppConfig.getInstance();
		CefSettings settings = config.getCefSettings();
		settings.windowless_rendering_enabled = false;

		// Unlike jcefmaven's CefAppBuilder, JCefAppConfig.getInstance() leaves cache_path
		// unset, which surfaces as a native "customize CefSettings.root_cache_path" warning
		// (silenced by setting it explicitly). Kept under the app's own ~/.rbxslicer user
		// directory (same rbxslicer.userdir convention every other module resolves its
		// user-override directory from — see root CLAUDE.md's DI section) rather than the
		// platform-general cache location, so a general cache wipe can't take out the
		// browser profile CEF depends on.
		File cacheDir = resolveCacheDir();
		cacheDir.mkdirs();
		settings.cache_path = cacheDir.getAbsolutePath();

		// --no-sandbox: without it the browser process (running as bare java, not inside a
		// signed .app bundle) SIGTRAPs in CrBrowserMain right after CefApp reaches
		// INITIALIZED — matches JBR-6668 ("JCEF macOS: sandbox doesn't work if cef binaries
		// are outside the main bundle"). Revisit once rbxslicer ships as a jpackaged,
		// code-signed .app (see root CLAUDE.md's "future distributable module" note).
		//
		// --disable-background-networking / --disable-client-side-phishing-detection:
		// this is an embedded, single-purpose browser — Chromium's cloud-messaging (GCM)
		// check-in and phishing-list downloads have no use case here. Without the first,
		// startup logs a harmless but noisy "Registration response error message:
		// DEPRECATED_ENDPOINT" from the GCM registration request hitting a since-retired
		// Google endpoint.
		List<String> cefArgList = new ArrayList<>(config.getAppArgsAsList());
		cefArgList.add("--no-sandbox");
		cefArgList.add("--disable-background-networking");
		cefArgList.add("--disable-client-side-phishing-detection");
		String[] cefArgs = cefArgList.toArray(new String[0]);

		CefApp.addAppHandler(new CefAppHandlerAdapter(cefArgs)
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

		CefApp cefApp;
		try
		{
			CefApp.startup(cefArgs);
			// getInstance(CefSettings) is @Deprecated(forRemoval=true) in JBR's jcef fork —
			// use the (args, settings, serverExe) overload it delegates to instead.
			cefApp = CefApp.getInstance(cefArgs, settings, null);
		}
		catch (Exception e)
		{
			throw new RuntimeException(e);
		}
		LOGGER.info("CefApp startup complete");
		return cefApp;
	}

	private static void createWindow(CefApp cefApp, String loadUrl, BeanScope beanScope)
	{
		new MainWindow(cefApp, loadUrl, beanScope.get(WindowStateStore.class),
			beanScope.get(MaterialLibraryManager.class),
			beanScope.get(PrintHeadLibraryManager.class),
			beanScope.get(ModelLibraryManager.class),
			beanScope.get(ModelLibraryRegistryStore.class),
			beanScope.get(PrinterPanelCoordinator.class),
			beanScope.get(PrinterDiscoveryCoordinator.class),
			beanScope.get(ProjectCoordinator.class),
			beanScope.get(MonitorCoordinator.class),
			beanScope.get(PrintJobCoordinator.class)).show();
	}

	/**
	 * Resolves the JCEF cache directory, following the same {@code rbxslicer.userdir} convention
	 * every other module resolves its user-override directory from (see root CLAUDE.md's DI
	 * section):
	 * <ul>
	 * <li>{@code rbxslicer.userdir.jcefcache} — used directly if set
	 * <li>{@code rbxslicer.userdir} — {@code <value>/jcef-cache} if set
	 * <li>otherwise — {@code ~/.rbxslicer/jcef-cache}
	 * </ul>
	 */
	private static File resolveCacheDir()
	{
		String specific = System.getProperty("rbxslicer.userdir.jcefcache");
		if (specific != null)
			return new File(specific);

		String shared = System.getProperty("rbxslicer.userdir");
		if (shared != null)
			return new File(shared, "jcef-cache");

		return new File(System.getProperty("user.home"), ".rbxslicer/jcef-cache");
	}
}