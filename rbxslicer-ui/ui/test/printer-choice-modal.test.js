import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/printer-choice-modal.js';

const current = { identity: 'a', name: 'Desk Robox', modelName: 'Robox' };
const choice = (patch = {}) => ({
  path: '/p/vase.rbxproj', projectName: 'Vase', modelId: 'RBX10', modelName: 'RoboxPRO',
  currentPrinter: current, matchingPrinters: [], canCreateVirtual: true, ...patch,
});

async function open(patch) {
  const el = await fixture(html`<printer-choice-modal .choice=${choice(patch)}></printer-choice-modal>`);
  const titles = () => [...el.shadowRoot.querySelectorAll('.choice-title')].map((t) => t.textContent.trim());
  const chosen = async (index) => {
    el.shadowRoot.querySelectorAll('.choice')[index].click();
    await el.updateComplete;
    let detail;
    el.addEventListener('printer-choice-chosen', (e) => { detail = e.detail; }, { once: true });
    el.shadowRoot.querySelector('rbx-button[variant="primary"]').click();
    return detail;
  };
  return { el, titles, chosen };
}

describe('printer-choice-modal', () => {
  it('offers the current printer and a virtual one when no printer has the project model', async () => {
    const { titles, chosen } = await open();
    expect(titles()).to.deep.equal(['Open on Desk Robox', 'Create a virtual RoboxPRO']);
    expect(await chosen(0)).to.deep.equal({ path: '/p/vase.rbxproj', target: { kind: 'current' } });
    expect(await chosen(1)).to.deep.equal({ path: '/p/vase.rbxproj', target: { kind: 'virtual' } });
  });

  it('offers matching printers instead of a virtual one', async () => {
    const { titles, chosen } = await open({
      matchingPrinters: [{ identity: 'pro', name: 'Big one', modelName: 'RoboxPRO' }], canCreateVirtual: false,
    });
    expect(titles()).to.deep.equal(['Open on Desk Robox', 'Open on Big one']);
    expect((await chosen(1)).target).to.deep.equal({ kind: 'printer', identity: 'pro' });
  });

  it('leaves out the current printer when there is none', async () => {
    const { titles } = await open({ currentPrinter: null });
    expect(titles()).to.deep.equal(['Create a virtual RoboxPRO']);
  });

  it('closes on Escape without choosing', async () => {
    const { el } = await open();
    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closed).to.equal(true);
  });
});
