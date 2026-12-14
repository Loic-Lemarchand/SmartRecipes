import { assertEquals } from "std/assert";
import { siteCorsHeaders, withSiteCors } from "./cors.ts";

const SITE = "https://smartrecipes.pages.dev";

Deno.test("CORS : origine du site acceptée, autre origine refusée", () => {
  assertEquals(siteCorsHeaders(SITE, SITE)["Access-Control-Allow-Origin"], SITE);
  assertEquals(siteCorsHeaders("https://evil.example", SITE)["Access-Control-Allow-Origin"], undefined);
  assertEquals(siteCorsHeaders(null, SITE), { Vary: "Origin" });
});

Deno.test("CORS : pré-vol et réponse enveloppée", async () => {
  Deno.env.delete("SITE_URL");
  const handler = withSiteCors(() => Promise.resolve(new Response("ok", { status: 201 })));
  const preflight = await handler(new Request("https://x/f", { method: "OPTIONS", headers: { Origin: SITE } }));
  assertEquals(preflight.status, 204);
  assertEquals(preflight.headers.get("Access-Control-Allow-Origin"), SITE);
  const res = await handler(new Request("https://x/f", { method: "POST", headers: { Origin: SITE } }));
  assertEquals(res.status, 201);
  assertEquals(await res.text(), "ok");
  assertEquals(res.headers.get("Access-Control-Allow-Origin"), SITE);
  const app = await handler(new Request("https://x/f", { method: "POST" }));
  assertEquals(app.headers.get("Access-Control-Allow-Origin"), null);
});
