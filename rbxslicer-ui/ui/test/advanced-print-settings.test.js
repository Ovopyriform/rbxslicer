/**
 * advanced-print-settings tests (Rule TE-1): the catalogue behind the Advanced settings dialog —
 * which settings a print mode shows, and which overrides a draft of edits turns into.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { CATEGORIES, draftChanges, isOverridden, modeKeys, optionLabel, stepFor, visibleCategories } from '../src/components/advanced-print-settings.js';

const ids = (spiral) => modeKeys(spiral);

describe('advanced-print-settings', () => {
  describe('visibleCategories', () => {
    it('lists Cura\'s categories in Cura\'s order for a regular print', () => {
      expect(visibleCategories(false).map((c) => c.id)).to.deep.equal(
        ['resolution', 'shell', 'top_bottom', 'infill', 'speed', 'travel', 'support', 'platform_adhesion', 'experimental']);
    });

    it('shows only what a spiral print uses while spiralizing: no infill, walls count or supports', () => {
      const spiral = visibleCategories(true);

      expect(spiral.map((c) => c.id)).to.not.include.members(['infill', 'shell', 'support']);
      expect(ids(true)).to.not.include.members(['infill_sparse_density', 'infill_pattern', 'top_layers', 'wall_line_count', 'support_enable', 'speed_infill']);
      expect(ids(true)).to.include.members(['layer_height', 'wall_line_width', 'bottom_layers', 'adhesion_type', 'smooth_spiralized_contours']);
    });

    it('offers smooth spiralized contours only while spiralizing, and then drops the category it leaves empty', () => {
      expect(ids(false)).to.not.include('smooth_spiralized_contours');
      expect(visibleCategories(false).map((c) => c.id)).to.not.include('blackmagic');
      expect(visibleCategories(true).map((c) => c.id)).to.include('blackmagic');
    });

    it('lists a setting once, under one category', () => {
      const all = CATEGORIES.flatMap((c) => c.settings.map((s) => s.id));
      expect(new Set(all).size).to.equal(all.length);
    });

    it('never lists a setting the host would not accept an override for', () => {
      // the host's whitelist is PrintSettings.java; these are the families it deliberately leaves out
      const all = CATEGORIES.flatMap((c) => c.settings.map((s) => s.id));
      expect(all.filter((id) => /^cool_|_fan_|_extruder_nr$|^retraction_(amount|speed|hop)|^machine_|^material_/.test(id))).to.deep.equal([]);
      expect(all).to.not.include.members(['speed_print', 'speed_wall', 'speed_support', 'support_z_distance', 'magic_spiralize']);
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
