/**
 * The Advanced print settings dialog's catalogue and the pure helpers around it — no DOM, so the
 * dialog (`advanced-print-settings-dialog.js`) and the side panel (`print-settings-section.js`)
 * can both lean on it and it can be tested on its own.
 *
 * Categories follow Cura's own settings tree and its order in the sidebar (Quality, Walls,
 * Top/bottom, Infill, Speed, Travel, Support, Build plate adhesion, Special modes, Experimental);
 * labels are sentence case, as the design system requires, where Cura's own are Title Case. Only
 * *leaf* Cura settings are listed (plus `wall_line_width` and `infill_sparse_density`, which
 * `rbxslicer-workflow`'s `DerivedProfileSettings` derives from): the distilled schema drops Cura's
 * formulas, so overriding a parent such as `speed_print` would not reach its children. Cooling and
 * fan settings are left to the material, retraction to the valved nozzles and the post processor,
 * and the `*_extruder_nr` wiring and machine settings to the profile; the support Z distances are
 * left out too, since Robox's "no support gap" (`supportGapEnabled`, false in every bundled profile)
 * forces them to 0 whatever is set — see `PrintSettings.java`,
 * whose whitelist this list must stay a subset of (a test checks it).
 *
 * `spiral: true` marks a setting that still matters when the print is spiralised (one continuous
 * outer wall, no infill, no top layers, no supports); `spiralOnly: true` one that only exists
 * then. Everything else is hidden while spiralizing.
 */

/** @typedef {import('../bridge/bridge-contract.js').PrintSettingSpec} PrintSettingSpec */

/**
 * @typedef {Object} SettingEntry
 * @property {string} id — the Cura setting id
 * @property {string} label — sentence case
 * @property {boolean} [spiral] — also shown while spiralizing
 * @property {boolean} [spiralOnly] — shown only while spiralizing
 * @property {Object<string, string>} [optionLabels] — overrides for an enum choice's derived label
 */

/** @type {{id: string, label: string, settings: SettingEntry[]}[]} */
export const CATEGORIES = [
  {
    id: 'resolution',
    label: 'Quality',
    settings: [
      { id: 'layer_height', label: 'Layer height', spiral: true },
      { id: 'layer_height_0', label: 'Initial layer height', spiral: true },
      { id: 'initial_layer_line_width_factor', label: 'Initial layer line width', spiral: true },
      { id: 'wall_line_width', label: 'Wall line width', spiral: true },
      { id: 'skin_line_width', label: 'Top/bottom line width' },
      { id: 'infill_line_width', label: 'Infill line width' },
      { id: 'support_line_width', label: 'Support line width' },
    ],
  },
  {
    id: 'shell',
    label: 'Walls',
    settings: [
      { id: 'wall_line_count', label: 'Wall line count' },
      { id: 'inset_direction', label: 'Wall ordering', optionLabels: { inside_out: 'Inside to outside', outside_in: 'Outside to inside' } },
      { id: 'optimize_wall_printing_order', label: 'Optimise wall print order' },
      { id: 'fill_outline_gaps', label: 'Print thin walls' },
      { id: 'z_seam_type', label: 'Z seam alignment', optionLabels: { back: 'User specified', shortest: 'Shortest', random: 'Random', sharpest_corner: 'Sharpest corner' } },
      { id: 'z_seam_corner', label: 'Seam corner preference', optionLabels: { z_seam_corner_inner: 'Hide seam', z_seam_corner_outer: 'Expose seam', z_seam_corner_any: 'Hide or expose seam', z_seam_corner_weighted: 'Smart hiding' } },
      { id: 'wall_0_wipe_dist', label: 'Outer wall wipe distance' },
    ],
  },
  {
    id: 'top_bottom',
    label: 'Top/bottom',
    settings: [
      { id: 'top_layers', label: 'Top layers' },
      { id: 'bottom_layers', label: 'Bottom layers', spiral: true },
      { id: 'initial_bottom_layers', label: 'Initial bottom layers', spiral: true },
      { id: 'top_bottom_pattern', label: 'Top/bottom pattern', spiral: true },
      { id: 'top_bottom_pattern_0', label: 'Bottom pattern, initial layer', spiral: true },
      { id: 'roofing_pattern', label: 'Top surface skin pattern' },
      { id: 'roofing_monotonic', label: 'Monotonic top surface order' },
      { id: 'skin_monotonic', label: 'Monotonic top/bottom order' },
      { id: 'ironing_enabled', label: 'Enable ironing' },
      { id: 'ironing_only_highest_layer', label: 'Iron top layer only' },
      { id: 'ironing_pattern', label: 'Ironing pattern' },
      { id: 'ironing_flow', label: 'Ironing flow' },
      { id: 'speed_ironing', label: 'Ironing speed' },
    ],
  },
  {
    id: 'infill',
    label: 'Infill',
    settings: [
      { id: 'infill_sparse_density', label: 'Infill density' },
      { id: 'infill_pattern', label: 'Infill pattern' },
      { id: 'gradual_infill_steps', label: 'Gradual infill steps' },
      { id: 'gradual_infill_step_height', label: 'Gradual infill step height' },
      { id: 'infill_before_walls', label: 'Infill before walls' },
      { id: 'zig_zaggify_infill', label: 'Connect infill lines' },
    ],
  },
  {
    id: 'speed',
    label: 'Speed',
    settings: [
      { id: 'speed_print_layer_0', label: 'Initial layer print speed', spiral: true },
      { id: 'speed_travel_layer_0', label: 'Initial layer travel speed', spiral: true },
      { id: 'speed_wall_0', label: 'Outer wall speed', spiral: true },
      { id: 'speed_wall_x', label: 'Inner wall speed' },
      { id: 'speed_topbottom', label: 'Top/bottom speed', spiral: true },
      { id: 'speed_roofing', label: 'Top surface skin speed' },
      { id: 'speed_infill', label: 'Infill speed' },
      { id: 'speed_support_infill', label: 'Support infill speed' },
      { id: 'speed_travel', label: 'Travel speed', spiral: true },
      { id: 'skirt_brim_speed', label: 'Skirt/brim speed', spiral: true },
    ],
  },
  {
    id: 'travel',
    label: 'Travel',
    settings: [
      { id: 'retraction_combing', label: 'Combing mode', spiral: true, optionLabels: { off: 'Off', all: 'All', no_outer_surfaces: 'Not on outer surface', noskin: 'Not in skin', infill: 'Within infill' } },
      { id: 'travel_avoid_other_parts', label: 'Avoid printed parts when travelling', spiral: true },
      { id: 'travel_avoid_distance', label: 'Travel avoid distance', spiral: true },
    ],
  },
  {
    id: 'support',
    label: 'Support',
    settings: [
      { id: 'support_enable', label: 'Generate support' },
      { id: 'support_structure', label: 'Support structure' },
      { id: 'support_type', label: 'Support placement', optionLabels: { buildplate: 'Touching build plate', everywhere: 'Everywhere' } },
      { id: 'support_angle', label: 'Support overhang angle' },
      { id: 'support_pattern', label: 'Support pattern' },
      { id: 'support_line_distance', label: 'Support line distance' },
      { id: 'support_xy_distance', label: 'Support X/Y distance' },
      { id: 'support_wall_count', label: 'Support wall line count' },
      { id: 'support_roof_enable', label: 'Enable support roof' },
      { id: 'support_bottom_enable', label: 'Enable support floor' },
      { id: 'support_brim_enable', label: 'Enable support brim' },
      { id: 'support_brim_line_count', label: 'Support brim line count' },
      { id: 'support_tree_angle', label: 'Tree support branch angle' },
      { id: 'support_tree_branch_diameter', label: 'Tree support branch diameter' },
      { id: 'support_use_towers', label: 'Use towers' },
    ],
  },
  {
    id: 'platform_adhesion',
    label: 'Build plate adhesion',
    settings: [
      { id: 'adhesion_type', label: 'Adhesion type', spiral: true },
      { id: 'skirt_line_count', label: 'Skirt line count', spiral: true },
      { id: 'skirt_gap', label: 'Skirt distance', spiral: true },
      { id: 'skirt_brim_minimal_length', label: 'Skirt/brim minimum length', spiral: true },
      { id: 'brim_line_count', label: 'Brim line count', spiral: true },
      { id: 'brim_gap', label: 'Brim distance', spiral: true },
      { id: 'raft_airgap', label: 'Raft air gap', spiral: true },
      { id: 'raft_surface_layers', label: 'Raft top layers', spiral: true },
      { id: 'raft_base_thickness', label: 'Raft base thickness', spiral: true },
    ],
  },
  {
    id: 'blackmagic',
    label: 'Special modes',
    settings: [
      { id: 'smooth_spiralized_contours', label: 'Smooth spiralized contours', spiralOnly: true },
    ],
  },
  {
    id: 'experimental',
    label: 'Experimental',
    settings: [
      { id: 'bridge_settings_enabled', label: 'Enable bridge settings' },
      { id: 'bridge_wall_speed', label: 'Bridge wall speed' },
      { id: 'bridge_skin_speed', label: 'Bridge skin speed' },
    ],
  },
];

/** Numbers compare by value (`30` equals `30.0`), everything else with `===`. */
export const sameValue = (a, b) => (typeof a === 'number' && typeof b === 'number' ? Math.abs(a - b) < 1e-9 : a === b);

/**
 * Whether the project overrides this setting itself. Not `value !== profileValue`: a setting Cura
 * derives from another follows an override of its parent, so it differs from the profile without
 * being overridden. Falls back to the comparison for a push that carries no `overridden`.
 *
 * @param {{value: *, profileValue: *, overridden?: boolean}} [setting]
 */
export const isOverridden = (setting) => Boolean(setting && (setting.overridden ?? !sameValue(setting.value, setting.profileValue)));

const shownIn = (entry, spiral) => (spiral ? Boolean(entry.spiral || entry.spiralOnly) : !entry.spiralOnly);

/**
 * The categories to show, each with only the settings that apply to the print mode (all of them,
 * or the spiralised subset); a category left with nothing is dropped.
 *
 * @param {boolean} spiral
 * @returns {{id: string, label: string, settings: SettingEntry[]}[]}
 */
export function visibleCategories(spiral) {
  return CATEGORIES
    .map((category) => ({ ...category, settings: category.settings.filter((s) => shownIn(s, spiral)) }))
    .filter((category) => category.settings.length > 0);
}

/** Every setting id visible in the print mode — what "settings changed" and Reset all must cover. */
export function modeKeys(spiral) {
  return visibleCategories(spiral).flatMap((category) => category.settings.map((s) => s.id));
}

/**
 * The overrides to send for a draft of edits: a value back at the profile's own becomes `null`
 * (clear the override), a value the project already has is left out, anything else is sent as is.
 *
 * @param {Object<string, *>} draft — edited values by id
 * @param {Object<string, {value: *, profileValue: *}>} settings — `printProfiles.settings`
 * @returns {Object<string, *>}
 */
export function draftChanges(draft, settings) {
  const changes = {};
  for (const [id, value] of Object.entries(draft)) {
    const current = settings?.[id];
    if (!current || sameValue(value, current.value)) continue;
    changes[id] = sameValue(value, current.profileValue) ? null : value;
  }
  return changes;
}

/** An enum choice's display text: the entry's own override, else its id as sentence case. */
export function optionLabel(entry, choice) {
  const own = entry.optionLabels?.[choice];
  if (own) return own;
  const text = choice.replace(/_/g, ' ');
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** The number input's step: whole numbers, whole speeds/percentages/degrees, else hundredths of a mm. */
export function stepFor(spec) {
  if (spec.kind === 'int') return 1;
  return ['mm/s', '%', '°'].includes(spec.unit) ? 1 : 0.01;
}
