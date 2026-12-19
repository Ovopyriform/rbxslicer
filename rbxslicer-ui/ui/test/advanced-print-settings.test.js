/**
 * advanced-print-settings tests (Rule TE-1): the catalogue behind the Advanced settings dialog —
 * which settings a print mode shows, and which overrides a draft of edits turns into.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { CATEGORIES, draftChanges, isOverridden, modeKeys, optionLabel, spiralizeChanges, stepFor, visibleCategories } from '../src/components/advanced-print-settings.js';

const ids = (spiral) => modeKeys(spiral);

describe('advanced-print-settings', () => {
  describe('visibleCategories', () => {
    it('lists Cura\'s categories in Cura\'s order for a regular print', () => {
      expect(visibleCategories(false).map((c) => c.id)).to.deep.equal(
        ['resolution', 'shell', 'top_bottom', 'infill', 'speed', 'travel', 'support', 'platform_adhesion', 'blackmagic', 'experimental']);
    });

    it('shows only what a spiral print uses while spiralizing: no infill, walls count or supports', () => {
      const spiral = visibleCategories(true);

      expect(spiral.map((c) => c.id)).to.not.include.members(['infill', 'shell', 'support']);
      expect(ids(true)).to.not.include.members(['infill_sparse_density', 'infill_pattern', 'top_layers', 'wall_line_count', 'support_enable', 'speed_infill']);
      expect(ids(true)).to.include.members(['layer_height', 'wall_line_width', 'bottom_layers', 'adhesion_type', 'smooth_spiralized_contours']);
    });

    it('offers the spiralize switch in both modes, and smooth spiralized contours only while spiralizing', () => {
      expect(ids(false)).to.include('magic_spiralize').and.to.not.include('smooth_spiralized_contours');
      expect(ids(true)).to.include.members(['magic_spiralize', 'smooth_spiralized_contours']);
    });

    describe('by controlling setting', () => {
      const rows = (categoryId, values, spiral = false) =>
        visibleCategories(spiral, (id) => values[id]).find((c) => c.id === categoryId)?.settings.map((s) => s.id) ?? [];
      const adhesionRows = (adhesion, spiral = false) => rows('platform_adhesion', { adhesion_type: adhesion }, spiral);

      describe('adhesion type', () => {
        it('shows the skirt settings, and the shared minimum length, for a skirt', () => {
          expect(adhesionRows('skirt')).to.deep.equal(['adhesion_type', 'skirt_line_count', 'skirt_gap', 'skirt_brim_minimal_length']);
        });

        it('shows the brim settings, then the shared minimum length, for a brim', () => {
          expect(adhesionRows('brim')).to.deep.equal(['adhesion_type', 'brim_line_count', 'brim_gap', 'skirt_brim_minimal_length']);
        });

        it('shows only the raft settings for a raft', () => {
          expect(adhesionRows('raft')).to.deep.equal(['adhesion_type', 'raft_airgap', 'raft_surface_layers', 'raft_base_thickness']);
        });

        it('leaves just the type itself for no adhesion', () => {
          expect(adhesionRows('none')).to.deep.equal(['adhesion_type']);
        });

        it('hides nothing when the adhesion type is not known', () => {
          expect(adhesionRows(undefined)).to.include.members(['skirt_gap', 'brim_gap', 'raft_airgap']);
          expect(modeKeys(false)).to.include.members(['skirt_gap', 'brim_gap', 'raft_airgap']);
        });

        it('composes with the spiral filter', () => {
          expect(adhesionRows('brim', true)).to.deep.equal(['adhesion_type', 'brim_line_count', 'brim_gap', 'skirt_brim_minimal_length']);
          expect(modeKeys(true, (id) => ({ adhesion_type: 'none' })[id])).to.not.include.members(['skirt_gap', 'brim_gap', 'raft_airgap']);
        });

        it('takes the skirt/brim speed along with the skirt and brim, not the raft', () => {
          const speed = (adhesion) => rows('speed', { adhesion_type: adhesion }).includes('skirt_brim_speed');
          expect([speed('skirt'), speed('brim'), speed('raft'), speed('none')]).to.deep.equal([true, true, false, false]);
        });
      });

      describe('support', () => {
        const SUPPORT_ONLY = ['support_enable'];
        const supportRows = (values) => rows('support', values);

        it('leaves just the switch while supports are off', () => {
          expect(supportRows({ support_enable: false })).to.deep.equal(SUPPORT_ONLY);
        });

        it('takes the support line width and infill speed, which live elsewhere, off with it', () => {
          const off = { support_enable: false };
          expect(rows('resolution', off)).to.not.include('support_line_width');
          expect(rows('speed', off)).to.not.include('speed_support_infill');
          expect(rows('resolution', { support_enable: true })).to.include('support_line_width');
          expect(rows('speed', { support_enable: true })).to.include('speed_support_infill');
        });

        it('shows the tree rows for tree supports and the towers for normal ones', () => {
          const tree = supportRows({ support_enable: true, support_structure: 'tree' });
          const normal = supportRows({ support_enable: true, support_structure: 'normal' });

          expect(tree).to.include.members(['support_tree_angle', 'support_tree_branch_diameter']);
          expect(tree).to.not.include('support_use_towers');
          expect(normal).to.include('support_use_towers');
          expect(normal).to.not.include.members(['support_tree_angle', 'support_tree_branch_diameter']);
        });

        it('opens with the everyday rows, whichever the structure', () => {
          for (const structure of ['tree', 'normal'])
            expect(supportRows({ support_enable: true, support_structure: structure }).slice(0, 4))
              .to.deep.equal(['support_enable', 'support_structure', 'support_type', 'support_angle']);
        });

        it('takes the support wall sizing rows with the tree structure', () => {
          const added = ['support_tree_smooth_layers', 'support_enlarged_wall_thickness', 'support_wall_thickness_bottom_layers',
            'support_wall_thickness_top_layers', 'support_wall_thickness_layer_smooth'];

          expect(supportRows({ support_enable: true, support_structure: 'tree' })).to.include.members(added);
          expect(supportRows({ support_enable: true, support_structure: 'normal' })).to.not.include.members(added);
          expect(supportRows({ support_enable: true, support_structure: 'normal' })).to.include('support_wall_thickness');
        });

        it('shows each side of the support base only with its own switch', () => {
          const inside = ['support_inside_base_height', 'support_base_inside_width', 'support_inside_base_curve_magnitude'];
          const outside = ['support_outside_base_height', 'support_base_outside_width', 'support_outside_base_curve_magnitude'];
          const brim = supportRows({ support_enable: true, support_brim_enable: true, support_outer_brim_enable: false });
          const outer = supportRows({ support_enable: true, support_brim_enable: false, support_outer_brim_enable: true });

          expect(brim).to.include.members(inside);
          expect(brim).to.not.include.members(outside);
          expect(outer).to.include.members(outside);
          expect(outer).to.not.include.members(inside);
          expect(outer).to.include('support_outer_brim_enable');
        });

        it('shows the support brim line count only once the support brim is on', () => {
          expect(supportRows({ support_enable: true, support_brim_enable: false })).to.not.include('support_brim_line_count');
          expect(supportRows({ support_enable: true, support_brim_enable: true })).to.include('support_brim_line_count');
        });
      });

      it('shows the ironing rows only while ironing is on', () => {
        const ironing = ['ironing_only_highest_layer', 'ironing_pattern', 'ironing_flow', 'speed_ironing'];
        const all = (values) => [...rows('top_bottom', values), ...rows('speed', values)];

        expect(all({ ironing_enabled: false }).filter((id) => ironing.includes(id))).to.deep.equal([]);
        expect(all({ ironing_enabled: true })).to.include.members(ironing);
      });

      it('shows the bridge speeds only while bridge settings are on', () => {
        expect(rows('experimental', { bridge_settings_enabled: false })).to.deep.equal(['minimum_infill_line_length', 'bridge_settings_enabled']);
        expect(rows('experimental', { bridge_settings_enabled: true })).to.include.members(['bridge_wall_speed', 'bridge_skin_speed', 'bridge_wall_max_deviation']);
      });

      describe('travel', () => {
        it('hides both avoid rows with combing off, and the distance alone while avoiding parts is off', () => {
          expect(rows('travel', { retraction_combing: 'off', travel_avoid_other_parts: true })).to.deep.equal(['retraction_combing']);
          expect(rows('travel', { retraction_combing: 'all', travel_avoid_other_parts: false }, true))
            .to.deep.equal(['retraction_combing', 'travel_avoid_other_parts']);
          expect(rows('travel', { retraction_combing: 'noskin', travel_avoid_other_parts: true }, true))
            .to.deep.equal(['retraction_combing', 'travel_avoid_other_parts', 'travel_avoid_distance']);
        });
      });

      it('hides the seam corner preference for a random seam', () => {
        expect(rows('shell', { z_seam_type: 'random' })).to.not.include('z_seam_corner');
        expect(rows('shell', { z_seam_type: 'sharpest_corner' })).to.include('z_seam_corner');
      });

      it('shows connect infill lines only for the patterns it applies to', () => {
        expect(rows('infill', { infill_pattern: 'concentric' })).to.not.include('zig_zaggify_infill');
        expect(rows('infill', { infill_pattern: 'gyroid' })).to.include('zig_zaggify_infill');
      });

      it('needs every controller to allow a row, not just one', () => {
        // tree angle needs support on AND a tree structure
        expect(rows('support', { support_enable: false, support_structure: 'tree' })).to.not.include('support_tree_angle');
      });

      it('is driven by controllers the catalogue itself offers, so a hidden row can always be revealed', () => {
        const listed = new Set(CATEGORIES.flatMap((c) => c.settings.map((s) => s.id)));
        const controllers = CATEGORIES.flatMap((c) => c.settings).flatMap((s) => Object.keys(s.when ?? {}));
        expect(controllers.filter((id) => !listed.has(id))).to.deep.equal([]);
      });

      it('keeps a row in the print mode that shows its controller, or it could never be revealed', () => {
        // a spiral-visible row must not hang off a controller that spiralizing hides
        const byId = new Map(CATEGORIES.flatMap((c) => c.settings).map((s) => [s.id, s]));
        const stranded = [...byId.values()]
          .filter((s) => s.spiral)
          .flatMap((s) => Object.keys(s.when ?? {}).filter((id) => !(byId.get(id).spiral || byId.get(id).spiralOnly)).map((id) => `${s.id}<-${id}`));
        expect(stranded).to.deep.equal([]);
      });
    });

    describe('subsections', () => {
      const titles = (category) => category.settings.map((s) => s.group).filter((g, i, all) => g !== all[i - 1]);

      it('keeps each subsection\'s rows together, so no title shows twice', () => {
        for (const category of CATEGORIES)
          expect(new Set(titles(category)).size, category.id).to.equal(titles(category).length);
      });

      it('leaves every category\'s first rows untitled, the category name being their title', () => {
        expect(CATEGORIES.filter((c) => c.settings[0].group).map((c) => c.id)).to.deep.equal([]);
      });

      it('splits only the long and mixed categories', () => {
        expect(Object.fromEntries(CATEGORIES.map((c) => [c.id, titles(c).filter(Boolean)]).filter(([, t]) => t.length))).to.deep.equal({
          shell: ['Seam'],
          top_bottom: ['Pattern', 'Ironing'],
          support: ['Pattern and spacing', 'Tree branches', 'Brim and base'],
          experimental: ['Bridging'],
        });
      });
    });

    it('lists a setting once, under one category', () => {
      const all = CATEGORIES.flatMap((c) => c.settings.map((s) => s.id));
      expect(new Set(all).size).to.equal(all.length);
    });

    it('never lists a setting the host would not accept an override for', () => {
      // the host's whitelist is PrintSettings.java; these are the families it deliberately leaves out
      const all = CATEGORIES.flatMap((c) => c.settings.map((s) => s.id));
      expect(all.filter((id) => /^cool_|_fan_|_extruder_nr$|^retraction_(amount|speed|hop)|^machine_|^material_/.test(id))).to.deep.equal([]);
      expect(all).to.not.include.members(['speed_print', 'speed_wall', 'speed_support', 'support_z_distance']);
    });
  });

  describe('spiralizeChanges', () => {
    const S = (value, profileValue = value, overridden = value !== profileValue) => ({ value, profileValue, overridden });

    it('is just the switch when nothing a spiral print can\'t use is overridden', () => {
      expect(spiralizeChanges({ support_enable: S(false), infill_sparse_density: S(30), layer_height: S(0.2) }))
        .to.deep.equal({ magic_spiralize: true });
    });

    it('clears an override of any setting a spiral print does not use, and keeps one it does', () => {
      const changes = spiralizeChanges({
        support_enable: S(true, false), support_structure: S('tree', 'normal'), infill_sparse_density: S(60, 30), ironing_enabled: S(true, false),
        layer_height: S(0.1, 0.2), adhesion_type: S('brim', 'skirt'),
      });

      expect(changes).to.deep.equal({
        magic_spiralize: true, ironing_enabled: null, infill_sparse_density: null, support_enable: null, support_structure: null,
      });
    });

    it('forces supports off when the profile itself has them on', () => {
      expect(spiralizeChanges({ support_enable: S(true, true) })).to.deep.equal({ magic_spiralize: true, support_enable: false });
      expect(spiralizeChanges({ support_enable: S(false, true) })).to.deep.equal({ magic_spiralize: true, support_enable: false });
    });
  });

  describe('draftChanges', () => {
    const settings = {
      speed_infill: { value: 25, profileValue: 25 },
      top_layers: { value: 5, profileValue: 3 },
      z_seam_type: { value: 'back', profileValue: 'back' },
    };

    it('sends an edited value as it is', () => {
      expect(draftChanges({ speed_infill: 40 }, settings)).to.deep.equal({ speed_infill: 40 });
    });

    it('clears the override (null) when an edit puts a setting back at the profile\'s own value', () => {
      expect(draftChanges({ top_layers: 3 }, settings)).to.deep.equal({ top_layers: null });
    });

    it('leaves out an edit that matches what the project already has, numbers compared by value', () => {
      expect(draftChanges({ speed_infill: 25.0, top_layers: 5, z_seam_type: 'back' }, settings)).to.deep.equal({});
    });

    it('ignores a setting the push does not carry', () => {
      expect(draftChanges({ nonsense: 1 }, settings)).to.deep.equal({});
    });
  });

  describe('control helpers', () => {
    it('labels an enum choice from its id unless the entry names it', () => {
      expect(optionLabel({}, 'sharpest_corner')).to.equal('Sharpest corner');
      expect(optionLabel({ optionLabels: { back: 'User specified' } }, 'back')).to.equal('User specified');
    });

    it('steps whole numbers, speeds, percentages and degrees by 1 and lengths by 0.01', () => {
      expect(stepFor({ kind: 'int' })).to.equal(1);
      expect(stepFor({ kind: 'float', unit: 'mm/s' })).to.equal(1);
      expect(stepFor({ kind: 'float', unit: '%' })).to.equal(1);
      expect(stepFor({ kind: 'float', unit: '°' })).to.equal(1);
      expect(stepFor({ kind: 'float', unit: 'mm' })).to.equal(0.01);
    });
  });

  describe('isOverridden', () => {
    it('trusts the host\'s overridden flag over a comparison with the profile', () => {
      // a setting Cura derives from an overridden one differs from the profile without being overridden
      expect(isOverridden({ value: 16.7, profileValue: 12.5, overridden: false })).to.equal(false);
      expect(isOverridden({ value: 40, profileValue: 25, overridden: true })).to.equal(true);
    });

    it('falls back to comparing with the profile when a push carries no flag', () => {
      expect(isOverridden({ value: 40, profileValue: 25 })).to.equal(true);
      expect(isOverridden({ value: 25.0, profileValue: 25 })).to.equal(false);
    });

    it('is false for a setting the push does not carry', () => {
      expect(isOverridden(undefined)).to.equal(false);
    });
  });
});
