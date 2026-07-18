package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Collections;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;

/**
 * Unit tests for {@link PrinterCommsChannel} — the class {@link PrinterHeartbeatTask},
 * {@link PrinterStatePoll}, and {@link PrinterManager} rely on to serialize all I/O to a printer
 * onto one dedicated thread.
 */
class PrinterCommsChannelTest
{
	private ExecutorService executor;

	@AfterEach
	void tearDown()
	{
		if (executor != null)
			executor.shutdownNow();
	}

	@Test
	void allOperationsRunOnTheSameDedicatedThread() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		List<String> threadNames = Collections.synchronizedList(new ArrayList<>());

		org.mockito.Mockito.doAnswer(inv ->
		{
			threadNames.add(Thread.currentThread().getName());
			return null;
		}).when(conn).open();
		when(conn.isAlive()).thenAnswer(inv ->
		{
			threadNames.add(Thread.currentThread().getName());
			return true;
		});
		when(conn.send(any())).thenAnswer(inv ->
		{
			threadNames.add(Thread.currentThread().getName());
			return mock(RoboxRxPacket.class);
		});

		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		channel.open().get(2, TimeUnit.SECONDS);
		channel.isAlive().get(2, TimeUnit.SECONDS);
		channel.send(mock(RoboxTxPacket.class)).get(2, TimeUnit.SECONDS);

		assertThat(threadNames).hasSize(3);
		Set<String> distinct = new HashSet<>(threadNames);
		assertThat(distinct).as("every op ran on the same channel thread").hasSize(1);
	}

	@Test
	void secondSendWaitsForFirstToFinish_provingSerialization() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		RoboxTxPacket tx1 = mock(RoboxTxPacket.class);
		RoboxTxPacket tx2 = mock(RoboxTxPacket.class);
		RoboxRxPacket rx1 = mock(RoboxRxPacket.class);
		RoboxRxPacket rx2 = mock(RoboxRxPacket.class);

		CountDownLatch firstEntered = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);

		when(conn.send(tx1)).thenAnswer(inv ->
		{
			firstEntered.countDown();
			releaseFirst.await(2, TimeUnit.SECONDS);
			return rx1;
		});
		when(conn.send(tx2)).thenReturn(rx2);

		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		CompletableFuture<RoboxRxPacket> f1 = channel.send(tx1);
		assertThat(firstEntered.await(2, TimeUnit.SECONDS)).isTrue();

		// f1 is still blocked inside connection.send() — on a single-thread executor, f2's task
		// cannot even start yet, so it must still be incomplete.
		CompletableFuture<RoboxRxPacket> f2 = channel.send(tx2);
		assertThat(f2.isDone()).isFalse();

		releaseFirst.countDown();

		assertThat(f1.get(2, TimeUnit.SECONDS)).isSameAs(rx1);
		assertThat(f2.get(2, TimeUnit.SECONDS)).isSameAs(rx2);
	}

	@Test
	void openFailure_surfacesAsExceptionalFuture() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		PrinterConnectionException boom = new PrinterConnectionException("port busy");
		doThrow(boom).when(conn).open();

		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		CompletableFuture<Void> future = channel.open();
		assertThatThrownBy(future::join)
				.isInstanceOf(CompletionException.class)
				.hasCause(boom);
	}

	@Test
	void sendFailure_surfacesAsExceptionalFuture() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		PrinterConnectionException boom = new PrinterConnectionException("timeout");
		when(conn.send(any())).thenThrow(boom);

		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		CompletableFuture<RoboxRxPacket> future = channel.send(mock(RoboxTxPacket.class));
		assertThatThrownBy(future::join)
				.isInstanceOf(CompletionException.class)
				.hasCause(boom);
	}

	@Test
	void getType_isPureAccessor_noExecutorNeeded()
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.getType()).thenReturn(ConnectionType.USB);

		executor = Executors.newSingleThreadExecutor();
		executor.shutdown(); // already shut down — proves getType() never touches the executor
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		assertThat(channel.getType()).isEqualTo(ConnectionType.USB);
	}

	@Test
	void shutdown_stopsTheExecutor() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		channel.shutdown();

		assertThat(executor.awaitTermination(2, TimeUnit.SECONDS)).isTrue();
	}

	@Test
	void submitAfterShutdown_returnsFailedFutureInsteadOfThrowingSynchronously() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		executor = Executors.newSingleThreadExecutor();
		PrinterCommsChannel channel = new PrinterCommsChannel(conn, executor);

		channel.shutdown();
		executor.awaitTermination(2, TimeUnit.SECONDS);

		// Must not throw RejectedExecutionException synchronously to the caller — a shutdown race
		// (PrinterManager.stop() vs. an in-flight submitConnect/submitClose) should surface as a
		// failed future that callers' .exceptionally()/.whenComplete() can observe normally.
		CompletableFuture<Void> future = channel.closeAsync();
		assertThatThrownBy(future::join).isInstanceOf(java.util.concurrent.CompletionException.class)
				.hasCauseInstanceOf(java.util.concurrent.RejectedExecutionException.class);
	}

	@Test
	void unwrap_recoversOriginalCauseFromCompletionException()
	{
		PrinterConnectionException original = new PrinterConnectionException("boom");
		CompletionException wrapped = new CompletionException(original);

		assertThat(PrinterCommsChannel.unwrap(wrapped)).isSameAs(original);
	}

	@Test
	void unwrap_returnsSameExceptionWhenNotWrapped()
	{
		RuntimeException plain = new RuntimeException("boom");

		assertThat(PrinterCommsChannel.unwrap(plain)).isSameAs(plain);
	}
}
