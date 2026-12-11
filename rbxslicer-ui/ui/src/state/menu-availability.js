import { isEditableFocus } from './edit-focus.js';
import { undoTarget } from './project-undo.js';
import { workspaceCommand, WORKSPACE_COMMAND_IDS } from './workspace-commands.js';

/**
 * Whether the menu command `id` can be run right now. Anything not listed is always available.
 *
 * @param {string} id
 * @returns {boolean}
 */
export function isEnabled(id) {
  const editable = isEditableFocus();
  const target = undoTarget();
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
