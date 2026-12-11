package org.rbxslicer.shell;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

import javax.swing.BorderFactory;
import javax.swing.ButtonModel;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicMenuBarUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;

import org.rbxslicer.browser.ChromePalette;

import com.jetbrains.WindowDecorations.CustomTitleBar;

/**
 * Windows/Linux title bar strip (Rule J-10): app icon, then the menus, with room left for the native
 * caption buttons. It is Swing, with the browser below it: the browser is a native child window,
 * which would take every mouse event of a strip it covered, caption buttons included.
 *
 * <p>JBR treats a component with no mouse listeners as title bar, so the panel's empty area and the
 * icon drag the window, while the menus take their own clicks.
 *
 * <p>The strip, its menus and their drop-downs are painted from the page's chrome tokens (a
 * {@link ChromePalette}), so they follow the app theme, or the OS's under "match system", with the
 * page. The menus look as the Lit menu bar they replace did: a {@code --surface-2} panel with a
 * hairline, {@code --r-sm} rows that fill with {@code --brand} under the pointer.
 */
class TitleStrip extends JPanel
{
	/** Height of the strip, in user-space pixels. */
	static final int HEIGHT = 38;

	private static final int MENU_FONT_SIZE = 12;
	/** Narrowest a drop-down row is: the design's 200px panel less its padding and border. */
	private static final int ITEM_MIN_WIDTH = 200 - 2 * 4 - 2;
	private static final int ITEM_ARC = 6;
	/** Space between a row's label and its accelerator hint ({@code --sp-10}). */
	private static final int HINT_GAP = 24;

	private final JMenuBar menuBar;
	private final CustomTitleBar titleBar;
	private final Icon icon = new Icon();
	private final Strut captionButtons = new Strut();
	private ChromePalette palette;

	/**
	 * @param menuBar  the application menus
	 * @param titleBar the frame's custom title bar, or {@code null} when the system one is kept
	 * @param palette  the chrome colours to start with, until the page reports its own
	 */
	TitleStrip(JMenuBar menuBar, CustomTitleBar titleBar, ChromePalette palette)
	{
		super(new BorderLayout());
		this.menuBar = menuBar;
		this.titleBar = titleBar;
		this.palette = palette;

		// A little air between the strip and its drop-downs, as the Lit menu bar had.
		UIManager.put("Menu.menuPopupOffsetY", 2);
		// The system look and feel reserves a gutter for check marks and icons; these rows have none.
		for (String key : new String[] {"checkIconOffset", "afterCheckIconGap", "minimumTextOffset"})
			UIManager.put("MenuItem." + key, 0);

		menuBar.setUI(new BasicMenuBarUI());
		menuBar.setOpaque(false);
		menuBar.setBorder(BorderFactory.createEmptyBorder());
		// Focus stays in the page, so Edit commands still act on its text field.
		menuBar.setFocusable(false);
		for (int i = 0; i < menuBar.getMenuCount(); i++)
			style(menuBar.getMenu(i));

		// The menus fill the strip's height, so a drop-down opens at its bottom edge.
		JPanel left = new JPanel(new BorderLayout());
		left.setOpaque(false);
		left.add(icon, BorderLayout.WEST);
		left.add(menuBar, BorderLayout.CENTER);
		add(left, BorderLayout.WEST);
		add(captionButtons, BorderLayout.EAST);

		// The caption buttons' width is only known once on screen, and may change with the window.
		addComponentListener(new ComponentAdapter()
		{
			@Override
			public void componentResized(ComponentEvent e)
			{
				captionButtons.revalidate();
			}
		});

		applyPalette(palette);
	}

	/** Recolours the strip, its menus and the native caption buttons. EDT only. */
	void applyPalette(ChromePalette palette)
	{
		this.palette = palette;
		setBackground(palette.surface3());
		Font font = palette.font(MENU_FONT_SIZE);
		for (int i = 0; i < menuBar.getMenuCount(); i++)
		{
			JMenu menu = menuBar.getMenu(i);
			menu.setForeground(palette.text2());
			menu.setFont(font);
			JPopupMenu popup = menu.getPopupMenu();
			popup.setBackground(palette.surface2());
			popup.setBorder(BorderFactory.createCompoundBorder(
				BorderFactory.createLineBorder(palette.border(), 1),
				BorderFactory.createEmptyBorder(4, 4, 4, 4)));
			for (Component part : popup.getComponents())
			{
				part.setFont(font);
				part.setForeground(palette.text());
			}
		}
		if (titleBar != null)
			titleBar.putProperty("controls.dark", palette.dark());
		revalidate();
		repaint();
	}

	@Override
	public Dimension getPreferredSize()
	{
		return new Dimension(super.getPreferredSize().width, HEIGHT);
	}

	private void style(JMenu menu)
	{
		menu.setUI(new MenuUI());
		menu.setOpaque(false);
		menu.setFocusable(false);
		menu.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
		menu.setBorderPainted(true);
		menu.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseEntered(MouseEvent e)
			{
				menu.getModel().setRollover(true);
				menu.repaint();
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				menu.getModel().setRollover(false);
				menu.repaint();
			}
		});

		JPopupMenu popup = menu.getPopupMenu();
		// The system look and feel's popup paints its own themed background and gutter.
		popup.setUI(new BasicPopupMenuUI());
		popup.setOpaque(true);
		popup.setFocusable(false);
		for (Component part : popup.getComponents())
		{
			if (part instanceof JMenuItem item)
			{
				item.setUI(new ItemUI());
				item.setOpaque(false);
				item.setFocusable(false);
				item.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
			}
			else if (part instanceof JPopupMenu.Separator rule)
				rule.setUI(new RuleUI());
		}
	}

	/** A top-level menu painted from the palette; the drop-down keeps the system look. */
	private final class MenuUI extends BasicMenuUI
	{
		@Override
		protected void paintBackground(Graphics g, JMenuItem item, Color ignored)
		{
			ButtonModel model = item.getModel();
			if (!model.isArmed() && !model.isSelected() && !model.isRollover())
				return;
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(palette.surface4());
			g2.fillRoundRect(0, 0, item.getWidth(), item.getHeight(), 8, 8);
			g2.dispose();
		}

		@Override
		protected void paintText(Graphics g, JMenuItem item, java.awt.Rectangle textRect, String text)
		{
			ButtonModel model = item.getModel();
			selectionForeground = palette.text();
			boolean lit = model.isArmed() || model.isSelected() || model.isRollover();
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setColor(lit ? palette.text() : palette.text2());
			g2.setFont(item.getFont());
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
			g2.drawString(text, textRect.x, textRect.y + g2.getFontMetrics().getAscent());
			g2.dispose();
		}
	}

	/** A drop-down row: label, accelerator hint, and a brand pill under the pointer; no check column. */
	private final class ItemUI extends BasicMenuItemUI
	{
		@Override
		protected void installDefaults()
		{
			super.installDefaults();
			checkIcon = null;
			arrowIcon = null;
			// The gap before the label too, in this layout; the accelerator's is added to the width below.
			defaultTextIconGap = 0;
		}

		@Override
		public Dimension getPreferredSize(JComponent c)
		{
			sync(c);
			Dimension size = super.getPreferredSize(c);
			boolean hint = ((JMenuItem) c).getAccelerator() != null;
			return new Dimension(Math.max(size.width + (hint ? HINT_GAP : 0), ITEM_MIN_WIDTH), size.height);
		}

		@Override
		protected void paintMenuItem(Graphics g, JComponent c, javax.swing.Icon check, javax.swing.Icon arrow,
			Color background, Color foreground, int textIconGap)
		{
			sync(c);
			super.paintMenuItem(g, c, check, arrow, background, foreground, textIconGap);
		}

		/** What the accelerator hint is painted with, read from the palette on each paint. */
		private void sync(JComponent c)
		{
			acceleratorFont = c.getFont();
			acceleratorForeground = palette.text3();
			disabledForeground = palette.text3();
			selectionForeground = Color.WHITE;
			acceleratorSelectionForeground = new Color(255, 255, 255, 204);
		}

		@Override
		protected void paintBackground(Graphics g, JMenuItem item, Color ignored)
		{
			ButtonModel model = item.getModel();
			if (!model.isArmed() || !model.isEnabled())
				return;
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(palette.brand());
			g2.fillRoundRect(0, 0, item.getWidth(), item.getHeight(), ITEM_ARC, ITEM_ARC);
			g2.dispose();
		}

		@Override
		protected void paintText(Graphics g, JMenuItem item, java.awt.Rectangle textRect, String text)
		{
			ButtonModel model = item.getModel();
			Graphics2D g2 = (Graphics2D) g.create();
			if (!model.isEnabled())
				g2.setColor(palette.text3());
			else
				g2.setColor(model.isArmed() ? Color.WHITE : palette.text());
			g2.setFont(item.getFont());
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
			g2.drawString(text, textRect.x, textRect.y + g2.getFontMetrics().getAscent());
			g2.dispose();
		}
	}

	/** A drop-down's separator: a hairline in the border colour. */
	private final class RuleUI extends BasicPopupMenuSeparatorUI
	{
		@Override
		public Dimension getPreferredSize(JComponent c)
		{
			return new Dimension(0, 9);
		}

		@Override
		public void paint(Graphics g, JComponent c)
		{
			g.setColor(palette.border());
			g.fillRect(2, c.getHeight() / 2, c.getWidth() - 4, 1);
		}
	}

	/** The app mark, drawn from the same shapes as the design's SVG. */
	private final class Icon extends JComponent
	{
		private static final int SIZE = 16;
		private static final int MARGIN = 12;

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(SIZE + 2 * MARGIN, SIZE);
		}

		@Override
		public Dimension getMaximumSize()
		{
			return getPreferredSize();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.translate(MARGIN, (getHeight() - SIZE) / 2.0);
			g2.setColor(palette.brand());
			g2.fill(new RoundRectangle2D.Double(0, 0, SIZE, SIZE, 8, 8));
			g2.translate(1.92, 1.92);
			g2.scale(0.1216, 0.1216);
			g2.translate(-2, 1);
			g2.setColor(Color.WHITE);
			g2.fill(slab(18, 60));
			g2.fill(slab(18, 44));
			g2.fill(slab(26, 28));
			g2.dispose();
		}

		/** One of the mark's three layers, from its left corner. */
		private Path2D slab(double x, double y)
		{
			Path2D path = new Path2D.Double();
			path.moveTo(x, y);
			path.lineTo(x + 30, y - 15);
			path.lineTo(x + 60, y);
			path.lineTo(x + 60, y + 10);
			path.lineTo(x + 30, y + 25);
			path.lineTo(x, y + 10);
			path.closePath();
			return path;
		}
	}

	/** Empty space under the native caption buttons. */
	private final class Strut extends JComponent
	{
		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(titleBar == null ? 0 : Math.round(titleBar.getRightInset()), 0);
		}
	}
}
