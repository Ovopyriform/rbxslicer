/**
 * AppStateController — shared reactive state for the application (Rule L-6).
 *
 * Use Lit Reactive Controllers for state shared across unrelated components.
 * Do not use global variables or window.* for app state (Rule L-6).
 *
 * Usage:
 * @example
 * import { AppStateController } from '../state/app-state.js';
 *
 * class MyComponent extends LitElement {
 *   #state = new AppStateController(this);
 *
 *   render() {
 *     return html`<p>Status: ${this.#state.state.status}</p>`;
 *   }
 * }
 */

/** @typedef {import('../bridge/bridge-contract.js').AppState} AppState */

/** @type {AppState} */
const defaultState = {
  status: 'idle',
  version: 0,
  printers: [],
  activePrinterId: null,
};

/**
 * Reactive controller holding the canonical application state.
 *
 * Attach to a host component in the constructor:
 * {@code this.#appState = new AppStateController(this);}
 *
 * Java pushes updates via {@code window.__appBridge.onStateUpdate} (Rule B-6).
 * The host re-renders automatically when {@link update} is called.
 */
export class AppStateController {
  #host;
  #state;

  /**
   * @param {import('lit').ReactiveControllerHost} host
   */
  constructor(host) {
    this.#host = host;
    this.#state = { ...defaultState };
    host.addController(this);
  }

  /** @returns {AppState} current state snapshot */
  get state() {
    return this.#state;
  }

  /**
   * Merges {@code patch} into the current state and schedules a re-render.
   *
   * @param {Partial<AppState>} patch
   */
  update(patch) {
    this.#state = { ...this.#state, ...patch };
    this.#host.requestUpdate();
  }

  /** @ignore */
  hostConnected() {}

  /** @ignore */
  hostDisconnected() {}
}
