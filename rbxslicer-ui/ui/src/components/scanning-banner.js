import { LitElement, html, css } from 'lit';

/**
 * `<scanning-banner>Scanning local network · 2 found · still searching</scanning-banner>` — an
 * in-progress background task, stated in the blue "active" tone with a 14px spinner. Ported from
 * `components/feedback/ScanningBanner.jsx`.
 *
 * The spinner is one of only two keyframe animations permitted anywhere in the product (the
 * other is the camera-feed LIVE dot pulse, not ported here) — see `rbxslicer-ui/CLAUDE.md`'s
 * "Non-negotiables from readme.md".
 */
class ScanningBanner extends LitElement {
  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 12px 14px;
      background: var(--info-bg);
      color: var(--info-text);
      border-radius: var(--r-md);
      font-size: var(--fs-12);
      margin-bottom: 14px;
    }

    .spinner {
      width: 14px;
      height: 14px;
      border: 1.5px solid rgba(24, 95, 165, 0.2);
      border-top-color: var(--info);
      border-radius: 50%;
      flex-shrink: 0;
      animation: rbx-spin 0.9s linear infinite;
    }

    @keyframes rbx-spin {
      to { transform: rotate(360deg); }
    }
  `;

  render() {
    return html`
      <span class="spinner"></span>
      <span><slot></slot></span>
    `;
  }
}

customElements.define('scanning-banner', ScanningBanner);
