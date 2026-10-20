package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@link PrintJobPreviewResourceHandler#parse}: which printer's buffer a request names. */
class PrintJobPreviewResourceHandlerTest
{
	@Test
	void namesThePrinterAndTheBufferIgnoringTheCacheBustingQuery()
	{
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/extrusions?rev=1234567890123456"))
				.containsExactly("printer-a", "extrusions");
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/travels"))
				.containsExactly("printer-a", "travels");
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/timeline"))
				.containsExactly("printer-a", "timeline");
	}

	@Test
	void anIdentityThatIsNotPathSafeSurvivesTheRoundTrip()
	{
		String identity = "usb:/dev/tty.usbmodem 1+2";
		String url = PrintJobPreviewResourceHandler.urlPrefix(identity) + "extrusions?rev=x";

		assertThat(url).doesNotContain(" ").startsWith("app://print-job-preview/");
		assertThat(PrintJobPreviewResourceHandler.parse(url)).containsExactly(identity, "extrusions");
	}

	@Test
	void rejectsAnythingElse()
	{
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview//extrusions")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/gcode")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/printer-a/extrusions/../x")).isNull();
		assertThat(PrintJobPreviewResourceHandler.parse("app://print-job-preview/a/b/extrusions")).isNull();
	}
}
