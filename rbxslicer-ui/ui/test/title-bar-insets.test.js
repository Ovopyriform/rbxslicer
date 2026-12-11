import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/app-root.js';

// The traffic lights are painted over the page, so whatever the page leaves unpainted under them
// shows as black; the content still has to stay clear of them.
describe('title bar insets', () => {
  it('runs the chrome background under the traffic lights while keeping content clear of them', async () => {
    window.javaCall = () => {};
    const el = await fixture(html`<app-root style="width: 800px; height: 600px"></app-root>`);
    el._bridgeStatus = 'ok';
    el._applyTitleBar({ supported: true, height: 38, leftInset: 80, rightInset: 0 });
    await el.updateComplete;
    const chrome = el.shadowRoot.querySelector('window-chrome');
    await chrome.updateComplete;

    const host = el.getBoundingClientRect();
    const bar = chrome.getBoundingClientRect();
    expect(bar.left).to.equal(host.left);
    expect(bar.width).to.equal(host.width);
    const actions = chrome.shadowRoot.querySelector('.actions').getBoundingClientRect();
    expect(actions.left - host.left).to.be.at.least(80);
    expect(chrome.shadowRoot.textContent).not.to.contain('rbxslicer');
    expect(chrome.shadowRoot.querySelector('.breadcrumb')).to.equal(null);
  });

  it('draws no strip of its own where the shell draws it', async () => {
    window.javaCall = () => {};
    const el = await fixture(html`<app-root></app-root>`);
    el._bridgeStatus = 'ok';
    for (const platform of ['windows', 'linux']) {
      el._platform = platform;
      await el.updateComplete;
      expect(el.shadowRoot.querySelector('window-chrome'), platform).to.equal(null);
      expect(el.shadowRoot.querySelector('menu-bar'), platform).to.equal(null);
    }
    el._platform = 'mac';
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('window-chrome')).not.to.equal(null);
  });
});
