// functions/_shared/auth.ts
// Extrait « Authorization: Bearer <jwt> », résout l'utilisateur via supabaseAdmin.auth.getUser(jwt).
// Absent / invalide / expiré → AppError(UNAUTHORIZED) (design §6.1).

import { AppError } from "./errors.ts";
import { supabaseAdmin } from "./supabase-admin.ts";

export interface AuthedUser {
  id: string;
  email: string | null;
  /** Invité (utilisateur anonyme) : quota d'IA réduit, publication et montre interdites. */
  anonymous: boolean;
}

/** Vérifie le JWT et renvoie l'utilisateur. Lève AppError(UNAUTHORIZED) sinon. */
export async function requireUser(req: Request): Promise<AuthedUser> {
  const header = req.headers.get("Authorization") ?? "";
  const match = header.match(/^Bearer\s+(.+)$/i);
  if (!match) throw new AppError("UNAUTHORIZED");
  const jwt = match[1];

  const admin = supabaseAdmin();
  const { data, error } = await admin.auth.getUser(jwt);
  if (error || !data.user) throw new AppError("UNAUTHORIZED");
  return { id: data.user.id, email: data.user.email ?? null, anonymous: data.user.is_anonymous === true };
}
