/**
 * transform-panel behavioural tests (Rule TE-1).
 *
 * The panel is presentational: it never calls the bridge and never changes a value itself. These
 * tests assert what it shows for the placement it is given, and the `placement-change` events it
 * fires — the whole new placement, and only when a value actually changes.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/transform-panel.js';

const PLACEMENT = { x: 105, y: 80, z: 0, turn: 30, lean: 0, twist: -15 };

const input = (el, label) => el.shadowRoot.querySelector(`input[aria-label="${label}"]`);
const listen = (el) => {
  const events = [];
  el.addEventListener('placement-change', (e) => events.push(e.detail));
  return events;
};
async function type(el, label, text, key = 'Enter') {
  const field = input(el, label);
  field.focus();
  field.value = text;
  field.dispatchEvent(new Event('input'));
  field.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
  await el.updateComplete;
}
async function press(el, label, key, shiftKey = false) {
  const field = input(el, label);
  field.focus();
  field.dispatchEvent(new KeyboardEvent('keydown', { key, shiftKey, bubbles: true }));
  await el.updateComplete;
}

describe('transform-panel', () => {
  it('shows move in mm to a tenth and rotate in degrees, X/Y/Z = lean/twist/turn', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    expect(input(el, 'Move X (mm)').value).to.equal('105.0');
    expect(input(el, 'Move Y (mm)').value).to.equal('80.0');
    expect(input(el, 'Move Z (mm)').value).to.equal('0.0');
    expect(input(el, 'Rotate X (°)').value).to.equal('0'); // lean
    expect(input(el, 'Rotate Y (°)').value).to.equal('-15'); // twist
    expect(input(el, 'Rotate Z (°)').value).to.equal('30'); // turn
  });

  it('renders nothing without a placement', async () => {
    const el = await fixture(html`<transform-panel></transform-panel>`);
    expect(el.shadowRoot.querySelector('input')).to.equal(null);
  });

  it('commits a typed value with the whole new placement', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    await type(el, 'Move X (mm)', '120.5');
    expect(events).to.deep.equal([{ ...PLACEMENT, x: 120.5 }]);
  });

  it('writes a Rotate Y edit to twist and Rotate X to lean', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    await type(el, 'Rotate Y (°)', '45');
    await type(el, 'Rotate X (°)', '10');
    expect(events.map((e) => [e.twist, e.lean])).to.deep.equal([[45, 0], [-15, 10]]);
  });

  it('keeps a model above the bed and angles within ±180', async () => {
    const el = await fixture(html`<transform-panel .placement=${{ ...PLACEMENT, z: 4 }}></transform-panel>`);
    const events = listen(el);
    await type(el, 'Move Z (mm)', '-2');
    await type(el, 'Rotate Z (°)', '200');
    expect(events[0].z).to.equal(0);
    expect(events[1].turn).to.equal(-160);
  });

  it('reverts on Escape without firing, and without bubbling Escape to the viewport', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    let escaped = false;
    el.parentElement.addEventListener('keydown', () => { escaped = true; });
    await type(el, 'Move X (mm)', '999', 'Escape');
    expect(events).to.have.length(0);
    expect(escaped).to.equal(false);
    expect(input(el, 'Move X (mm)').value).to.equal('105.0');
  });

  it('does not fire when the value did not change', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    await type(el, 'Move X (mm)', '105');
    expect(events).to.have.length(0);
  });

  it('ignores a draft that is not a number', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    await type(el, 'Move X (mm)', '-');
    expect(events).to.have.length(0);
  });

  it('steps 1 mm / 15° with the arrows, ×10 with Shift', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    const events = listen(el);
    await press(el, 'Move X (mm)', 'ArrowUp');
    await press(el, 'Rotate Z (°)', 'ArrowDown');
    await press(el, 'Move Y (mm)', 'ArrowUp', true);
    expect(events.map((e) => [e.x, e.turn, e.y])).to.deep.equal([[106, 30, 80], [105, 15, 80], [105, 30, 90]]);
  });

  it('disables the inputs while a write is in flight', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT} busy></transform-panel>`);
    expect(input(el, 'Move X (mm)').disabled).to.equal(true);
  });

  it('shows both X and Y as live while the model body is dragged', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT} .dragging=${{ kind: 'move', axis: 'xy' }}></transform-panel>`);
    const weight = (name) => input(el, name).style.fontWeight;
    expect([weight('Move X (mm)'), weight('Move Y (mm)'), weight('Move Z (mm)')]).to.deep.equal(['600', '600', '400']);
  });

  it('says how to finish or cancel a drag while one is live', async () => {
    const el = await fixture(html`<transform-panel .placement=${PLACEMENT}></transform-panel>`);
    expect(el.shadowRoot.querySelector('.hint').textContent).to.contain('Drag the model');
    el.dragging = { kind: 'move', axis: 'x' };
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.hint').textContent).to.contain('Esc cancels');
  });
});
