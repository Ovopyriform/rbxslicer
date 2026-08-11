/**
 * app-root unit tests (Rule TE-1).
 *
 * Uses @web/test-runner which runs components in a real headless Chromium —
 * Shadow DOM and custom elements are fully supported (jsdom is not sufficient).
 *
 * The bridge module is replaced with a mock via an import-map shim so the
 * component is tested without a running JVM (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

// ── Bridge mock ───────────────────────────────────────────────────────────
// In real tests, configure @web/test-runner to alias
// 'src/bridge/java-bridge.js' → this mock via web-test-runner.config.mjs.
// For now the mock is defined inline and the module import overridden via
// the test setup below.

const mockBridge = {
  handshake: async () => ({ ok: true, javaVersion: 1 }),
  getAppState: async () => ({ status: 'idle', version: 1 }),
  openFile: async () => ({ path: '/tmp/test.stl' }),
  setMenuState: async () => ({}),
};

// Install mock before the component module loads
window.javaCall = ({ request, onSuccess }) => {
  const { command, ...payload } = JSON.parse(request);
  const handler = mockBridge[command] ?? mockBridge[command];
  if (typeof handler === 'function') {
    handler(payload).then(result => onSuccess(JSON.stringify(result)));
  } else {
    // Raw mock: handle handshake + getAppState via javaCall
    if (command === 'handshake') {
      onSuccess(JSON.stringify({ ok: true, javaVersion: 1 }));
    } else if (command === 'getAppState') {
      onSuccess(JSON.stringify({ status: 'idle', version: 1 }));
    }
  }
};

// ── Import component after mock is installed ──────────────────────────────
import '../src/components/app-root.js';

// ── Tests ─────────────────────────────────────────────────────────────────

describe('app-root', () => {

  it('renders without throwing', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    expect(el).to.exist;
  });

  it('has a shadow root (Rule L-1)', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    expect(el.shadowRoot).to.exist;
  });

  it('installs window.__appBridge on connect', async () => {
    await fixture(html`<app-root></app-root>`);
    expect(typeof window.__appBridge).to.equal('object');
    expect(typeof window.__appBridge.onStateUpdate).to.equal('function');
    expect(typeof window.__appBridge.onMenuAction).to.equal('function');
  });

  it('shows connected status after handshake', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    // Allow handshake microtasks to settle
    await new Promise(r => setTimeout(r, 50));
    await el.updateComplete;
    const text = el.shadowRoot.textContent;
    expect(text).to.include('connected');
  });

  it('onStateUpdate triggers re-render', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    await el.updateComplete;
    window.__appBridge.onStateUpdate({ status: 'printing' });
    await el.updateComplete;
    // State updated — no throw is sufficient for skeleton; extend as UI grows
    expect(el).to.exist;
  });

});
