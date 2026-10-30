/**
 * group-toolbar behavioural tests (Rule TE-1).
 *
 * The toolbar is presentational: it never calls the bridge. These tests assert what it offers for
 * the models picked together — a name field starting at the default, one "Create group" button — and
 * the one event it fires, only with a name worth making a group from.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/group-toolbar.js';

const listen = (el, name) => {
  const events = [];
  el.addEventListener(name, (e) => events.push(e.detail));
  return events;
};
const input = (el) => el.shadowRoot.querySelector('input');
const create = (el) => el.shadowRoot.querySelector('button');

async function type(el, text) {
  input(el).focus();
  input(el).value = text;
  input(el).dispatchEvent(new Event('input'));
  await el.updateComplete;
}

describe('group-toolbar', () => {
  it('shows the Library glyph, the default name and a Create group button', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 3'} .count=${2}></group-toolbar>`);

    expect(el.shadowRoot.querySelector('rbx-icon').getAttribute('name')).to.equal('grid');
    expect(input(el).value).to.equal('Group 3');
    expect(create(el).textContent.trim()).to.equal('Create group');
    expect(create(el).disabled).to.equal(false);
  });

  it('creates the group with the default name from the button, firing once', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 1'}></group-toolbar>`);
    const events = listen(el, 'create-group');

    create(el).click();

    expect(events).to.deep.equal([{ name: 'Group 1' }]);
  });

  it('creates the group with what was typed, from the button or Enter', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 1'}></group-toolbar>`);
    const events = listen(el, 'create-group');

    await type(el, 'Spaceship');
    input(el).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    create(el).click();

    expect(events).to.deep.equal([{ name: 'Spaceship' }, { name: 'Spaceship' }]);
  });

  it('follows a new default until the name is typed in, then keeps what was typed', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 1'}></group-toolbar>`);

    el.defaultName = 'Group 2';
    await el.updateComplete;
    expect(input(el).value).to.equal('Group 2');

    await type(el, 'Mine');
    el.defaultName = 'Group 3';
    await el.updateComplete;
    expect(input(el).value).to.equal('Mine');
  });

  it('will not make a group with a blank name', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 1'}></group-toolbar>`);
    const events = listen(el, 'create-group');

    await type(el, '   ');
    input(el).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

    expect(create(el).disabled).to.equal(true);
    expect(events).to.deep.equal([]);
  });

  it('is inert while a write is in flight, and shows a failure', async () => {
    const el = await fixture(html`<group-toolbar .defaultName=${'Group 1'} .busy=${true} .error=${'Slicing — editing resumes when it finishes.'}></group-toolbar>`);
    const events = listen(el, 'create-group');

    create(el).click();
    input(el).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

    expect(events).to.deep.equal([]);
    expect(input(el).disabled).to.equal(true);
    expect(el.shadowRoot.querySelector('.error').textContent).to.contain('Slicing');
  });
});
