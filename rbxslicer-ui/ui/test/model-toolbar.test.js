/**
 * model-toolbar behavioural tests (Rule TE-1).
 *
 * The toolbar is presentational: it never calls the bridge and never changes a value itself. These
 * tests assert what it shows for the model/printer it is given, and the events it fires — only
 * when a value actually changes.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/model-toolbar.js';

const MODEL = (over = {}) => ({
  index: 0,
  name: 'spaceship_base.stl',
  extruder: 0,
  meshUrl: 'app://project-mesh/x',
  transform: { x: 0, y: 0, z: 0, xScale: 1, yScale: 1, zScale: 1, rotationTurn: 0, rotationLean: 0, rotationTwist: 0 },
  ...over,
});

const REEL = (reel, over = {}) => ({
  reel, present: true, loaded: true, name: reel === 0 ? 'Atomic Grey' : 'Cosmic Purple',
  materialId: 'PLA', materialName: 'PLA', colourHex: reel === 0 ? '888780' : '534AB7', remainingPct: 62.4, ...over,
});

const DUAL = { identity: '0001', name: 'RBX-01', model: 'RoboxDual', reels: [REEL(0), REEL(1)] };
const SINGLE = { identity: '0002', name: 'RBX-02', model: 'Robox', reels: [REEL(0)] };

const listen = (el, name) => {
  const events = [];
  el.addEventListener(name, (e) => events.push(e.detail));
  return events;
};
const button = (el, label) => el.shadowRoot.querySelector(`button[aria-label="${label}"]`);
const input = (el) => el.shadowRoot.querySelector('input');
const trigger = (el) => el.shadowRoot.querySelector('.trigger');

async function typeScale(el, text, key = 'Enter') {
  input(el).focus();
  input(el).value = text;
  input(el).dispatchEvent(new Event('input'));
  input(el).dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
  await el.updateComplete;
}

describe('model-toolbar', () => {

  it('renders nothing without a model', async () => {
    const el = await fixture(html`<model-toolbar .printer=${DUAL}></model-toolbar>`);
    expect(el.shadowRoot.querySelector('.bar')).to.equal(null);
  });

  it('shows the model name and the reel its extruder prints from', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL({ extruder: 1 })} .printer=${DUAL}></model-toolbar>`);
    expect(el.shadowRoot.querySelector('.name').textContent).to.equal('spaceship_base.stl');
    expect(trigger(el).textContent).to.contain('Cosmic Purple');
  });

  it('says so when the model\'s extruder has no reel, rather than naming another one', async () => {
    const printer = { ...DUAL, reels: [REEL(0), REEL(1, { present: false })] };
    const el = await fixture(html`<model-toolbar .model=${MODEL({ extruder: 1 })} .printer=${printer}></model-toolbar>`);
    expect(trigger(el).textContent).to.contain('Reel 2 · empty');
  });

  it('offers only Reel 1 on a single-heater head, and shows every model printing from it', async () => {
    const printer = { ...DUAL, head: { present: true, typeCode: 'RBX01-SM', heaterCount: 1 } };
    for (const extruder of [1, null]) {
      const el = await fixture(html`<model-toolbar .model=${MODEL({ extruder })} .printer=${printer}></model-toolbar>`);
      expect(trigger(el).textContent).to.contain('Atomic Grey');
      const events = listen(el, 'extruder-change');
      trigger(el).click();
      await el.updateComplete;
      const options = el.shadowRoot.querySelectorAll('[role="option"]');
      expect(options).to.have.length(1);
      expect(options[0].getAttribute('aria-selected')).to.equal('true');
      expect(el.shadowRoot.querySelector('.note').textContent).to.contain('only Reel 1 can be used');
      options[0].click();
      expect(events).to.deep.equal([]);
    }
  });

  it('offers both reels on a two-heater head', async () => {
    const printer = { ...DUAL, head: { present: true, typeCode: 'RBX01-DM', heaterCount: 2 } };
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${printer}></model-toolbar>`);
    trigger(el).click();
    await el.updateComplete;
    expect(el.shadowRoot.querySelectorAll('[role="option"]')).to.have.length(2);
  });

  it('lists only the present reels, up to the printer\'s slot count', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${SINGLE}></model-toolbar>`);
    trigger(el).click();
    await el.updateComplete;
    expect(el.shadowRoot.querySelectorAll('[role="option"]')).to.have.length(1);

    const dual = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    trigger(dual).click();
    await dual.updateComplete;
    const options = [...dual.shadowRoot.querySelectorAll('[role="option"]')];
    expect(options).to.have.length(2);
    expect(options[1].textContent).to.contain('PLA · Reel 2 · 62% remaining');
    expect(options.map((o) => o.getAttribute('aria-selected'))).to.deep.equal(['true', 'false']);
  });

  it('fires extruder-change when another reel is picked, and nothing for the current one', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'extruder-change');

    trigger(el).click();
    await el.updateComplete;
    el.shadowRoot.querySelectorAll('[role="option"]')[0].click();
    await el.updateComplete;
    expect(events).to.deep.equal([]);

    trigger(el).click();
    await el.updateComplete;
    el.shadowRoot.querySelectorAll('[role="option"]')[1].click();
    await el.updateComplete;
    expect(events).to.deep.equal([{ extruder: 1 }]);
    expect(el.shadowRoot.querySelector('[role="listbox"]')).to.equal(null);
  });

  it('closes the reel list on Escape without firing anything', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'extruder-change');
    trigger(el).click();
    await el.updateComplete;
    el.shadowRoot.querySelector('.picker').dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('[role="listbox"]')).to.equal(null);
    expect(events).to.deep.equal([]);
  });

  it('shows the model\'s scale as a percentage', async () => {
    const t = { ...MODEL().transform, xScale: 1.25 };
    const el = await fixture(html`<model-toolbar .model=${MODEL({ transform: t })} .printer=${DUAL}></model-toolbar>`);
    expect(input(el).value).to.equal('125');
  });

  it('steps scale to the next multiple of 10, and back', async () => {
    const t = { ...MODEL().transform, xScale: 1.25 };
    const el = await fixture(html`<model-toolbar .model=${MODEL({ transform: t })} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'scale-change');

    button(el, 'Scale up').click();
    button(el, 'Scale down').click();

    expect(events.map((e) => Math.round(e.scale * 1000))).to.deep.equal([1300, 1200]);
  });

  it('resets scale to 100%, and disables reset once there', async () => {
    const t = { ...MODEL().transform, xScale: 2 };
    const el = await fixture(html`<model-toolbar .model=${MODEL({ transform: t })} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'scale-change');
    button(el, 'Reset scale to 100%').click();
    expect(events).to.deep.equal([{ scale: 1 }]);

    const fresh = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    expect(button(fresh, 'Reset scale to 100%').disabled).to.equal(true);
  });

  it('commits a typed percentage on Enter as a factor, clamped to 10–1000%', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'scale-change');

    await typeScale(el, '150');
    await typeScale(el, '5000');
    await typeScale(el, '1');

    expect(events.map((e) => e.scale)).to.deep.equal([1.5, 10, 0.1]);
  });

  it('fires nothing when the typed value equals the current scale', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'scale-change');
    await typeScale(el, '100');
    expect(events).to.deep.equal([]);
  });

  it('reverts a half-typed value on Escape', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'scale-change');
    await typeScale(el, '300', 'Escape');
    expect(events).to.deep.equal([]);
    expect(input(el).value).to.equal('100');
  });

  it('drops the scale controls when not scalable, keeping the name, material and delete', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .scalable=${false}></model-toolbar>`);

    expect(input(el)).to.equal(null);
    expect(button(el, 'Scale up')).to.equal(null);
    expect(el.shadowRoot.querySelector('.name').textContent).to.equal('spaceship_base.stl');
    expect(trigger(el)).to.not.equal(null);
    expect(button(el, 'Delete model')).to.not.equal(null);
  });

  it('reads "Mixed" when the parts use different extruders, and any reel picked is a change', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL({ extruder: null })} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'extruder-change');
    expect(trigger(el).textContent).to.contain('Mixed');

    trigger(el).click();
    await el.updateComplete;
    const options = [...el.shadowRoot.querySelectorAll('[role="option"]')];
    expect(options.map((o) => o.getAttribute('aria-selected'))).to.deep.equal(['false', 'false']);
    options[0].click(); // reel 1 — would be "the current one" for a model on extruder 0
    await el.updateComplete;

    expect(events).to.deep.equal([{ extruder: 0 }]);
  });

  it('fires delete from the trash button', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    const events = listen(el, 'delete');

    button(el, 'Delete model').click();

    expect(events).to.have.length(1);
  });

  it('offers Ungroup, with the group glyph, just before delete — only when ungroupable', async () => {
    const plain = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL}></model-toolbar>`);
    expect(button(plain, 'Ungroup')).to.equal(null);

    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .ungroupable=${true}></model-toolbar>`);
    const events = listen(el, 'ungroup');
    const buttons = [...el.shadowRoot.querySelectorAll('.bar button')];
    expect(buttons.at(-1).getAttribute('aria-label')).to.equal('Delete model');
    expect(buttons.at(-2).getAttribute('aria-label')).to.equal('Ungroup');
    expect(button(el, 'Ungroup').previousElementSibling.querySelector('rbx-icon').getAttribute('name')).to.equal('grid');

    button(el, 'Ungroup').click();

    expect(events).to.deep.equal([{}]);
  });

  it('offers a padlock only when lockable: open when unlocked, closed when locked, asking for the opposite', async () => {
    const plain = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .ungroupable=${true}></model-toolbar>`);
    expect(button(plain, 'Lock group')).to.equal(null);
    expect(button(plain, 'Unlock group')).to.equal(null);

    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .ungroupable=${true} .lockable=${true}></model-toolbar>`);
    const events = listen(el, 'lock-change');
    expect(button(el, 'Lock group').querySelector('rbx-icon').getAttribute('name')).to.equal('padlockOpen');
    expect(button(el, 'Lock group').getAttribute('aria-pressed')).to.equal('false');
    button(el, 'Lock group').click();
    expect(events).to.deep.equal([{ locked: true }]);

    const locked = await fixture(html`<model-toolbar .model=${MODEL({ locked: true })} .printer=${DUAL} .ungroupable=${true} .lockable=${true}></model-toolbar>`);
    const asked = listen(locked, 'lock-change');
    expect(button(locked, 'Unlock group').querySelector('rbx-icon').getAttribute('name')).to.equal('padlock');
    expect(button(locked, 'Unlock group').getAttribute('aria-pressed')).to.equal('true');
    button(locked, 'Unlock group').click();
    expect(asked).to.deep.equal([{ locked: false }]);
  });

  it('keeps the padlock inert while a write is in flight and changes nothing itself', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .ungroupable=${true} .lockable=${true} busy></model-toolbar>`);
    const events = listen(el, 'lock-change');

    expect(button(el, 'Lock group').disabled).to.equal(true);
    button(el, 'Lock group').click();

    expect(events).to.deep.equal([]);
    expect(button(el, 'Lock group'), 'it still shows what it was given').to.not.equal(null);
  });

  it('keeps Ungroup next to delete when the scale controls are dropped, and inert while a write is in flight', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} .scalable=${false} .ungroupable=${true} busy></model-toolbar>`);
    const events = listen(el, 'ungroup');
    expect(button(el, 'Scale up')).to.equal(null);

    expect(button(el, 'Ungroup').disabled).to.equal(true);
    button(el, 'Ungroup').click();
    expect(events).to.deep.equal([]);
  });

  it('disables scale, material and delete while a write is in flight', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} busy></model-toolbar>`);
    expect(button(el, 'Delete model').disabled).to.equal(true);
    expect(button(el, 'Scale up').disabled).to.equal(true);
    expect(button(el, 'Scale down').disabled).to.equal(true);
    expect(input(el).disabled).to.equal(true);
    expect(trigger(el).disabled).to.equal(true);
  });

  it('shows a failed write\'s message', async () => {
    const el = await fixture(html`<model-toolbar .model=${MODEL()} .printer=${DUAL} error="Not saved"></model-toolbar>`);
    await aTimeout(0);
    expect(el.shadowRoot.querySelector('[role="alert"]').textContent).to.equal('Not saved');
  });
});
