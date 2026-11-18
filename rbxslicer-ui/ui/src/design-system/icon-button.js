import { LitElement, html, css } from 'lit';
import './rbx-icon.js';

/**
 * `<icon-button variant="chrome" icon="bell" label="Notifications">` — a
 * small icon-only button. Ported from `components/actions/IconButton.jsx`.
 *
 * The source component tracked hover in React state (inline styles can't
 * express `:hover`); Lit has real CSS, so hover/active are plain pseudo-class
 * rules per variant instead — same look, no JS state needed (Rule L-3).
 *
 * Seeded with the `chrome` variant (used by the title bar's bell button), `ghost` (the material
 * detail dialog's close button), and `sidebar` (22x22 — the Workspace printers panel's collapse
 * toggle and per-printer monitor action); add more `:host([variant="..."])` blocks as later
 * increments need `camera`. `viewport` (32x32, hairline-bordered, inverted when `active`) is the 3D
 * stages' tool strip button — Preview's travel toggle.
 *
 * `disabled` bakes the design source's own per-instance inline-style override (0.35 opacity,
 * default cursor — tighter than the app's general 0.5-opacity disabled convention) straight into
 * CSS rather than accepting an arbitrary style object, per the React→Lit translation rule in
 * `rbxslicer-ui/CLAUDE.md` ("dynamic per-instance styling... never by writing to `this.style`").
 *
 * The `ghost` variant's box size is a component-scoped custom property
 * (`--icon-button-box`, default 28px, not a design token — Rule L-4 is about theme
 * tokens, not per-instance sizing) so a consumer needing a smaller ghost button
 * (e.g. `colour-field`'s 22px/24px popover buttons) can set it on the instance
 * without a new `size` property or variant.
 */
class IconButton extends LitElement {
  static properties = {
    icon: { type: String },
    variant: { type: String, reflect: true },
    label: { type: String },
    active: { type: Boolean, reflect: true },
    disabled: { type: Boolean, reflect: true },
    size: { type: Number },
    /** 'info' tints the glyph with `--info` (e.g. a printing printer's Monitor action). */
    tone: { type: String, reflect: true },
  };

  static styles = css`
    :host {
      display: inline-flex;
    }

    button {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      border: none;
      cursor: pointer;
      padding: 0;
      font-family: inherit;
      background: none;
      color: var(--text-3);
    }

    :host([variant='chrome']) button {
      width: 26px;
      height: 24px;
      border-radius: 5px;
    }
    :host([variant='chrome']) button:hover {
      background: var(--surface-4);
      color: var(--text-2);
    }
    :host([active][variant='chrome']) button {
      background: var(--surface-4);
      color: var(--text);
    }

    :host([variant='ghost']) button {
      width: var(--icon-button-box, 28px);
      height: var(--icon-button-box, 28px);
      border-radius: var(--r-sm);
    }
    :host([variant='ghost']) button:hover {
      background: var(--surface-2);
      color: var(--text);
    }

    :host([variant='sidebar']) button {
      width: 22px;
      height: 22px;
      border-radius: var(--r-sm);
    }
    :host([variant='sidebar']) button:hover {
      background: var(--surface-3);
      color: var(--text);
    }

    :host([variant='viewport']) button {
      width: 32px;
      height: 32px;
      border-radius: var(--r-md);
      border: var(--hairline) solid var(--border-2);
      background: var(--surface);
      color: var(--text-2);
    }
    :host([variant='viewport']) button:hover {
      background: var(--surface-2);
      color: var(--text);
    }
    /* the design's literal #fff on --text only works in light mode; --surface is its inverse in both */
    :host([active][variant='viewport']) button {
      background: var(--text);
      border-color: var(--text);
      color: var(--surface);
    }

    :host([active][variant='ghost']) button,
    :host([active][variant='sidebar']) button {
      background: var(--surface-3);
      color: var(--text);
    }

    :host([tone='info']) button,
    :host([active][tone='info']) button {
      color: var(--info);
    }

    :host([disabled]) button {
      opacity: 0.35;
      cursor: default;
    }
    :host([disabled][variant='sidebar']) button:hover,
    :host([disabled][variant='ghost']) button:hover,
    :host([disabled][variant='chrome']) button:hover {
      background: none;
      color: var(--text-3);
    }
  `;

  constructor() {
    super();
    this.variant = 'chrome';
    this.disabled = false;
    this.size = 14;
  }

  render() {
    return html`
      <button type="button" title=${this.label} aria-label=${this.label} ?disabled=${this.disabled}>
        <rbx-icon name=${this.icon} size=${this.size}></rbx-icon>
      </button>
    `;
  }
}

customElements.define('icon-button', IconButton);
