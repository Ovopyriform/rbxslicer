/**
 * model-detail-dialog behavioral tests (Rule TE-1).
 *
 * This component makes no bridge calls of its own (Rule L-7/B-5) — these tests drive it purely
 * through its `model`/`saving`/`errorMessage` properties and assert on the events it emits.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/model-detail-dialog.js';

const BUNDLED_MODEL = {
  libraryId: 'bundled', libraryName: 'Sample Models', id: 'SAMPLE-001', displayName: '3DBenchy',
  originalFileName: 'benchy.stl', description: 'The torture test.', categories: ['Sample', 'Test prints'],
  format: 'stl', fileSizeBytes: 11264, dateAdded: '2024-01-01T00:00:00Z',
  origin: 'BUNDLED', mutable: false, favourite: false,
};

const USER_MODEL = {
  libraryId: 'lib-user-1', libraryName: 'My models', id: 'M0123456789ABCDE', displayName: 'Cable clip',
  originalFileName: 'cable_clip.stl', description: 'My own clip.', categories: ['Functional'],
  format: 'stl', fileSizeBytes: 2048, dateAdded: '2024-01-03T00:00:00Z',
  origin: 'USER', mutable: true, favourite: false,
};

/** Finds an `<rbx-button>` in the dialog by its exact (trimmed) label text, then clicks its
 *  real inner `<button>` — same pattern as new-material-modal.test.js. */
function clickButton(el, text) {
  const button = [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
  button.shadowRoot.querySelector('button').click();
}

function findButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

describe('model-detail-dialog', () => {

  it('renders nothing when no model is set', async () => {
    const el = await fixture(html`<model-detail-dialog></model-detail-dialog>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('shows the model\'s name, library, description, categories and file metadata', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);

    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Cable clip');
    expect(el.shadowRoot.querySelector('.subtitle').textContent).to.include('My models');
    expect(el.shadowRoot.querySelector('.field-value.desc').textContent).to.include('My own clip.');
    expect([...el.shadowRoot.querySelectorAll('tag-pill')].map((t) => t.textContent)).to.deep.equal(['Functional']);
    // File name is omitted from the kv-grid by product request.
    expect(el.shadowRoot.textContent).to.not.include('cable_clip.stl');
    expect(el.shadowRoot.textContent).to.include('STL');
    expect(el.shadowRoot.textContent).to.include('2 KB');
  });

  it('badges a STEP model with its format', async () => {
    const model = { ...USER_MODEL, originalFileName: 'bracket.step', format: 'step' };
    const el = await fixture(html`<model-detail-dialog .model=${model}></model-detail-dialog>`);

    expect(el.shadowRoot.textContent).to.include('STEP');
  });

  it('Edit is disabled for a read-only (bundled) model, enabled for a mutable one', async () => {
    const bundled = await fixture(html`<model-detail-dialog .model=${BUNDLED_MODEL}></model-detail-dialog>`);
    expect(findButton(bundled, 'Edit').hasAttribute('disabled')).to.be.true;

    const user = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    expect(findButton(user, 'Edit').hasAttribute('disabled')).to.be.false;
  });

  it('"Add to project" is disabled, with the reason as its title, until a project can take it', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL} .addToProjectReason=${'No active project'}></model-detail-dialog>`);
    const button = findButton(el, 'Add to project');
    expect(button.hasAttribute('disabled')).to.be.true;
    expect(button.getAttribute('title')).to.equal('No active project');
  });

  it('"Add to project" emits model-add-to-project for this model when enabled', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${BUNDLED_MODEL} .canAddToProject=${true}></model-detail-dialog>`);
    let detail = null;
    el.addEventListener('model-add-to-project', (e) => { detail = e.detail; });

    clickButton(el, 'Add to project');

    expect(detail).to.deep.equal({ libraryId: 'bundled', modelId: 'SAMPLE-001' });
  });

  it('entering edit mode does not mutate the model prop (Rule L-10)', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;

    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Changed name';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(el.model.displayName).to.equal('Cable clip');
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Changed name');
  });

  it('Cancel discards the draft without emitting a save', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    let saved = false;
    el.addEventListener('model-save', () => { saved = true; });

    clickButton(el, 'Edit');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Changed name';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    clickButton(el, 'Cancel');
    await el.updateComplete;

    expect(saved).to.be.false;
    expect(el._editing).to.be.false;
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Cable clip');
  });

  it('Save changes emits model-save with {libraryId, modelId, patch}', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    let detail = null;
    el.addEventListener('model-save', (e) => { detail = e.detail; });

    clickButton(el, 'Edit');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Cable clip v2';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    clickButton(el, 'Save changes');

    expect(detail).to.deep.equal({
      libraryId: 'lib-user-1',
      modelId: 'M0123456789ABCDE',
      patch: { displayName: 'Cable clip v2', description: 'My own clip.' },
    });
  });

  it('Save changes is disabled once the name is cleared', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = '   ';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(findButton(el, 'Save changes').hasAttribute('disabled')).to.be.true;
  });

  it('a rejected write shows the error inline and keeps the dialog in edit mode', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;

    el.errorMessage = 'Library is read-only: My models';
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.error').textContent).to.include('read-only');
    expect(el._editing).to.be.true;
  });

  it('Escape closes the dialog', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.be.true;
  });

  it('opening a different model resets any in-progress edit', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;
    expect(el._editing).to.be.true;

    el.model = BUNDLED_MODEL;
    await el.updateComplete;

    expect(el._editing).to.be.false;
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('3DBenchy');
  });

  it('a same-model refresh from Save changes exits edit mode', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;
    expect(el._editing).to.be.true;

    clickButton(el, 'Save changes');
    // model-library-mode.js#write hands down a fresh object (same libraryId/id) once the save
    // round trip resolves — simulate that here, since this dialog makes no bridge calls itself.
    el.model = { ...USER_MODEL, displayName: 'Cable clip v2' };
    await el.updateComplete;

    expect(el._editing).to.be.false;
    expect(el._draft).to.be.null;
  });

  it('a same-model refresh NOT caused by this dialog\'s own save (e.g. a thumbnail save mid-edit) does not wipe the unsaved draft', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Renamed while editing';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;
    expect(el._draft.displayName).to.equal('Renamed while editing');

    // Simulate a thumbnail-save round trip: model-library-mode.js hands down a fresh (same
    // libraryId/id) object, same shape a real bridge.saveModelThumbnail response would produce —
    // this dialog's own #onSnapshotClick was never called, so no save was "submitted".
    el.model = { ...USER_MODEL, hasThumbnail: true };
    await el.updateComplete;

    expect(el._editing).to.be.true;
    expect(el._draft.displayName).to.equal('Renamed while editing');
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Renamed while editing');
  });

  it('clicking the snapshot button after a save that never round-tripped does not later wipe an unrelated draft', async () => {
    // Pins the #awaitingOwnSave staleness edge case: a save whose write rejects (or whose
    // response just hasn't landed yet) never reassigns `model` (see the existing "a rejected
    // write shows the error inline" test) — so without clearing the flag in #onSnapshotClick, a
    // *later*, unrelated same-model refresh (e.g. a thumbnail save) would be wrongly treated as
    // "the edit was submitted" and would close edit mode / drop the draft.
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    clickButton(el, 'Edit');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Attempted rename';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    // "Save changes" is clicked but nothing ever answers it (no listener re-assigns `model`,
    // matching a save that's rejected or still in flight) — #awaitingOwnSave is left set.
    clickButton(el, 'Save changes');
    await el.updateComplete;
    expect(el._editing).to.be.true; // still mid-edit — the (non-existent) write never resolved

    const preview = el.shadowRoot.querySelector('model-preview');
    preview.captureSnapshot = () => 'data:image/png;base64,AAAA';
    el.shadowRoot.querySelector('icon-button.snapshot-btn').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    // Now a real, unrelated write resolves (the thumbnail save the click above triggered).
    el.model = { ...USER_MODEL, hasThumbnail: true };
    await el.updateComplete;

    expect(el._editing).to.be.true;
    expect(el._draft.displayName).to.equal('Attempted rename');
  });

  it('shows no Dimensions/Volume rows before mesh-loaded fires', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    expect(el.shadowRoot.textContent).to.not.include('Dimensions');
    expect(el.shadowRoot.textContent).to.not.include('Volume');
  });

  it('renders Dimensions/Volume once <model-preview> emits mesh-loaded', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    const preview = el.shadowRoot.querySelector('model-preview');

    preview.dispatchEvent(new CustomEvent('mesh-loaded', {
      detail: {
        bounds: { minX: 0, minY: 0, minZ: 0, maxX: 47, maxY: 19, maxZ: 28, width: 47, height: 19, depth: 28 },
        volume: 12400,
        triangleCount: 1200,
      },
      bubbles: true,
      composed: true,
    }));
    await el.updateComplete;

    expect(el.shadowRoot.textContent).to.include('Dimensions');
    // width x depth x height, per formatDimensions — not the raw bounds field order
    expect(el.shadowRoot.textContent).to.include('47 × 28 × 19 mm');
    // Volume is omitted from the kv-grid by product request, though the event still carries it.
    expect(el.shadowRoot.textContent).to.not.include('Volume');
    expect(el.shadowRoot.textContent).to.not.include('12.4 cm³');
  });

  it('clears the previous model\'s Dimensions/Volume when a different model is opened', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    const preview = el.shadowRoot.querySelector('model-preview');
    preview.dispatchEvent(new CustomEvent('mesh-loaded', {
      detail: { bounds: { minX: 0, minY: 0, minZ: 0, maxX: 10, maxY: 10, maxZ: 10, width: 10, height: 10, depth: 10 }, volume: 1000, triangleCount: 12 },
      bubbles: true,
      composed: true,
    }));
    await el.updateComplete;
    expect(el.shadowRoot.textContent).to.include('Dimensions');

    el.model = BUNDLED_MODEL;
    await el.updateComplete;

    expect(el.shadowRoot.textContent).to.not.include('Dimensions');
    expect(el.shadowRoot.textContent).to.not.include('Volume');
  });

  it('keeps Dimensions/Volume when the same model is refreshed (e.g. after a thumbnail save)', async () => {
    const el = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    const preview = el.shadowRoot.querySelector('model-preview');
    preview.dispatchEvent(new CustomEvent('mesh-loaded', {
      detail: { bounds: { minX: 0, minY: 0, minZ: 0, maxX: 10, maxY: 10, maxZ: 10, width: 10, height: 10, depth: 10 }, volume: 1000, triangleCount: 12 },
      bubbles: true,
      composed: true,
    }));
    await el.updateComplete;
    expect(el.shadowRoot.textContent).to.include('Dimensions');

    // Same (libraryId, id) but a new object — exactly what model-library-mode.js#write hands down
    // after any bridge write, including a thumbnail save, since it always reads the refreshed
    // ModelLibraryState back from the server rather than mutating the existing model in place.
    el.model = { ...USER_MODEL, hasThumbnail: true };
    await el.updateComplete;

    expect(el.shadowRoot.textContent).to.include('Dimensions');
    expect(el.shadowRoot.textContent).to.include('10 × 10 × 10 mm');
  });

  it('snapshot button is disabled for a read-only (bundled) model, enabled for a mutable one', async () => {
    const bundled = await fixture(html`<model-detail-dialog .model=${BUNDLED_MODEL}></model-detail-dialog>`);
    expect(bundled.shadowRoot.querySelector('icon-button.snapshot-btn').hasAttribute('disabled')).to.be.true;

    const user = await fixture(html`<model-detail-dialog .model=${USER_MODEL}></model-detail-dialog>`);
    expect(user.shadowRoot.querySelector('icon-button.snapshot-btn').hasAttribute('disabled')).to.be.false;
  });
});
