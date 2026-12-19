import { strictEqual as assertEquals } from "node:assert";
import {
  googleLinkError,
  googleLinkReturn,
  hasPassword,
  linkedGoogleEmail,
  passwordSaveError,
  pseudoError,
  pseudoLengthOk,
  pseudoValid,
} from "./account.ts";

const identity = (provider: string, email?: string) => ({ provider, identity_data: email ? { email } : {} });

// SignInMethodsTest « mot de passe connu - identite e-mail ou metadonnee »
Deno.test("mot de passe connu : identité e-mail ou métadonnée", () => {
  assertEquals(hasPassword({ identities: [identity("email")] }), true);
  assertEquals(hasPassword({ identities: [identity("google")], user_metadata: { has_password: true } }), true);
  assertEquals(hasPassword({ identities: [identity("google")] }), false);
  assertEquals(hasPassword({}), false);
});

Deno.test("adresse Google liée", () => {
  assertEquals(linkedGoogleEmail({ identities: [identity("email")] }), null);
  assertEquals(linkedGoogleEmail({ identities: [identity("email"), identity("google", "a@example.org")] }), "a@example.org");
  assertEquals(linkedGoogleEmail({ identities: [identity("google")] }), "");
});

// GoogleLinkTest « codes d erreur d Auth traduits »
Deno.test("codes d'erreur d'Auth traduits", () => {
  assertEquals(googleLinkError("identity_already_exists"), "ALREADY_USED");
  assertEquals(googleLinkError("email_exists"), "ALREADY_USED");
  assertEquals(googleLinkError("manual_linking_disabled"), "UNAVAILABLE");
  assertEquals(googleLinkError(null), "FAILED");
  assertEquals(googleLinkReturn("?error=server_error&error_code=identity_already_exists", ""), "ALREADY_USED");
  assertEquals(googleLinkReturn("", "#error=access_denied&error_code=manual_linking_disabled"), "UNAVAILABLE");
  assertEquals(googleLinkReturn("?code=abc", ""), null);
});

Deno.test("refus du mot de passe", () => {
  assertEquals(passwordSaveError("weak_password"), "WEAK");
  assertEquals(passwordSaveError("reauthentication_needed"), "REAUTH");
  assertEquals(passwordSaveError("autre"), "FAILED");
});

Deno.test("pseudo : longueur, caractères, erreurs du serveur", () => {
  assertEquals(pseudoLengthOk("ab"), false);
  assertEquals(pseudoLengthOk(" abc "), true);
  assertEquals(pseudoLengthOk("a".repeat(25)), false);
  assertEquals(pseudoValid("Loïc_42"), true);
  assertEquals(pseudoValid("1234"), false);
  assertEquals(pseudoValid("mon pseudo"), false);
  assertEquals(pseudoError("pseudo_taken"), "TAKEN");
  assertEquals(pseudoError("pseudo_reserved"), "RESERVED");
  assertEquals(pseudoError("pseudo_invalid"), "INVALID");
  assertEquals(pseudoError("boom"), "UNKNOWN");
});
