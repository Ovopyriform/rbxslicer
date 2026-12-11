package org.rbxslicer.shell;

import org.junit.jupiter.api.Test;
import org.rbxslicer.BuildInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Only {@link AboutDialog#renderHtml} is exercised — it's the one piece of this class with real
 * logic (template substitution); the rest is JCEF/JBR window plumbing that needs a real
 * displayable window and browser to test meaningfully, which this module doesn't otherwise
 * unit-test (Rule TE-3's territory, not TE-2's).
 */
class AboutDialogTest
{
	@Test
	void substitutesEveryPlaceholderWithARealValue()
	{
		String html = AboutDialog.renderHtml(38, "system");

		assertThat(html)
			.as("every {{placeholder}} in about.html must be substituted — a literal one left over"
				+ " means a new placeholder was added to the template without a matching replace()")
			.doesNotContain("{{");

		assertThat(html)
			.contains("rbxslicer")
			.contains(BuildInfo.version())
			.contains(BuildInfo.build())
			.contains(BuildInfo.curaEngineVersion());
	}

	@Test
	void topPadFlowsIntoTheBodyPadding()
	{
		assertThat(AboutDialog.renderHtml(38, "system")).contains("calc(38px + 10px)");
		assertThat(AboutDialog.renderHtml(0, "system")).contains("calc(0px + 10px)");
	}

	@Test
	void paletteFollowsTheAppThemeNotJustTheOs()
	{
		assertThat(AboutDialog.renderHtml(0, "dark")).contains("<html class=\"dark\">");
		assertThat(AboutDialog.renderHtml(0, "light")).contains("<html class=\"\">");
		assertThat(AboutDialog.renderHtml(0, "system")).contains("<html class=\"auto\">");
		assertThat(AboutDialog.renderHtml(0, "garbage"))
			.as("an unknown value falls back to following the OS, as theme.js does")
			.contains("<html class=\"auto\">");
	}
}
