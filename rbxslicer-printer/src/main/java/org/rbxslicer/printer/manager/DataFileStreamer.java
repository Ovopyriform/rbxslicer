package org.rbxslicer.printer.manager;

import java.util.Iterator;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;

/**
 * Streams gcode to a printer as a data file: a start packet carrying the job id, the cleaned
 * gcode in {@link #CHUNK_SIZE}-character {@code DATA_FILE_CHUNK}s, then an
 * {@code END_OF_DATA_FILE} carrying the remainder. Does <em>not</em> send {@code INITIATE_PRINT} —
 * the caller does, once this future completes, so it can record the commanded job id alongside.
 *
 * <p>Lines are read lazily from an {@link Iterator}, one chunk's worth ahead, so a large print
 * file is never held in memory. Each packet is submitted only after the previous one's ack, via
 * {@link PrinterCommsChannel#send}, so the channel's status polls keep interleaving with the
 * transfer.
 *
 * <p>Line cleaning matches legacy {@code SystemUtils.cleanGCodeForTransmission}: drop a {@code ;}
 * comment, strip surrounding whitespace, skip what's left if empty, terminate with {@code \r}.
 * Legacy's last-line detection depended on a pre-counted line total matching what was actually
 * sent (a mismatch silently dropped the final buffer); looking one chunk ahead here removes that
 * dependency.
 *
 * <p>The final packet is always an {@code END_OF_DATA_FILE}, including when the data ends exactly
 * on a {@link #CHUNK_SIZE} boundary (it then carries a full 512 characters, as legacy did).
 */
final class DataFileStreamer
{
	/** Characters per {@code DATA_FILE_CHUNK} payload — the firmware's receive buffer size. */
	static final int CHUNK_SIZE = 512;

	private final PrinterCommsChannel channel;
	private final String description;
	private final Iterator<String> lines;
	private final int totalLines;
	private final BooleanSupplier cancelled;
	private final DoubleConsumer progress;
	private final StringBuilder buffer = new StringBuilder();

	private int linesConsumed;

	private DataFileStreamer(PrinterCommsChannel channel, String description, Iterator<String> lines,
			int totalLines, BooleanSupplier cancelled, DoubleConsumer progress)
	{
		this.channel = channel;
		this.description = description;
		this.lines = lines;
		this.totalLines = totalLines;
		this.cancelled = cancelled;
		this.progress = progress;
	}

	/**
	 * Starts streaming.
	 *
	 * @param startType  {@code START_OF_DATA_FILE} (a macro) or {@code SEND_PRINT_FILE_START} (a
	 *                   reprintable print job)
	 * @param description what this transfer is, for error messages (e.g. {@code "print job 123"})
	 * @param lines      the gcode, one element per line; comments and blank lines are dropped
	 * @param totalLines how many elements {@code lines} will yield, for progress; {@code 0} if unknown
	 * @param cancelled  polled before every packet; once {@code true} the future fails with a
	 *                   {@link CancellationException} and nothing further is sent
	 * @param progress   receives the fraction of {@code lines} consumed (0..1) after each chunk;
	 *                   called on the channel's thread
	 * @return completes after the printer acked the {@code END_OF_DATA_FILE}; fails if any ack
	 *         carries a firmware error
	 * @throws IllegalArgumentException (synchronously) if {@code lines} holds no executable gcode
	 */
	static CompletableFuture<Void> stream(PrinterCommsChannel channel, TxPacketTypeEnum startType, String jobId,
			String description, Iterator<String> lines, int totalLines, BooleanSupplier cancelled,
			DoubleConsumer progress)
	{
		DataFileStreamer streamer = new DataFileStreamer(channel, description, lines, totalLines, cancelled,
				progress);
		streamer.fill();
		if (streamer.buffer.length() == 0)
			throw new IllegalArgumentException(description + " has no executable gcode");

		RoboxTxPacket start = RoboxTxPacketFactory.createPacket(startType);
		start.setMessagePayload(jobId);
		return PrinterSubsystem.sendAcked(channel, start, "start " + description)
				.thenCompose(ignored -> streamer.sendNext(0));
	}

	/**
	 * Reads lines until the buffer holds more than one chunk (so the next chunk is known not to be
	 * the last) or the input is exhausted.
	 */
	private void fill()
	{
		while (buffer.length() <= CHUNK_SIZE && lines.hasNext())
		{
			String cleaned = lines.next().replaceFirst(";.*$", "").strip();
			linesConsumed++;
			if (!cleaned.isEmpty())
				buffer.append(cleaned).append('\r');
		}
	}

	private CompletableFuture<Void> sendNext(int sequence)
	{
		if (cancelled.getAsBoolean())
			return CompletableFuture.failedFuture(new CancellationException(description + " cancelled"));

		boolean last = buffer.length() <= CHUNK_SIZE;
		String payload = last ? buffer.toString() : buffer.substring(0, CHUNK_SIZE);
		buffer.delete(0, payload.length());

		RoboxTxPacket packet = RoboxTxPacketFactory
				.createPacket(last ? TxPacketTypeEnum.END_OF_DATA_FILE : TxPacketTypeEnum.DATA_FILE_CHUNK);
		packet.setMessagePayload(payload);
		packet.setSequenceNumber(sequence);

		return PrinterSubsystem.sendAcked(channel, packet, "send " + description + " chunk " + sequence)
				.thenCompose(ignored ->
				{
					if (totalLines > 0)
						progress.accept(Math.min(1.0, (double) linesConsumed / totalLines));
					if (last)
						return CompletableFuture.<Void>completedFuture(null);
					fill();
					return sendNext(sequence + 1);
				});
	}
}
