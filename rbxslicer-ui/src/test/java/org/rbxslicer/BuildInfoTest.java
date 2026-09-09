package org.rbxslicer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code build-info.properties} is Maven-filtered before tests run (resources phase precedes
 * test phase), so these assert against the real filtered values rather than a fake resource —
 * the thing actually worth pinning down is that filtering happened at all (no literal
 * {@code ${...}} left unresolved) and that a missing/unreadable resource can never surface as an
 * exception to a caller, since {@link AboutDialog} treats these as purely decorative.
 */
class BuildInfoTest
{
	@Test
	void versionIsFilteredFromProjectVersion()
	{
		assertThat(BuildInfo.version()).isNotBlank().doesNotContain("${");
	}

	@Test
	void buildIsFilteredFromTheBuildTimestamp()
	{
		assertThat(BuildInfo.build()).isNotBlank().doesNotContain("${");
	}

	@Test
	void curaEngineVersionIsFilteredFromThePinnedRef()
	{
		assertThat(BuildInfo.curaEngineVersion()).isNotBlank().doesNotContain("${");
	}
}
