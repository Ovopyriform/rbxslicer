/**
 * rbx-tabs behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/tabs.js';

const ITEMS = [
  { id: 'physical', label: 'Physical' },
  { id: 'temps', label: 'Temperatures' },
  { id: 'flow', label: 'Flow & speed' },
];

describe('rbx-tabs', () => {

  it('dispatches tab-change with the clicked item id', async () => {
    const el = await fixture(html`<rbx-tabs .items=${ITEMS} value="physical"></rbx-tabs>`);
    const tabs = el.shadowRoot.querySelectorAll('.tab');
    const temps = [...tabs].find((t) => t.textContent === 'Temperatures');

    let detail = null;
    el.addEventListener('tab-change', (e) => { detail = e.detail; });
    temps.click();

    expect(detail).to.deep.equal({ id: 'temps' });
  });

  it('does not dispatch tab-change when the active tab is clicked again', async () => {
    const el = await fixture(html`<rbx-tabs .items=${ITEMS} value="physical"></rbx-tabs>`);
    const active = [...el.shadowRoot.querySelectorAll('.tab')].find((t) => t.textContent === 'Physical');

    let fired = false;
    el.addEventListener('tab-change', () => { fired = true; });
    active.click();

    expect(fired).to.equal(false);
  });

  it('marks the tab matching `value` as active and moves it on change', async () => {
    const el = await fixture(html`<rbx-tabs .items=${ITEMS} value="physical"></rbx-tabs>`);
    const activeTab = () => el.shadowRoot.querySelector('.tab.active');

    expect(activeTab().textContent).to.equal('Physical');

    el.value = 'flow';
    await el.updateComplete;

    expect(activeTab().textContent).to.equal('Flow & speed');
  });

  it('ignores clicks on a disabled tab', async () => {
    const items = [{ id: 'a', label: 'A' }, { id: 'b', label: 'B', disabled: true }];
    const el = await fixture(html`<rbx-tabs .items=${items} value="a"></rbx-tabs>`);
    const b = [...el.shadowRoot.querySelectorAll('.tab')].find((t) => t.textContent === 'B');

    let fired = false;
    el.addEventListener('tab-change', () => { fired = true; });
    b.click();

    expect(fired).to.equal(false);
    expect(b.getAttribute('aria-disabled')).to.equal('true');
  });

});
