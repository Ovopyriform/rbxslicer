/*
 * rbxslicer-ui is a terminal application module (Swing/AWT shell + embedded JCEF
 * browser) — nothing depends on it, so it exports nothing. Compiled modularly for
 * consistency with the other rbxslicer-* modules, but the app is still launched on
 * the classpath (exec-maven-plugin's -cp, not --module-path — see pom.xml), so the
 * --enable-native-access JVM flag there targets ALL-UNNAMED regardless of this
 * descriptor.
 *
 * Built and run on JetBrains Runtime (jbr_jcef), not stock OpenJDK — "jcef" is a
 * system module baked into that runtime's own module graph (jrt:/jcef), a default
 * root module for classpath launches, not a Maven dependency. Compiling this module
 * requires source/target 25 rather than --release 25 (see pom.xml's
 * maven-compiler-plugin override): --release resolves modules against ct.sym, which
 * does not know about JBR's "jcef".
 */
module org.rbxslicer.ui
{
	requires java.desktop;
	requires java.prefs;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;
	requires jcef;
	requires jetbrains.runtime.api;
	requires org.rbxslicer.macro;
	requires org.rbxslicer.material;
	requires org.rbxslicer.model;
	requires org.rbxslicer.mesh;
	requires org.rbxslicer.printer;
	requires org.rbxslicer.printhead;
	requires org.rbxslicer.printprofile;
	requires org.rbxslicer.project;
	requires org.rbxslicer.workflow;

	// DI — WindowStateStore/SettingsStore are provided as container-managed singletons,
	// discovered through the standard InjectExtension ServiceLoader hook. Still launched on
	// the classpath (see header comment above), so this exercises the META-INF/services
	// discovery path, not the module-path one.
	requires io.avaje.inject;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.RbxslicerModule;
}
