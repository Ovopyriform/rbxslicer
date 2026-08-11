package org.rbxslicer.printer.debug;

import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;

/**
 * Log4j2 appender that forwards formatted log lines to the debug UI on the Swing event thread.
 *
 * <p>Registered programmatically — no XML config required. Removed on {@link #stop()}.
 * Only used by {@link PrinterManagerTestApp}.
 */
class UiLogAppender extends AbstractAppender
{
	private static final String PATTERN = "%d{HH:mm:ss.SSS} %-5level [%t] %c{1} — %msg%n";

	private final Consumer<String> sink;

	UiLogAppender(Consumer<String> sink)
	{
		super("UiLog", null, buildLayout(), false, Property.EMPTY_ARRAY);
		this.sink = sink;
	}

	@Override
	public void append(LogEvent event)
	{
		// PatternLayout.toSerializable returns String; cast is safe for this layout type.
		byte[] bytes = getLayout().toByteArray(event);
		String line = new String(bytes);
		SwingUtilities.invokeLater(() -> sink.accept(line));
	}

	private static PatternLayout buildLayout()
	{
		return PatternLayout.newBuilder().withPattern(PATTERN).build();
	}

	/** Convenience: register this appender on the root logger at DEBUG level. */
	static UiLogAppender install(Consumer<String> sink)
	{
		org.apache.logging.log4j.core.LoggerContext ctx =
				(org.apache.logging.log4j.core.LoggerContext)
						org.apache.logging.log4j.LogManager.getContext(false);
		org.apache.logging.log4j.core.config.Configuration config = ctx.getConfiguration();

		UiLogAppender appender = new UiLogAppender(sink);
		appender.start();
		config.addAppender(appender);
		config.getRootLogger().addAppender(appender, org.apache.logging.log4j.Level.DEBUG, null);
		// Open the root logger to DEBUG so all background thread output reaches the UI.
		config.getRootLogger().setLevel(org.apache.logging.log4j.Level.DEBUG);
		ctx.updateLoggers();
		return appender;
	}

	/** Remove this appender from the root logger and stop it. */
	void uninstall()
	{
		org.apache.logging.log4j.core.LoggerContext ctx =
				(org.apache.logging.log4j.core.LoggerContext)
						org.apache.logging.log4j.LogManager.getContext(false);
		ctx.getConfiguration().getRootLogger().removeAppender(getName());
		ctx.updateLoggers();
		stop();
	}
}
