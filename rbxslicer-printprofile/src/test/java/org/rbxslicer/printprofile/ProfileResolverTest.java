package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ProfileResolverTest
{
	private static RbxPrintProfile base()
	{
		return new RbxPrintProfile("base", "RBX01-SM Base", "RBX01-SM",
				Map.of("layer_height", 0.2, "wall_line_count", 3, "adhesion_type", "skirt"),
				List.of(Map.of("cool_min_speed", 8.0), Map.of("cool_min_speed", 8.0)),
				Map.of("firstLayerNozzle", 0));
	}

	@Test
	void emptyDeltaResolvesEqualToBase()
	{
		RbxPrintProfile normal = new RbxPrintProfile("normal", "Normal", "RBX01-SM", Map.of(), List.of(), Map.of());

		RbxPrintProfile resolved = ProfileResolver.resolve(base(), normal);

		assertThat(resolved.getSettings()).isEqualTo(base().getSettings());
		assertThat(resolved.getExtruderSettings()).isEqualTo(base().getExtruderSettings());
		assertThat(resolved.getRoboxSettings()).isEqualTo(base().getRoboxSettings());
		assertThat(resolved.getId()).isEqualTo("normal");
		assertThat(resolved.getName()).isEqualTo("Normal");
	}

	@Test
	void deltaOverwritesAndAddsSettings()
	{
		RbxPrintProfile fine = new RbxPrintProfile("fine", "Fine", "RBX01-SM",
				Map.of("layer_height", 0.1, "roofing_line_width", 0.2), List.of(), Map.of());

		RbxPrintProfile resolved = ProfileResolver.resolve(base(), fine);

		assertThat(resolved.getSettings())
				.containsEntry("layer_height", 0.1) // overwritten
				.containsEntry("wall_line_count", 3) // untouched
				.containsEntry("roofing_line_width", 0.2); // added
	}

	@Test
	void explicitNullInDeltaRemovesTheKey()
	{
		Map<String, Object> deltaSettings = new HashMap<>();
		deltaSettings.put("adhesion_type", null);
		RbxPrintProfile delta = new RbxPrintProfile("draft", "Draft", "RBX01-SM", deltaSettings, List.of(), Map.of());

		RbxPrintProfile resolved = ProfileResolver.resolve(base(), delta);

		assertThat(resolved.getSettings()).doesNotContainKey("adhesion_type");
	}

	@Test
	void deltaMergesPerExtruderSettingsPositionally()
	{
		RbxPrintProfile delta = new RbxPrintProfile("draft", "Draft", "RBX01-SM",
				Map.of(), List.of(Map.of("cool_min_speed", 10.0)), Map.of());

		RbxPrintProfile resolved = ProfileResolver.resolve(base(), delta);

		assertThat(resolved.getExtruderSettings()).containsExactly(
				Map.of("cool_min_speed", 10.0), // overwritten
				Map.of("cool_min_speed", 8.0));  // untouched, from base
	}

	@Test
	void resolvingAgainstItselfReturnsBaseUnchanged()
	{
		RbxPrintProfile base = base();

		assertThat(ProfileResolver.resolve(base, base)).isSameAs(base);
		assertThat(ProfileResolver.resolve(base, null)).isSameAs(base);
	}

	@Test
	void mismatchedHeadTypeIsRejected()
	{
		RbxPrintProfile wrongHead = new RbxPrintProfile("draft", "Draft", "RBX01-DM", Map.of(), List.of(), Map.of());

		assertThatThrownBy(() -> ProfileResolver.resolve(base(), wrongHead))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("RBX01-DM")
				.hasMessageContaining("RBX01-SM");
	}
}
