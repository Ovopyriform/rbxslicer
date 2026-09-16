import { css } from 'lit';

/**
 * Shared declarations for the plain native `<select>` used at every value≠label picker across the
 * UI (see rbxslicer-ui/CLAUDE.md's `Select.jsx` component-map row: the ported design-system
 * `Select` can't express value≠label, so these call sites style a real `<select>` to match its
 * `native` variant instead). Interpolate under whatever selector scopes a given consumer's own
 * `<select>` (e.g. `.toolbar select`, `select.type-select`) — padding/width are left to the
 * consumer since they vary by layout.
 */
export const nativeSelectBase = css`
  font-size: var(--fs-12);
  border: var(--hairline) solid var(--border-2);
  border-radius: var(--r-sm);
  background: var(--surface);
  color: var(--text);
  cursor: pointer;
  font-family: inherit;
`;

/** The uppercase field-label caption that pairs with {@link nativeSelectBase} at most call sites. */
export const fieldLabelStyles = css`
  font-size: var(--fs-11);
  font-weight: var(--fw-semibold);
  text-transform: uppercase;
  letter-spacing: var(--ls-caps-tight);
  color: var(--text-3);
`;
