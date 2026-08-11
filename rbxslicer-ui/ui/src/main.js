/**
 * Application entry point.
 *
 * Imports app-root which self-registers as <app-root>.
 * index.html places <app-root> in the body; this module wires it up.
 *
 * All initialisation that needs the bridge runs inside app-root's
 * connectedCallback — not here — so it can be tested in isolation (Rule TE-2).
 */
import './components/app-root.js';
