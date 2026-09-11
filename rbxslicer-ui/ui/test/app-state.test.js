/**
 * app-state (AppStateController) unit tests (Rule TE-1).
 *
 * Proves the behaviour the whole printer-discovery push path depends on: state is shared across
 * every attached host, not per-instance — a Java push received by one component (app-root.js)
 * must be visible to another (workspace-mode.js) with no fetch of its own. See app-state.js's
 * own class Javadoc for why.
 *
 * Runs in a real headless Chromium via @web/test-runner — Shadow DOM and custom elements are
 * fully supported (jsdom is not sufficient).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { LitElement } from 'lit';
import { AppStateController } from '../src/state/app-state.js';

class StateHost extends LitElement {
  appState = new AppStateController(this);
  renderCount = 0;

  render() {
    this.renderCount++;
    return html`<span>${this.appState.state.status}</span>`;
  }
}
customElements.define('state-host', StateHost);

describe('AppStateController', () => {

  it('starts every host on the same default state', async () => {
    const a = await fixture(html`<state-host></state-host>`);
    const b = await fixture(html`<state-host></state-host>`);
    expect(a.appState.state).to.equal(b.appState.state);
  });

  it('update() on one host is visible on another host\'s .state', async () => {
    const a = await fixture(html`<state-host></state-host>`);
    const b = await fixture(html`<state-host></state-host>`);

    a.appState.update({ status: 'printing' });

    expect(b.appState.state.status).to.equal('printing');
  });

  it('update() on one host re-renders every attached host, not just the caller', async () => {
    const a = await fixture(html`<state-host></state-host>`);
    const b = await fixture(html`<state-host></state-host>`);
    await a.updateComplete;
    await b.updateComplete;
    const bRendersBefore = b.renderCount;

    a.appState.update({ status: 'printing' });
    await b.updateComplete;

    expect(b.renderCount).to.be.greaterThan(bRendersBefore);
    expect(b.shadowRoot.textContent).to.equal('printing');
  });

  it('a disconnected host is no longer notified', async () => {
    const a = await fixture(html`<state-host></state-host>`);
    const b = await fixture(html`<state-host></state-host>`);
    await a.updateComplete;
    await b.updateComplete;

    b.remove(); // disconnects b — hostDisconnected() removes it from the shared host set
    const bRendersAfterRemove = b.renderCount;

    a.appState.update({ status: 'idle-again' });
    await new Promise((r) => setTimeout(r, 0));

    expect(b.renderCount).to.equal(bRendersAfterRemove);
    // The shared state itself still updates — only this host's re-render subscription ends.
    expect(a.appState.state.status).to.equal('idle-again');
  });

});
