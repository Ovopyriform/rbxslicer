import { LitElement, html, css } from 'lit';

/**
 * `<rbx-button variant="primary">Save changes</rbx-button>` — the labelled action button.
 * Ported from `components/actions/Button.jsx`.
 *
 * Seeded with six of the design's nine variants — `outlined` (the default), `primary`,
 * `destructiveOutline` (the material detail dialog's edit mode), `toolbar` (the Workspace
 * tab bar's per-view action strip, see `workspace-mode.js`), `info` (Preview's "Send to
 * <printer>") and `danger` (Monitor's "Cancel print") — add `control`/`controlDanger` blocks as
 * later increments need them.
 *
 * `info`'s hover in the design is the raw literal `#144e89`, which has no token behind it. It is
 * derived from `--info` instead (a darker mix, stays correct in dark theme) rather than inventing
 * a colour (Rule L-9) — the same treatment as `destructiveOutline`'s border below.
 *
 * No icon slot yet — every current consumer is a text-only label.
 *
 * `destructiveOutline`'s border in the design is the literal `rgba(163,45,45,0.3)`, which is
 * exactly 30% of light-theme `--danger` (`#A32D2D`). Expressing it as `color-mix(... 30%,
 * transparent)` derives it from the real token instead of inventing a new one (Rule L-9), and
 * stays correct in dark theme, where `--danger` is a different colour.
 *
 * Disabled stays in place at 0.5 opacity rather than hiding — per the source's own guidance,
 * "the mockup never hides an unavailable action."
 */
class RbxButton extends LitElement {
  static properties = {
    variant: { type: String, reflect: true },
    disabled: { type: Boolean, reflect: true },
  };

  static styles = css`
    :host {
      display: inline-flex;
    }

    button {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 6px;
      font-family: inherit;
      cursor: pointer;
      white-space: nowrap;
      border-radius: var(--r-md);
      border: none;
      background: none;
      font-size: var(--fs-12);
      /* Lets a consumer stretch the button by sizing the host (e.g. the Materials sidebar's
         full-width "Add material"); a no-op at the host's normal intrinsic width. flex-grow, not
         flex, so this doesn't also set flex-basis: 0% and change the host's own intrinsic width
         elsewhere. */
      flex-grow: 1;
    }

    /* On the host, not just the inner button: a consumer's @click lives on the host, and with
       only the inner button inert a click falls through to the host and still fires it. */
    :host([disabled]) {
      pointer-events: none;
    }
    :host([disabled]) button {
      opacity: 0.5;
      cursor: default;
    }

    :host([variant='outlined']) button,
    :host(:not([variant])) button {
      padding: 6px 12px;
      color: var(--text);
      border: var(--hairline) solid var(--border-2);
    }
    :host([variant='outlined']) button:hover,
    :host(:not([variant])) button:hover {
      background: var(--surface-2);
    }

    :host([variant='primary']) button {
      padding: 6px 14px;
      font-weight: var(--fw-semibold);
      color: #fff;
      background: var(--brand);
    }
    :host([variant='primary']) button:hover {
      background: var(--brand-hover);
    }

    :host([variant='destructiveOutline']) button {
      padding: 6px 12px;
      color: var(--danger);
      border: var(--hairline) solid color-mix(in srgb, var(--danger) 30%, transparent);
    }
    :host([variant='destructiveOutline']) button:hover {
      background: var(--danger-bg);
    }

    :host([variant='info']) button {
      padding: 6px 14px;
      font-weight: var(--fw-semibold);
      color: #fff;
      background: var(--info);
    }
    :host([variant='info']) button:hover {
      background: color-mix(in srgb, var(--info) 82%, #000);
    }

    :host([variant='danger']) button {
      padding: 6px 14px;
      font-weight: var(--fw-medium);
      color: var(--danger);
      background: transparent;
      border: var(--hairline) solid var(--danger-bg);
    }
    :host([variant='danger']) button:hover {
      background: var(--danger-bg);
    }

    :host([variant='toolbar']) button {
      padding: 6px 12px;
      color: var(--text-2);
    }
    :host([variant='toolbar']) button:hover {
      background: var(--surface-2);
      color: var(--text);
    }
  `;

  constructor() {
    super();
    this.variant = 'outlined';
    this.disabled = false;
  }

  render() {
    return html`
      <button type="button" ?disabled=${this.disabled}>
        <slot></slot>
      </button>
    `;
  }
}

customElements.define('rbx-button', RbxButton);
