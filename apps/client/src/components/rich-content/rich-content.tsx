import DOMPurify from "dompurify";
import { createElement, Fragment, type ReactNode, useMemo } from "react";
import { splitEmbeds } from "./embeds";
import { type EmbedBehavior, RichContentEmbed } from "./rich-content-embed";

export const richContentClassName =
	"[&_a]:text-branding dark:[&_a]:text-branding-foreground [&_ol]:list-decimal [&_ol]:pl-5 [&_ul]:list-disc [&_ul]:pl-5";

const ATTRIBUTE_NAMES: Record<string, string> = {
	alt: "alt",
	colspan: "colSpan",
	height: "height",
	href: "href",
	rel: "rel",
	rowspan: "rowSpan",
	src: "src",
	target: "target",
	title: "title",
	width: "width",
};

const VOID_TAGS = new Set(["br", "hr", "img", "wbr"]);
const WHITESPACE_SENSITIVE_PARENTS = new Set(["ol", "table", "tbody", "thead", "tfoot", "tr", "ul"]);

function toReact(node: Node, behavior: EmbedBehavior): ReactNode {
	if (node.nodeType === Node.TEXT_NODE) {
		const text = node.textContent ?? "";
		const parentTag = node.parentElement?.tagName.toLowerCase();
		if (parentTag !== undefined && WHITESPACE_SENSITIVE_PARENTS.has(parentTag) && text.trim() === "") return null;
		return createElement(
			Fragment,
			null,
			...splitEmbeds(text).map((part) =>
				typeof part === "string" ? part : createElement(RichContentEmbed, { embed: part, ...behavior }),
			),
		);
	}

	if (!(node instanceof Element)) return null;

	const tag = node.tagName.toLowerCase();
	const props: Record<string, string> = {};
	for (const { name, value } of node.attributes) {
		const propName = ATTRIBUTE_NAMES[name];
		if (propName !== undefined) props[propName] = value;
	}
	if (VOID_TAGS.has(tag)) return createElement(tag, props);
	return createElement(tag, props, ...[...node.childNodes].map((child) => toReact(child, behavior)));
}

type RichContentProps = EmbedBehavior & {
	html: string;
	className?: string;
};

export function RichContent({ html, className, linkable, onNavigate }: Readonly<RichContentProps>) {
	const fragment = useMemo(() => DOMPurify.sanitize(html, { RETURN_DOM_FRAGMENT: true }), [html]);
	return createElement(
		"div",
		{ className },
		...[...(fragment?.childNodes ?? [])].map((node) => toReact(node, { linkable, onNavigate })),
	);
}
