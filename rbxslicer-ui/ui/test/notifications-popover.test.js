/**
 * <notifications-popover> and the title-bar bell tests (Rule TE-1): the list, its empty state, the
 * three things a user can do to it (clear one, clear all, open one), the unread badge, and that
 * closing the pop-over reports the notifications as seen. Nothing here touches the bridge — the
 * components only fire events, which app-root.js turns into commands (Rule L-7).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent, aTimeout } from '@open-wc/testing';
import '../src/design-system/notifications-popover.js';
import '../src/components/notification-bell.js';
import '../src/components/window-chrome.js';
import '../src/components/status-bar.js';
import { relativeTime } from '../src/design-system/notifications-popover.js';

const NOW = Date.now();
const note = (over = {}) => ({
  id: 'n1', kind: 'sliceFailed', tone: 'danger', title: 'Slice failed', body: 'low_poly_fox failed.',
  printer: 'RBX-03', printerId: 'rbx-03', createdAt: NOW - 4 * 60000, unread: true, ...over,
});

describe('relativeTime', () => {
  it('reads like the design: minutes, hours, yesterday, days', () => {
    expect(relativeTime(NOW - 10_000, NOW)).to.equal('Just now');
    expect(relativeTime(NOW - 4 * 60000, NOW)).to.equal('4 min ago');
    expect(relativeTime(NOW - 3 * 3600000, NOW)).to.equal('3 h ago');
    expect(relativeTime(NOW - 30 * 3600000, NOW)).to.equal('Yesterday');
    expect(relativeTime(NOW - 5 * 86400000, NOW)).to.equal('5 days ago');
  });

  it('never goes negative for a clock that disagrees', () => {
    expect(relativeTime(NOW + 60000, NOW)).to.equal('Just now');
  });
});

describe('<notifications-popover>', () => {
  it('renders nothing while closed', async () => {
    const el = await fixture(html`<notifications-popover .notifications=${[note()]}></notifications-popover>`);
    expect(el.shadowRoot.querySelector('.popover')).to.equal(null);
  });

  it('shows each notification with its title, body and printer · time', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[note()]}></notifications-popover>`);
    const row = el.shadowRoot.querySelector('li');
    expect(row.querySelector('.row-title').textContent).to.equal('Slice failed');
    expect(row.querySelector('.row-body').textContent).to.equal('low_poly_fox failed.');
    expect(row.querySelector('.row-meta').textContent).to.equal('RBX-03 · 4 min ago');
  });

  it('marks unread rows and counts them in the header', async () => {
    const list = [note(), note({ id: 'n2', unread: false }), note({ id: 'n3' })];
    const el = await fixture(html`<notifications-popover open .notifications=${list}></notifications-popover>`);
    expect(el.shadowRoot.querySelectorAll('.unread')).to.have.length(2);
    expect(el.shadowRoot.querySelector('.count').textContent).to.equal('2 new');
  });

  it('says so when there is nothing, and cannot clear nothing', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[]}></notifications-popover>`);
    expect(el.shadowRoot.querySelector('.headline').textContent).to.equal("You're all caught up");
    expect(el.shadowRoot.querySelector('rbx-button').disabled).to.be.true;
  });

  it('fires notification-dismiss with the id of the row cleared', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[note({ id: 'abc' })]}></notifications-popover>`);
    setTimeout(() => el.shadowRoot.querySelector('icon-button.clear').click());
    const e = await oneEvent(el, 'notification-dismiss');
    expect(e.detail).to.deep.equal({ id: 'abc' });
  });

  it('fires notifications-clear from Clear all', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[note()]}></notifications-popover>`);
    setTimeout(() => el.shadowRoot.querySelector('rbx-button').shadowRoot.querySelector('button').click());
    await oneEvent(el, 'notifications-clear');
  });

  it('fires notification-open with the whole notification when its body is clicked', async () => {
    const n = note({ id: 'abc' });
    const el = await fixture(html`<notifications-popover open .notifications=${[n]}></notifications-popover>`);
    setTimeout(() => el.shadowRoot.querySelector('button.row').click());
    const e = await oneEvent(el, 'notification-open');
    expect(e.detail.notification).to.deep.equal(n);
  });

  it('asks to close on Escape, and on a press outside, but not on a press inside', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[note()]}></notifications-popover>`);
    let closes = 0;
    el.addEventListener('popover-close', () => { closes += 1; });

    el.shadowRoot.querySelector('.popover').dispatchEvent(new MouseEvent('mousedown', { bubbles: true, composed: true }));
    expect(closes).to.equal(0);

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closes).to.equal(1);

    document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, composed: true }));
    expect(closes).to.equal(2);
  });

  it('stops listening once closed', async () => {
    const el = await fixture(html`<notifications-popover open .notifications=${[note()]}></notifications-popover>`);
    let closes = 0;
    el.addEventListener('popover-close', () => { closes += 1; });
    el.open = false;
    await el.updateComplete;

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closes).to.equal(0);
  });
});

describe('<notification-bell>', () => {
  const bell = (el) => el.shadowRoot.querySelector('icon-button[icon="bell"]');
  const popover = (el) => el.shadowRoot.querySelector('notifications-popover');

  it('wears the unread count, capped at 9+, and says so to a screen reader', async () => {
    const el = await fixture(html`<notification-bell .notifications=${[note(), note({ id: 'n2' })]}></notification-bell>`);
    expect(el.shadowRoot.querySelector('.badge').textContent).to.equal('2');
    expect(bell(el).label).to.equal('Notifications, 2 unread');

    el.notifications = Array.from({ length: 12 }, (_, i) => note({ id: `n${i}` }));
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.badge').textContent).to.equal('9+');
  });

  it('has no badge when everything is read', async () => {
    const el = await fixture(html`<notification-bell .notifications=${[note({ unread: false })]}></notification-bell>`);
    expect(el.shadowRoot.querySelector('.badge')).to.equal(null);
    expect(bell(el).label).to.equal('Notifications');
  });

  it('opens the pop-over on a click, and closing it reports the notifications seen', async () => {
    const el = await fixture(html`<notification-bell .notifications=${[note()]}></notification-bell>`);
    expect(popover(el).open).to.be.false;

    bell(el).click();
    await el.updateComplete;
    expect(popover(el).open).to.be.true;

    setTimeout(() => bell(el).click());
    await oneEvent(el, 'notifications-seen');
    await el.updateComplete;
    expect(popover(el).open).to.be.false;
  });

  it('clicking a row closes the pop-over (and still lets the event through)', async () => {
    const el = await fixture(html`<notification-bell .notifications=${[note()]}></notification-bell>`);
    bell(el).click();
    await el.updateComplete;
    await aTimeout(0);

    let opened = null;
    el.addEventListener('notification-open', (e) => { opened = e.detail.notification.id; });
    popover(el).shadowRoot.querySelector('button.row').click();
    await el.updateComplete;

    expect(opened).to.equal('n1');
    expect(popover(el).open).to.be.false;
  });
});

describe('<status-bar> bell (Windows/Linux)', () => {
  it('has no bell unless showBell is set (macOS keeps it in the title bar)', async () => {
    const el = await fixture(html`<status-bar printer="P" state="Idle"></status-bar>`);
    expect(el.shadowRoot.querySelector('notification-bell')).to.equal(null);
  });

  it('shows the bell, popover opening upward, with the notifications it is given', async () => {
    const el = await fixture(html`<status-bar printer="P" state="Idle" showBell .notifications=${[note()]}></status-bar>`);
    const bell = el.shadowRoot.querySelector('notification-bell');
    expect(bell.placement).to.equal('above');
    expect(bell.notifications).to.have.length(1);

    bell.shadowRoot.querySelector('icon-button[icon="bell"]').click();
    await bell.updateComplete;
    const popover = bell.shadowRoot.querySelector('notifications-popover');
    expect(popover.open).to.be.true;

    // Opens above the bell: pinned by its bottom edge, which sits above the bell's top.
    const pr = popover.getBoundingClientRect();
    const br = bell.getBoundingClientRect();
    expect(pr.bottom).to.be.at.most(br.top);
  });

  it('lets a row click through to app-root and closes, marking seen', async () => {
    const el = await fixture(html`<status-bar printer="P" state="Idle" showBell .notifications=${[note()]}></status-bar>`);
    const bell = el.shadowRoot.querySelector('notification-bell');
    bell.shadowRoot.querySelector('icon-button[icon="bell"]').click();
    await bell.updateComplete;
    await aTimeout(0);

    let opened = null;
    el.addEventListener('notification-open', (e) => { opened = e.detail.notification.id; });
    bell.shadowRoot.querySelector('notifications-popover').shadowRoot.querySelector('button.row').click();
    await bell.updateComplete;

    expect(opened).to.equal('n1');
    expect(bell.open).to.be.false;
  });
});
