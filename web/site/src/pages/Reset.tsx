import { useEffect, useMemo, useState, type FormEvent } from "react";
import type { SupabaseClient } from "@supabase/supabase-js";
import { MAX_PASSWORD, passwordProblem, recoveryLinkError, type PasswordProblem } from "@shared/password.ts";
import { makeClient, supabaseMissing } from "@shared/supabase.ts";
import { useI18n } from "../i18n.tsx";

type Phase = "checking" | "ready" | "saving" | "done" | "expired" | "invalid";

/** Délai d'attente de la session du lien avant de le déclarer invalide. */
const LINK_TIMEOUT_MS = 6000;

/**
 * Nouveau mot de passe (`/app/reset`), ouvert depuis l'e-mail « Mot de passe oublié » de
 * l'application ou envoyé par l'administration. Le lien porte une session de récupération (flux
 * implicite) ; elle sert une seule fois puis la page se déconnecte.
 */
export function Reset() {
  const { t } = useI18n();
  const linkError = useMemo(() => recoveryLinkError(window.location.hash, window.location.search), []);
  const client = useMemo<SupabaseClient | null>(
    () => (supabaseMissing || linkError ? null : makeClient("faitout.reset", "implicit")),
    [linkError],
  );
  const [phase, setPhase] = useState<Phase>(linkError ?? (client ? "checking" : "invalid"));
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [problem, setProblem] = useState<PasswordProblem | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!client) return;
    let settled = false;
    const ready = () => {
      settled = true;
      setPhase((p) => (p === "checking" ? "ready" : p));
      // Le jeton ne doit pas rester dans l'historique ni être copié avec l'adresse.
      window.history.replaceState(null, "", window.location.pathname);
    };
    const { data } = client.auth.onAuthStateChange((event, session) => {
      if (session && (event === "PASSWORD_RECOVERY" || event === "SIGNED_IN" || event === "INITIAL_SESSION")) ready();
    });
    client.auth.getSession().then(({ data: s }) => {
      if (s.session) ready();
    });
    const timer = window.setTimeout(() => {
      if (!settled) setPhase((p) => (p === "checking" ? "invalid" : p));
    }, LINK_TIMEOUT_MS);
    return () => {
      data.subscription.unsubscribe();
      window.clearTimeout(timer);
    };
  }, [client]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const found = passwordProblem(password, confirm);
    setProblem(found);
    if (found || !client) return;
    setPhase("saving");
    setFailed(false);
    const { error } = await client.auth.updateUser({ password });
    if (error) {
      setFailed(true);
      setPhase("ready");
      return;
    }
    await client.auth.signOut({ scope: "local" });
    setPhase("done");
  };

  return (
    <section className="wrap narrow page">
      <h1>{t("reset.title")}</h1>
      {phase === "checking" && <p className="lead">{t("reset.checking")}</p>}
      {(phase === "expired" || phase === "invalid") && (
        <p className="notice">{t(phase === "expired" ? "reset.expired" : "reset.invalid")}</p>
      )}
      {phase === "done" && <p className="notice">{t("reset.done")}</p>}
      {(phase === "ready" || phase === "saving") && (
        <form className="form" onSubmit={submit} noValidate>
          <p className="lead">{t("reset.lead")}</p>
          <label>
            {t("reset.password")}
            <input
              type="password"
              autoComplete="new-password"
              maxLength={MAX_PASSWORD + 1}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </label>
          <label>
            {t("reset.confirm")}
            <input
              type="password"
              autoComplete="new-password"
              maxLength={MAX_PASSWORD + 1}
              value={confirm}
              onChange={(e) => setConfirm(e.target.value)}
            />
          </label>
          {problem && <p className="error" role="alert">{t(`reset.problem.${problem}` as const)}</p>}
          {failed && <p className="error" role="alert">{t("reset.failed")}</p>}
          <button className="btn primary" type="submit" disabled={phase === "saving"}>
            {t(phase === "saving" ? "reset.saving" : "reset.save")}
          </button>
        </form>
      )}
    </section>
  );
}
