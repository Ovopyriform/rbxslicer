/**
 * print-quality-section tests (Rule TE-1): the Quality picker offers the fitted head's profiles as
 * pushed by Java, disables itself with a reason when there is nothing to choose, and never flips
 * its own value — a choice is a bridge call, and a refusal snaps the picker back.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/print-quality-section.js';

const STATE = (over) => ({
  headType: 'RBX01-DM',
  selectedId: 'normal',
  options: [
    { id: 'draft', name: 'Draft', origin: 'DEFAULT' },
    { id: 'normal', name: 'Normal', origin: 'DEFAULT' },
    { id: 'fine', name: 'Fine', origin: 'DEFAULT' },
  ],
  unavailable: null,
  ...over,
});

function installMock(reply, calls = []) {
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (reply instanceof Error) onFailure(400, reply.message);
    else onSuccess('{}');
  };
  return calls;
}
const select = (el) => el.shadowRoot.querySelector('select');
const choose = async (el, value) => {
  select(el).value = value;
  select(el).dispatchEvent(new Event('change'));
  await aTimeout(10);
  await el.updateComplete;
};

describe('print-quality-section', () => {
  afterEach(() => { delete window.javaCall; });

  it('lists the head\'s profiles by name with the project\'s selection chosen', async () => {
    const el = await fixture(html`<print-quality-section .state=${STATE()}></print-quality-section>`);

    expect([...select(el).options].map((o) => o.textContent.trim())).to.deep.equal(['Draft', 'Normal', 'Fine']);
    expect(select(el).value).to.equal('normal');
    expect(select(el).disabled).to.equal(false);
  });

  for (const [unavailable, text] of [
    ['noProject', 'Open a project to choose a profile'],
    ['noHead', 'Fit a print head to choose a profile'],
    ['noProfiles', 'No profiles for the fitted print head'],
    ['noPrinter', 'Select a printer to choose a profile'],
  ]) {
    it(`is disabled and says why when ${unavailable}`, async () => {
      const el = await fixture(html`<print-quality-section
        .state=${STATE({ unavailable, options: [], selectedId: undefined })}></print-quality-section>`);

      expect(select(el).disabled).to.equal(true);
      expect(select(el).title).to.equal(text);
      expect(el.shadowRoot.querySelector('.note').textContent).to.equal(text);
    });
  }

  it('is disabled as "no printer" before any state has arrived', async () => {
    const el = await fixture(html`<print-quality-section></print-quality-section>`);
    expect(select(el).disabled).to.equal(true);
  });

  it('asks Java to select the chosen profile', async () => {
    const calls = installMock({});
    const el = await fixture(html`<print-quality-section .state=${STATE()}></print-quality-section>`);

    await choose(el, 'fine');

    expect(calls.map((c) => [c.command, c.id])).to.deep.equal([['setPrintProfile', 'fine']]);
  });

  it('snaps back to the pushed selection and shows the refusal when Java rejects the choice', async () => {
    installMock(new Error('Profile \'fine\' is not available for head RBX01-DM'));
    const el = await fixture(html`<print-quality-section .state=${STATE()}></print-quality-section>`);

    await choose(el, 'fine');

    expect(select(el).value).to.equal('normal');
    expect(el.shadowRoot.querySelector('.error').textContent).to.contain('not available');
  });
});
