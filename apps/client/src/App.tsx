import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createRouter, RouterProvider } from "@tanstack/react-router";
import { SnackbarProvider } from "notistack";
import { useEffect, useState } from "react";

import { TooltipProvider } from "~/components/ui/tooltip.js";
import { useEditor } from "~/hooks/use-editor.js";
import { withPostHog } from "~/utils/posthog";

import { routeTree } from "./routeTree.gen";

declare module "@tanstack/react-router" {
	interface Register {
		router: ReturnType<typeof buildRouter>;
	}
}

function buildRouter(queryClient: QueryClient) {
	const router = createRouter({
		routeTree,
		context: { queryClient },
		defaultPreload: "intent",
		defaultPendingMs: Number.POSITIVE_INFINITY,
		scrollRestoration: false,
	});

	const unsubscribe = router.subscribe("onRendered", () => {
		requestAnimationFrame(() => setTimeout(() => document.getElementById("app-shell")?.remove()));
		unsubscribe();
	});

	return router;
}

function EditorSessionBootstrap() {
	const { editor } = useEditor();
	const editorId = editor === undefined ? undefined : (editor?.id ?? null);

	useEffect(() => {
		if (editorId === undefined) return;
		withPostHog((posthog) => {
			if (editorId !== null) posthog.identify(String(editorId), { editor_id: editorId });
			else if (posthog.get_property("$user_state") === "identified") posthog.reset();
		});
	}, [editorId]);

	return null;
}

export default function App() {
	const [{ queryClient, routerInstance }] = useState(() => {
		const qc = new QueryClient();
		return { queryClient: qc, routerInstance: buildRouter(qc) };
	});

	return (
		<SnackbarProvider anchorOrigin={{ horizontal: "right", vertical: "top" }} autoHideDuration={2500}>
			<QueryClientProvider client={queryClient}>
				<EditorSessionBootstrap />
				<TooltipProvider delay={600}>
					<RouterProvider router={routerInstance} />
				</TooltipProvider>
			</QueryClientProvider>
		</SnackbarProvider>
	);
}
