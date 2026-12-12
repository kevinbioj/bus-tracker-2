import { hono } from "../../server.js";
import { adminRouter } from "./router.js";

import "./announcements.js";
import "./editors.js";

hono.route("/admin", adminRouter);
