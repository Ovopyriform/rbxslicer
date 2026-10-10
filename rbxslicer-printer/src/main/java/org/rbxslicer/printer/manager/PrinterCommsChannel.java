package org.rbxslicer.printer.manager;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Serializes all I/O to a single printer's {@link IPrinterConnection} onto one dedicated thread.
 *
 * <p>A Robox connection — serial port or network session — is strictly request/response: only one
 * exchange may be in flight at a time. This class is the sole path to a printer's connection;
 * {@link RegisteredPrinter} holds a channel rather than the raw {@link IPrinterConnection} so no
 * caller can bypass serialization by invoking {@code send()} from an arbitrary thread.
 *
 * <p>Every method submits its blocking call to the channel's single-thread executor and returns a
 * {@link CompletableFuture}. Because the executor has exactly one thread, submitted work always
 * runs in submission order — a status poll and a user-initiated command interleave deterministically
 * rather than racing on the port. Checked {@link PrinterConnectionException}s from {@link #open()}
 * and {@link #send} surface as the future's exception, wrapped in {@link CompletionException}; use
 * {@link #unwrap(Throwable)} to recover the original cause.
 *
 * <p>Production channels run on a dedicated daemon thread (one per tracked printer); test channels
 * may use an inline executor so futures complete synchronously. See {@link PrinterManager}'s
 * constructors.
 */
public final class PrinterCommsChannel
{
	private final IPrinterConnection connection;
	private final ExecutorService executor;

	PrinterCommsChannel(IPrinterConnection connection, ExecutorService executor)
	{
		this.connection = connection;
		this.executor = executor;
	}

	/**
	 * @return a future that completes when {@link IPrinterConnection#open()} returns, or
	 *         exceptionally if it threw
	 */
	public CompletableFuture<Void> open()
	{
		return submit(() ->
		{
			try
			{
				connection.open();
				return null;
			}
			catch (PrinterConnectionException ex)
			{
				throw new CompletionException(ex);
			}
		});
	}

	/** @return a future that completes when {@link IPrinterConnection#close()} returns */
	public CompletableFuture<Void> closeAsync()
	{
		return submit(() ->
		{
			connection.close();
			return null;
		});
	}

	/** @return a future carrying the result of {@link IPrinterConnection#isAlive()} */
	public CompletableFuture<Boolean> isAlive()
	{
		return submit(connection::isAlive);
	}

	/**
	 * @param command the TX packet to send
	 * @return a future carrying the printer's response, or exceptionally if the exchange failed
	 */
	public CompletableFuture<RoboxRxPacket> send(RoboxTxPacket command)
	{
		return submit(() ->
		{
			try
			{
				return connection.send(command);
			}
			catch (PrinterConnectionException ex)
			{
				throw new CompletionException(ex);
			}
		});
	}

	/**
	 * Submits {@code work} to the channel's executor, returning a failed future instead of
	 * throwing {@link RejectedExecutionException} synchronously — {@link #shutdown()} may race
	 * with an in-flight submit from {@link PrinterManager}, and callers only guard the returned
	 * future (e.g. via {@code exceptionally}), not a synchronous throw from the submit call itself.
	 */
	private <T> CompletableFuture<T> submit(Supplier<T> work)
	{
		try
		{
			return CompletableFuture.supplyAsync(work, executor);
		}
		catch (RejectedExecutionException ex)
		{
			return CompletableFuture.failedFuture(ex);
		}
	}

	/** @return the transport type; a pure accessor, safe to call from any thread */
	/** Package-private — lets {@link PrinterManager} reach a virtual printer's connection to reconfigure it. */
	IPrinterConnection getConnection()
	{
		return connection;
	}

	public ConnectionType getType()
	{
		return connection.getType();
	}

	/** Stops the channel's executor. Does not close the connection — call {@link #closeAsync()} first. */
	void shutdown()
	{
		executor.shutdown();
	}

	/**
	 * Recovers the original exception from a future produced by this channel, unwrapping the
	 * {@link CompletionException} applied by {@link #open()} / {@link #send}.
	 *
	 * @param ex the exception observed via a future callback (e.g. {@code whenComplete})
	 * @return {@code ex}'s cause if it is a {@link CompletionException} with one, else {@code ex}
	 */
	static Throwable unwrap(Throwable ex)
	{
		return (ex instanceof CompletionException && ex.getCause() != null) ? ex.getCause() : ex;
	}
}
