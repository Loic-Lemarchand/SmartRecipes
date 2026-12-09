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
