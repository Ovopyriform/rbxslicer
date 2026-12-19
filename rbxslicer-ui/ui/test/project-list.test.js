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

  it('shows the progress of a project that is slicing, and only that project', async () => {
    const projects = [
      { id: 'p1', path: '/tmp/a.rbxproj', projectName: 'a', state: 'saved' },
      { id: 'p2', path: '/tmp/b.rbxproj', projectName: 'b', state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}
      .slices=${{ p2: { phase: 'SLICE', progress: 0.426 } }}></project-list>`);

    const rows = el.shadowRoot.querySelectorAll('.row');
    expect(rows[0].querySelector('.slicing')).to.equal(null);
    expect(rows[1].querySelector('.slicing').textContent).to.equal('43%');
  });

  it('a project that is slicing, or about to, cannot be closed from its row', async () => {
    const projects = ['a', 'b', 'c'].map((n) => (
      { id: n, path: `/tmp/${n}.rbxproj`, projectName: n, state: 'saved' }));
    const el = await fixture(html`<project-list .projects=${projects}
      .slices=${{ a: { phase: 'SLICE', progress: 0.5 } }} .pending=${new Set(['b'])}></project-list>`);
    const closed = [];
    el.addEventListener('project-close', (e) => closed.push(e.detail.path));

    const buttons = [...el.shadowRoot.querySelectorAll('icon-button.close-btn')];
    buttons.forEach((b) => b.click());

    expect(buttons.map((b) => b.disabled)).to.deep.equal([true, true, false]);
    expect(buttons[0].label).to.equal('Cancel the slice to close this project');
    expect(closed).to.deep.equal(['/tmp/c.rbxproj']);
  });

  it('clicking a row\'s close icon dispatches project-close with that project\'s path', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'spaceship_base.rbxproj', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);

    let detail = null;
    el.addEventListener('project-close', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('icon-button.close-btn').click();

    expect(detail).to.deep.equal({ path: '/tmp/a.rbxproj' });
  });

  it('the close action is a real <button> — keyboard-reachable and operable natively (Rule A-4)', async () => {
    const projects = [
      { path: null, projectName: 'cable_clip', lastModified: null, state: 'unsaved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);
    const closeButton = el.shadowRoot.querySelector('icon-button.close-btn');
    await closeButton.updateComplete;

    // icon-button.js wraps a real <button> (see its own render()) — Enter/Space activation and
    // focus-visibility come from the browser's native button semantics, not app JS, so there's
    // nothing here to simulate a keypress against; asserting the real element is enough.
    const innerButton = closeButton.shadowRoot.querySelector('button');
    expect(innerButton.tagName).to.equal('BUTTON');
    expect(innerButton.hasAttribute('disabled')).to.equal(false);
  });

  it('marks exactly the row matching activeId as active', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved' },
      { path: '/tmp/b.rbxproj', projectName: 'b', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects} .activeId=${'/tmp/b.rbxproj'}></project-list>`);

    const rows = el.shadowRoot.querySelectorAll('.row');
    expect(rows[0].classList.contains('active')).to.equal(false);
    expect(rows[1].classList.contains('active')).to.equal(true);
  });

  it('clicking a row dispatches project-select with that project\'s path', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);

    let detail = null;
    el.addEventListener('project-select', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.row').click();

    expect(detail).to.deep.equal({ path: '/tmp/a.rbxproj' });
  });

  it('Enter/Space on a focused row dispatches project-select (Rule A-4)', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);
    const row = el.shadowRoot.querySelector('.row');
    expect(row.getAttribute('role')).to.equal('button');
    expect(row.getAttribute('tabindex')).to.equal('0');

    let calls = 0;
    el.addEventListener('project-select', () => { calls += 1; });
    row.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    row.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));

    expect(calls).to.equal(2);
  });

  it('clicking the close icon does not also dispatch project-select', async () => {
    const projects = [
      { path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved' },
    ];
    const el = await fixture(html`<project-list .projects=${projects}></project-list>`);

    let selectCalled = false;
    el.addEventListener('project-select', () => { selectCalled = true; });
    el.shadowRoot.querySelector('icon-button.close-btn').click();

    expect(selectCalled).to.equal(false);
  });

});
