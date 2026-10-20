package org.rbxslicer.printer.manager;

import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * Per-printer runtime-state poll sequence, run each tick by {@link PrinterStatePollService}.
 *
 * <p>Sends {@code STATUS_REQUEST} on the printer's {@link PrinterCommsChannel} — which serializes
 * this with any user command, so it can never race the port. Head/reel EEPROM reads (which carry
 * identity, not just presence) are issued only on a presence transition; otherwise the previous
 * snapshot's head/reel identity is carried forward.
 *
 * <p>A successful poll also doubles as this printer's liveness signal — recorded via
 * {@link RegisteredPrinter#recordPollSuccess}/{@link RegisteredPrinter#recordPollFailure} — since a
 * completed {@code STATUS_REQUEST} round trip already proves the printer responded; there is no
 * separate heartbeat probe. This method itself never changes {@link ConnectionStatus} —
 * {@link PrinterStatePollService} is what turns a run of recorded failures into a disconnect
 * decision, the same way the heartbeat it replaced was the sole owner of that call.
 */
final class PrinterStatePoll
{
	private static final Logger LOGGER = LogManager.getLogger();

	private PrinterStatePoll() {}

	/**
	 * Polls {@code printer} for fresh runtime state and applies it via {@code fxDispatcher} on
	 * success. Fire-and-forget — does not block the caller.
	 *
	 * <p>Skips this tick if a previous poll for the same printer is still in flight
	 * ({@link RegisteredPrinter#beginPoll()}) — otherwise a printer whose exchange latency exceeds
	 * the poll period would pile up sends on its channel faster than they drain.
	 *
	 * @param printer     a {@code CONNECTED} tracked printer
	 * @param fxDispatcher marshals the resulting {@link RegisteredPrinter#updateState} call onto
	 *                     the JavaFX Application Thread
	 * @param printHeads  resolves a head's type code to its {@code RbxPrintHead} definition
	 * @param now         the clock {@link PrinterStatePollService} was constructed with; sampled
	 *                    once when the result is applied, not at send time
	 */
	static void poll(RegisteredPrinter printer, Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads,
			LongSupplier now)
	{
		poll(printer, fxDispatcher, printHeads, now, (p, reelNumber, eeprom) -> {});
	}

	/**
	 * As {@link #poll(RegisteredPrinter, Consumer, PrintHeadLibraryManager, LongSupplier)}, also
	 * handing {@code onReelRead} each reel EEPROM actually read this tick (not a carried-forward
	 * one), via {@code fxDispatcher} — after the poll's own state update.
	 */
	static void poll(RegisteredPrinter printer, Consumer<Runnable> fxDispatcher, PrintHeadLibraryManager printHeads,
			LongSupplier now, ReelReadObserver onReelRead)
	{
		if (!printer.beginPoll())
		{
			LOGGER.debug("State poll skipped for {} — previous poll still in flight", printer.getIdentity());
			return;
		}

		PrinterCommsChannel channel = printer.getChannel();
		long epochAtStart = printer.commandEpoch();

		// The firmware treats a host that hasn't sent REPORT_ERRORS within ~5s as disconnected, which
		// changes which errors pause a running print (docs/robox-serial-protocol.md). Legacy sent it
		// every poll. A Root runs its own poll against its printer, so only a direct USB link needs it.
		if (printer.getType() == ConnectionType.USB)
			channel.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.REPORT_ERRORS))
					.whenComplete((rx, ex) -> logReportedErrors(printer, rx, ex));

		channel.send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.STATUS_REQUEST))
				.thenCompose(rx -> composeState(printer, rx, printHeads, fxDispatcher, onReelRead))
				.whenComplete((newState, ex) ->
				{
					try
					{
						if (ex != null)
						{
							LOGGER.debug("State poll failed for {}: {}", printer.getIdentity(),
									PrinterCommsChannel.unwrap(ex).getMessage());
							printer.recordPollFailure();
							return;
						}
						if (newState == null)
						{
							LOGGER.debug("State poll for {} returned no status", printer.getIdentity());
							printer.recordPollFailure();
							return;
						}

						long nowMillis = now.getAsLong();
						printer.recordPollSuccess(nowMillis);
						fxDispatcher.accept(() -> printer.updateState(newState, nowMillis, epochAtStart));
					}
					finally
					{
						printer.endPoll();
					}
				});
	}

	/**
	 * Logs firmware errors a {@code REPORT_ERRORS} reply carries. Deliberately does not reset them
	 * ({@code RESET_ERRORS}) or surface them: a host UI for firmware errors is not built, and
	 * clearing one unseen would hide it.
	 */
	private static void logReportedErrors(RegisteredPrinter printer, RoboxRxPacket rx, Throwable ex)
	{
		if (ex != null)
			LOGGER.debug("REPORT_ERRORS failed for {}: {}", printer.getIdentity(),
					PrinterCommsChannel.unwrap(ex).getMessage());
		else if (rx instanceof AckResponse ack && ack.isError())
			LOGGER.debug("Firmware errors on {}: {}", printer.getIdentity(), ack.getFirmwareErrors());
	}

	private static CompletableFuture<PrinterState> composeState(RegisteredPrinter printer, RoboxRxPacket rx,
			PrintHeadLibraryManager printHeads, Consumer<Runnable> fxDispatcher,
			ReelReadObserver onReelRead)
	{
		if (!(rx instanceof StatusResponse status))
			return CompletableFuture.completedFuture(null);

		// A remembered (restored / pre-disconnect) head or reel is not evidence of what is in the
		// printer now — treat it as unknown so the EEPROM is actually re-read.
		PrinterState previous = printer.isLoadedUnverified() ? PrinterState.UNKNOWN : printer.getState();

		// A print just ended: the firmware has decremented the reels' remaining length, so re-read them.
		boolean printJustEnded = isJobRunning(previous.getRunningPrintJobID())
				&& !isJobRunning(status.getRunningPrintJobID());
		ReelState previousReel0 = printJustEnded ? ReelState.absent(0) : previous.getReel0();
		ReelState previousReel1 = printJustEnded ? ReelState.absent(1) : previous.getReel1();

		CompletableFuture<HeadState> headFuture = resolveHead(printer, status, previous.getHead(), printHeads);
		CompletableFuture<ReelState> reel0Future =
				resolveReel(printer, 0, status.getReelEEPROMState(0), previousReel0, fxDispatcher, onReelRead);
		CompletableFuture<ReelState> reel1Future =
				resolveReel(printer, 1, status.getReelEEPROMState(1), previousReel1, fxDispatcher, onReelRead);

		return headFuture
				.thenCombine(reel0Future, HeadAndReel0::new)
				.thenCombine(reel1Future, (headAndReel0, reel1) ->
						PrinterState.fromStatusResponse(status, headAndReel0.head, headAndReel0.reel0, reel1));
	}

	private static boolean isJobRunning(String jobId)
	{
		return jobId != null && !jobId.isBlank();
	}

	private record HeadAndReel0(HeadState head, ReelState reel0) {}

	/**
	 * Builds the state a pushed {@code snapshot} describes — the same result a poll would have
	 * assembled from the same packets, without the channel round trips.
	 */
	static PrinterState fromSnapshot(RegisteredPrinter printer, PrinterStateSnapshot snapshot,
			PrintHeadLibraryManager printHeads)
	{
		HeadState head = snapshot.head() == null ? HeadState.ABSENT : headStateFrom(printer, snapshot.head(), printHeads);
		ReelState reel0 = snapshot.reel0() == null ? ReelState.absent(0) : reelStateFrom(0, snapshot.reel0());
		ReelState reel1 = snapshot.reel1() == null ? ReelState.absent(1) : reelStateFrom(1, snapshot.reel1());
		return PrinterState.fromStatusResponse(snapshot.status(), head, reel0, reel1);
	}

	private static HeadState headStateFrom(RegisteredPrinter printer, HeadEEPROMDataResponse head,
			PrintHeadLibraryManager printHeads)
	{
		String typeCode = head.getHeadTypeCode();
		boolean compatible = printer.getDefinition()
				.map(def -> def.getCompatibleHeads().contains(typeCode))
				.orElse(false);
		RbxPrintHead resolved = printHeads.findById(typeCode).orElse(null);
		return new HeadState(EEPROMState.PROGRAMMED, typeCode, head.getUniqueID(), compatible, resolved);
	}

	private static ReelState reelStateFrom(int reelNumber, ReelEEPROMDataResponse reel)
	{
		return new ReelState(reelNumber, EEPROMState.PROGRAMMED, reel.getFilamentID(),
				reel.getMaterialType(), reel.getFriendlyName(), reel.getDisplayColourHex(),
				reel.getRemainingFilament());
	}

	private static CompletableFuture<HeadState> resolveHead(RegisteredPrinter printer, StatusResponse status,
			HeadState previous, PrintHeadLibraryManager printHeads)
	{
		if (status.getHeadEEPROMState() != EEPROMState.PROGRAMMED)
			return CompletableFuture.completedFuture(HeadState.ABSENT);

		// Already known from a prior poll — no need to re-read the EEPROM every tick.
		if (previous.getEepromState() == EEPROMState.PROGRAMMED && !previous.getTypeCode().isEmpty())
			return CompletableFuture.completedFuture(previous);

		return printer.getChannel().send(RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.READ_HEAD_EEPROM))
				.thenApply(headRx ->
				{
					if (!(headRx instanceof HeadEEPROMDataResponse head))
						return HeadState.ABSENT;
					return headStateFrom(printer, head, printHeads);
				})
				.exceptionally(ex ->
				{
					LOGGER.debug("Head EEPROM read failed for {}: {}", printer.getIdentity(),
							PrinterCommsChannel.unwrap(ex).getMessage());
					return previous;
				});
	}

	private static CompletableFuture<ReelState> resolveReel(RegisteredPrinter printer, int reelNumber,
			EEPROMState eepromState, ReelState previous, Consumer<Runnable> fxDispatcher,
			ReelReadObserver onReelRead)
	{
		if (eepromState != EEPROMState.PROGRAMMED)
			return CompletableFuture.completedFuture(ReelState.absent(reelNumber));

		// Already known from a prior poll — no need to re-read the EEPROM every tick.
		if (previous.getEepromState() == EEPROMState.PROGRAMMED && !previous.getFilamentId().isEmpty())
			return CompletableFuture.completedFuture(previous);

		TxPacketTypeEnum readType =
				reelNumber == 0 ? TxPacketTypeEnum.READ_REEL_0_EEPROM : TxPacketTypeEnum.READ_REEL_1_EEPROM;

		return printer.getChannel().send(RoboxTxPacketFactory.createPacket(readType))
				.thenApply(reelRx ->
				{
					if (!(reelRx instanceof ReelEEPROMDataResponse reel))
						return ReelState.absent(reelNumber);

					fxDispatcher.accept(() -> onReelRead.onReelRead(printer, reelNumber, reel));
					return reelStateFrom(reelNumber, reel);
				})
				.exceptionally(ex ->
				{
					LOGGER.debug("Reel {} EEPROM read failed for {}: {}", reelNumber, printer.getIdentity(),
							PrinterCommsChannel.unwrap(ex).getMessage());
					return previous;
				});
	}
}
