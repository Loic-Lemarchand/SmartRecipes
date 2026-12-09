import { strictEqual as assertEquals } from "node:assert";
import { confirmationLinkState, passwordProblem, recoveryLinkError } from "./password.ts";

Deno.test("mot de passe : longueur puis confirmation", () => {
  assertEquals(passwordProblem("court", "court"), "short");
  assertEquals(passwordProblem("a".repeat(73), "a".repeat(73)), "long");
  assertEquals(passwordProblem("motdepasse1", "motdepasse2"), "mismatch");
  assertEquals(passwordProblem("motdepasse1", "motdepasse1"), null);
});

Deno.test("lien de réinitialisation expiré ou invalide", () => {
  assertEquals(recoveryLinkError("#error=access_denied&error_code=otp_expired&error_description=x"), "expired");
  assertEquals(recoveryLinkError("", "?error=server_error"), "invalid");
  assertEquals(recoveryLinkError("#access_token=abc&type=recovery"), null);
  assertEquals(recoveryLinkError(""), null);
});

Deno.test("lien de validation : confirmé, expiré ou absent", () => {
  assertEquals(confirmationLinkState("#access_token=abc&type=signup"), "confirmed");
  assertEquals(confirmationLinkState("#error=access_denied&error_code=otp_expired"), "expired");
  assertEquals(confirmationLinkState(""), "invalid");
});
