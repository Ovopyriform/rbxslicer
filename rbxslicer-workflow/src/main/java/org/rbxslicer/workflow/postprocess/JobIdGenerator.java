package org.rbxslicer.workflow.postprocess;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * A 16-digit numeric job id, matching legacy's {@code SystemUtils.generate16DigitID()} shape
 * (used there both as the real print-job UUID and, incidentally, as the source of
 * {@code PostProcessor}'s per-close audit-comment ids). Every digit is randomly generated
 * (leading digit non-zero, so the result is always exactly 16 characters).
 */
public final class JobIdGenerator
{
	private JobIdGenerator()
	{
	}

	public static String generate()
	{
		long first = 1 + ThreadLocalRandom.current().nextInt(9);
		StringBuilder id = new StringBuilder(16).append(first);
		for (int i = 1; i < 16; i++)
			id.append(ThreadLocalRandom.current().nextInt(10));
		return id.toString();
	}

	/** {@code PostProcessor}'s {@code idGenerator} constructor argument — random in production. */
	public static Supplier<String> asSupplier()
	{
		return JobIdGenerator::generate;
	}
}
