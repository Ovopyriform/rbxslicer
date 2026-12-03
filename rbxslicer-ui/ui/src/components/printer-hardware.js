/**
 * Small pure helpers over a `PrinterSummary`, shared by the head/materials/temperatures sections
 * and the Monitor machine scene so every view derives "what hardware is this" the same way.
 *
 * @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary
 * @typedef {import('../bridge/bridge-contract.js').HeadStateSummary} HeadStateSummary
 * @typedef {import('../bridge/bridge-contract.js').PrintHeadSummary} PrintHeadSummary
 * @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary
 * @typedef {import('./library-picker-modal.js').PickerOption} PickerOption
 */

import { cssColour } from '../design-system/css-colour.js';
import { headIcon, nozzleLabel, typeLabel } from './print-head-format.js';

/** @param {?PrinterSummary} printer
 *  @returns {boolean} an in-process virtual printer — its head and reels are library picks, not
 *  hardware, so the cards offer "change" where a real printer offers "eject". */
export function isVirtual(printer) {
  return printer?.connectionType === 'VIRTUAL';
}

/** @param {?PrinterSummary} printer
 *  @returns {boolean} the RoboxPRO — taller frame, two reel bays, rotated head block. */
export function isProModel(printer) {
  return /pro/i.test(printer?.model || '');
}

/**
 * Reel bays the printer has: the RoboxPRO and RoboxDual have two; a single-reel Robox has one —
 * unless a second reel is present anyway (a dual-reel adapter), which the bridge can't otherwise
 * tell us about.
 *
 * @param {?PrinterSummary} printer
 * @returns {1|2}
 */
export function reelSlotCount(printer) {
  if (isProModel(printer) || /dual/i.test(printer?.model || '')) return 2;
  return printer?.reels?.some((r) => r.reel === 1 && r.present) ? 2 : 1;
}

/** @param {?HeadStateSummary} head
 *  @returns {string} the print head library's glyph: the single-nozzle one for a one-orifice head,
 *  else the double (also when the nozzle count is unknown) — `print-head-format.js#headIcon`'s rule. */
export function headStateIcon(head) {
  return head?.nozzleCount === 1 ? 'printHeadSingle' : 'printHead';
}

/** @param {?HeadStateSummary} head
 *  @returns {?number} nozzle heaters on the attached head; `null` when no head is attached or its
 *  type code doesn't resolve against the print head library. */
export function nozzleHeaterCount(head) {
  return head?.present && typeof head.heaterCount === 'number' ? head.heaterCount : null;
}

/**
 * The extruder a model assigned to `extruder` really prints from on `printer`: a single-heater head
 * is fed by the first reel only, so everything prints from extruder 0. The stored assignment is left
 * alone, so it comes back when a dual head is fitted again.
 *
 * @param {?PrinterSummary} printer
 * @param {number} extruder
 * @returns {number}
 */
export function effectiveExtruder(printer, extruder) {
  return nozzleHeaterCount(printer?.head) === 1 ? 0 : extruder;
}

/** @param {?HeadStateSummary} head @param {number} index the heater (0 = `nozzle0`)
 *  @returns {?number} that nozzle heater's maximum target in °C; `null` when no head is attached
 *  or its type code doesn't resolve against the print head library. */
export function nozzleMaxTemperature(head, index) {
  const max = head?.present ? head.maxTemperatures?.[index] : undefined;
  return typeof max === 'number' && max > 0 ? max : null;
}

/**
 * Why an eject (head or reel) can't run on `printer` right now, or `''` if it can. Both ejects run
 * as printer jobs, so — unlike the lights — they need the printer idle, not just connected.
 * Callers add their own reasons (a reel with no filament loaded, an eject already in flight).
 *
 * @param {?PrinterSummary} printer
 * @returns {string}
 */
export function ejectBlockedReason(printer) {
  if (!printer || ['offline', 'error', 'connecting'].includes(printer.status)) return 'Printer is not connected';
  if (printer.status !== 'idle') return 'Printer is busy';
  return '';
}

/**
 * The head picker's rows: every library head the printer's model accepts (`compatibleHeads`),
 * in the library's own order. `Heads.jsx`'s `HeadPickerModal` lists the whole library because its
 * mock has no model constraint; here the backend rejects an incompatible head, so offering one
 * would only lead to an error.
 *
 * @param {PrintHeadSummary[]} heads
 * @param {?PrinterSummary} printer
 * @returns {PickerOption[]}
 */
export function headPickerOptions(heads, printer) {
  const allowed = printer?.compatibleHeads;
  return heads
    .filter((h) => !allowed || allowed.includes(h.id))
    .map((h) => ({
      value: h.id,
      title: h.name,
      sub: `${h.id} · ${typeLabel(h)} · ${nozzleLabel(h)}`,
      icon: headIcon(h),
      pill: h.hardened ? 'Hardened' : undefined,
    }));
}

/**
 * The material picker's rows. A filled (abrasive) material is disabled — with the design's reason
 * — unless the printer's head is hardened, while `enforceHardened` (the Settings > Print and Prepare
 * preference) is on.
 *
 * @param {MaterialSummary[]} materials
 * @param {?PrintHeadSummary} head — the printer's fitted head's library entry, if known
 * @param {boolean} enforceHardened
 * @returns {PickerOption[]}
 */
export function materialPickerOptions(materials, head, enforceHardened) {
  return materials.map((m) => ({
    value: m.id,
    title: m.name,
    sub: `${m.materialName} · ${m.category}`,
    colour: cssColour(m.displayColourHex, 'var(--text-4)'),
    group: m.materialName,
    disabledReason: enforceHardened && m.filled && !head?.hardened
      ? `Needs a hardened head — ${head?.id ?? 'no head fitted'} is not` : '',
  }));
}

/** @param {MaterialSummary[]} materials
 *  @returns {string[]} the distinct material types, in first-seen order — the picker's filter tabs */
export function materialTypes(materials) {
  return [...new Set(materials.map((m) => m.materialName))];
}
