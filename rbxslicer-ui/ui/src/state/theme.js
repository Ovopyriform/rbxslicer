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
