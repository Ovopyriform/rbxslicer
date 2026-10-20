package org.rbxslicer.browser;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.NoSuchElementException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import org.cef.callback.CefQueryCallback;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.manager.PrinterConnectionException;

/**
 * How {@link AppBridge#replyWhenDone} turns the end of a printer operation (a print send, a cancel)
 * into the bridge's reply: a user-actionable condition is a 409 the UI shows, a missing thing a 404,
 * anything unexpected a 500.
 */
class AppBridgeReplyTest
{
	private final CefQueryCallback callback = mock(CefQueryCallback.class);

	@Test
	void success_repliesWithAnEmptyObject()
	{
		AppBridge.replyWhenDone(callback, "op", null);

		verify(callback).success("{}");
	}

	@Test
	void aTransferTheUserCancelled_is409WithAPlainMessage()
	{
		AppBridge.replyWhenDone(callback, "op", new CompletionException(new CancellationException("job 123 cancelled")));

		verify(callback).failure(409, "The print was cancelled");
	}

	@Test
	void aRootThatCannotBeReached_is409WithItsOwnMessage()
	{
		AppBridge.replyWhenDone(callback, "op", new CompletionException(
				new PrinterConnectionException("Root at 10.0.0.5 unreachable when asked to start print job")));

		verify(callback).failure(409, "Root at 10.0.0.5 unreachable when asked to start print job");
	}

	@Test
	void aPrinterThatNeverSettled_is409()
	{
		AppBridge.replyWhenDone(callback, "op", new CompletionException(new TimeoutException("Printer did not go idle")));

		verify(callback).failure(409, "Printer did not go idle");
	}

	@Test
	void aRefusal_isMappedLikeEveryOtherPrinterCommand()
	{
		AppBridge.replyWhenDone(callback, "op", new IllegalStateException("Printer is not idle"));
		AppBridge.replyWhenDone(callback, "op", new NoSuchElementException("No printer selected"));
		AppBridge.replyWhenDone(callback, "op", new IllegalArgumentException("bad payload"));

		verify(callback).failure(409, "Printer is not idle");
		verify(callback).failure(404, "No printer selected");
		verify(callback).failure(400, "bad payload");
	}

	@Test
	void anythingUnexpected_is500()
	{
		AppBridge.replyWhenDone(callback, "op", new CompletionException(new NullPointerException("boom")));

		verify(callback).failure(500, "boom");
	}
}
