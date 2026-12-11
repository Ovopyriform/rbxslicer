import { LitElement, html, css } from 'lit';
import './notification-bell.js';

/**
 * macOS title-bar content: notifications. On Windows/Linux the shell draws the strip itself
 * (`TitleStrip.java`) and this component is not rendered.
 *
 * Ported from `components/shell/WindowChrome.jsx` with one deliberate
 * deviation: the source paints three fake traffic-light dots because it's a
 * static HTML mockup pretending to be a desktop app. The real shell already
 * has real ones — JBR's `CustomTitleBar` draws native macOS traffic lights
 * over the browser surface when supported, and the OS keeps its own system
 * title bar when it isn't (see `MainWindow.java`, jcef-lit-architecture.md
 * Rule J-10). Painting the mockup's fake dots here would double them up, so
 * this component never draws them.
 *
 * Meant to be placed inside app-root's existing `.titlebar` strip, which
 * already pads for `--titlebar-inset-left/right` from the real title bar's
 * traffic-light insets — this component fills the remaining width.
 *
 * The bell is a `<notification-bell>` over `notifications` (a list the page is given, newest first). Its
 * events bubble up unchanged for `app-root.js` to act on (Rule L-7) — this component never calls the
 * bridge. `showBell` is false where the bell lives in the status bar instead (Windows/Linux).
 *
 * Presses in the title bar strip never reach the page (JBR's native title bar takes them, Rule J-10), so
 * the bell cannot hear its own clicks. The component reports where it is (`titlebar-hotspots`) and
 * `app-root.js` hands that to Java, which relays a press on it back as a call to `press('notifications')`,
 * and a press anywhere else in the strip as `press('titlebar')`, which closes the pop-over.
 *
 * Rules honoured:
 * - L-1: Shadow DOM on by default
 */
class WindowChrome extends LitElement {
  static properties = {
    /** @type {import('../bridge/bridge-contract.js').AppNotification[]} */
    notifications: { type: Array },
    showBell: { type: Boolean },
  };

  static styles = css`
    :host {
      display: flex;
      align-items: center;
      gap: 12px;
      /* The insets keep content clear of the traffic lights while the background runs under them. */
      padding: 0 calc(14px + var(--titlebar-inset-right, 0px)) 0 calc(14px + var(--titlebar-inset-left, 0px));
      width: 100%;
      height: 100%;
      background: var(--surface-3);
      border-bottom: var(--hairline) solid var(--border);
      user-select: none;
      box-sizing: border-box;
    }

    .actions {
      margin-left: auto;
      display: flex;
      align-items: center;
      gap: 4px;
      flex-shrink: 0;
    }
  `;

  constructor() {
    super();
    this.notifications = [];
    this.showBell = true;
  }

  #bell() {
    return this.renderRoot?.querySelector('notification-bell');
  }

  connectedCallback() {
    super.connectedCallback();
    window.addEventListener('resize', this.#reportHotspots);
  }

  disconnectedCallback() {
    window.removeEventListener('resize', this.#reportHotspots);
    this.#resizeObserver?.disconnect();
    super.disconnectedCallback();
  }

  firstUpdated() {
    // The strip's insets (and so where the actions sit) change with the host's width.
    this.#resizeObserver = new ResizeObserver(this.#reportHotspots);
    this.#resizeObserver.observe(this);
    this.#observeBell();
  }

  updated() {
    this.#observeBell();
    this.#reportHotspots();
  }

  #resizeObserver = null;
  #observedBell = null;

  /** The bell may come and go with `showBell`; keep the observer on whichever one is there. */
  #observeBell() {
    const bell = this.#bell();
    if (bell === this.#observedBell || !this.#resizeObserver) return;
    if (this.#observedBell) this.#resizeObserver.unobserve(this.#observedBell);
    if (bell) this.#resizeObserver.observe(bell);
    this.#observedBell = bell;
  }

  #lastHotspots = '';

  /** Tells `app-root.js` where this component's clickable parts are, whenever that changes. */
  #reportHotspots = () => {
    if (!this.renderRoot) return;
    const bell = this.#bell();
    let hotspots = []; // no bell here (it is in the status bar): nothing in the strip is clickable
    if (bell) {
      const r = bell.getBoundingClientRect();
      if (r.width === 0 || r.height === 0) return; // not laid out yet; the resize observer calls again once it is
      hotspots = [{ id: 'notifications', x: Math.round(r.x), y: Math.round(r.y), width: Math.round(r.width), height: Math.round(r.height) }];
    }
    const key = JSON.stringify(hotspots);
    if (key === this.#lastHotspots) return;
    this.#lastHotspots = key;
    this.dispatchEvent(new CustomEvent('titlebar-hotspots', { detail: { hotspots }, bubbles: true, composed: true }));
  };

  /**
   * A press the shell saw in the title bar strip (which never delivers it to us itself): on one of the
   * reported hotspots, or `titlebar` for anywhere else in it.
   *
   * @param {string} id
   */
  press(id) {
    if (id === 'notifications') this.#bell()?.toggle();
    else if (id === 'titlebar') this.#bell()?.close();
  }

  render() {
    return html`
      <div class="actions">
        ${this.showBell ? html`<notification-bell .notifications=${this.notifications}></notification-bell>` : ''}
      </div>
    `;
  }
}

customElements.define('window-chrome', WindowChrome);
