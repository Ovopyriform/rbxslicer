import { isEditableFocus } from './edit-focus.js';
import { isScrimOpen, reachableUndoTarget } from './modal-scrim.js';
import { workspaceCommand, WORKSPACE_COMMAND_IDS } from './workspace-commands.js';

/**
 * Whether the menu command `id` can be run right now. Anything not listed is always available.
 *
 * @param {string} id
 * @returns {boolean}
 */
export function isEnabled(id) {
  const editable = isEditableFocus();
  const target = reachableUndoTarget();
  // Behind a scrim only the Edit commands remain, for the dialog's own text fields.
  if (isScrimOpen() && !id.startsWith('edit.')) return false;
  switch (id) {
    case 'edit.undo': return editable || !!target?.canUndo;
    case 'edit.redo': return editable || !!target?.canRedo;
    case 'edit.paste': return editable || !!target?.canPaste;
    case 'edit.cut':
    case 'edit.selectAll': return editable;
    case 'edit.delete': return !editable && !!target?.canDelete;
    case 'project.group': return !!target?.canGroup;
    case 'project.ungroup': return !!target?.canUngroup;
    default: return !WORKSPACE_COMMAND_IDS.includes(id) || !!workspaceCommand(id)?.enabled;
  }
}
