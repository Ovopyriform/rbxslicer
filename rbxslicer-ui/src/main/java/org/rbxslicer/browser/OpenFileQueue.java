package org.rbxslicer.browser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * Files the OS asked the application to open — macOS's open-file event, a Windows/Linux launch
 * argument, or a second launch forwarded by {@link org.rbxslicer.shell.SingleInstance} — held until the page can
 * take them.
 *
 * <p>The OS can deliver a file before there is a window, let alone a page with a bridge, so
 * nothing is pushed until {@link #setSink} is called (the bridge handshake does that, see
 * {@code BrowserPanel#bridgeReady}). From then on files go straight through. Only existing regular
 * files are kept: a dropped or deleted path has nothing to open.
 *
 * <p>Thread-safe: the AppKit thread, the single-instance listener and the Swing EDT all add.
 */
public final class OpenFileQueue
{
	private final List<Path> pending = new ArrayList<>();
	private Consumer<List<Path>> sink;

	/** Adds files; delivered now if a sink is set, else held for it. Non-files are dropped. */
	public synchronized void add(Collection<Path> files)
	{
		List<Path> existing = files.stream()
			.map(path -> path.toAbsolutePath())
			.filter(Files::isRegularFile)
			.toList();
		if (existing.isEmpty())
			return;

		if (sink == null)
		{
			pending.addAll(existing);
			return;
		}
		sink.accept(existing);
	}

	/** Sets where files go and delivers everything held so far, in the order it arrived. */
	public synchronized void setSink(Consumer<List<Path>> sink)
	{
		this.sink = sink;
		if (pending.isEmpty())
			return;

		List<Path> held = List.copyOf(pending);
		pending.clear();
		sink.accept(held);
	}
}
