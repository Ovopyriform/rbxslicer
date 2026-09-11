/**
 * project-list behavioral tests (Rule TE-1).
 *
 * Pure presentational component — no bridge calls of its own (Rule B-5), so no javaCall mock is
 * needed here; `workspace-mode.test.js` covers the `project-close` -> bridge.closeProject wiring.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

import '../src/components/project-list.js';

describe('project-list', () => {

  it('renders the empty state when there are no projects', async () => {
    const el = await fixture(html`<project-list .projects=${[]}></project-list>`);
    expect(el.shadowRoot.textContent).to.include('No open projects');
    expect(el.shadowRoot.querySelectorAll('.row').length).to.equal(0);
  });

  it('renders one row per project, named and in order', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'spaceship_base.rbxproj', lastModified: '2024-01-03T00:00:00Z', state: 'saved' },
      { path: null, projectName: 'cable_clip', lastModified: null, state: 'unsaved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);

    const rows = el.shadowRoot.querySelectorAll('.row .name');
    expect(rows.length).to.equal(2);
    expect(rows[0].textContent).to.equal('spaceship_base.rbxproj');
    expect(rows[1].textContent).to.equal('cable_clip');
  });

  it('clicking a row\'s close icon dispatches project-close with that project\'s path', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'spaceship_base.rbxproj', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);

    let detail = null;
    el.addEventListener('project-close', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.close').click();

    expect(detail).to.deep.equal({ path: '/tmp/a.rbxproj' });
  });

  it('the close icon is reachable and operable by keyboard (Rule A-4)', async () => {
    const projects = [
      { path: null, projectName: 'cable_clip', lastModified: null, state: 'unsaved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);
    const close = el.shadowRoot.querySelector('.close');

    expect(close.getAttribute('tabindex')).to.equal('0');
    expect(close.getAttribute('role')).to.equal('button');

    let fired = false;
    el.addEventListener('project-close', () => { fired = true; });
    close.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, composed: true }));

    expect(fired).to.equal(true);
  });

});
