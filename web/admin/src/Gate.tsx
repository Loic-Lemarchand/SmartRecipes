// Connexion à la console : mot de passe, puis code à 6 chiffres (TOTP). Session aal2 exigée.
// Déconnexion automatique après 30 minutes sans activité.
import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import { api, errorText, supabase } from "./api.ts";

type Step =
  | { kind: "loading" }
  | { kind: "password"; error?: string }
  | { kind: "denied" }
  | { kind: "enroll"; factorId: string; qr: string; secret: string; error?: string }
  | { kind: "code"; factorId: string; error?: string }
  | { kind: "ready"; email: string };

const IDLE_MS = 30 * 60 * 1000;

async function nextStep(): Promise<Step> {
  const { data: { session } } = await supabase.auth.getSession();
  if (!session) return { kind: "password" };
  if (!(await api.whoami().catch(() => false))) {
    await supabase.auth.signOut();
    return { kind: "denied" };
  }
  const { data: aal } = await supabase.auth.mfa.getAuthenticatorAssuranceLevel();
  if (aal?.currentLevel === "aal2") return { kind: "ready", email: session.user.email ?? "" };
  const { data: factors, error } = await supabase.auth.mfa.listFactors();
  if (error) throw error;
  const verified = factors.totp.find((f) => f.status === "verified");
  if (verified) return { kind: "code", factorId: verified.id };
  // Première fois : on retire un ancien enrôlement inachevé, puis on en crée un.
  for (const f of factors.all.filter((f) => f.status === "unverified")) {
    await supabase.auth.mfa.unenroll({ factorId: f.id });
  }
  const { data: enrolled, error: enrollError } = await supabase.auth.mfa.enroll({
    factorType: "totp",
    friendlyName: "Console Faitout",
  });
  if (enrollError) throw enrollError;
  return { kind: "enroll", factorId: enrolled.id, qr: enrolled.totp.qr_code, secret: enrolled.totp.secret };
}

export function Gate({ children }: { children: (email: string, signOut: () => void) => ReactNode }) {
  const [step, setStep] = useState<Step>({ kind: "loading" });
  const refresh = useCallback(() => {
    nextStep().then(setStep, (e) => setStep({ kind: "password", error: errorText(e) }));
  }, []);
  const signOut = useCallback(() => {
    void supabase.auth.signOut().then(() => setStep({ kind: "password" }));
  }, []);

  useEffect(refresh, [refresh]);

  // Inactivité : déconnexion.
  useEffect(() => {
    if (step.kind !== "ready") return;
    let timer = window.setTimeout(signOut, IDLE_MS);
    const reset = () => {
      window.clearTimeout(timer);
      timer = window.setTimeout(signOut, IDLE_MS);
    };
    const events = ["pointerdown", "keydown", "scroll"] as const;
    events.forEach((e) => window.addEventListener(e, reset, { passive: true }));
    return () => {
      window.clearTimeout(timer);
      events.forEach((e) => window.removeEventListener(e, reset));
    };
  }, [step.kind, signOut]);

  if (step.kind === "ready") return <>{children(step.email, signOut)}</>;
  return (
    <div className="gate">
      <div className="gate-box">
        <div className="gate-title"><span className="mark">M</span> console</div>
        {step.kind === "loading" && <p className="muted mono">vérification…</p>}
        {step.kind === "password" && <PasswordForm error={step.error} onDone={refresh} />}
        {step.kind === "denied" && (
          <>
            <p>Accès refusé.</p>
            <button className="btn" onClick={() => setStep({ kind: "password" })}>Retour</button>
          </>
        )}
        {(step.kind === "enroll" || step.kind === "code") && (
          <CodeForm step={step} onDone={refresh} onError={(error) => setStep({ ...step, error })} onCancel={signOut} />
        )}
      </div>
    </div>
  );
}

function PasswordForm({ error, onDone }: { error?: string; onDone: () => void }) {
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(error);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const form = new FormData(e.currentTarget);
    setBusy(true);
    const { error: signInError } = await supabase.auth.signInWithPassword({
      email: String(form.get("email") ?? ""),
      password: String(form.get("password") ?? ""),
    });
    setBusy(false);
    if (signInError) setMessage("Identifiants refusés.");
    else onDone();
  };
  return (
    <form onSubmit={submit} className="stack">
      <label>E-mail<input name="email" type="email" autoComplete="username" required /></label>
      <label>Mot de passe<input name="password" type="password" autoComplete="current-password" required /></label>
      {message && <p className="error">{message}</p>}
      <button className="btn primary" disabled={busy}>{busy ? "…" : "Continuer"}</button>
    </form>
  );
}

function CodeForm({ step, onDone, onError, onCancel }: {
  step: Extract<Step, { kind: "enroll" | "code" }>;
  onDone: () => void;
  onError: (message: string) => void;
  onCancel: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const code = String(new FormData(e.currentTarget).get("code") ?? "").replace(/\s/g, "");
    setBusy(true);
    const { error } = await supabase.auth.mfa.challengeAndVerify({ factorId: step.factorId, code });
    setBusy(false);
    if (error) onError("Code refusé. Attends le code suivant et réessaie.");
    else onDone();
  };
  return (
    <form onSubmit={submit} className="stack">
      {step.kind === "enroll" && (
        <>
          <p>Première connexion : scanne ce QR code avec une application d'authentification
            (Google Authenticator, Microsoft Authenticator, 2FAS, Aegis…).</p>
          <img className="qr" src={step.qr} alt="QR code d'enrôlement" />
          <p className="muted small">Ou saisis la clé : <code className="mono">{step.secret}</code></p>
        </>
      )}
      <label>Code à 6 chiffres
        <input name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9 ]{6,7}" required autoFocus />
      </label>
      {step.error && <p className="error">{step.error}</p>}
      <div className="row">
        <button className="btn primary" disabled={busy}>{busy ? "…" : "Valider"}</button>
        <button className="btn" type="button" onClick={onCancel}>Annuler</button>
      </div>
    </form>
  );
}
