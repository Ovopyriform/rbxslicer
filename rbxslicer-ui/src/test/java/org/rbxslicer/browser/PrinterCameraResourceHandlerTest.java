package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@link PrinterCameraResourceHandler#parse}: which printer's snapshot a request names. */
class PrinterCameraResourceHandlerTest
{
	@Test
	void namesThePrinterIgnoringTheCacheBustingQuery()
	{
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/printer-a?rev=12"))
				.isEqualTo("printer-a");
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/printer-a"))
				.isEqualTo("printer-a");
	}

	@Test
	void anIdentityThatIsNotPathSafeSurvivesTheRoundTrip()
	{
		String identity = "usb:/dev/tty.usbmodem 1+2";
		String url = PrinterCameraResourceHandler.url(identity) + "?rev=3";

		assertThat(url).doesNotContain(" ").startsWith("app://printer-camera/");
		assertThat(PrinterCameraResourceHandler.parse(url)).isEqualTo(identity);
	}

	@Test
	void theUrlTheWebLayerBuildsWithEncodeURIComponentParsesToo()
	{
		// printer-camera-view.js uses encodeURIComponent: '+' becomes %2B, a space %20, '/' %2F.
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/usb%3A%2Fdev%2Ftty%201%2B2?rev=1"))
				.isEqualTo("usb:/dev/tty 1+2");
	}

	@Test
	void rejectsAnythingElse()
	{
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/")).isNull();
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera")).isNull();
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/a/b")).isNull();
		assertThat(PrinterCameraResourceHandler.parse("app://printer-camera/a/")).isNull();
	}
}
