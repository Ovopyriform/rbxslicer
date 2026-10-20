import { LitElement, html, css } from 'lit';

/**
 * `<live-gcode-log .lines=${[{line, text}]} .current=${41}>` — the few gcode lines around the one
 * the printer is running, under the Monitor's live stage. Ported from `Monitor.jsx`'s
 * `LiveGcodeLog`: the line being run is `--brand` and bold (a "currently doing" indicator, one of
 * brand's four uses); the lines already run read normally, the next two fade (50%, then 30%).
 *
 * Deltas from the design: no "◀ executing" glyph after the line (the readme bans unicode symbols as
 * icons — the colour and weight carry it); a long line is clipped to the box instead of wrapping,
 * so the box keeps its height as the lines scroll through.
 *
 * `lines` are the executable lines (comments kept) and `current` is the printer's line number, the
 * `line` of the one being run; with `current` 0 (nothing taken yet) no row is highlighted. Display
 * only — nothing here is focusable or fires an event.
 */
class LiveGcodeLog extends LitElement {
  static properties = {
    /** @type {Array<{line: number, text: string}>} */
    lines: { type: Array },
    /** The printer's line number: which of `lines` is being run. */
    current: { type: Number },
  };

  static styles = css`
    :host {
      display: block;
      box-sizing: border-box;
      flex-shrink: 0;
      max-height: 110px;
      overflow: hidden;
      padding: var(--sp-5) var(--sp-7);
      background: var(--surface-2);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-lg);
      font-family: var(--font-mono);
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .row {
      padding: 1px 0;
      white-space: pre;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .row.current {
      color: var(--brand);
      font-weight: var(--fw-bold);
    }
    .row.next-1 {
      opacity: 0.5;
    }
    .row.next-2 {
      opacity: 0.3;
    }
  `;

  constructor() {
    super();
    this.lines = [];
    this.current = 0;
  }

  /** The row's class: the line being run, how far after it a line is (faded), or plain. */
  #rowClass(line) {
    if (this.current > 0 && line === this.current) return 'row current';
    const after = line - this.current;
    if (this.current > 0 && after >= 1 && after <= 2) return `row next-${after}`;
    return 'row';
  }

  render() {
    return html`${this.lines.map((l) => html`<div class=${this.#rowClass(l.line)}>${l.text}</div>`)}`;
  }
}

customElements.define('live-gcode-log', LiveGcodeLog);
