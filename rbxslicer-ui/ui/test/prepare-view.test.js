/**
 * prepare-view structural tests (Rule TE-1).
 *
 * `<prepare-view>` is mostly a layout shell. These tests assert the observable structure the
 * design's `Prepare.jsx` calls for (a stage + a side panel of fixed head/materials sections over a
 * scrolling Print settings region), not CSS values.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/prepare-view.js';
import { undoTarget, setUndoTarget } from '../src/state/project-undo.js';

describe('prepare-view', () => {

  it('renders a viewport stage hosting the bed viewport', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    expect(el.shadowRoot.querySelector('.canvas bed-viewport')).to.not.equal(null);
  });

  it('hands the active printer to the bed viewport', async () => {
    const printer = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };
    const el = await fixture(html`<prepare-view .printer=${printer}></prepare-view>`);
    expect(el.shadowRoot.querySelector('bed-viewport').printer).to.equal(printer);
  });

  it('renders the Print settings panel in the scrolling region below Print head and Materials', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const tags = [...el.shadowRoot.querySelector('.side').children].map((c) => c.localName + (c.className ? `.${c.className}` : ''));
    expect(tags).to.deep.equal(['printer-head-section', 'printer-materials-section', 'div.settings']);
    expect(el.shadowRoot.querySelector('.settings .scroller print-settings-section')).to.not.equal(null);
  });

  it('is inert, with a note saying why, while its project is being sliced — and editable otherwise', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    expect(el.shadowRoot.querySelector('.viewport').hasAttribute('inert')).to.be.false;
    expect(el.shadowRoot.querySelector('.slicing-note')).to.equal(null);

    el.slicing = true;
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.viewport').hasAttribute('inert')).to.be.true;
    expect(el.shadowRoot.querySelector('.side').hasAttribute('inert')).to.be.true;
    expect(el.shadowRoot.querySelector('.slicing-note').textContent).to.contain('Slicing');
  });

  describe('undo target', () => {
    afterEach(() => setUndoTarget(null));

    it('registers while mounted with what the project can undo and redo, and withdraws on removal', async () => {
      const el = await fixture(html`<prepare-view .projectUndo=${{ canUndo: true, canRedo: false }}></prepare-view>`);
      expect(undoTarget()).to.not.equal(null);
      expect(undoTarget().canUndo).to.equal(true);
      expect(undoTarget().canRedo).to.equal(false);

      el.projectUndo = { canUndo: true, canRedo: true };
      await el.updateComplete;
      expect(undoTarget().canRedo).to.equal(true);

      el.remove();
      expect(undoTarget()).to.equal(null);
    });

    it('offers nothing while there is no project or the project is being sliced', async () => {
      const el = await fixture(html`<prepare-view noProjects .projectUndo=${{ canUndo: true, canRedo: true }}></prepare-view>`);
      expect(undoTarget().canUndo).to.equal(false);
      expect(undoTarget().canRedo).to.equal(false);

      el.noProjects = false;
      await el.updateComplete;
      expect(undoTarget().canUndo).to.equal(true);

      el.slicing = true;
      await el.updateComplete;
      expect(undoTarget().canUndo).to.equal(false);
      expect(undoTarget().canRedo).to.equal(false);
    });

    it('does not withdraw a target another view registered since', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      const other = { canUndo: false, canRedo: false, undo() {}, redo() {} };
      setUndoTarget(other);
      el.remove();
      expect(undoTarget()).to.equal(other);
    });
  });

  it('hands the print profile state to the Print settings panel', async () => {
    const printProfiles = { headType: 'RBX01-DM', selectedId: 'normal', options: [], unavailable: null };
    const el = await fixture(html`<prepare-view .printProfiles=${printProfiles}></prepare-view>`);
    expect(el.shadowRoot.querySelector('print-settings-section').state).to.equal(printProfiles);
  });

  it('shows the shared Print head and Materials sections first once a printer is active', async () => {
    const printer = { identity: '0001', model: 'Robox', status: 'idle', reels: [], head: { present: false } };
    const el = await fixture(html`<prepare-view .printer=${printer}></prepare-view>`);
    const tags = [...el.shadowRoot.querySelector('.side').children].map((c) => c.localName);
    expect(tags.slice(0, 2)).to.deep.equal(['printer-head-section', 'printer-materials-section']);
  });

  it('omits head and materials entirely when no printer is active, rather than faking empty bays', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const head = el.shadowRoot.querySelector('printer-head-section');
    expect(head.shadowRoot.querySelector('side-panel-section')).to.equal(null);
  });



  describe('settings scroll region', () => {
    const tallState = { headType: 'RBX01-DM', selectedId: 'normal', options: [{ id: 'normal', name: 'Normal' }], unavailable: 'noHead' };

    it('shows no scroll button while the settings fit', async () => {
      const el = await fixture(html`<prepare-view style="height: 900px; width: 900px"></prepare-view>`);
      expect(el.shadowRoot.querySelector('.scroll-button')).to.equal(null);
    });

    it('offers "Scroll to bottom" when the settings overflow, and "Scroll to top" once at the end', async () => {
      const el = await fixture(html`<prepare-view .printProfiles=${tallState} style="height: 900px; width: 900px"></prepare-view>`);
      const scroller = el.shadowRoot.querySelector('.scroller');
      const filler = document.createElement('div');
      filler.style.height = '2000px';
      scroller.append(filler); // stands in for a tall panel
      scroller.dispatchEvent(new Event('scroll'));
      await el.updateComplete;

      const down = el.shadowRoot.querySelector('.scroll-button');
      expect(down.getAttribute('aria-label')).to.equal('Scroll to bottom');

      scroller.scrollTop = scroller.scrollHeight;
      scroller.dispatchEvent(new Event('scroll'));
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('.scroll-button').getAttribute('aria-label')).to.equal('Scroll to top');
    });
  });

  describe('no projects', () => {
    it('shows no overlay by default and leaves the stage and panel live', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      expect(el.shadowRoot.querySelector('.empty')).to.equal(null);
      expect(el.shadowRoot.querySelector('.viewport').inert).to.equal(false);
      expect(el.shadowRoot.querySelector('.side').inert).to.equal(false);
    });

    it('dims and inerts the stage and panel behind the overlay, naming the printer', async () => {
      const el = await fixture(html`<prepare-view noProjects .printer=${{ name: 'RBX02' }}></prepare-view>`);
      expect(el.shadowRoot.querySelector('.empty')).to.not.equal(null);
      expect(el.shadowRoot.querySelector('.viewport').inert).to.equal(true);
      expect(el.shadowRoot.querySelector('.side').inert).to.equal(true);
      expect(el.shadowRoot.querySelector('.empty-description').textContent).to.contain('RBX02');
    });

    it('offers create and open only — no recent models, no drop zone', async () => {
      const el = await fixture(html`<prepare-view noProjects></prepare-view>`);
      const labels = [...el.shadowRoot.querySelectorAll('.empty rbx-button')].map((b) => b.textContent.trim());
      expect(labels).to.deep.equal(['Create new project', 'Open existing project']);
    });

    for (const [variant, mode] of [['primary', 'create'], ['outlined', 'open']]) {
      it(`the ${mode} button fires project-source-chosen with mode '${mode}'`, async () => {
        const el = await fixture(html`<prepare-view noProjects></prepare-view>`);
        let detail = null;
        el.addEventListener('project-source-chosen', (e) => { detail = e.detail; });
        el.shadowRoot.querySelector(`.empty rbx-button[variant="${variant}"]`).click();
        expect(detail).to.deep.equal({ mode });
      });
    }
  });

  describe('model edits', () => {
    const calls = [];
    beforeEach(() => {
      calls.length = 0;
      window.javaCall = ({ request, onSuccess }) => { calls.push(JSON.parse(request)); onSuccess('{}'); };
    });
    afterEach(() => { delete window.javaCall; });

    it('turns the viewport\'s model-scale-change into a scale write for that model', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-scale-change', { detail: { index: 2, scale: 1.5 }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls.map((c) => [c.command, c.index, c.scale])).to.deep.equal([['setProjectModelScale', 2, 1.5]]);
    });

    it('turns the viewport\'s model-placement-change into a placement write for that model', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      const placement = { x: 105, y: 80, z: 0, turn: 30, lean: 0, twist: -15 };
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-placement-change', { detail: { index: 3, ...placement }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(1);
      expect(calls[0]).to.include({ command: 'setProjectModelPlacement', index: 3, ...placement });
    });

    it('turns the viewport\'s model-delete into a remove for that model', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-delete', { detail: { index: 1 }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls.map((c) => [c.command, c.index])).to.deep.equal([['removeProjectModel', 1]]);
    });

    it('turns the viewport\'s model-extruder-change into an extruder write for that model', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-extruder-change', { detail: { index: 1, extruder: 1 }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls.map((c) => [c.command, c.index, c.extruder])).to.deep.equal([['setProjectModelExtruder', 1, 1]]);
      expect(calls[0], 'a plain model has no node to name').to.not.have.property('path');
    });

    it('names the node of a group when the viewport\'s extruder change or delete is for one', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      const viewport = el.shadowRoot.querySelector('bed-viewport');
      viewport.dispatchEvent(
        new CustomEvent('model-extruder-change', { detail: { index: 1, path: [2], extruder: 1 }, bubbles: true, composed: true }));
      await aTimeout(10);
      viewport.dispatchEvent(
        new CustomEvent('model-delete', { detail: { index: 1, path: [0, 1] }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(2);
      expect(calls[0]).to.deep.include({ command: 'setProjectModelExtruder', index: 1, path: [2], extruder: 1 });
      expect(calls[1]).to.deep.include({ command: 'removeProjectModel', index: 1, path: [0, 1] });
    });

    it('sends a path through position 0 — the first part is not "no part"', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-delete', { detail: { index: 1, path: [0] }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls[0]).to.deep.include({ command: 'removeProjectModel', index: 1, path: [0] });
    });

    it('removes the whole model when the delete names no node', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-delete', { detail: { index: 1, path: [] }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(1);
      expect(calls[0]).to.not.have.property('path');
    });

    it('turns the viewport\'s model-group into one groupProjectModels write of those models, under that name', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-group', { detail: { indices: [0, 2, 3], name: 'Wings' }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(1);
      expect(calls[0]).to.deep.include({ command: 'groupProjectModels', indices: [0, 2, 3], name: 'Wings' });
    });

    it('turns the viewport\'s model-ungroup into an ungroupProjectModel write, naming the group\'s path only when nested', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      const viewport = el.shadowRoot.querySelector('bed-viewport');
      viewport.dispatchEvent(new CustomEvent('model-ungroup', { detail: { index: 2, path: [] }, bubbles: true, composed: true }));
      await aTimeout(10);
      viewport.dispatchEvent(new CustomEvent('model-ungroup', { detail: { index: 2, path: [1, 0] }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(2);
      expect(calls[0]).to.include({ command: 'ungroupProjectModel', index: 2 });
      expect(calls[0]).to.not.have.property('path');
      expect(calls[1]).to.deep.include({ command: 'ungroupProjectModel', index: 2, path: [1, 0] });
    });

    it('turns the viewport\'s model-lock-change into a setProjectGroupLocked write', async () => {
      const el = await fixture(html`<prepare-view></prepare-view>`);
      el.shadowRoot.querySelector('bed-viewport').dispatchEvent(
        new CustomEvent('model-lock-change', { detail: { index: 2, path: [], locked: true }, bubbles: true, composed: true }));
      await aTimeout(10);
      expect(calls).to.have.length(1);
      expect(calls[0]).to.include({ command: 'setProjectGroupLocked', index: 2, locked: true });
    });

    it('shows a refused group write on the viewport', async () => {
      window.javaCall = ({ onFailure }) => onFailure(409, 'Project is being sliced');
      const el = await fixture(html`<prepare-view></prepare-view>`);
      const viewport = el.shadowRoot.querySelector('bed-viewport');
      viewport.dispatchEvent(new CustomEvent('model-group', { detail: { indices: [0, 1], name: 'G' }, bubbles: true, composed: true }));
      await aTimeout(10);
      await el.updateComplete;
      expect(viewport.error).to.contain('sliced');
    });
  });
});
