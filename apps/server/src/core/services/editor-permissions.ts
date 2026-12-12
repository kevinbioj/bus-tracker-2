import type { EditorEntity } from "../database/schema.js";

export function isAdmin(editor: EditorEntity) {
	return editor.role === "ADMIN";
}

export function canManageNetwork(editor: EditorEntity, networkId: number) {
	return isAdmin(editor) || editor.manageableNetworks.includes(networkId);
}
