/**
 * Title bar hotspots (Rule J-10): presses in the title bar strip never reach the page, so <window-chrome>
 * reports where the bell is and app-root forwards that to Java as setTitleBarHotspots; Java relays a press
 * on it back through window.__appBridge.onTitleBarPress, which opens the pop-over. The bridge is mocked
 * via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout, oneEvent } from '@open-wc/testing';
import '../src/components/app-root.js';
import '../src/components/window-chrome.js';

let calls;

beforeEach(() => {
  calls = [];
  window.javaCall = ({ request, onSuccess }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (msg.command === 'handshake') onSuccess(JSON.stringify({ ok: true, javaVersion: 58, platform: 'mac', theme: 'light' }));
    else if (msg.command === 'getAppState') onSuccess(JSON.stringify({ status: 'idle', version: 58, notifications: [] }));
    else if (msg.command === 'getTitleBar') onSuccess(JSON.stringify({ supported: true, height: 38, leftInset: 80, rightInset: 0 }));
    else onSuccess('{}');
  };
});
afterEach(() => {
  delete window.javaCall;
});

const reported = () => calls.filter((c) => c.command === 'setTitleBarHotspots').map((c) => c.hotspots);
const popover = (chrome) => chrome.shadowRoot.querySelector('notifications-popover');

describe('<window-chrome> title bar hotspots', () => {
  it('reports where the bell is, in CSS pixels', async () => {
    const chrome = document.createElement('window-chrome');
    const seen = [];
    chrome.addEventListener('titlebar-hotspots', (e) => seen.push(e.detail.hotspots));
    document.body.appendChild(chrome);
    await chrome.updateComplete;
    await aTimeout(50); // the bell's own shadow content lays out after the first render

    const r = chrome.shadowRoot.querySelector('.anchor').getBoundingClientRect();
    expect(seen.at(-1)).to.deep.equal([
      { id: 'notifications', x: Math.round(r.x), y: Math.round(r.y), width: Math.round(r.width), height: Math.round(r.height) },
    ]);
    expect(r.width).to.be.greaterThan(0);
    chrome.remove();
  });

  it('bubbles out of the shadow root so app-root can hear it', async () => {
    const chrome = document.createElement('window-chrome');
    setTimeout(() => document.body.appendChild(chrome));
    const e = await oneEvent(document.body, 'titlebar-hotspots');
    expect(e.detail.hotspots[0].id).to.equal('notifications');
    chrome.remove();
  });

  it('does not repeat a report that has not changed', async () => {
    const chrome = document.createElement('window-chrome');
    let count = 0;
    chrome.addEventListener('titlebar-hotspots', () => { count += 1; });
    document.body.appendChild(chrome);
    await chrome.updateComplete;
    await aTimeout(50);
    const first = count;
    expect(first).to.be.greaterThan(0);

    chrome.notifications = [];
    await chrome.updateComplete;
    window.dispatchEvent(new Event('resize'));

    expect(count).to.equal(first);
    chrome.remove();
  });

  it('opens and closes the pop-over when Java relays a press on the bell', async () => {
    const chrome = await fixture(html`<window-chrome></window-chrome>`);
    expect(popover(chrome).open).to.equal(false);

    chrome.press('notifications');
    await chrome.updateComplete;
    expect(popover(chrome).open).to.equal(true);

    chrome.press('notifications');
    await chrome.updateComplete;
    expect(popover(chrome).open).to.equal(false);
  });

  it('closes the open pop-over, marking it seen, when the bare title bar is pressed', async () => {
    const chrome = await fixture(html`<window-chrome></window-chrome>`);
    chrome.press('notifications');
    await chrome.updateComplete;
    let seen = 0;
    chrome.addEventListener('notifications-seen', () => { seen += 1; });

    chrome.press('titlebar');
    await chrome.updateComplete;

    expect(popover(chrome).open).to.equal(false);
    expect(seen).to.equal(1);
  });

  it('does not open the pop-over when the bare title bar is pressed', async () => {
    const chrome = await fixture(html`<window-chrome></window-chrome>`);
    chrome.press('titlebar');
    await chrome.updateComplete;
    expect(popover(chrome).open).to.equal(false);
  });

  it('ignores a press on a hotspot it does not own', async () => {
    const chrome = await fixture(html`<window-chrome></window-chrome>`);
    chrome.press('something-else');
    await chrome.updateComplete;
    expect(popover(chrome).open).to.equal(false);
  });
});

describe('app-root title bar hotspots', () => {
  async function open() {
    const el = await fixture(html`<app-root></app-root>`);
    await aTimeout(30);
    await el.updateComplete;
    return el;
  }

  it('forwards the reported hotspots to Java', async () => {
    await open();
    const sent = reported();
    expect(sent.length).to.be.greaterThan(0);
    expect(sent.at(-1)[0]).to.include({ id: 'notifications' });
  });

  it('opens the bell pop-over when Java pushes a press on it', async () => {
    const el = await open();
    const chrome = el.shadowRoot.querySelector('window-chrome');

    window.__appBridge.onTitleBarPress('notifications');
    await chrome.updateComplete;

    expect(popover(chrome).open).to.equal(true);
  });
});
