// Code d'invitation famille ou groupe : même règle que InvitationCode (module shared Kotlin).

const ALLOWED = /^[ABCDEFGHJKMNPQRSTUVWXYZ2-9]{8}$/;

/** Code canonique tiré d'une saisie ou d'un lien ; null s'il est mal formé. */
export function normalizeInvitationCode(input: string): string | null {
  const afterCode = input.trim().split("code=").pop() ?? "";
  const raw = afterCode.split("/").pop() ?? "";
  const code = raw.toUpperCase().replace(/[^A-Z0-9]/g, "");
  return ALLOWED.test(code) ? code : null;
}

/** « ABCD-EFGH ». */
export function displayInvitationCode(code: string): string {
  return code.length === 8 ? `${code.slice(0, 4)}-${code.slice(4)}` : code;
}

/** Lien qui ouvre l'application Android si elle est installée (schéma déjà déclaré par l'app). */
export function appInvitationLink(code: string): string {
  return `smartrecipes://join?code=${code}`;
}
