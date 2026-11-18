/**
 * AppStateController — shared reactive state for the application (Rule L-6).
 *
 * Use Lit Reactive Controllers for state shared across unrelated components.
 * Do not use global variables or window.* for app state (Rule L-6).
 *
 * State lives at module scope, not per-instance — every `AppStateController` instance reads and
 * writes the same object, and `update()` re-renders every attached host, not just the caller's
 * own. This is what makes a Java push (`window.__appBridge.onStateUpdate`, received once by
 * app-root.js) visible to a component mounted anywhere else, e.g. workspace-mode.js reading
 * `printers`/`discovery` without ever calling the bridge itself.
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
  projects: [],
  printProfiles: null,
  projectModels: [],
  sliceStatus: null,
  projectUndo: { canUndo: false, canRedo: false },
  slices: {},
  printJobs: {},
  notifications: [],
  discovery: { scanning: false, roots: [], discoveredPrinters: [] },
  printerModels: [],
  printSettingSpecs: {},
};

/** @type {AppState} — the one shared state object every controller instance reads/writes. */
let sharedState = { ...defaultState };

/** @type {Set<import('lit').ReactiveControllerHost>} — every currently-connected host. */
const hosts = new Set();

/**
 * Reactive controller holding the canonical application state.
 *
 * Attach to a host component in the constructor:
 * {@code this.#appState = new AppStateController(this);}
 *
 * Java pushes updates via {@code window.__appBridge.onStateUpdate} (Rule B-6).
 * Every attached host re-renders automatically when any instance calls {@link update}.
 */
export class AppStateController {
  #host;

  /**
   * @param {import('lit').ReactiveControllerHost} host
   */
  constructor(host) {
    this.#host = host;
    host.addController(this);
  }

  /** @returns {AppState} current state snapshot — shared across every controller instance */
  get state() {
    return sharedState;
  }

  /**
   * Merges {@code patch} into the shared state and schedules a re-render on every attached host,
   * not just the one that called this.
   *
   * @param {Partial<AppState>} patch
   */
  update(patch) {
    sharedState = { ...sharedState, ...patch };
    for (const host of hosts) host.requestUpdate();
  }

  /** @ignore */
  hostConnected() {
    hosts.add(this.#host);
  }

  /** @ignore */
  hostDisconnected() {
    hosts.delete(this.#host);
  }
}
