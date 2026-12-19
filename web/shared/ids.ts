// Identifiants déterministes (UUID v5) partagés avec l'application (DeterministicIds) : le site,
// le téléphone et la montre calculent le même id sans se concerter (design §4.3).

export const NS_USER_RECIPE_STATE = "3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13";
export const NS_COLLECTION_RECIPE = "a7d94e05-2c61-4f3b-8a5e-91c2e6b04d78";

function bytesOf(uuid: string): Uint8Array {
  const hex = uuid.replace(/-/g, "");
  return Uint8Array.from({ length: 16 }, (_, i) => parseInt(hex.slice(i * 2, i * 2 + 2), 16));
}

/** RFC 9562 §5.5 : SHA-1(espace de noms ‖ nom UTF-8), version 5, variante RFC. */
export async function uuidV5(namespace: string, name: string): Promise<string> {
  const ns = bytesOf(namespace);
  const text = new TextEncoder().encode(name);
  const input = new Uint8Array(ns.length + text.length);
  input.set(ns);
  input.set(text, ns.length);
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-1", input)).slice(0, 16);
  hash[6] = (hash[6] & 0x0f) | 0x50;
  hash[8] = (hash[8] & 0x3f) | 0x80;
  const hex = [...hash].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

export function userRecipeStateId(ownerId: string, recipeId: string): Promise<string> {
  return uuidV5(NS_USER_RECIPE_STATE, `${ownerId.toLowerCase()}:${recipeId.toLowerCase()}`);
}

export function collectionRecipeId(collectionId: string, recipeId: string): Promise<string> {
  return uuidV5(NS_COLLECTION_RECIPE, `${collectionId.toLowerCase()}:${recipeId.toLowerCase()}`);
}

// MD5 (RFC 1321), seulement pour UUID.nameUUIDFromBytes de Java : WebCrypto ne le propose pas.
const MD5_S = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21];
const MD5_K = Array.from({ length: 64 }, (_, i) => Math.floor(Math.abs(Math.sin(i + 1)) * 2 ** 32) >>> 0);

export function md5(input: Uint8Array): Uint8Array {
  const length = ((input.length + 8) >>> 6) + 1;
  const words = new Uint32Array(length * 16);
  input.forEach((b, i) => (words[i >> 2] |= b << ((i % 4) * 8)));
  words[input.length >> 2] |= 0x80 << ((input.length % 4) * 8);
  words[length * 16 - 2] = (input.length * 8) >>> 0;
  words[length * 16 - 1] = Math.floor(input.length / 0x20000000);
  let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
  for (let chunk = 0; chunk < length; chunk++) {
    let a = a0, b = b0, c = c0, d = d0;
    for (let i = 0; i < 64; i++) {
      let f: number, g: number;
      if (i < 16) [f, g] = [(b & c) | (~b & d), i];
      else if (i < 32) [f, g] = [(d & b) | (~d & c), (5 * i + 1) % 16];
      else if (i < 48) [f, g] = [b ^ c ^ d, (3 * i + 5) % 16];
      else [f, g] = [c ^ (b | ~d), (7 * i) % 16];
      const sum = (a + f + MD5_K[i] + words[chunk * 16 + g]) >>> 0;
      const s = MD5_S[(i >> 4) * 4 + (i % 4)];
      a = d;
      d = c;
      c = b;
      b = (b + ((sum << s) | (sum >>> (32 - s)))) >>> 0;
    }
    a0 = (a0 + a) >>> 0;
    b0 = (b0 + b) >>> 0;
    c0 = (c0 + c) >>> 0;
    d0 = (d0 + d) >>> 0;
  }
  const out = new Uint8Array(16);
  [a0, b0, c0, d0].forEach((w, i) => {
    for (let k = 0; k < 4; k++) out[i * 4 + k] = (w >>> (k * 8)) & 0xff;
  });
  return out;
}

/** UUID.nameUUIDFromBytes de Java : MD5 du texte UTF-8, version 3, variante RFC (sans espace de noms). */
export function nameUuid(name: string): string {
  const hash = md5(new TextEncoder().encode(name));
  hash[6] = (hash[6] & 0x0f) | 0x30;
  hash[8] = (hash[8] & 0x3f) | 0x80;
  const hex = [...hash].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** Ligne `meal_plan_weeks` d'une semaine : la même pour tous les membres de la famille (WeekPlanStore.weekId). */
export function planWeekId(familyId: string | null, userId: string, monday: string): string {
  return nameUuid(`week:${familyId ?? userId}:${monday}`);
}
