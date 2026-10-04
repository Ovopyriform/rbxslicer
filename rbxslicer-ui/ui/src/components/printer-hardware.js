/**
 * Small pure helpers over a `PrinterSummary`, shared by the head/materials/temperatures sections
 * and the Monitor machine scene so every view derives "what hardware is this" the same way.
 *
 * @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary
 * @typedef {import('../bridge/bridge-contract.js').HeadStateSummary} HeadStateSummary
 */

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
 *  @returns {?number} nozzle heaters on the attached head; `null` when no head is attached or its
 *  type code doesn't resolve against the print head library. */
export function nozzleHeaterCount(head) {
  return head?.present && typeof head.heaterCount === 'number' ? head.heaterCount : null;
}
