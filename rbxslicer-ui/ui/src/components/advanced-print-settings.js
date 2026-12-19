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
 * then. Everything else is hidden while spiralizing. `magic_spiralize` itself is listed (`spiral`, so
 * in both modes): flipping it in the dialog's draft swaps the rows at once, and `spiralizeChanges`
 * is what turning it on must also write.
 *
 * `group` titles a subsection of a long category. Every entry of the subsection carries it, so the
 * title stays when its first row is hidden; a category's first, everyday rows carry none.
 *
 * `when: { <id>: [values] }` hides a setting unless every listed controller setting currently has
 * one of its values — Cura's own enable conditions, where they are a plain value match on another
 * listed setting (skirt rows for `adhesion_type` skirt, tree rows for `support_structure` tree, the
 * ironing rows for `ironing_enabled`, ...). A controller whose value is unknown hides nothing. No tag
 * means always shown. Conditions on a number (`infill_sparse_density > 0`) or on a setting that is
 * not listed here are left out.
 */

/** @typedef {import('../bridge/bridge-contract.js').PrintSettingSpec} PrintSettingSpec */

/**
 * @typedef {Object} SettingEntry
 * @property {string} id — the Cura setting id
 * @property {string} label — sentence case
 * @property {string} [group] — the subsection title (sentence case) this row sits under
 * @property {boolean} [spiral] — also shown while spiralizing
 * @property {boolean} [spiralOnly] — shown only while spiralizing
 * @property {Object<string, *[]>} [when] — shown only while each controller setting (id) holds one of these values
 * @property {Object<string, string>} [optionLabels] — overrides for an enum choice's derived label
 */

/** `retraction_combing` values other than `off`; Cura's travel-avoid rows are enabled by any of them. */
const COMBING_ON = ['all', 'no_outer_surfaces', 'noskin', 'infill'];
/** `infill_pattern` values `zig_zaggify_infill` applies to. */
const ZIG_ZAG_PATTERNS = ['lines', 'grid', 'triangles', 'trihexagon', 'cubic', 'tetrahedral', 'quarter_cubic', 'cross', 'cross_3d', 'gyroid'];
const SUPPORT_ON = { support_enable: [true] };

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
      { id: 'support_line_width', label: 'Support line width', when: SUPPORT_ON },
    ],
  },
  {
    id: 'shell',
    label: 'Walls',
    settings: [
      { id: 'wall_line_count', label: 'Wall line count' },
      { id: 'wall_x_inset', label: 'Inner wall inset' },
      { id: 'inset_direction', label: 'Wall ordering', optionLabels: { inside_out: 'Inside to outside', outside_in: 'Outside to inside' } },
      { id: 'optimize_wall_printing_order', label: 'Optimise wall print order' },
      { id: 'fill_outline_gaps', label: 'Print thin walls' },
      { id: 'z_seam_type', label: 'Z seam alignment', group: 'Seam', optionLabels: { back: 'User specified', shortest: 'Shortest', random: 'Random', sharpest_corner: 'Sharpest corner' } },
      { id: 'z_seam_corner', label: 'Seam corner preference', group: 'Seam', when: { z_seam_type: ['back', 'shortest', 'sharpest_corner'] }, optionLabels: { z_seam_corner_inner: 'Hide seam', z_seam_corner_outer: 'Expose seam', z_seam_corner_any: 'Hide or expose seam', z_seam_corner_weighted: 'Smart hiding' } },
      { id: 'wall_0_wipe_dist', label: 'Outer wall wipe distance', group: 'Seam' },
    ],
  },
  {
    id: 'top_bottom',
    label: 'Top/bottom',
    settings: [
      { id: 'top_layers', label: 'Top layers' },
      { id: 'bottom_layers', label: 'Bottom layers', spiral: true },
      { id: 'initial_bottom_layers', label: 'Initial bottom layers', spiral: true },
      { id: 'top_bottom_skin_merge_distance', label: 'Top/bottom skin merge distance' },
      { id: 'top_bottom_pattern', label: 'Top/bottom pattern', group: 'Pattern', spiral: true },
      { id: 'top_bottom_pattern_0', label: 'Bottom pattern, initial layer', group: 'Pattern', spiral: true },
      { id: 'roofing_pattern', label: 'Top surface skin pattern', group: 'Pattern' },
      { id: 'roofing_monotonic', label: 'Monotonic top surface order', group: 'Pattern' },
      { id: 'skin_monotonic', label: 'Monotonic top/bottom order', group: 'Pattern' },
      { id: 'ironing_enabled', label: 'Enable ironing', group: 'Ironing' },
      { id: 'ironing_only_highest_layer', label: 'Iron top layer only', group: 'Ironing', when: { ironing_enabled: [true] } },
      { id: 'ironing_pattern', label: 'Ironing pattern', group: 'Ironing', when: { ironing_enabled: [true] } },
      { id: 'ironing_flow', label: 'Ironing flow', group: 'Ironing', when: { ironing_enabled: [true] } },
      { id: 'speed_ironing', label: 'Ironing speed', group: 'Ironing', when: { ironing_enabled: [true] } },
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
      { id: 'zig_zaggify_infill', label: 'Connect infill lines', when: { infill_pattern: ZIG_ZAG_PATTERNS } },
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
      { id: 'speed_support_infill', label: 'Support infill speed', when: SUPPORT_ON },
      { id: 'speed_travel', label: 'Travel speed', spiral: true },
      { id: 'skirt_brim_speed', label: 'Skirt/brim speed', spiral: true, when: { adhesion_type: ['skirt', 'brim'] } },
    ],
  },
  {
    id: 'travel',
    label: 'Travel',
    settings: [
      { id: 'retraction_combing', label: 'Combing mode', spiral: true, optionLabels: { off: 'Off', all: 'All', no_outer_surfaces: 'Not on outer surface', noskin: 'Not in skin', infill: 'Within infill' } },
      { id: 'travel_avoid_other_parts', label: 'Avoid printed parts when travelling', spiral: true, when: { retraction_combing: COMBING_ON } },
      { id: 'travel_avoid_distance', label: 'Travel avoid distance', spiral: true, when: { retraction_combing: COMBING_ON, travel_avoid_other_parts: [true] } },
    ],
  },
  {
    id: 'support',
    label: 'Support',
    settings: [
      { id: 'support_enable', label: 'Generate support' },
      { id: 'support_structure', label: 'Support structure', when: SUPPORT_ON },
      { id: 'support_type', label: 'Support placement', when: SUPPORT_ON, optionLabels: { buildplate: 'Touching build plate', everywhere: 'Everywhere' } },
      { id: 'support_angle', label: 'Support overhang angle', when: SUPPORT_ON },
      { id: 'support_pattern', label: 'Support pattern', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_line_distance', label: 'Support line distance', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_xy_distance', label: 'Support X/Y distance', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_wall_thickness', label: 'Support wall thickness', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_use_towers', label: 'Use towers', group: 'Pattern and spacing', when: { ...SUPPORT_ON, support_structure: ['normal'] } },
      { id: 'support_roof_enable', label: 'Enable support roof', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_bottom_enable', label: 'Enable support floor', group: 'Pattern and spacing', when: SUPPORT_ON },
      { id: 'support_tree_angle', label: 'Tree support branch angle', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_tree_branch_diameter', label: 'Tree support branch diameter', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_tree_smooth_layers', label: 'Tree support smoothing layers', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_enlarged_wall_thickness', label: 'Support enlarged wall thickness', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_wall_thickness_bottom_layers', label: 'Support wall unenlarged bottom layers', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_wall_thickness_top_layers', label: 'Support wall unenlarged top layers', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_wall_thickness_layer_smooth', label: 'Support wall smooth layer width', group: 'Tree branches', when: { ...SUPPORT_ON, support_structure: ['tree'] } },
      { id: 'support_brim_enable', label: 'Enable support brim', group: 'Brim and base', when: SUPPORT_ON },
      { id: 'support_brim_line_count', label: 'Support brim line count', group: 'Brim and base', when: { ...SUPPORT_ON, support_brim_enable: [true] } },
      { id: 'support_inside_base_height', label: 'Support inside base height', group: 'Brim and base', when: { ...SUPPORT_ON, support_brim_enable: [true] } },
      { id: 'support_base_inside_width', label: 'Support inside base width', group: 'Brim and base', when: { ...SUPPORT_ON, support_brim_enable: [true] } },
      { id: 'support_inside_base_curve_magnitude', label: 'Support inside base slope', group: 'Brim and base', when: { ...SUPPORT_ON, support_brim_enable: [true] } },
      { id: 'support_outer_brim_enable', label: 'Enable outer support base', group: 'Brim and base', when: SUPPORT_ON },
      { id: 'support_outside_base_height', label: 'Support outside base height', group: 'Brim and base', when: { ...SUPPORT_ON, support_outer_brim_enable: [true] } },
      { id: 'support_base_outside_width', label: 'Support outside base width', group: 'Brim and base', when: { ...SUPPORT_ON, support_outer_brim_enable: [true] } },
      { id: 'support_outside_base_curve_magnitude', label: 'Support outside base slope', group: 'Brim and base', when: { ...SUPPORT_ON, support_outer_brim_enable: [true] } },
    ],
  },
  {
    id: 'platform_adhesion',
    label: 'Build plate adhesion',
    settings: [
      { id: 'adhesion_type', label: 'Adhesion type', spiral: true },
      { id: 'skirt_line_count', label: 'Skirt line count', spiral: true, when: { adhesion_type: ['skirt'] } },
      { id: 'skirt_gap', label: 'Skirt distance', spiral: true, when: { adhesion_type: ['skirt'] } },
      { id: 'brim_line_count', label: 'Brim line count', spiral: true, when: { adhesion_type: ['brim'] } },
      { id: 'brim_gap', label: 'Brim distance', spiral: true, when: { adhesion_type: ['brim'] } },
      { id: 'skirt_brim_minimal_length', label: 'Skirt/brim minimum length', spiral: true, when: { adhesion_type: ['skirt', 'brim'] } },
      { id: 'raft_airgap', label: 'Raft air gap', spiral: true, when: { adhesion_type: ['raft'] } },
      { id: 'raft_surface_layers', label: 'Raft top layers', spiral: true, when: { adhesion_type: ['raft'] } },
      { id: 'raft_base_thickness', label: 'Raft base thickness', spiral: true, when: { adhesion_type: ['raft'] } },
    ],
  },
  {
    id: 'blackmagic',
    label: 'Special modes',
    settings: [
      { id: 'magic_spiralize', label: 'Spiralize outer contour', spiral: true },
      { id: 'smooth_spiralized_contours', label: 'Smooth spiralized contours', spiralOnly: true },
    ],
  },
  {
    id: 'experimental',
    label: 'Experimental',
    settings: [
      { id: 'minimum_infill_line_length', label: 'Minimum infill line length' },
      { id: 'bridge_settings_enabled', label: 'Enable bridge settings', group: 'Bridging' },
      { id: 'bridge_wall_speed', label: 'Bridge wall speed', group: 'Bridging', when: { bridge_settings_enabled: [true] } },
      { id: 'bridge_skin_speed', label: 'Bridge skin speed', group: 'Bridging', when: { bridge_settings_enabled: [true] } },
      { id: 'bridge_wall_max_deviation', label: 'Maximum bridge deviation', group: 'Bridging', when: { bridge_settings_enabled: [true] } },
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

/** Whether every `when` controller holds an allowed value; one whose value is unknown (`undefined`) hides nothing. */
const enabledBy = (entry, valueOf) => Object.entries(entry.when ?? {}).every(([id, allowed]) => {
  const value = valueOf?.(id);
  return value === undefined || allowed.some((a) => sameValue(a, value));
});

const shownIn = (entry, spiral, valueOf) => {
  if (!enabledBy(entry, valueOf)) return false;
  return spiral ? Boolean(entry.spiral || entry.spiralOnly) : !entry.spiralOnly;
};

/**
 * The categories to show, each with only the settings that apply to the print mode (all of them,
 * or the spiralised subset) and whose `when` controllers allow them; a category left with nothing
 * is dropped.
 *
 * @param {boolean} spiral
 * @param {(id: string) => *} [valueOf] — a setting's value in effect; omitted, or `undefined` for an
 *   id, nothing is hidden for it
 * @returns {{id: string, label: string, settings: SettingEntry[]}[]}
 */
export function visibleCategories(spiral, valueOf) {
  return CATEGORIES
    .map((category) => ({ ...category, settings: category.settings.filter((s) => shownIn(s, spiral, valueOf)) }))
    .filter((category) => category.settings.length > 0);
}

/** Every setting id visible in the print mode given the values in effect — what "settings changed" and Reset all must cover. */
export function modeKeys(spiral, valueOf) {
  return visibleCategories(spiral, valueOf).flatMap((category) => category.settings.map((s) => s.id));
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

/**
 * What turning spiralize on must write besides `magic_spiralize: true`: every override of a setting
 * a spiral print doesn't use (a catalogue entry with neither `spiral` nor `spiralOnly`) is cleared
 * (`null`), and supports, which a spiral print can't have, are forced off when the profile itself
 * has them on. An override that would be cleared anyway isn't listed twice, and one that is not set
 * is left alone.
 *
 * @param {Object<string, {value: *, profileValue: *, overridden?: boolean}>} settings — `printProfiles.settings`
 * @returns {Object<string, *>} `{magic_spiralize: true, <id>: null | false, ...}`
 */
export function spiralizeChanges(settings) {
  const changes = { magic_spiralize: true };
  for (const category of CATEGORIES)
    for (const entry of category.settings)
      if (!entry.spiral && !entry.spiralOnly && isOverridden(settings?.[entry.id])) changes[entry.id] = null;
  if (settings?.support_enable?.profileValue === true) changes.support_enable = false;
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
