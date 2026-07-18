package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MaterialTypeTest
{
	@Test
	void fromCodeResolvesKnownCode()
	{
		assertThat(MaterialType.fromCode("PTG")).isEqualTo(MaterialType.PTG);
		assertThat(MaterialType.fromCode("PTG").getFriendlyName()).isEqualTo("PETG");
	}

	@Test
	void fromCodeFallsBackToSpecialForUnknownCode()
	{
		assertThat(MaterialType.fromCode("NOT_A_REAL_CODE")).isEqualTo(MaterialType.SPC);
	}

	@Test
	void fromCodeFallsBackToSpecialForNull()
	{
		assertThat(MaterialType.fromCode(null)).isEqualTo(MaterialType.SPC);
	}
}
