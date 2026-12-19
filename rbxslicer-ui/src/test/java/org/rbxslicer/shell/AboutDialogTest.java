package org.rbxslicer.shell;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.BuildInfo;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Only {@link AboutDialog#renderHtml} and {@link AboutDialog#interceptNavigation} are exercised —
 * they're the pieces of this class with real logic; the rest is JCEF/JBR window plumbing that needs a real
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
	void licenseAndReleaseNotesLinkToTheRepositoryFiles()
	{
		String repo = "https://github.com/Ovopyriform/rbxslicer/blob/master/";

		assertThat(AboutDialog.renderHtml(0, "system"))
			.contains("<a href=\"" + repo + "LICENSE\">License</a>")
			.contains("<a href=\"" + repo + "RELEASE_NOTES.md\">Release notes</a>");
	}

	@Test
	void linksOpenOutsideTheDialogAndNothingElseNavigatesIt()
	{
		List<URI> opened = new ArrayList<>();

		assertThat(AboutDialog.interceptNavigation("data:text/html;base64,AAAA", opened::add))
			.as("the dialog's own page must load")
			.isFalse();
		assertThat(AboutDialog.interceptNavigation(AboutDialog.LICENSE_URL, opened::add)).isTrue();
		assertThat(AboutDialog.interceptNavigation(AboutDialog.RELEASE_NOTES_URL, opened::add)).isTrue();
		assertThat(AboutDialog.interceptNavigation("https://example.com/", opened::add)).isTrue();

		assertThat(opened).containsExactly(URI.create(AboutDialog.LICENSE_URL),
			URI.create(AboutDialog.RELEASE_NOTES_URL));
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
