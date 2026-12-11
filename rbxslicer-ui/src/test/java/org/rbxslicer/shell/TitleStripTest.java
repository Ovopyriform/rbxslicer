package org.rbxslicer.shell;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;

import org.junit.jupiter.api.Test;
import org.rbxslicer.browser.ChromePalette;

import com.jetbrains.WindowDecorations.CustomTitleBar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TitleStripTest
{
	private static final ChromePalette DARK = new ChromePalette(new Color(0x353532), new Color(0x44443F),
		new Color(0xF0EEE8), new Color(0xB4B2A9), new Color(0xE66A40), new Color(0x2C2C29),
		new Color(0x3C3C39), new Color(0x88857D), "");

	private final CustomTitleBar titleBar = mock(CustomTitleBar.class);
	private final JMenuBar bar = new JMenuBar();
	private final JMenu file = new JMenu("File");
	private final JMenuItem open = new JMenuItem("Open Project…");

	private TitleStrip strip()
	{
		file.add(open);
		file.addSeparator();
		file.add(new JMenuItem("Quit"));
		bar.add(file);
		return new TitleStrip(bar, titleBar, ChromePalette.guess(new Color(0xECEAE2)));
	}

	/** Paints {@code item} as the pointer would find it, and returns the pixel inside its left edge. */
	private static int pixelOf(JMenuItem item, boolean armed)
	{
		item.setSize(item.getPreferredSize());
		item.getModel().setArmed(armed);
		BufferedImage image = new BufferedImage(item.getWidth(), item.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		item.paint(g);
		g.dispose();
		return image.getRGB(3, item.getHeight() / 2);
	}

	@Test
	void aThemeChange_recoloursTheStripMenusAndCaptionButtons()
	{
		TitleStrip strip = strip();

		strip.applyPalette(DARK);

		assertThat(strip.getBackground()).isEqualTo(new Color(0x353532));
		assertThat(bar.getMenu(0).getForeground()).isEqualTo(new Color(0xB4B2A9));
		verify(titleBar).putProperty("controls.dark", true);
	}

	@Test
	void aThemeChange_recoloursTheDropDownsToo()
	{
		strip();
		assertThat(file.getPopupMenu().getBackground()).isEqualTo(ChromePalette.guess(new Color(0xECEAE2)).surface2());

		TitleStrip strip = (TitleStrip) bar.getParent().getParent();
		strip.applyPalette(DARK);

		assertThat(file.getPopupMenu().getBackground()).isEqualTo(new Color(0x2C2C29));
		assertThat(open.getForeground()).isEqualTo(new Color(0xF0EEE8));
	}

	@Test
	void theRowUnderThePointer_fillsWithBrand_andOthersStayClear()
	{
		strip();

		assertThat(new Color(pixelOf(open, true), true)).isEqualTo(new Color(0xD85A30));
		assertThat(new Color(pixelOf(open, false), true).getAlpha()).isZero();
	}

	@Test
	void aDisabledRow_neverLightsUp()
	{
		strip();
		open.setEnabled(false);

		assertThat(new Color(pixelOf(open, true), true).getAlpha()).isZero();
	}

	@Test
	void everyDropDownRowIsAtLeastAsWideAsTheDesignsPanel()
	{
		strip();

		assertThat(open.getPreferredSize().width).isGreaterThanOrEqualTo(190);
	}

	@Test
	void leavesRoomForTheCaptionButtons()
	{
		when(titleBar.getRightInset()).thenReturn(138f);
		TitleStrip strip = strip();
		strip.setSize(800, TitleStrip.HEIGHT);
		strip.doLayout();

		assertThat(strip.getComponent(1).getWidth()).isEqualTo(138);
		assertThat(strip.getPreferredSize().height).isEqualTo(TitleStrip.HEIGHT);
	}

	@Test
	void menusNeverTakeFocusFromThePage()
	{
		strip();

		assertThat(bar.isFocusable()).isFalse();
		assertThat(bar.getMenu(0).isFocusable()).isFalse();
		assertThat(open.isFocusable()).isFalse();
	}
}
