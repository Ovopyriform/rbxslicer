/** @typedef {import('../bridge/bridge-contract.js').PrintHeadSummary} PrintHeadSummary */

/** Display labels for `PrintHeadSummary#type` — resolved here, not in Java (Rule I-2). Matches the
 *  design's `RBX_HEAD_TYPES` for the two types it names; `STYLUS_HEAD` has no bundled head and no
 *  design copy, so it gets the plain-language label for its constant. */
export const TYPE_LABEL = {
  SINGLE_MATERIAL_HEAD: 'Single material',
  DUAL_MATERIAL_HEAD: 'Dual material',
  STYLUS_HEAD: 'Stylus',
};

/** @param {PrintHeadSummary} head */
export function typeLabel(head) {
  return TYPE_LABEL[head.type] ?? head.type;
}

/** `Heads.jsx`'s `rbxNozzleLabel`: "0.3 + 0.8 mm". */
export function nozzleLabel(head) {
  if (!head.nozzleDiametersMm.length) return 'No nozzles';
  return `${head.nozzleDiametersMm.map((d) => d.toFixed(1)).join(' + ')} mm`;
}

export function heaterLabel(head) {
  return head.heaterCount === 1 ? '1 heater' : `${head.heaterCount} heaters`;
}

/** `Heads.jsx`'s `rbxHeadIcon`: the single-nozzle glyph for a one-orifice head. */
export function headIcon(head) {
  return head.nozzleDiametersMm.length === 1 ? 'printHeadSingle' : 'printHead';
}

/**
 * The printers currently carrying this head — `Heads.jsx`'s `rbxHeadFittedOn`. A printer's summary
 * `head.typeCode` is the EEPROM's type code, which is the library id; `present` guards a stale
 * code left on an ejected head.
 *
 * @param {PrintHeadSummary} head
 * @param {Array<{identity: string, name: string, colourHex?: string|null, head?: {present: boolean, typeCode: string|null}|null}>} printers
 */
export function printersFittedWith(head, printers) {
  return printers.filter((p) => p.head?.present && p.head.typeCode === head.id);
}
