/** @typedef {import('../bridge/bridge-contract.js').MaterialSummary} MaterialSummary */

/**
 * Maps a material's {@link MaterialSummary#origin} to the sidebar/table's "definition" facet
 * label. Shared by `materials-mode.js` and `material-detail-dialog.js` (extracted to its own
 * module rather than one importing it from the other, which was a circular ES module
 * dependency between those two files).
 */
export const DEFINITION_LABEL = { DEFAULT: 'Base', OVERRIDDEN: 'Overridden', USER: 'User' };

/** Maps origin to the `<rbx-pill>` tone shown in the Definition column (base materials get no pill). */
export const DEFINITION_TONE = { OVERRIDDEN: 'warn', USER: 'info' };
