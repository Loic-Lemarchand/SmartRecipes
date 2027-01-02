import { strictEqual as assertEquals } from "node:assert";
import { displayInvitationCode, normalizeInvitationCode } from "./invitation.ts";

Deno.test("code saisi avec tiret, espaces et minuscules", () => {
  assertEquals(normalizeInvitationCode(" abcd-efgh "), "ABCDEFGH");
});
Deno.test("code tiré d'un lien https ou smartrecipes", () => {
  assertEquals(normalizeInvitationCode("https://faitout.pages.dev/join/ABCD2345"), "ABCD2345");
  assertEquals(normalizeInvitationCode("smartrecipes://join?code=WXYZ6789"), "WXYZ6789");
});
Deno.test("lettres ambiguës et longueur refusées", () => {
  assertEquals(normalizeInvitationCode("ABCDEFGI"), null); // I exclu
  assertEquals(normalizeInvitationCode("ABCD0123"), null); // 0 et 1 exclus
  assertEquals(normalizeInvitationCode("ABCDEFG"), null);
});
Deno.test("affichage ABCD-EFGH", () => {
  assertEquals(displayInvitationCode("ABCDEFGH"), "ABCD-EFGH");
});
