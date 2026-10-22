/**
 * material-detail-dialog behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/material-detail-dialog.js';

const BASE = {
  id: 'RBX-PLA-A50001',
  name: 'Atomic Grey',
  materialCode: 'PLA',
  materialName: 'PLA',
  densityGcm3: 1.24,
  brand: 'Robox',
  category: 'Generic',
  diameterMm: 1.75,
  filamentMultiplier: 1.0,
  feedRateMultiplier: 1.0,
  ambientTemperatureC: 25,
  firstLayerBedTemperatureC: 60,
  bedTemperatureC: 55,
  firstLayerNozzleTemperatureC: 220,
  nozzleTemperatureC: 215,
  displayColourHex: '888780',
  costGbpPerKg: 22.5,
  defaultLengthM: 240,
  filled: false,
  fanEnabled: true,
  fanSpeedMinPct: 100,
  fanSpeedMaxPct: 100,
  bridgeFanSpeedPct: 100,
  fanFullLayer: 2,
  origin: 'DEFAULT',
  mutable: false,
  deletable: false,
  resettable: false,
};

const OVERRIDDEN = {
  ...BASE,
  id: 'RBX-PTG-B10002',
  name: 'Clear Blue (custom)',
  origin: 'OVERRIDDEN',
  mutable: true,
  deletable: true,
  resettable: true,
  nozzleTemperatureC: 245,
  original: { ...BASE, nozzleTemperatureC: 240 },
};

const USER = {
  ...BASE,
  id: 'U0123456789ABCDE',
  name: 'Custom Blend',
  origin: 'USER',
  mutable: true,
  deletable: true,
  resettable: false,
};

function row(el, label) {
  const labelEl = [...el.shadowRoot.querySelectorAll('.row-label')].find((n) => n.textContent === label);
  return labelEl?.closest('.row');
}

/** Finds an `<rbx-button>` in the footer/confirm by its exact (trimmed) label text. */
function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

/** Clicks a design-system button/icon-button element via its real inner `<button>`. */
function click(el) {
  el.shadowRoot.querySelector('button').click();
}

describe('material-detail-dialog', () => {

  it('renders nothing when no material is set', async () => {
    const el = await fixture(html`<material-detail-dialog></material-detail-dialog>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('shows the material identity once a material is set', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    expect(el.shadowRoot.querySelector('.title').textContent).to.contain('Atomic Grey');
    expect(row(el, 'ID').textContent).to.contain('RBX-PLA-A50001');
    expect(row(el, 'Brand').textContent).to.contain('Robox');
  });

  it('shows no "was X" chip for an unmodified (base) material', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    expect(el.shadowRoot.querySelector('.chip')).to.not.exist;
  });

  it('flags a field an override changed with a "was X" chip, on its tab', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);

    // Nozzle temperature lives under the Temperatures tab, not the default Physical one.
    expect(el.shadowRoot.querySelector('.row.temps')).to.not.exist;

    const tabs = el.shadowRoot.querySelector('rbx-tabs');
    tabs.dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;

    const nozzleRow = el.shadowRoot.querySelector('.row.temps');
    expect(nozzleRow.textContent).to.contain('was 240°C');
  });

  it('opens on the Physical tab and resets to it for a newly-opened material', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    const tabs = () => el.shadowRoot.querySelector('rbx-tabs');
    expect(tabs().value).to.equal('physical');

    tabs().dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'flow' } }));
    await el.updateComplete;
    expect(tabs().value).to.equal('flow');

    el.material = OVERRIDDEN;
    await el.updateComplete;
    expect(tabs().value).to.equal('physical');
  });

  it('dispatches close when the close button is clicked', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    expect(closed).to.equal(true);
  });

  it('dispatches close on a backdrop click but not a dialog-body click', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    el.shadowRoot.querySelector('.dialog').click();
    expect(closed).to.equal(false);

    el.shadowRoot.querySelector('.scrim').click();
    expect(closed).to.equal(true);
  });

  it('dispatches close on Escape', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closed).to.equal(true);
  });

  it('does not react to Escape when no material is set', async () => {
    const el = await fixture(html`<material-detail-dialog></material-detail-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closed).to.equal(false);
  });

  // ── Edit mode ─────────────────────────────────────────────────────────────

  it('shows "Override material" for a Base material and enters edit mode when clicked', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    const btn = footerButton(el, 'Override material');
    expect(btn).to.exist;

    click(btn);
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('text-input')).to.exist;
  });

  it('shows "Edit material", not "Override material", for an Overridden material', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    expect(footerButton(el, 'Edit material')).to.exist;
    expect(footerButton(el, 'Override material')).to.not.exist;
  });

  it('renders editable controls for every editable field in edit mode, while ID/Material stay plain', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    expect(el.shadowRoot.querySelectorAll('text-input').length).to.be.greaterThan(0);
    expect(el.shadowRoot.querySelector('colour-field')).to.exist;
    expect(el.shadowRoot.querySelector('rbx-toggle').disabled).to.equal(false);
    expect(row(el, 'ID').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Material').querySelector('text-input')).to.not.exist;
    // Material type is only ever editable in `creating` mode, never for a real material.
    expect(row(el, 'Material').querySelector('select')).to.not.exist;
  });

  it('does not mutate the passed-in material object while editing', async () => {
    // USER, not BASE: name is the field under edit here, and name is locked for anything but a
    // USER-origin material (see _identityLocked) — the first text-input on a DEFAULT/OVERRIDDEN
    // material is no longer Name.
    const material = { ...USER };
    const el = await fixture(html`<material-detail-dialog .material=${material}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Changed' } }));
    await el.updateComplete;

    expect(material.name).to.equal('Custom Blend');
  });

  it('disables Save until dirty, then emits material-save with only the editable patch', async () => {
    // USER: see note above — name (the field this test edits) is only editable on a USER material.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    const saveBtn = footerButton(el, 'Save changes');
    expect(saveBtn.disabled).to.equal(true);

    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Renamed' } }));
    await el.updateComplete;
    expect(saveBtn.disabled).to.equal(false);

    let detail = null;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(saveBtn);

    expect(detail.id).to.equal(USER.id);
    expect(detail.patch.name).to.equal('Renamed');
    expect(detail.patch).to.not.have.property('costGbpPerKg');
    expect(detail.patch).to.not.have.property('materialCode');
    expect(detail.patch).to.not.have.property('densityGcm3');
  });

  it('Cancel restores the displayed value and exits edit mode without confirmation', async () => {
    // USER: see note above.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Changed' } }));
    await el.updateComplete;

    click(footerButton(el, 'Cancel'));
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('text-input')).to.not.exist;
    expect(row(el, 'Name').textContent).to.contain('Custom Blend');
  });

  // ── Identity lock (name/brand/category) ─────────────────────────────────────

  it('locks name/brand/category to plain text for a Base material being overridden', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    expect(row(el, 'Name').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Brand').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Category').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Name').textContent).to.contain('Atomic Grey');
    expect(row(el, 'Brand').textContent).to.contain('Robox');
  });

  it('locks name/brand/category to plain text for an already-Overridden material', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    expect(row(el, 'Name').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Brand').querySelector('text-input')).to.not.exist;
    expect(row(el, 'Category').querySelector('text-input')).to.not.exist;
  });

  it('leaves name/brand/category editable for a genuine User material', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    expect(row(el, 'Name').querySelector('text-input')).to.exist;
    expect(row(el, 'Brand').querySelector('text-input')).to.exist;
    expect(row(el, 'Category').querySelector('text-input')).to.exist;
  });

  it('a locked field cannot reach the save patch even if forced onto the draft', async () => {
    // Belt-and-braces: the lock is UI-only (no `text-input` rendered to fire an event from), so
    // this pins that a still-unmodified name survives a save on an Overridden material.
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    // Dirty the draft via an unlocked field so Save is enabled.
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;
    const nozzleInput = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '245');
    nozzleInput.dispatchEvent(new CustomEvent('input-commit', { detail: { value: '250' } }));
    await el.updateComplete;
    click(footerButton(el, 'Save changes'));

    expect(detail.patch.name).to.equal(OVERRIDDEN.name);
  });

  it('shows Reset to base only for Overridden and Delete material only for User', async () => {
    const overridden = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    expect(footerButton(overridden, 'Reset to base')).to.exist;
    expect(footerButton(overridden, 'Delete material')).to.not.exist;

    const user = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    expect(footerButton(user, 'Delete material')).to.exist;
    expect(footerButton(user, 'Reset to base')).to.not.exist;

    const base = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    expect(footerButton(base, 'Reset to base')).to.not.exist;
    expect(footerButton(base, 'Delete material')).to.not.exist;
  });

  it('Delete material requires confirmation; Cancel dismisses it without emitting', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    let detail = null;
    el.addEventListener('material-delete', (e) => { detail = e.detail; });

    click(footerButton(el, 'Delete material'));
    await el.updateComplete;

    expect(detail).to.equal(null);
    expect(el.shadowRoot.querySelector('.confirm-dialog')).to.exist;

    click(el.shadowRoot.querySelector('.confirm .js-cancel'));
    await el.updateComplete;

    expect(detail).to.equal(null);
    expect(el.shadowRoot.querySelector('.confirm-dialog')).to.not.exist;
  });

  it('confirming Delete emits material-delete with mode "delete"', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Delete material'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-delete', (e) => { detail = e.detail; });
    click(footerButton(el, 'Delete'));

    expect(detail).to.deep.equal({ id: USER.id, mode: 'delete' });
  });

  it('confirming Reset to base emits material-delete with mode "reset"', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    click(footerButton(el, 'Reset to base'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-delete', (e) => { detail = e.detail; });
    click(footerButton(el, 'Reset'));

    expect(detail).to.deep.equal({ id: OVERRIDDEN.id, mode: 'reset' });
  });

  it('Escape while editing with unsaved changes opens a discard confirm instead of closing', async () => {
    // USER: name (the field this test dirties) is only editable on a USER material.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;
    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Changed' } }));
    await el.updateComplete;

    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await el.updateComplete;

    expect(closed).to.equal(false);
    expect(el.shadowRoot.querySelector('.confirm-dialog')).to.exist;
  });

  it('confirming the discard closes the dialog and drops the draft', async () => {
    // USER: see note above.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;
    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Changed' } }));
    await el.updateComplete;
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await el.updateComplete;

    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    click(footerButton(el, 'Discard'));

    expect(closed).to.equal(true);
  });

  it('Escape while editing but clean still closes, with no confirm', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.equal(true);
  });

  it('renders errorMessage as an alert and keeps edit mode intact', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    el.errorMessage = 'disk full';
    await el.updateComplete;

    const alert = el.shadowRoot.querySelector('[role="alert"]');
    expect(alert.textContent).to.equal('disk full');
    expect(el.shadowRoot.querySelector('text-input')).to.exist;
  });

  it('assigning a new material object exits edit mode', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('text-input')).to.exist;

    el.material = { ...OVERRIDDEN, id: BASE.id, name: 'Renamed', original: BASE };
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('text-input')).to.not.exist;
  });

  it('focuses the first editable field after entering edit mode', async () => {
    // Name is locked on a Base material (see _identityLocked), so the first text-input here is
    // Diameter, not Name — #focusWhenReady just grabs whichever renders first.
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    const firstInput = el.shadowRoot.querySelector('text-input');
    await firstInput.updateComplete;

    // Compared as a boolean, not via chai's `.to.equal` on the DOM nodes directly — asserting
    // node identity there is fine when it passes, but chai's failure-message formatter hangs
    // headless Chromium trying to stringify two live custom elements when it doesn't.
    expect(el.shadowRoot.activeElement === firstInput).to.equal(true);
  });

  it('the "was X" chip live-updates toward the base value while editing', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${OVERRIDDEN}></material-detail-dialog>`);
    click(footerButton(el, 'Edit material'));
    await el.updateComplete;

    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(
      new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;
    expect(row(el, 'Nozzle').textContent).to.contain('was 240°C');

    // nozzleTemperatureC is a bounded field (see BOUNDS) — it commits via input-commit, not
    // input-change, per text-input's clamp-on-commit contract.
    const nozzleInput = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '245');
    nozzleInput.dispatchEvent(new CustomEvent('input-commit', { detail: { value: '240' } }));
    await el.updateComplete;

    expect(row(el, 'Nozzle').textContent).to.not.contain('was 240°C');
  });

  // ── Numeric bounds ──────────────────────────────────────────────────────────

  /** The six bounded numeric fields, keyed by their unique BASE display value so each can be
   *  picked out of the rendered text-inputs, alongside the tab that shows it and its expected
   *  bound (mirrors BOUNDS in material-detail-dialog.js). */
  const BOUND_FIELDS = [
    { key: 'diameterMm', tab: 'physical', value: '1.75', min: 1.65, max: 1.85, step: 0.01 },
    { key: 'firstLayerNozzleTemperatureC', tab: 'temps', value: '220', min: 170, max: 300, step: 1 },
    { key: 'nozzleTemperatureC', tab: 'temps', value: '215', min: 170, max: 300, step: 1 },
    { key: 'firstLayerBedTemperatureC', tab: 'temps', value: '60', min: 0, max: 150, step: 1 },
    { key: 'bedTemperatureC', tab: 'temps', value: '55', min: 0, max: 150, step: 1 },
    { key: 'ambientTemperatureC', tab: 'temps', value: '25', min: 30, max: 80, step: 1 },
  ];

  it('carries the right min/max/step onto each bounded field\'s text-input', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    for (const tabId of ['physical', 'temps']) {
      el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: tabId } }));
      await el.updateComplete;

      for (const field of BOUND_FIELDS.filter((f) => f.tab === tabId)) {
        const input = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === field.value);
        expect(input, `text-input for ${field.key}`).to.exist;
        expect(input.min).to.equal(field.min);
        expect(input.max).to.equal(field.max);
        expect(input.step).to.equal(field.step);
      }
    }
  });

  it('a raw input-change on a bounded field does not dirty the draft; the following input-commit does', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;

    const saveBtn = footerButton(el, 'Save changes');
    const ambient = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '25');
    await ambient.updateComplete;
    const nativeInput = ambient.shadowRoot.querySelector('input');

    nativeInput.value = '40';
    nativeInput.dispatchEvent(new Event('input'));
    await el.updateComplete;
    expect(saveBtn.disabled).to.equal(true);

    nativeInput.dispatchEvent(new Event('change'));
    await el.updateComplete;
    expect(saveBtn.disabled).to.equal(false);
  });

  it('an above-max commit clamps to max in the saved patch (int field)', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;

    const ambient = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '25');
    await ambient.updateComplete;
    const nativeInput = ambient.shadowRoot.querySelector('input');
    nativeInput.value = '999';
    nativeInput.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(footerButton(el, 'Save changes'));

    expect(detail.patch.ambientTemperatureC).to.equal(80);
    expect(Number.isInteger(detail.patch.ambientTemperatureC)).to.equal(true);
  });

  it('a below-min commit clamps to min in the saved patch (int field)', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;

    const nozzle = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '215');
    await nozzle.updateComplete;
    const nativeInput = nozzle.shadowRoot.querySelector('input');
    nativeInput.value = '20';
    nativeInput.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(footerButton(el, 'Save changes'));

    expect(detail.patch.nozzleTemperatureC).to.equal(170);
  });

  it('an above-max diameter commit clamps to max and saves as a float', async () => {
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    const diameter = [...el.shadowRoot.querySelectorAll('text-input')].find((ti) => ti.value === '1.75');
    await diameter.updateComplete;
    const nativeInput = diameter.shadowRoot.querySelector('input');
    nativeInput.value = '1.9';
    nativeInput.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(footerButton(el, 'Save changes'));

    expect(detail.patch.diameterMm).to.equal(1.85);
    expect(Number.isInteger(detail.patch.diameterMm)).to.equal(false);
  });

  it('displays a value already outside the new bounds as-is, without silently rewriting it', async () => {
    // BASE.ambientTemperatureC is 25, below the new 30-80 range — opening on it must not clamp
    // a value the user hasn't touched.
    const el = await fixture(html`<material-detail-dialog .material=${BASE}></material-detail-dialog>`);
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'temps' } }));
    await el.updateComplete;

    expect(row(el, 'Ambient').textContent).to.contain('25');
  });

  // ── Layout stability (no "pop" entering/leaving edit mode) ─────────────────

  it('the Name row keeps the same box (top/height) entering edit mode', async () => {
    // USER: Name only becomes a text-input in edit mode on a USER material (see _identityLocked)
    // — that's the case this layout check needs.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    const valueBox = () => row(el, 'Name').querySelector('.row-value').getBoundingClientRect();
    const before = valueBox();

    click(footerButton(el, 'Edit material'));
    await el.updateComplete;
    // text-input renders its own shadow content asynchronously (see #focusWhenReady's doc comment).
    await el.shadowRoot.querySelector('text-input').updateComplete;
    const after = valueBox();

    expect(after.top).to.be.closeTo(before.top, 0.5);
    expect(after.height).to.be.closeTo(before.height, 0.5);
    expect(after.left).to.be.closeTo(before.left, 0.5);
  });

  it('the Name field\'s text starts at the same x in view and edit mode', async () => {
    // USER: see note above.
    const el = await fixture(html`<material-detail-dialog .material=${USER}></material-detail-dialog>`);
    const valueEl = row(el, 'Name').querySelector('.row-value');
    const textNode = [...valueEl.childNodes].find((n) => n.nodeType === Node.TEXT_NODE && n.textContent.trim());
    const r = document.createRange();
    r.selectNodeContents(textNode);
    const viewTextLeft = r.getBoundingClientRect().left;

    click(footerButton(el, 'Edit material'));
    await el.updateComplete;
    const ti = el.shadowRoot.querySelector('text-input');
    await ti.updateComplete;
    const input = ti.shadowRoot.querySelector('input');
    const cs = getComputedStyle(input);
    const editTextLeft = input.getBoundingClientRect().left + parseFloat(cs.paddingLeft) + parseFloat(cs.borderLeftWidth);

    expect(editTextLeft).to.be.closeTo(viewTextLeft, 0.5);
  });

  // ── Creating mode ─────────────────────────────────────────────────────────

  const DRAFT = { ...USER, id: '', name: '', category: 'User' };
  const TYPES = [{ code: 'PLA', name: 'PLA' }, { code: 'ABS', name: 'ABS' }];

  it('opens already in edit mode, with no prior click', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${DRAFT} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(el.shadowRoot.querySelector('text-input')).to.exist;
  });

  it('falls back the title to "New material" when the draft\'s name is blank, and tracks it as typed', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${DRAFT} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(el.shadowRoot.querySelector('.title').textContent).to.contain('New material');

    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Workshop Black' } }));
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.title').textContent).to.contain('Workshop Black');
  });

  it('shows no ID row', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${DRAFT} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(row(el, 'ID')).to.not.exist;
  });

  it('renders the Material row as a select, and changing it updates the type and its display name', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, materialCode: 'PLA' }} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    const select = row(el, 'Material').querySelector('select');
    expect(select).to.exist;
    expect(select.value).to.equal('PLA');

    select.value = 'ABS';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-create', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Workshop Black' } }));
    await el.updateComplete;
    click(footerButton(el, 'Create material'));

    expect(detail.materialCode).to.equal('ABS');
  });

  it('shows "Create material" in the footer, with no Delete/Reset', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, name: 'Workshop Black' }} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(footerButton(el, 'Create material')).to.exist;
    expect(footerButton(el, 'Save changes')).to.not.exist;
    expect(footerButton(el, 'Delete material')).to.not.exist;
    expect(footerButton(el, 'Reset to base')).to.not.exist;
  });

  it('disables Create with a blank name, enables it once named', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${DRAFT} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(footerButton(el, 'Create material').disabled).to.equal(true);

    el.shadowRoot.querySelector('text-input').dispatchEvent(
      new CustomEvent('input-change', { detail: { value: 'Workshop Black' } }));
    await el.updateComplete;

    expect(footerButton(el, 'Create material').disabled).to.equal(false);
  });

  it('a copy-shaped, unedited draft (non-blank name) is immediately creatable', async () => {
    // _dirty would be false here (the draft equals its own baseline) — _createValid must not
    // use it, or a "copy an existing material" draft could never be created without a pointless
    // extra edit first.
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, name: 'Atomic Grey (Copy)' }} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    expect(footerButton(el, 'Create material').disabled).to.equal(false);
  });

  it('material-create carries {materialCode, patch} with all 19 patch keys and none of the derived fields', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, name: 'Workshop Black' }} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    let detail = null;
    el.addEventListener('material-create', (e) => { detail = e.detail; });
    click(footerButton(el, 'Create material'));

    expect(detail.materialCode).to.equal('PLA');
    expect(detail.patch).to.have.all.keys([
      'name', 'brand', 'category', 'diameterMm', 'filamentMultiplier', 'feedRateMultiplier',
      'ambientTemperatureC', 'firstLayerBedTemperatureC', 'bedTemperatureC',
      'firstLayerNozzleTemperatureC', 'nozzleTemperatureC', 'displayColourHex',
      'defaultLengthM', 'filled',
      'fanEnabled', 'fanSpeedMinPct', 'fanSpeedMaxPct', 'bridgeFanSpeedPct', 'fanFullLayer',
    ]);
    expect(detail.patch).to.not.have.property('materialCode');
    expect(detail.patch).to.not.have.property('materialName');
    expect(detail.patch).to.not.have.property('densityGcm3');
    expect(detail.patch).to.not.have.property('costGbpPerKg');
  });

  it('Escape while creating with a filled-in draft closes with no discard confirm', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, name: 'Workshop Black' }} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await el.updateComplete;

    expect(closed).to.equal(true);
    expect(el.shadowRoot.querySelector('.confirm-dialog')).to.not.exist;
  });

  it('Cancel dispatches close', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${DRAFT} .materialTypes=${TYPES}></material-detail-dialog>
    `);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });
    click(footerButton(el, 'Cancel'));

    expect(closed).to.equal(true);
  });

  it('saving shows "Creating…" and disables Create', async () => {
    const el = await fixture(html`
      <material-detail-dialog creating .material=${{ ...DRAFT, name: 'Workshop Black' }}
        .materialTypes=${TYPES} ?saving=${true}></material-detail-dialog>
    `);
    const btn = footerButton(el, 'Creating…');
    expect(btn).to.exist;
    expect(btn.disabled).to.equal(true);
  });

});

describe('material-detail-dialog part cooling', () => {
  const PLA_COOLING = { fanEnabled: true, fanSpeedMinPct: 100, fanSpeedMaxPct: 100, bridgeFanSpeedPct: 100, fanFullLayer: 2 };
  const ABS_COOLING = { fanEnabled: true, fanSpeedMinPct: 15, fanSpeedMaxPct: 40, bridgeFanSpeedPct: 60, fanFullLayer: 3 };
  const TYPES = [
    { code: 'PLA', name: 'PLA', cooling: PLA_COOLING },
    { code: 'ABS', name: 'ABS', cooling: ABS_COOLING },
  ];

  async function openCooling(material, extra = {}) {
    const el = await fixture(html`
      <material-detail-dialog .material=${material} .materialTypes=${TYPES} ?creating=${extra.creating}></material-detail-dialog>
    `);
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'cooling' } }));
    await el.updateComplete;
    return el;
  }

  it('has a Cooling tab showing the material\'s effective fan settings', async () => {
    const el = await openCooling(BASE);

    expect(row(el, 'Part cooling fan')).to.exist;
    expect(row(el, 'Regular speed').textContent).to.contain('100 %');
    expect(row(el, 'Maximum speed').textContent).to.contain('100 %');
    expect(row(el, 'Bridge speed').textContent).to.contain('100 %');
    expect(row(el, 'Full speed at layer').textContent).to.contain('2');
  });

  it('shows no "default" hint while a value matches its type\'s default', async () => {
    const el = await openCooling(BASE);
    expect(el.shadowRoot.querySelector('.hint')).to.not.exist;
  });

  it('hints the type default beside a value that differs from it', async () => {
    const el = await openCooling({ ...BASE, fanSpeedMaxPct: 60 });

    expect(row(el, 'Maximum speed').querySelector('.hint').textContent).to.contain('default 100 %');
    expect(row(el, 'Regular speed').querySelector('.hint')).to.not.exist;
  });

  it('flags a cooling value an override changed with a "was X" chip', async () => {
    const overridden = { ...BASE, origin: 'OVERRIDDEN', mutable: true, resettable: true, deletable: true,
      fanSpeedMaxPct: 60, original: { ...BASE } };
    const el = await openCooling(overridden);

    expect(row(el, 'Maximum speed').querySelector('.chip').textContent).to.contain('was 100 %');
  });

  it('turning the fan off locks the speed fields, and the patch carries the change', async () => {
    const el = await openCooling(BASE);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;
    expect(row(el, 'Maximum speed').querySelector('text-input')).to.exist;

    row(el, 'Part cooling fan').querySelector('rbx-toggle')
      .dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false } }));
    await el.updateComplete;

    expect(row(el, 'Maximum speed').querySelector('text-input')).to.not.exist;
    let detail;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(footerButton(el, 'Save changes'));
    expect(detail.patch.fanEnabled).to.equal(false);
  });

  it('an edited speed reaches the save patch as an integer', async () => {
    const el = await openCooling(BASE);
    click(footerButton(el, 'Override material'));
    await el.updateComplete;

    row(el, 'Maximum speed').querySelector('text-input')
      .dispatchEvent(new CustomEvent('input-commit', { detail: { value: '55' } }));
    await el.updateComplete;

    let detail;
    el.addEventListener('material-save', (e) => { detail = e.detail; });
    click(footerButton(el, 'Save changes'));
    expect(detail.patch.fanSpeedMaxPct).to.equal(55);
    expect(detail.patch.fanSpeedMinPct).to.equal(100);
  });

  it('while creating, picking a type resets the fan settings to that type\'s defaults', async () => {
    const draft = { ...BASE, id: '', name: 'New', origin: 'USER', category: 'User' };
    const el = await openCooling(draft, { creating: true });

    const select = el.shadowRoot.querySelector('select.type-select');
    // the Material row lives on the Physical tab; switch back to change the type
    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'physical' } }));
    await el.updateComplete;
    const typeSelect = el.shadowRoot.querySelector('select.type-select') ?? select;
    typeSelect.value = 'ABS';
    typeSelect.dispatchEvent(new Event('change'));
    await el.updateComplete;

    el.shadowRoot.querySelector('rbx-tabs').dispatchEvent(new CustomEvent('tab-change', { detail: { id: 'cooling' } }));
    await el.updateComplete;
    // editing: each speed is a text-input, so read its value rather than the row's text
    expect(row(el, 'Maximum speed').querySelector('text-input').value).to.equal('40');
    expect(row(el, 'Full speed at layer').querySelector('text-input').value).to.equal('3');
  });
});
