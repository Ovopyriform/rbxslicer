/**
 * advanced-print-settings-dialog tests (Rule TE-1): a modal that edits a *draft* of the curated
 * Cura settings and hands it to its parent on Apply — never writing anything itself.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/advanced-print-settings-dialog.js';

const S = (value, profileValue = value) => ({ value, profileValue });

const SPECS = {
  layer_height: { kind: 'float', min: 0.05, max: 0.3, unit: 'mm' },
  wall_line_width: { kind: 'float', min: 0.1, max: 2, unit: 'mm' },
  speed_infill: { kind: 'float', min: 1, max: 200, unit: 'mm/s' },
  top_layers: { kind: 'int', min: 0, max: 60 },
  z_seam_type: { kind: 'enum', choices: ['back', 'shortest', 'random', 'sharpest_corner'] },
  support_enable: { kind: 'bool' },
  smooth_spiralized_contours: { kind: 'bool' },
  magic_spiralize: { kind: 'bool' },
};

const SETTINGS = (over = {}) => ({
  layer_height: S(0.2),
  wall_line_width: S(0.4),
  speed_infill: S(25),
  top_layers: S(3),
  z_seam_type: S('sharpest_corner'),
  support_enable: S(false),
  smooth_spiralized_contours: S(true),
  ...over,
});

const open = (props = {}) => fixture(html`<advanced-print-settings-dialog open
  .settings=${props.settings ?? SETTINGS()} .specs=${SPECS} ?spiral=${props.spiral ?? false}
  ?busy=${props.busy ?? false} .error=${props.error ?? ''}></advanced-print-settings-dialog>`);

const categories = (el) => [...el.shadowRoot.querySelectorAll('.category')];
const categoryNames = (el) => categories(el).map((c) => c.textContent.trim());
const category = (el, name) => categories(el).find((c) => c.textContent.trim() === name);
const rows = (el) => [...el.shadowRoot.querySelectorAll('.row')];
const row = (el, label) => rows(el).find((r) => r.querySelector('.row-label').textContent.trim() === label);
const button = (el, text) => [...el.shadowRoot.querySelectorAll('.footer rbx-button')].find((b) => b.textContent.trim() === text);
const press = (b) => b.shadowRoot.querySelector('button').click();

/** Commits a number the way typing then leaving the field would. */
async function type(el, label, value) {
  const input = row(el, label).querySelector('text-input');
  input.value = String(value);
  input.dispatchEvent(new CustomEvent('input-commit', { detail: { value: String(value) }, bubbles: true, composed: true }));
  await el.updateComplete;
}

const listen = (el, name) => {
  const events = [];
  el.addEventListener(name, (e) => events.push(e.detail ?? true));
  return events;
};

describe('advanced-print-settings-dialog', () => {
  it('renders nothing while closed', async () => {
    const el = await fixture(html`<advanced-print-settings-dialog .settings=${SETTINGS()} .specs=${SPECS}></advanced-print-settings-dialog>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.equal(null);
  });

  describe('grouping', () => {
    it('groups the settings by Cura category and shows the first category\'s rows', async () => {
      const el = await open();

      expect(categoryNames(el)).to.deep.equal(['Quality', 'Walls', 'Top/bottom', 'Speed', 'Support']);
      expect(rows(el).map((r) => r.querySelector('.row-label').textContent.trim())).to.deep.equal(['Layer height', 'Wall line width']);
    });

    it('switches the rows when another category is chosen', async () => {
      const el = await open();

      category(el, 'Speed').click();
      await el.updateComplete;

      expect(rows(el).map((r) => r.querySelector('.row-label').textContent.trim())).to.deep.equal(['Infill speed']);
      expect(category(el, 'Speed').getAttribute('aria-selected')).to.equal('true');
      expect(category(el, 'Quality').getAttribute('aria-selected')).to.equal('false');
    });

    it('shows only the settings that apply to a spiral print while spiralizing, marked by the spiral icon beside the title', async () => {
      const el = await open({ spiral: true });

      expect(categoryNames(el)).to.deep.equal(['Quality', 'Special modes']);
      const mark = el.shadowRoot.querySelector('.heading .spiral-mark');
      expect(mark.getAttribute('aria-label')).to.equal('Spiralize print');
      expect(mark.querySelector('rbx-icon').name).to.equal('spiral');
      expect(mark.previousElementSibling.textContent.trim()).to.equal('Advanced settings');
      expect(el.shadowRoot.querySelector('.subtitle')).to.equal(null);
      expect(category(el, 'Support')).to.equal(undefined);
    });

    describe('the spiralize switch in the dialog', () => {
      const withSwitch = (over = {}) => SETTINGS({ magic_spiralize: { value: false, profileValue: false, overridden: false }, ...over });
      const flip = async (el, on) => {
        category(el, 'Special modes').click();
        await el.updateComplete;
        row(el, 'Spiralize outer contour').querySelector('rbx-toggle')
          .dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: on }, bubbles: true, composed: true }));
        await el.updateComplete;
      };

      it('swaps the rows to the spiral subset as soon as it is switched on, before Apply, and back when off', async () => {
        const el = await open({ settings: withSwitch() });
        expect(categoryNames(el)).to.include('Support');

        await flip(el, true);
        expect(categoryNames(el)).to.not.include.members(['Support', 'Walls', 'Top/bottom', 'Speed']);
        expect(el.shadowRoot.querySelector('.spiral-mark')).to.not.equal(null);

        await flip(el, false);
        expect(categoryNames(el)).to.include('Support');
        expect(el.shadowRoot.querySelector('.spiral-mark')).to.equal(null);
      });

      it('on Apply also clears the project\'s overrides of what a spiral print cannot use', async () => {
        const settings = withSwitch({ support_enable: { value: true, profileValue: false, overridden: true } });
        const el = await open({ settings });
        const applied = listen(el, 'apply');

        await flip(el, true);
        press(button(el, 'Apply'));

        expect(applied).to.deep.equal([{ overrides: { magic_spiralize: true, support_enable: null } }]);
      });

      it('sends no cleanup when it is switched off, or was already on', async () => {
        const off = await open({ settings: withSwitch({ support_enable: { value: true, profileValue: false, overridden: true } }) });
        const offApplied = listen(off, 'apply');
        await type(off, 'Layer height', 0.1);
        press(button(off, 'Apply'));
        expect(offApplied).to.deep.equal([{ overrides: { layer_height: 0.1 } }]);

        const on = await open({ settings: withSwitch({ magic_spiralize: { value: true, profileValue: false, overridden: true } }) });
        const onApplied = listen(on, 'apply');
        await type(on, 'Layer height', 0.1);
        press(button(on, 'Apply'));
        expect(onApplied).to.deep.equal([{ overrides: { layer_height: 0.1 } }]);
      });

      it('drops a draft edit to a row the switch hid', async () => {
        const el = await open({ settings: withSwitch() });
        const applied = listen(el, 'apply');
        category(el, 'Speed').click();
        await el.updateComplete;
        await type(el, 'Infill speed', 40);

        await flip(el, true);
        press(button(el, 'Apply'));

        expect(applied).to.deep.equal([{ overrides: { magic_spiralize: true } }]);
      });
    });

    it('skips a setting the host did not push a value or spec for', async () => {
      const settings = SETTINGS();
      delete settings.top_layers;
      const el = await open({ settings });

      expect(categoryNames(el)).to.not.include('Top/bottom');
    });
  });

  describe('subsections', () => {
    const specs = {
      support_enable: { kind: 'bool' },
      support_structure: { kind: 'enum', choices: ['normal', 'tree'] },
      support_angle: { kind: 'float', min: 0, max: 89, unit: '°' },
      support_line_distance: { kind: 'float', min: 0, max: 20, unit: 'mm' },
      support_tree_angle: { kind: 'float', min: 0, max: 89, unit: '°' },
      support_brim_enable: { kind: 'bool' },
    };
    const support = (enabled, structure) => fixture(html`<advanced-print-settings-dialog open .specs=${specs} .settings=${{
      support_enable: S(enabled), support_structure: S(structure), support_angle: S(50), support_line_distance: S(2),
      support_tree_angle: S(45), support_brim_enable: S(false),
    }}></advanced-print-settings-dialog>`);
    /** Titles and row labels, in the order they are on screen. */
    const outline = (el) => [...el.shadowRoot.querySelectorAll('.rows h4, .rows .row-label')]
      .map((e) => (e.tagName === 'H4' ? `# ${e.textContent.trim()}` : e.textContent.trim()));

    it('titles each subsection above its rows, leaving the first rows under the category alone', async () => {
      const el = await support(true, 'tree');

      expect(outline(el)).to.deep.equal([
        'Generate support', 'Support structure', 'Support overhang angle',
        '# Pattern and spacing', 'Support line distance',
        '# Tree branches', 'Tree support branch angle',
        '# Brim and base', 'Enable support brim',
      ]);
    });

    it('drops a title along with the last of its rows', async () => {
      const normal = await support(true, 'normal');
      expect(outline(normal)).to.not.include('# Tree branches');
      expect(outline(normal)).to.include('# Brim and base');

      const off = await support(false, 'tree');
      expect(outline(off)).to.deep.equal(['Generate support']);
    });
  });

  describe('adhesion', () => {
    const ADHESION_SPECS = {
      adhesion_type: { kind: 'enum', choices: ['none', 'skirt', 'brim', 'raft'] },
      skirt_line_count: { kind: 'int', min: 0, max: 20 },
      brim_gap: { kind: 'float', min: 0, max: 10, unit: 'mm' },
      raft_airgap: { kind: 'float', min: 0, max: 5, unit: 'mm' },
    };
    const withAdhesion = (type, over = {}) => ({
      adhesion_type: S(type),
      skirt_line_count: S(1),
      brim_gap: S(0),
      raft_airgap: S(0.3),
      ...over,
    });
    const openAdhesion = async (settings) => {
      const el = await fixture(html`<advanced-print-settings-dialog open .settings=${settings} .specs=${ADHESION_SPECS}></advanced-print-settings-dialog>`);
      return el;
    };
    const labels = (el) => rows(el).map((r) => r.querySelector('.row-label').textContent.trim());
    const choose = async (el, value) => {
      const select = row(el, 'Adhesion type').querySelector('select');
      select.value = value;
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await el.updateComplete;
    };

    it('shows only the rows of the project\'s adhesion type', async () => {
      expect(labels(await openAdhesion(withAdhesion('skirt')))).to.deep.equal(['Adhesion type', 'Skirt line count']);
      expect(labels(await openAdhesion(withAdhesion('brim')))).to.deep.equal(['Adhesion type', 'Brim distance']);
      expect(labels(await openAdhesion(withAdhesion('raft')))).to.deep.equal(['Adhesion type', 'Raft air gap']);
      expect(labels(await openAdhesion(withAdhesion('none')))).to.deep.equal(['Adhesion type']);
    });

    it('swaps the rows as soon as the type is changed in the draft, before Apply', async () => {
      const el = await openAdhesion(withAdhesion('skirt'));

      await choose(el, 'raft');

      expect(labels(el)).to.deep.equal(['Adhesion type', 'Raft air gap']);
    });

    it('does not count or send an edit to a row the new type hides', async () => {
      const el = await openAdhesion(withAdhesion('skirt'));
      const applied = listen(el, 'apply');

      await type(el, 'Skirt line count', 3);
      await choose(el, 'raft');
      press(button(el, 'Apply'));

      expect(applied).to.deep.equal([{ overrides: { adhesion_type: 'raft' } }]);
    });

    it('does not count a changed setting the current type hides', async () => {
      const el = await openAdhesion(withAdhesion('raft', { brim_gap: { value: 2, profileValue: 0, overridden: true } }));

      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('0 settings changed');
    });
  });

  describe('switches', () => {
    const BRIDGE_SPECS = {
      bridge_settings_enabled: { kind: 'bool' },
      bridge_wall_speed: { kind: 'float', min: 1, max: 100, unit: 'mm/s' },
    };
    const withBridge = (enabled, over = {}) => ({
      bridge_settings_enabled: S(enabled),
      bridge_wall_speed: S(15),
      ...over,
    });
    const openBridge = (settings) =>
      fixture(html`<advanced-print-settings-dialog open .settings=${settings} .specs=${BRIDGE_SPECS}></advanced-print-settings-dialog>`);
    const labels = (el) => rows(el).map((r) => r.querySelector('.row-label').textContent.trim());
    const flip = async (el, label, checked) => {
      row(el, label).querySelector('rbx-toggle').dispatchEvent(new CustomEvent('toggle-change', { detail: { checked }, bubbles: true, composed: true }));
      await el.updateComplete;
    };

    it('shows a switch\'s dependent rows only while it is on', async () => {
      expect(labels(await openBridge(withBridge(false)))).to.deep.equal(['Enable bridge settings']);
      expect(labels(await openBridge(withBridge(true)))).to.deep.equal(['Enable bridge settings', 'Bridge wall speed']);
    });

    it('does not count a changed dependent row while its switch is off', async () => {
      const el = await openBridge(withBridge(false, { bridge_wall_speed: { value: 30, profileValue: 15, overridden: true } }));

      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('0 settings changed');
    });

    it('reveals the dependent rows as soon as the switch is turned on in the draft, before Apply', async () => {
      const el = await openBridge(withBridge(false));

      await flip(el, 'Enable bridge settings', true);

      expect(labels(el)).to.deep.equal(['Enable bridge settings', 'Bridge wall speed']);
    });

    it('does not send an edit to a dependent row once its switch is turned off', async () => {
      const el = await openBridge(withBridge(true));
      const applied = listen(el, 'apply');

      await type(el, 'Bridge wall speed', 30);
      await flip(el, 'Enable bridge settings', false);
      press(button(el, 'Apply'));

      expect(applied).to.deep.equal([{ overrides: { bridge_settings_enabled: false } }]);
    });
  });

  describe('controls', () => {
    it('uses a bounded number input for numbers, with the unit', async () => {
      const el = await open();
      const input = row(el, 'Layer height').querySelector('text-input');

      expect(input.type).to.equal('number');
      expect([input.min, input.max, input.step, input.suffix]).to.deep.equal([0.05, 0.3, 0.01, 'mm']);
      expect(input.value).to.equal('0.2');
    });

    it('uses a toggle for a boolean and a select for an enum', async () => {
      const el = await open();

      category(el, 'Support').click();
      await el.updateComplete;
      expect(row(el, 'Generate support').querySelector('rbx-toggle').checked).to.equal(false);

      category(el, 'Walls').click();
      await el.updateComplete;
      const select = row(el, 'Z seam alignment').querySelector('select');
      expect([...select.options].map((o) => o.textContent.trim())).to.deep.equal(
        ['User specified', 'Shortest', 'Random', 'Sharpest corner (profile)']);
      expect(select.value).to.equal('sharpest_corner');
    });
  });

  describe('draft and Apply', () => {
    it('writes nothing until Apply: Apply starts disabled, an edit enables it', async () => {
      const el = await open();
      const applied = listen(el, 'apply');
      expect(button(el, 'Apply').disabled).to.equal(true);

      await type(el, 'Layer height', 0.15);

      expect(button(el, 'Apply').disabled).to.equal(false);
      expect(applied).to.have.length(0);
    });

    it('fires one apply carrying only what changed, across categories', async () => {
      const el = await open();
      const applied = listen(el, 'apply');

      await type(el, 'Layer height', 0.15);
      category(el, 'Speed').click();
      await el.updateComplete;
      await type(el, 'Infill speed', 40);
      press(button(el, 'Apply'));

      expect(applied).to.deep.equal([{ overrides: { layer_height: 0.15, speed_infill: 40 } }]);
    });

    it('does not close itself: the parent does that once the write lands', async () => {
      const el = await open();
      await type(el, 'Layer height', 0.15);
      press(button(el, 'Apply'));
      await el.updateComplete;

      expect(el.open).to.equal(true);
    });

    it('keeps the draft and shows the refusal when the parent passes an error back', async () => {
      const el = await open();
      await type(el, 'Layer height', 0.15);

      el.error = 'Settings rejected: …';
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('.footer .error').textContent).to.contain('rejected');
      expect(row(el, 'Layer height').querySelector('text-input').value).to.equal('0.15');
    });

    it('disables the controls and Apply while a write is in flight', async () => {
      const el = await open();
      await type(el, 'Layer height', 0.15);

      el.busy = true;
      await el.updateComplete;

      expect(button(el, 'Apply').disabled).to.equal(true);
      expect(row(el, 'Layer height').querySelector('text-input').disabled).to.equal(true);
    });

    it('starts from the project\'s values every time it opens, never an old draft', async () => {
      const el = await open();
      await type(el, 'Layer height', 0.15);
      el.open = false;
      await el.updateComplete;
      el.open = true;
      await el.updateComplete;

      expect(row(el, 'Layer height').querySelector('text-input').value).to.equal('0.2');
      expect(button(el, 'Apply').disabled).to.equal(true);
    });
  });

  describe('cancelling', () => {
    it('Cancel, the close button, Escape and the scrim each fire cancel and never apply', async () => {
      for (const dismiss of [
        (el) => press(button(el, 'Cancel')),
        (el) => el.shadowRoot.querySelector('.header icon-button').shadowRoot.querySelector('button').click(),
        () => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })),
        (el) => el.shadowRoot.querySelector('.scrim').click(),
      ]) {
        const el = await open();
        const cancelled = listen(el, 'cancel');
        const applied = listen(el, 'apply');
        await type(el, 'Layer height', 0.15);

        dismiss(el);

        expect(cancelled).to.have.length(1);
        expect(applied).to.have.length(0);
      }
    });

    it('ignores Escape while closed', async () => {
      const el = await fixture(html`<advanced-print-settings-dialog .settings=${SETTINGS()} .specs=${SPECS}></advanced-print-settings-dialog>`);
      const cancelled = listen(el, 'cancel');

      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

      expect(cancelled).to.have.length(0);
    });
  });

  describe('comparison with the profile', () => {
    const CHANGED = () => SETTINGS({ layer_height: S(0.15, 0.2), speed_infill: S(40, 25) });

    it('marks a changed row and the category that holds it, naming the profile\'s value', async () => {
      const el = await open({ settings: CHANGED() });

      expect(row(el, 'Layer height').querySelector('.dot').title).to.equal('Changed from profile (0.2)');
      expect(row(el, 'Wall line width').querySelector('.dot')).to.equal(null);
      expect(category(el, 'Quality').querySelector('.dot')).to.exist;
      expect(category(el, 'Walls').querySelector('.dot')).to.equal(null);
      expect(category(el, 'Speed').querySelector('.dot')).to.exist;
    });

    it('marks an edit that moves a setting away from the profile, before it is applied', async () => {
      const el = await open();
      expect(category(el, 'Quality').querySelector('.dot')).to.equal(null);

      await type(el, 'Layer height', 0.15);

      expect(category(el, 'Quality').querySelector('.dot')).to.exist;
    });

    it('resets one row to the profile\'s value as a draft edit; applying it clears the override', async () => {
      const el = await open({ settings: CHANGED() });
      const applied = listen(el, 'apply');

      row(el, 'Layer height').querySelector('icon-button').shadowRoot.querySelector('button').click();
      await el.updateComplete;
      expect(row(el, 'Layer height').querySelector('text-input').value).to.equal('0.2');
      press(button(el, 'Apply'));

      expect(applied).to.deep.equal([{ overrides: { layer_height: null } }]);
    });

    it('counts the changed settings of the visible categories, and Reset all returns them all to the profile', async () => {
      const el = await open({ settings: CHANGED() });
      const applied = listen(el, 'apply');
      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('2 settings changed from profile');

      el.shadowRoot.querySelector('.reset-all').click();
      await el.updateComplete;
      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('0 settings changed from profile');
      press(button(el, 'Apply'));

      expect(applied).to.deep.equal([{ overrides: { layer_height: null, speed_infill: null } }]);
    });

    it('does not count a changed setting that the spiral mode hides', async () => {
      const el = await open({ settings: CHANGED(), spiral: true });

      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('1 setting changed from profile');
    });

    it('does not mark a setting that merely follows an overridden one: it has nothing of its own to reset', async () => {
      const el = await open({ settings: SETTINGS({ speed_infill: { value: 40, profileValue: 25, overridden: false } }) });

      category(el, 'Speed').click();
      await el.updateComplete;

      expect(row(el, 'Infill speed').querySelector('.dot')).to.equal(null);
      expect(row(el, 'Infill speed').querySelector('icon-button')).to.equal(null);
      expect(category(el, 'Speed').querySelector('.dot')).to.equal(null);
      expect(el.shadowRoot.querySelector('.summary').textContent).to.contain('0 settings changed from profile');
    });
  });
});
