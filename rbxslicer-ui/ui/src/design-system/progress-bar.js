import { LitElement, html, css } from 'lit';
import { styleMap } from 'lit/directives/style-map.js';

/**
 * `<progress-bar value="75" height="6" tone="info">` — a horizontal fill bar. Ported from
 * `components/status/ProgressBar.jsx`. First consumer: reel-card.js's `remainingPct` depletion
 * bar (3px, tone follows the reel's low/empty state).
 */
class ProgressBar extends LitElement {
  static properties = {
    value: { type: Number },
    height: { type: Number },
    tone: { type: String, reflect: true },
  };

  static styles = css`
    :host {
      display: block;
    }

    .track {
      background: var(--surface-3);
      overflow: hidden;
    }

    .fill {
      height: 100%;
    }

    :host([tone='info']) .fill,
    :host(:not([tone])) .fill {
      background: var(--info);
    }
    :host([tone='neutral']) .fill {
      background: var(--text-2);
    }
    :host([tone='warn']) .fill {
      background: var(--warning);
    }
    :host([tone='danger']) .fill {
      background: var(--danger);
    }
    :host([tone='brand']) .fill {
      background: var(--brand);
    }
  `;

  constructor() {
    super();
    this.value = 0;
    this.height = 6;
    this.tone = 'info';
  }

  render() {
    const pct = Math.max(0, Math.min(100, this.value));
    return html`
      <div class="track" style=${styleMap({
        height: `${this.height}px`,
        borderRadius: `${Math.max(2, this.height / 2)}px`,
      })}>
        <div class="fill" style=${styleMap({ width: `${pct}%` })}></div>
      </div>
    `;
  }
}

customElements.define('progress-bar', ProgressBar);
