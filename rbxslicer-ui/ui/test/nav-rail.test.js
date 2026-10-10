/**
 * nav-rail behavioral tests (Rule TE-1).
 *
 * Runs in a real headless Chromium via @web/test-runner — Shadow DOM and
 * custom elements are fully supported (jsdom is not sufficient).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/nav-rail.js';

describe('nav-rail', () => {

  it('dispatches mode-change with the clicked item id', async () => {
    const el = await fixture(html`<nav-rail value="workspace"></nav-rail>`);
    const items = el.shadowRoot.querySelectorAll('.item');
    const library = [...items].find((i) => i.title === 'Library');

    let detail = null;
    el.addEventListener('mode-change', (e) => { detail = e.detail; });
    library.click();

    expect(detail).to.deep.equal({ id: 'library' });
  });

  it('does not dispatch mode-change when the active item is clicked again', async () => {
    const el = await fixture(html`<nav-rail value="workspace"></nav-rail>`);
    const items = el.shadowRoot.querySelectorAll('.item');
    const workspace = [...items].find((i) => i.title === 'Workspace');

    let fired = false;
    el.addEventListener('mode-change', () => { fired = true; });
    workspace.click();

    expect(fired).to.equal(false);
  });

  it('offers a Print heads item that dispatches mode-change heads', async () => {
    const el = await fixture(html`<nav-rail value="workspace"></nav-rail>`);
    const heads = [...el.shadowRoot.querySelectorAll('.item')].find((i) => i.title === 'Print heads');

    let detail = null;
    el.addEventListener('mode-change', (e) => { detail = e.detail; });
    heads.click();

    expect(detail).to.deep.equal({ id: 'heads' });
  });

  it('marks the item matching `value` as active and moves it on change', async () => {
    const el = await fixture(html`<nav-rail value="workspace"></nav-rail>`);
    const activeItem = () => el.shadowRoot.querySelector('.item.active');

    expect(activeItem().title).to.equal('Workspace');

    el.value = 'materials';
    await el.updateComplete;

    expect(activeItem().title).to.equal('Materials');
  });

});
