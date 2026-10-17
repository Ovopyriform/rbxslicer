/**
 * Number formatting for the Preview screen's estimate and layer readouts — pure, so the wording
 * is tested without a DOM.
 */

/**
 * `2h 47m` for an hour or more, `12m 30s` for a minute or more, else `45s`. Minutes round to the
 * nearest; seconds below a minute round to the nearest second.
 *
 * @param {number} seconds
 */
export function formatDuration(seconds) {
  const total = Math.max(0, Math.round(seconds));
  if (total >= 3600) {
    const minutes = Math.round((total % 3600) / 60);
    // 59m 40s rounds up into the next hour rather than reading "1h 60m"
    return minutes === 60 ? `${Math.floor(total / 3600) + 1}h 0m` : `${Math.floor(total / 3600)}h ${minutes}m`;
  }
  if (total >= 60) return `${Math.floor(total / 60)}m ${total % 60}s`;
  return `${total}s`;
}

/** `7.1 m` of filament; sub-metre lengths read in centimetres (`42 cm`). */
export function formatLength(metres) {
  if (metres < 1) return `${Math.round(metres * 100)} cm`;
  return `${metres.toFixed(1)} m`;
}

/** `21.4 g`. */
export function formatGrams(grams) {
  return `${grams.toFixed(1)} g`;
}

/**
 * Total filament across `reels`: `21.4 g · 7.1 m`, or just the length when any reel's weight is
 * unknown (a partial weight would understate the print), or `—` with no reels.
 *
 * @param {import('../bridge/bridge-contract.js').SlicePreviewReel[]} reels
 */
export function formatFilament(reels) {
  if (!reels.length) return '—';
  const metres = reels.reduce((sum, r) => sum + r.lengthM, 0);
  if (reels.some((r) => r.grams == null)) return formatLength(metres);
  return `${formatGrams(reels.reduce((sum, r) => sum + r.grams, 0))} · ${formatLength(metres)}`;
}
