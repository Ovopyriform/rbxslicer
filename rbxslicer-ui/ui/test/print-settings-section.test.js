/**
 * print-settings-section tests (Rule TE-1): the Prepare screen's Print settings panel offers the
 * fitted head's profiles and the overridable settings as pushed by Java, never flips a value
 * itself — every change is a bridge call — and snaps back with the refusal when Java rejects one.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/print-settings-section.js';

/** One overridable setting as `printProfiles.settings` carries it. */
const S = (value, profileValue = value) => ({ value, profileValue });

const SETTINGS = (over = {}) => ({
  layer_height: S(0.2),
  infill_sparse_density: S(30),
  wall_line_count: S(3),
  support_enable: S(false),
  support_structure: S('normal'),
  adhesion_type: S('skirt'),
  ironing_enabled: S(false),
  magic_spiralize: S(false),
  wall_line_width: S(0.4),
  bottom_layers: S(3),
  smooth_spiralized_contours: S(true),
  wall_extruder_nr: S(0),
  ...over,
});

const STATE = (over) => ({
  headType: 'RBX01-DM',
  selectedId: 'normal',
  options: [
    { id: 'draft', name: 'Draft', origin: 'DEFAULT' },
    { id: 'normal', name: 'Normal', origin: 'DEFAULT' },
    { id: 'fine', name: 'Fine', origin: 'DEFAULT' },
  ],
  settings: SETTINGS(),
  nozzleCount: 2,
  wallNozzleDiameter: 0.4,
  wallNozzles: [],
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

const profileSelect = (el) => el.shadowRoot.querySelector('select#profile');
const sections = (el) => [...el.shadowRoot.querySelectorAll('side-panel-section')];
const sectionTitles = (el) => sections(el).map((s) => s.title);
const section = (el, title) => sections(el).find((s) => s.title === title);
const slider = (el, label) => [...el.shadowRoot.querySelectorAll('rbx-slider')].find((s) => s.label === label);
const settle = async (el) => { await aTimeout(10); await el.updateComplete; };

const choose = async (el, value) => {
  profileSelect(el).value = value;
  profileSelect(el).dispatchEvent(new Event('change'));
  await settle(el);
};

/** Moves a slider and releases it, the way the pointer would (change events, then commit). */
const dragTo = async (el, label, value) => {
  const s = slider(el, label);
  s.dispatchEvent(new CustomEvent('slider-change', { detail: { value }, bubbles: true, composed: true }));
  await el.updateComplete;
  s.dispatchEvent(new CustomEvent('slider-commit', { detail: { value }, bubbles: true, composed: true }));
  await settle(el);
};

const sent = (calls) => calls.map((c) => [c.command, c.overrides ?? c.id]);

describe('print-settings-section', () => {
  afterEach(() => { delete window.javaCall; });

  describe('profile picker', () => {
    it('lists the head\'s profiles by name with the project\'s selection chosen', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      expect([...profileSelect(el).options].map((o) => o.textContent.trim())).to.deep.equal(['Draft', 'Normal', 'Fine']);
      expect(profileSelect(el).value).to.equal('normal');
      expect(profileSelect(el).disabled).to.equal(false);
    });

    for (const [unavailable, text] of [
      ['noProject', 'Open a project to choose a profile'],
      ['noHead', 'Fit a print head to choose a profile'],
      ['noProfiles', 'No profiles for the fitted print head'],
      ['noPrinter', 'Select a printer to choose a profile'],
    ]) {
      it(`is disabled and says why when ${unavailable}`, async () => {
        const el = await fixture(html`<print-settings-section
          .state=${STATE({ unavailable, options: [], selectedId: undefined, settings: undefined })}></print-settings-section>`);

        expect(profileSelect(el).disabled).to.equal(true);
        expect(profileSelect(el).title).to.equal(text);
        expect(el.shadowRoot.querySelector('.note').textContent).to.equal(text);
        expect(sectionTitles(el)).to.deep.equal(['Print settings']);
      });
    }

    it('is disabled as "no printer" before any state has arrived', async () => {
      const el = await fixture(html`<print-settings-section></print-settings-section>`);

      expect(profileSelect(el).disabled).to.equal(true);
    });

    it('asks Java to select the chosen profile', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await choose(el, 'fine');

      expect(sent(calls)).to.deep.equal([['setPrintProfile', 'fine']]);
    });

    it('snaps back to the pushed selection and shows the refusal when Java rejects the choice', async () => {
      installMock(new Error('Profile \'fine\' is not available for head RBX01-DM'));
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await choose(el, 'fine');

      expect(profileSelect(el).value).to.equal('normal');
      expect(el.shadowRoot.querySelector('.error').textContent).to.contain('not available');
    });
  });

  describe('regular mode', () => {
    it('shows Quality, Strength and Build after the Print settings block, closing with Build', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      expect(sectionTitles(el)).to.deep.equal(['Print settings', 'Quality', 'Strength', 'Build']);
      expect(sections(el).map((s) => Boolean(s.last))).to.deep.equal([false, false, false, true]);
    });

    it('shows the layer height, infill and wall thickness with their units', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      expect(slider(el, 'Layer height').display).to.equal('0.20 mm');
      expect(slider(el, 'Infill').display).to.equal('30%');
      // 3 walls x 0.4 mm lines, from the counts Cura stores
      expect(slider(el, 'Wall thickness').display).to.equal('1.2 mm');
    });

    it('offers walls up to 2.4 mm in whole lines', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);
      const walls = slider(el, 'Wall thickness');

      expect([walls.min, walls.max, walls.step]).to.deep.equal([1, 6, 1]);
    });

    it('shows Supports as off and Adhesion as the profile\'s, marking the profile option', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);
      const build = section(el, 'Build');

      const supports = build.querySelector('select#supports');
      expect(supports.value).to.equal('none');
      expect([...supports.options].map((o) => o.textContent.trim())).to.deep.equal(['None (profile)', 'Normal', 'Tree']);
      const adhesion = build.querySelector('select#adhesion');
      expect(adhesion.value).to.equal('skirt');
      expect([...adhesion.options].map((o) => o.textContent.trim())).to.deep.equal(['None', 'Skirt (profile)', 'Brim', 'Raft']);
    });

    it('does not show the spiral-only controls', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      expect(slider(el, 'Wall line width')).to.equal(undefined);
      expect(slider(el, 'Bottom thickness')).to.equal(undefined);
    });

    it('writes a dragged slider once, on release, as the Cura setting', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await dragTo(el, 'Infill', 45);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { infill_sparse_density: 45 }]]);
    });

    it('previews a dragged value without writing until the slider is released', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      slider(el, 'Infill').dispatchEvent(new CustomEvent('slider-change', { detail: { value: 50 }, bubbles: true, composed: true }));
      await el.updateComplete;

      expect(slider(el, 'Infill').value).to.equal(50);
      expect(slider(el, 'Infill').display).to.equal('50%');
      expect(calls).to.deep.equal([]);
    });

    it('writes wall thickness as a line count', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await dragTo(el, 'Wall thickness', 5);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { wall_line_count: 5 }]]);
    });

    it('writes the supports choice and the adhesion choice', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);
      const build = section(el, 'Build');

      build.querySelector('select#supports').value = 'tree';
      build.querySelector('select#supports').dispatchEvent(new Event('change'));
      await settle(el);
      build.querySelector('select#adhesion').value = 'brim';
      build.querySelector('select#adhesion').dispatchEvent(new Event('change'));
      await settle(el);

      expect(sent(calls)).to.deep.equal([
        ['setPrintSettings', { support_enable: true, support_structure: 'tree' }],
        ['setPrintSettings', { adhesion_type: 'brim' }],
      ]);
    });

    it('writes the ironing toggle in the Build section', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);
      const toggle = [...section(el, 'Build').querySelectorAll('rbx-toggle')].find((x) => x.label === 'Ironing');

      toggle.dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: true }, bubbles: true, composed: true }));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { ironing_enabled: true }]]);
    });

    it('has no ironing toggle while spiralizing, which has no top surface to iron', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ magic_spiralize: S(true, false) }) })}></print-settings-section>`);

      expect([...el.shadowRoot.querySelectorAll('rbx-toggle')].map((x) => x.label)).to.not.include('Ironing');
    });

    it('lists none and each support structure, showing the one pushed back', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ support_enable: S(true, false), support_structure: S('tree', 'normal') }) })}></print-settings-section>`);
      const select = section(el, 'Build').querySelector('select#supports');

      expect([...select.options].map((o) => o.value)).to.deep.equal(['none', 'normal', 'tree']);
      expect(select.value).to.equal('tree');
    });

    it('choosing none turns supports off and drops any structure override', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ support_enable: S(true, false) }) })}></print-settings-section>`);
      const select = section(el, 'Build').querySelector('select#supports');

      select.value = 'none';
      select.dispatchEvent(new Event('change'));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { support_enable: false, support_structure: null }]]);
    });

    it('layer height alone writes only layer height in regular mode', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await dragTo(el, 'Layer height', 0.1);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { layer_height: 0.1 }]]);
    });
  });

  describe('changes from the profile', () => {
    const CHANGED = STATE({
      settings: SETTINGS({
        layer_height: S(0.15, 0.2),
        infill_sparse_density: S(45, 30),
        support_enable: S(true, false),
        ironing_enabled: S(true, false),
      }),
    });

    it('hides the changed line while nothing differs from the profile', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('counts the changed settings of the current mode', async () => {
      const el = await fixture(html`<print-settings-section .state=${CHANGED}></print-settings-section>`);

      const line = el.shadowRoot.querySelector('.changed');
      expect(line.classList.contains('visible')).to.equal(true);
      expect(line.querySelector('.text').textContent).to.equal('4 settings changed from profile');
    });

    it('says "1 setting" for a single change', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ layer_height: S(0.15, 0.2) }) })}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
    });

    it('does not count spiral-only changes while in regular mode', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ wall_extruder_nr: S(1, 0), smooth_spiralized_contours: S(false, true) }) })}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('counts bottom layers in regular mode too: the Advanced dialog edits it there', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: SETTINGS({ bottom_layers: S(6, 3) }) })}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
    });

    it('marks each changed control against the profile value', async () => {
      const el = await fixture(html`<print-settings-section .state=${CHANGED}></print-settings-section>`);

      expect(slider(el, 'Layer height').profileValue).to.equal(0.2);
      expect(slider(el, 'Layer height').profileDisplay).to.equal('0.20 mm');
      expect(slider(el, 'Infill').profileDisplay).to.equal('30%');
      expect(section(el, 'Build').querySelector('.dot').title).to.equal('Changed from profile (none)');
    });

    it('resets a single setting by clearing just that override', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${CHANGED}></print-settings-section>`);

      slider(el, 'Infill').dispatchEvent(new CustomEvent('slider-reset', { detail: { profileValue: 30 }, bubbles: true, composed: true }));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { infill_sparse_density: null }]]);
    });

    it('"Reset all" clears every changed setting of the current mode, but not the spiralize mode', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${CHANGED}></print-settings-section>`);

      el.shadowRoot.querySelector('.changed button').click();
      await settle(el);

      expect(calls).to.have.length(1);
      expect(calls[0].overrides).to.deep.equal({
        layer_height: null, infill_sparse_density: null, support_enable: null, support_structure: null, ironing_enabled: null,
      });
    });
  });

  describe('spiral mode', () => {
    const SPIRAL = (over = {}, stateOver = {}) => STATE({
      settings: SETTINGS({ magic_spiralize: S(true, false), ...over }),
      ...stateOver,
    });

    it('turns the Spiralize toggle on and writes it', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      const toggle = section(el, 'Print settings').querySelector('rbx-toggle');
      expect(toggle.checked).to.equal(false);
      toggle.dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: true }, bubbles: true, composed: true }));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { magic_spiralize: true }]]);
    });

    it('also clears the overrides a spiral print cannot use, in the same write', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE({
        settings: SETTINGS({ support_enable: { value: true, profileValue: false, overridden: true }, infill_sparse_density: { value: 60, profileValue: 30, overridden: true } }),
      })}></print-settings-section>`);

      section(el, 'Print settings').querySelector('rbx-toggle')
        .dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: true }, bubbles: true, composed: true }));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { magic_spiralize: true, infill_sparse_density: null, support_enable: null }]]);
    });

    it('swaps Strength for Shape and keeps Quality and Build', async () => {
      const el = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);

      expect(sectionTitles(el)).to.deep.equal(['Print settings', 'Quality', 'Shape', 'Build']);
      expect(section(el, 'Print settings').querySelector('rbx-toggle').checked).to.equal(true);
    });

    it('explains what is off while spiralizing and drops the Supports toggle', async () => {
      const el = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);
      const build = section(el, 'Build');

      expect(build.querySelector('.note').textContent).to.contain('Infill, top layers and supports are off');
      expect(build.querySelector('rbx-toggle')).to.equal(null);
      expect(slider(el, 'Infill')).to.equal(undefined);
    });

    it('shows bottom thickness as layers x layer height, capped at 3 mm', async () => {
      const el = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);
      const bottom = slider(el, 'Bottom thickness');

      expect(bottom.display).to.equal('0.60 mm'); // 3 x 0.2
      expect([bottom.min, bottom.max]).to.deep.equal([0, 15]); // floor(3 / 0.2)
    });

    it('writes bottom thickness as a layer count', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);

      await dragTo(el, 'Bottom thickness', 6);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { bottom_layers: 6 }]]);
    });

    it('re-snaps the bottom layers in the same write when the layer height changes, keeping its thickness', async () => {
      const calls = installMock({});
      // 4 layers of 0.2 mm = 0.8 mm; at 0.3 mm layers that needs ceil(0.8 / 0.3) = 3 layers
      const el = await fixture(html`<print-settings-section
        .state=${SPIRAL({ bottom_layers: S(4, 4) })}></print-settings-section>`);

      await dragTo(el, 'Layer height', 0.3);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { layer_height: 0.3, bottom_layers: 3 }]]);
    });

    it('caps the re-snapped bottom at 3 mm', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section
        .state=${SPIRAL({ bottom_layers: S(15, 15) })}></print-settings-section>`);

      await dragTo(el, 'Layer height', 0.25); // 3 mm of 0.2 -> still 3 mm at most: floor(3 / 0.25) = 12

      expect(calls[0].overrides.bottom_layers).to.equal(12);
    });

    it('sizes the wall line width slider from the wall nozzle, widened to include the profile value', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${SPIRAL({ wall_line_width: S(0.4) }, { wallNozzleDiameter: 0.4 })}></print-settings-section>`);
      const width = slider(el, 'Wall line width');

      expect([width.min, width.max]).to.deep.equal([0.3, 0.6]);
      expect(width.marks).to.deep.equal(['0.30', '0.60']);

      // a profile whose lines are wider than 1.5x the nozzle still has to fit its own tick
      const wide = await fixture(html`<print-settings-section
        .state=${SPIRAL({ wall_line_width: S(0.8) }, { wallNozzleDiameter: 0.3 })}></print-settings-section>`);
      expect(slider(wide, 'Wall line width').max).to.equal(0.8);
    });

    it('writes the wall line width rounded to the slider\'s 0.01 mm', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);

      await dragTo(el, 'Wall line width', 0.4500001);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { wall_line_width: 0.45 }]]);
    });

    describe('wall nozzle', () => {
      const SINGLE = { headType: 'RBX01-SM', nozzleCount: 2, wallNozzles: [0.3, 0.8], wallNozzleDiameter: 0.3 };
      const picker = (el) => section(el, 'Shape').querySelector('select[aria-label="Wall nozzle"]');

      it('is offered only where the head lets the print choose its nozzle', async () => {
        // two nozzles on two extruders (dual material): each model picks its own, nothing to choose here
        const dual = await fixture(html`<print-settings-section .state=${SPIRAL()}></print-settings-section>`);
        expect(picker(dual)).to.equal(null);

        const single = await fixture(html`<print-settings-section .state=${SPIRAL({}, SINGLE)}></print-settings-section>`);
        expect(picker(single)).to.not.equal(null);
        expect(picker(single).disabled).to.equal(false);
        expect([...picker(single).options].map((o) => o.textContent)).to.deep.equal(['0.3 mm (profile)', '0.8 mm']);
        expect(picker(single).value).to.equal('0');

        const regular = await fixture(html`<print-settings-section
          .state=${STATE({ ...SINGLE })}></print-settings-section>`);
        expect(section(regular, 'Quality')).to.not.equal(undefined);
        expect(regular.shadowRoot.querySelector('select[aria-label="Wall nozzle"]')).to.equal(null);
      });

      it('writes the chosen nozzle index and shows the one that was pushed back', async () => {
        const calls = installMock({});
        const el = await fixture(html`<print-settings-section .state=${SPIRAL({}, SINGLE)}></print-settings-section>`);

        picker(el).value = '1';
        picker(el).dispatchEvent(new Event('change'));
        await settle(el);
        expect(sent(calls)).to.deep.equal([['setPrintSettings', { wall_extruder_nr: 1 }]]);

        // nothing flips locally: the pushed state decides what is shown, and the profile's own pick is marked
        el.state = SPIRAL({ wall_extruder_nr: S(1, 0) }, { ...SINGLE, wallNozzleDiameter: 0.8 });
        await el.updateComplete;
        expect(picker(el).value).to.equal('1');
        expect(picker(el).classList.contains('modified')).to.equal(true);
        expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
      });

      it('is reset along with the other spiral settings', async () => {
        const calls = installMock({});
        const el = await fixture(html`<print-settings-section
          .state=${SPIRAL({ wall_extruder_nr: S(1, 0) }, SINGLE)}></print-settings-section>`);

        el.shadowRoot.querySelector('.changed button').click();
        await settle(el);

        expect(sent(calls)[0][1]).to.include({ wall_extruder_nr: null });
      });
    });

    it('counts spiral changes, including the wall line width', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${SPIRAL({ wall_line_width: S(0.5, 0.4), smooth_spiralized_contours: S(false, true) })}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('2 settings changed from profile');
    });
  });

  describe('failures', () => {
    it('snaps a dragged slider back and shows the refusal when Java rejects the write', async () => {
      installMock(new Error('Settings rejected: settings.layer_height is missing or not numeric'));
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      await dragTo(el, 'Layer height', 0.1);

      expect(slider(el, 'Layer height').value).to.equal(0.2);
      expect(el.shadowRoot.querySelector('.error').textContent).to.contain('Settings rejected');
    });

    it('drops a previewed value when a push lands', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);
      slider(el, 'Infill').dispatchEvent(new CustomEvent('slider-change', { detail: { value: 50 }, bubbles: true, composed: true }));
      await el.updateComplete;

      el.state = STATE({ settings: SETTINGS({ infill_sparse_density: S(50, 30) }) });
      await el.updateComplete;

      expect(slider(el, 'Infill').value).to.equal(50); // now the pushed value, not the preview
      expect(slider(el, 'Infill').profileValue).to.equal(30);
    });

    it('is a single write at a time: controls are disabled while one is in flight', async () => {
      let finish;
      window.javaCall = ({ onSuccess }) => { finish = () => onSuccess('{}'); };
      const el = await fixture(html`<print-settings-section .state=${STATE()}></print-settings-section>`);

      dragTo(el, 'Infill', 45);
      await aTimeout(10);
      await el.updateComplete;

      expect(slider(el, 'Infill').disabled).to.equal(true);
      expect(profileSelect(el).disabled).to.equal(true);
      finish();
      await settle(el);
      expect(slider(el, 'Infill').disabled).to.equal(false);
    });
  });
  describe('advanced settings', () => {
    const SPECS = {
      speed_infill: { kind: 'float', min: 1, max: 200, unit: 'mm/s' },
      top_layers: { kind: 'int', min: 0, max: 60 },
      z_seam_type: { kind: 'enum', choices: ['back', 'random'] },
      bridge_settings_enabled: { kind: 'bool' },
    };
    const ADV = (over = {}) => SETTINGS({
      speed_infill: S(25),
      top_layers: S(3),
      z_seam_type: S('back'),
      bridge_settings_enabled: S(false),
      ...over,
    });
    const advancedButton = (el) => el.shadowRoot.querySelector('.advanced rbx-button');
    const dialog = (el) => el.shadowRoot.querySelector('advanced-print-settings-dialog');

    it('offers an Advanced settings button at the foot of the panel, in both modes', async () => {
      for (const magic of [false, true]) {
        const el = await fixture(html`<print-settings-section
          .state=${STATE({ settings: ADV({ magic_spiralize: S(magic, false) }) })} .specs=${SPECS}></print-settings-section>`);

        expect(advancedButton(el).textContent.trim()).to.equal('Advanced settings');
        expect(section(el, 'Build').contains(advancedButton(el))).to.equal(true);
      }
    });

    it('has no button, and no dialog, while nothing can be chosen', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ unavailable: 'noProject', options: [], selectedId: undefined, settings: undefined })}></print-settings-section>`);

      expect(advancedButton(el)).to.equal(null);
      expect(dialog(el)).to.equal(null);
    });

    it('opens the dialog, and cancelling it closes without writing', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE({ settings: ADV() })} .specs=${SPECS}></print-settings-section>`);

      advancedButton(el).shadowRoot.querySelector('button').click();
      await el.updateComplete;
      expect(dialog(el).open).to.equal(true);

      dialog(el).dispatchEvent(new CustomEvent('cancel'));
      await el.updateComplete;
      expect(dialog(el).open).to.equal(false);
      expect(calls).to.have.length(0);
    });

    it('applies the dialog\'s overrides in one write and closes', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section .state=${STATE({ settings: ADV() })} .specs=${SPECS}></print-settings-section>`);
      advancedButton(el).shadowRoot.querySelector('button').click();
      await el.updateComplete;

      dialog(el).dispatchEvent(new CustomEvent('apply', { detail: { overrides: { speed_infill: 40, top_layers: null } } }));
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { speed_infill: 40, top_layers: null }]]);
      expect(dialog(el).open).to.equal(false);
    });

    it('keeps the dialog open and shows the refusal in it when Java rejects the write', async () => {
      installMock(new Error("'speed_infill' must be between 1.0 and 200.0"));
      const el = await fixture(html`<print-settings-section .state=${STATE({ settings: ADV() })} .specs=${SPECS}></print-settings-section>`);
      advancedButton(el).shadowRoot.querySelector('button').click();
      await el.updateComplete;

      dialog(el).dispatchEvent(new CustomEvent('apply', { detail: { overrides: { speed_infill: 500 } } }));
      await settle(el);

      expect(dialog(el).open).to.equal(true);
      expect(dialog(el).error).to.contain('speed_infill');
      expect(el.shadowRoot.querySelector('.error')).to.equal(null); // not behind the dialog, under the Spiralize row
    });

    it('closes the dialog if the project goes away under it', async () => {
      const el = await fixture(html`<print-settings-section .state=${STATE({ settings: ADV() })} .specs=${SPECS}></print-settings-section>`);
      advancedButton(el).shadowRoot.querySelector('button').click();
      await el.updateComplete;

      el.state = STATE({ unavailable: 'noProject', options: [], selectedId: undefined, settings: undefined });
      await el.updateComplete;
      el.state = STATE({ settings: ADV() });
      await el.updateComplete;

      expect(dialog(el).open).to.equal(false);
    });

    it('counts a setting changed in the dialog, and Reset all clears it', async () => {
      const calls = installMock({});
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ speed_infill: S(40, 25) }) })} .specs=${SPECS}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
      el.shadowRoot.querySelector('.changed button').click();
      await settle(el);

      expect(sent(calls)).to.deep.equal([['setPrintSettings', { speed_infill: null }]]);
    });

    it('does not count a setting that the current mode hides', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ magic_spiralize: S(true, false), speed_infill: S(40, 25) }) })} .specs=${SPECS}></print-settings-section>`);

      // speed_infill (infill speed) means nothing to a spiral print
      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('does not count a setting that merely follows an overridden one', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ speed_infill: { value: 40, profileValue: 25, overridden: false } }) })} .specs=${SPECS}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('does not count a setting that the current adhesion type hides', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ brim_gap: { value: 2, profileValue: 0, overridden: true } }) })} .specs=${SPECS}></print-settings-section>`);

      // the profile's adhesion is skirt: a brim distance means nothing to it
      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('does not count a setting whose on/off switch is off', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ bridge_wall_speed: { value: 30, profileValue: 15, overridden: true } }) })} .specs=${SPECS}></print-settings-section>`);

      // bridge settings are off, so a bridge speed means nothing to the print
      expect(el.shadowRoot.querySelector('.changed').classList.contains('visible')).to.equal(false);
    });

    it('counts a dependent setting once its switch is on', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ bridge_settings_enabled: S(true), bridge_wall_speed: { value: 30, profileValue: 15, overridden: true } }) })} .specs=${SPECS}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
    });

    it('counts choosing brim once, although the host also overrides brim_line_count', async () => {
      const el = await fixture(html`<print-settings-section
        .state=${STATE({ settings: ADV({ adhesion_type: S('brim', 'skirt'), brim_line_count: S(5, 0) }) })} .specs=${SPECS}></print-settings-section>`);

      expect(el.shadowRoot.querySelector('.changed .text').textContent).to.equal('1 setting changed from profile');
    });
  });
});
