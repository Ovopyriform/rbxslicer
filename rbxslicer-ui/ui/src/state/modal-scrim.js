/**
 * Whether anything is greying the app behind a scrim — an in-app dialog, or a native file dialog
 * (`native-dialog.js`) — so the native menus can be blocked for as long as it is.
 *
 * Every dialog component that draws a scrim adds a {@link ModalScrimController}. Module state and a
 * listener set, as `project-undo.js` does (Rule L-6).
 */

import { isNativeDialogOpen, onNativeDialogChange } from './native-dialog.js';
import { undoTarget } from './project-undo.js';

/** @type {Set<object>} dialog hosts currently showing their scrim */
const hosts = new Set();

/** @type {Set<() => void>} */
const listeners = new Set();

let last = false;

function notify() {
  const open = isScrimOpen();
  if (open === last) return;
  last = open;
  for (const listener of listeners) listener();
}

onNativeDialogChange(notify);

/** @returns {boolean} true while any scrim is showing */
export function isScrimOpen() {
  return hosts.size > 0 || isNativeDialogOpen();
}

/**
 * The Prepare view's edit target, or null while a scrim is up — the Edit menu stays live for a
 * dialog's text fields, but must not reach the model behind it.
 */
export function reachableUndoTarget() {
  return isScrimOpen() ? null : undoTarget();
}

/**
 * @param {() => void} listener called when {@link isScrimOpen} changes
 * @returns {() => void} unsubscribe
 */
export function onScrimChange(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** Reports a dialog component's scrim, following its updates and removal. */
export class ModalScrimController {
  /**
   * @param {import('lit').ReactiveControllerHost} host
   * @param {() => boolean} isOpen whether the host is rendering its scrim
   */
  constructor(host, isOpen) {
    this._host = host;
    this._isOpen = isOpen;
    host.addController(this);
  }

  hostConnected() {
    this._host.requestUpdate();
  }

  hostUpdated() {
    // Lit still runs a pending update on a removed element, which must not count.
    if (this._host.isConnected && this._isOpen()) hosts.add(this._host);
    else hosts.delete(this._host);
    notify();
  }

  hostDisconnected() {
    hosts.delete(this._host);
    notify();
  }
}
