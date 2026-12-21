import { Hono } from "hono";

export const pingRoutes = new Hono().get("/ping", (c) => c.body("Pong!", 200));
