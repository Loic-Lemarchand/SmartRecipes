// functions/ci-relay/index.ts : voir relay.ts. À déployer avec --no-verify-jwt (le jeton vient de GitHub).
import { handleRelay } from "./relay.ts";

Deno.serve((req) => handleRelay(req, { http: fetch, env: (name) => Deno.env.get(name), now: Date.now }));
