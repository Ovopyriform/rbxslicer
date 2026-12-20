package org.rbxslicer.shell.mac;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MacNotificationsTest
{
	/** Tests run on a bare {@code java}, where touching the notification centre would kill the JVM. */
	@Test
	void outsideAnApplicationBundleItIsUnavailableAndShowingDoesNothing()
	{
		MacNotifications notifications = new MacNotifications(() -> {});

		notifications.show("title", "body", "info");

		assertThat(notifications.isAvailable()).isFalse();
	}
}
