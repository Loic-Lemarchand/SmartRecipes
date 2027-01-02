// Session de l'espace connecté : un client Supabase propre au site (clé de stockage séparée de
// l'administration et des pages de lien). Les invités (comptes anonymes) n'ont pas accès au web.
import { createContext, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import type { Session, SupabaseClient, User } from "@supabase/supabase-js";
import { makeClient, supabaseMissing } from "@shared/supabase.ts";
import { TERMS_VERSION } from "./links.ts";

interface AppSession {
  db: SupabaseClient;
  user: User;
}

type State =
  | { kind: "missing" }
  | { kind: "loading" }
  | { kind: "signedOut"; guestRefused: boolean }
  | { kind: "signedIn"; session: AppSession };

let shared: SupabaseClient | null = null;

/** Client unique de l'espace connecté (créé au premier besoin). */
export function siteClient(): SupabaseClient | null {
  if (supabaseMissing) return null;
  shared ??= makeClient("faitout.site");
  return shared;
}

const SessionContext = createContext<State>({ kind: "loading" });

function stateOf(session: Session | null, db: SupabaseClient): State {
  if (!session) return { kind: "signedOut", guestRefused: false };
  if (session.user.is_anonymous) return { kind: "signedOut", guestRefused: true };
  return { kind: "signedIn", session: { db, user: session.user } };
}

export function SessionProvider({ children }: { children: ReactNode }) {
  const db = useMemo(siteClient, []);
  const [state, setState] = useState<State>(db ? { kind: "loading" } : { kind: "missing" });
  const accepted = useRef<string | null>(null);

  useEffect(() => {
    if (!db) return;
    const apply = (session: Session | null) => {
      const next = stateOf(session, db);
      // Appels Supabase hors du rappel d'authentification (setTimeout) : sinon ils attendent le verrou
      // de session que le rappel tient encore.
      if (next.kind === "signedIn" && accepted.current !== next.session.user.id) {
        // Même preuve d'acceptation que l'application à la connexion (accept_legal, idempotente).
        accepted.current = next.session.user.id;
        setTimeout(() => void db.rpc("accept_legal", { p_document: "terms", p_version: TERMS_VERSION }), 0);
      }
      // Un invité ne garde pas de session sur le site.
      if (next.kind === "signedOut" && next.guestRefused) setTimeout(() => void db.auth.signOut({ scope: "local" }), 0);
      setState((prev) => {
        if (prev.kind === "signedIn" && next.kind === "signedIn" && prev.session.user.id === next.session.user.id) {
          return prev; // simple rafraîchissement du jeton : rien ne change pour les écrans
        }
        if (prev.kind === "signedOut" && prev.guestRefused && next.kind === "signedOut") return prev;
        return next;
      });
    };
    db.auth.getSession().then(({ data }) => apply(data.session));
    const { data } = db.auth.onAuthStateChange((_event, session) => apply(session));
    return () => data.subscription.unsubscribe();
  }, [db]);

  return <SessionContext.Provider value={state}>{children}</SessionContext.Provider>;
}

export function useSessionState(): State {
  return useContext(SessionContext);
}

/** Session ouverte ; à n'utiliser que sous AppShell (qui montre la connexion sinon). */
export function useSession(): AppSession {
  const state = useContext(SessionContext);
  if (state.kind !== "signedIn") throw new Error("useSession sans session ouverte");
  return state.session;
}
