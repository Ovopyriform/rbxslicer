/**
 * The app theme (Settings > Appearance). Java owns the stored value (Rule P-1); this only turns it
 * into the body class `app-theme.css` keys on: `dark` forces the dark tokens, `auto` follows the
 * OS (`prefers-color-scheme`), and no class is the light tokens. The 3D viewports watch the body's
 * class and recolour themselves, so a change here reaches them without anything else.
 */

/** Body class for each theme; `light` has none (the `:root` tokens are the light theme). */
const BODY_CLASS = { system: 'auto', light: '', dark: 'dark' };

/**
 * @param {string} theme `system`, `light` or `dark`; anything else is treated as `system`
 */
export function applyTheme(theme) {
  const cls = BODY_CLASS[theme] ?? BODY_CLASS.system;
  document.body.classList.remove('dark', 'auto');
  if (cls) document.body.classList.add(cls);
}

/** The tokens the shell paints its own title bar strip and menus with (Windows/Linux), by palette key. */
const PALETTE_TOKENS = {
  surface3: '--surface-3',
  surface4: '--surface-4',
  text: '--text',
  text2: '--text-2',
  brand: '--brand',
  surface2: '--surface-2',
  border: '--border',
  text3: '--text-3',
};

/**
 * A token's colour as `#RRGGBB`, which is all the shell reads. The browser resolves it, so any
 * CSS colour syntax works; a translucent one (`--border`) is flattened over `backdrop`.
 *
 * @param {Element} probe an element inside the themed body
 * @param {string} token custom property name
 * @param {[number, number, number]} backdrop what the colour is painted over
 * @returns {{hex: string, rgb: [number, number, number]}}
 */
function resolveColour(probe, token, backdrop) {
  probe.style.color = `var(${token})`;
  const [r, g, b, a = 1] = getComputedStyle(probe).color.match(/[\d.]+/g).map(Number);
  const rgb = [r, g, b].map((c, i) => Math.round(c * a + backdrop[i] * (1 - a)));
  return { hex: `#${rgb.map((c) => c.toString(16).padStart(2, '0')).join('').toUpperCase()}`, rgb };
}

/**
 * Reports the chrome colour (`--surface-3`, the title bar strip's) and the chrome palette now and
 * each time they change: a theme switch (body class) or, under `system`, the OS flipping light/dark.
 *
 * @param {(colour: string, palette: Record<string, string>) => void} report colours as `#RRGGBB`;
 *   the palette also carries `font`, the UI font stack
 * @returns {() => void} stops watching
 */
export function watchChromeColour(report) {
  let last;
  const check = () => {
    const style = getComputedStyle(document.body);
    if (!style.getPropertyValue(PALETTE_TOKENS.surface3).trim()) return;
    const probe = document.body.appendChild(document.createElement('span'));
    const palette = {};
    try {
      // Surface 2 first: the translucent border is drawn over it.
      const surface2 = resolveColour(probe, PALETTE_TOKENS.surface2, [0, 0, 0]);
      for (const [key, token] of Object.entries(PALETTE_TOKENS))
        palette[key] = key === 'surface2' ? surface2.hex : resolveColour(probe, token, surface2.rgb).hex;
    } finally {
      probe.remove();
    }
    palette.font = style.getPropertyValue('--font-ui').trim();
    const key = JSON.stringify(palette);
    if (key === last) return;
    last = key;
    report(palette.surface3, palette);
  };
  const classes = new MutationObserver(check);
  classes.observe(document.body, { attributes: true, attributeFilter: ['class'] });
  const osDark = window.matchMedia('(prefers-color-scheme: dark)');
  osDark.addEventListener('change', check);
  check();
  return () => {
    classes.disconnect();
    osDark.removeEventListener('change', check);
  };
}
