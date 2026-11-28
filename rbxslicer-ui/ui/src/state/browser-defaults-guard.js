/**
 * Switches off web-page behaviours a desktop app never wants. All listeners are document level;
 * these events are composed, so one covers every shadow root.
 *
 * - Native drag-and-drop: dragging an image, link or selected text would lift a ghost copy off the
 *   UI. rbxslicer's own drag gestures (bed viewport, sliders, scrubbers, dials) use pointer
 *   events, which this does not touch.
 * - Dropping a file or link onto the window: Chromium would try to open it. Plain text can still
 *   be dropped into a text field.
 * - Pinch and Ctrl+wheel page zoom: both arrive as a wheel event with `ctrlKey` set. Only the
 *   default is prevented, so the 3D viewports still receive it and zoom their camera.
 */
const cancelDrag = (e) => e.preventDefault();

const refuseDrop = (e) => {
  const types = e.dataTransfer?.types ?? [];
  if (!types.includes('Files') && !types.includes('text/uri-list')) return;
  e.preventDefault();
  e.dataTransfer.dropEffect = 'none';
};

const cancelZoom = (e) => {
  if (e.ctrlKey) e.preventDefault();
};

/** Safe to call more than once: the same listeners are only ever registered once. */
export function installBrowserDefaultsGuard() {
  document.addEventListener('dragstart', cancelDrag, true);
  document.addEventListener('dragover', refuseDrop, true);
  document.addEventListener('drop', refuseDrop, true);
  document.addEventListener('wheel', cancelZoom, { capture: true, passive: false });
}
