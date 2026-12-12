import type { Editor } from "~/api/editors";

export function isAdmin(editor: Editor | null | undefined) {
	return editor?.role === "ADMIN";
}

export function canManageNetwork(editor: Editor | null | undefined, networkId: number) {
	if (editor === null || editor === undefined) return false;
	return isAdmin(editor) || editor.allowedNetworks.includes(networkId);
}
