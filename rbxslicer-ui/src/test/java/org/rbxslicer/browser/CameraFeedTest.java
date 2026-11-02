package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link CameraFeed}: what it takes, when, and what it tells the page. The scheduler is a mock
 * and {@link CameraFeed#tick()} is called by hand, so no test waits out the five seconds.
 */
@ExtendWith(MockitoExtension.class)
class CameraFeedTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Mock private PrinterSubsystem subsystem;
	@Mock private ScheduledExecutorService scheduler;
	@Mock private ScheduledFuture<?> schedule;
	@Mock private RegisteredPrinter printer;
	@Mock private RegisteredPrinter otherPrinter;

	private final List<String> pushes = new ArrayList<>();
	private Optional<RegisteredPrinter> active;
	private CameraFeed feed;

	@BeforeEach
	void setUp()
	{
		lenient().when(printer.getIdentity()).thenReturn("0001");
		lenient().when(otherPrinter.getIdentity()).thenReturn("0002");
		lenient().doReturn(schedule).when(scheduler).scheduleWithFixedDelay(any(), anyLong(), anyLong(), any());
		active = Optional.of(printer);
		feed = new CameraFeed(() -> active, subsystem, pushes::add, scheduler);
	}

	private JsonNode lastPush() throws IOException
	{
		return MAPPER.readTree(pushes.get(pushes.size() - 1));
	}

	// -------------------------------------------------------------------------
	// Schedule
	// -------------------------------------------------------------------------

	@Test
	void start_takesTheFirstSnapshotAtOnce_thenFiveSecondsAfterEachOneFinishes()
	{
		feed.start();

		// Fixed *delay*, not rate: a snapshot slower than the period never overlaps the next one.
		verify(scheduler).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(5L), eq(TimeUnit.SECONDS));
	}

	@Test
	void start_isIdempotent()
	{
		feed.start();
		feed.start();

		verify(scheduler, times(1)).scheduleWithFixedDelay(any(), anyLong(), anyLong(), any());
	}

	@Test
	void tick_whenNotStarted_takesNothing()
	{
		feed.tick();

		verifyNoInteractions(subsystem);
		assertThat(pushes).isEmpty();
	}

	@Test
	void tick_withNoActivePrinter_takesNothing()
	{
		active = Optional.empty();
		feed.start();

		feed.tick();

		verifyNoInteractions(subsystem);
		assertThat(pushes).isEmpty();
	}

	// -------------------------------------------------------------------------
	// A snapshot
	// -------------------------------------------------------------------------

	@Test
	void tick_asksFor1080p_keepsTheJpeg_andPushesANoticeWithNoPixelsInIt() throws Exception
	{
		byte[] jpeg = { (byte) 0xFF, (byte) 0xD8, 1, 2, 3 };
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenReturn(jpeg);
		feed.start();

		feed.tick();

		assertThat(feed.frame("0001")).isSameAs(jpeg);
		JsonNode frame = lastPush().get("cameraFrame");
		assertThat(frame.get("identity").asText()).isEqualTo("0001");
		assertThat(frame.get("rev").asLong()).isEqualTo(1);
		assertThat(frame.get("capturedAt").asLong()).isPositive();
		assertThat(frame.has("error")).isFalse();
		// The picture goes over app://printer-camera, never the JSON bridge.
		assertThat(frame.size()).isEqualTo(3);
	}

	@Test
	void tick_eachSnapshotGetsANewRev_soThePageFetchesItRatherThanReusingTheLast() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenReturn(new byte[] { 1 }, new byte[] { 2 });
		feed.start();

		feed.tick();
		long first = lastPush().get("cameraFrame").get("rev").asLong();
		feed.tick();
		long second = lastPush().get("cameraFrame").get("rev").asLong();

		assertThat(second).isGreaterThan(first);
		assertThat(feed.frame("0001")).containsExactly(2);
	}

	@Test
	void tick_followsTheActivePrinter_keepingEachPrintersOwnFrame() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenReturn(new byte[] { 1 });
		when(subsystem.takeCameraSnapshot(otherPrinter, 1920, 1080)).thenReturn(new byte[] { 2 });
		feed.start();

		feed.tick();
		active = Optional.of(otherPrinter);
		feed.tick();

		assertThat(feed.frame("0001")).containsExactly(1);
		assertThat(feed.frame("0002")).containsExactly(2);
		assertThat(lastPush().get("cameraFrame").get("identity").asText()).isEqualTo("0002");
	}

	// -------------------------------------------------------------------------
	// Failure
	// -------------------------------------------------------------------------

	@Test
	void tick_aFailureKeepsTheLastGoodFrame_andPushesTheErrorBesideItsRev() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080))
				.thenReturn(new byte[] { 1 })
				.thenThrow(new IOException("Root refused"));
		feed.start();

		feed.tick();
		feed.tick();

		assertThat(feed.frame("0001")).containsExactly(1);
		JsonNode frame = lastPush().get("cameraFrame");
		assertThat(frame.get("error").asText()).isEqualTo("Root refused");
		// The page keeps showing the last good picture, so the error notice still names it.
		assertThat(frame.get("rev").asLong()).isEqualTo(1);
	}

	@Test
	void tick_aFirstSnapshotThatFailsPushesTheErrorWithNoRev() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenThrow(new IOException("camera gone"));
		feed.start();

		feed.tick();

		assertThat(feed.frame("0001")).isNull();
		JsonNode frame = lastPush().get("cameraFrame");
		assertThat(frame.get("error").asText()).isEqualTo("camera gone");
		assertThat(frame.has("rev")).isFalse();
	}

	@Test
	void tick_aPrinterWithNoCamera_isAnErrorNotice() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080))
				.thenThrow(new IllegalStateException("Printer 0001 has no camera"));
		feed.start();

		feed.tick();

		assertThat(lastPush().get("cameraFrame").get("error").asText()).contains("no camera");
	}

	@Test
	void tick_neverLetsAnExceptionOut_becauseThatWouldSilentlyEndTheSchedule() throws Exception
	{
		// scheduleWithFixedDelay cancels every later run once a run throws.
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080))
				.thenThrow(new NullPointerException())
				.thenReturn(new byte[] { 7 });
		feed.start();

		feed.tick(); // must not throw
		feed.tick();

		assertThat(feed.frame("0001")).containsExactly(7);
	}

	// -------------------------------------------------------------------------
	// Stop
	// -------------------------------------------------------------------------

	@Test
	void stop_cancelsTheSchedule_forgetsEveryFrame_andTellsThePageThereIsNone() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenReturn(new byte[] { 1 });
		feed.start();
		feed.tick();

		feed.stop();

		verify(schedule).cancel(false);
		// A later open must never show a minutes-old picture as if it were current.
		assertThat(feed.frame("0001")).isNull();
		assertThat(pushes.get(pushes.size() - 1)).isEqualTo("{\"cameraFrame\":null}");
	}

	@Test
	void stop_isIdempotent_andPushesNothingWhenNotRunning()
	{
		feed.stop();
		assertThat(pushes).isEmpty();

		feed.start();
		feed.stop();
		feed.stop();

		assertThat(pushes).hasSize(1);
		verify(schedule, times(1)).cancel(false);
	}

	@Test
	void aSnapshotThatLandsAfterStop_isDropped() throws Exception
	{
		// The Root call blocks for seconds; the page can leave the tab meanwhile.
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenAnswer(invocation ->
		{
			feed.stop();
			return new byte[] { 1 };
		});
		feed.start();

		feed.tick();

		assertThat(feed.frame("0001")).isNull();
		assertThat(pushes).containsExactly("{\"cameraFrame\":null}");
	}

	@Test
	void aSnapshotStartedBeforeAStopAndRestart_isDropped_notMistakenForTheNewRuns() throws Exception
	{
		when(subsystem.takeCameraSnapshot(printer, 1920, 1080)).thenAnswer(invocation ->
		{
			feed.stop();
			feed.start();
			return new byte[] { 1 };
		});
		feed.start();

		feed.tick();

		assertThat(feed.frame("0001")).isNull();
	}

	@Test
	void shutdown_stopsTheFeedAndItsThread()
	{
		feed.start();

		feed.shutdown();

		verify(schedule).cancel(false);
		verify(scheduler).shutdownNow();
	}
}
