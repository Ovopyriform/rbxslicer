/**
 * Small display-formatting helpers shared by `model-library-mode.js` and
 * `model-detail-dialog.js` — extracted to its own module rather than one importing it from the
 * other, matching `material-origin.js`'s precedent for the same reason (avoiding a circular ES
 * module dependency between the mode and its dialog).
 */

/** "245 KB" / "1.2 MB" — matches the design copy convention (`readme.md`: units are never
 *  implied). Below 1 KB is shown in bytes rather than "0.0 KB". */
export function formatFileSize(bytes) {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  if (bytes >= 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${bytes} B`;
}

/** "2 Sep 2026" from an ISO-8601 instant string. Falls back to the raw string if it doesn't
 *  parse — a bundled model's seed-build timestamp is still a valid instant, but defensive
 *  against a malformed value reaching the UI (Rule P-1: Java is authoritative, but never trust
 *  wire data blindly). */
export function formatDateAdded(isoString) {
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return isoString;
  return date.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
}

/** "47 × 28 × 19 mm" from a `mesh-geometry.js` `MeshBounds` — width × depth × height, matching
 *  the design's own `ModelCard.prompt.md` meta-string convention. Note the axis reorder: bounds
 *  carries X/Y/Z (`TriangleMesh`'s frame, where Y is the height/drop-to-bed axis), but the
 *  design's dimension string reads width × depth × height, so `height` (Y) prints last, not
 *  second. U+00D7 MULTIPLICATION SIGN, not a lowercase "x" (design non-negotiable).
 *
 * @param {import('./mesh-geometry.js').MeshBounds} bounds
 */
export function formatDimensions(bounds) {
  const round = (n) => Math.round(n);
  return `${round(bounds.width)} × ${round(bounds.depth)} × ${round(bounds.height)} mm`;
}

/** "12.4 cm³" from a volume in mm³ (1 cm³ = 1000 mm³). */
export function formatVolume(mm3) {
  return `${(mm3 / 1000).toFixed(1)} cm³`;
}
