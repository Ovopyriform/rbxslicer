package org.rbxslicer.workflow.postprocess;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class JobIdGeneratorTest
{
	@Test
	void generatesA16DigitIdWithNoLeadingZero()
	{
		String id = JobIdGenerator.generate();

		assertThat(id).hasSize(16);
		assertThat(id).matches("[1-9][0-9]{15}");
	}

	@Test
	void repeatedCallsAreNotAllIdentical()
	{
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < 20; i++)
			ids.add(JobIdGenerator.generate());

		assertThat(ids.size()).isGreaterThan(1);
	}

	@Test
	void supplierProducesValidIds()
	{
		assertThat(JobIdGenerator.asSupplier().get()).matches("[1-9][0-9]{15}");
	}
}
