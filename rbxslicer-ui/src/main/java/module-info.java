/*
 * rbxslicer-ui is a terminal application module (Swing/AWT shell + embedded JCEF
 * browser) — nothing depends on it, so it exports nothing. Compiled modularly for
 * consistency with the other rbxslicer-* modules, but the app is still launched on
 * the classpath (exec-maven-plugin's -cp, not --module-path — see pom.xml), so the
 * --add-opens/--enable-native-access JVM flags there target ALL-UNNAMED regardless
 * of this descriptor.
 */
module org.rbxslicer.ui
{
	requires java.desktop;
	requires java.prefs;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// me.friwi:jcefmaven has no module-info/Automatic-Module-Name — filename-derived
	// automatic module "jcefmaven". me.friwi:jcef-api declares Automatic-Module-Name "jcef".
	requires jcefmaven;
	requires jcef;

	// DI — WindowStateStore/SettingsStore are provided as container-managed singletons,
	// discovered through the standard InjectExtension ServiceLoader hook. Still launched on
	// the classpath (see header comment above), so this exercises the META-INF/services
	// discovery path, not the module-path one.
	requires io.avaje.inject;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.RbxslicerModule;
}
