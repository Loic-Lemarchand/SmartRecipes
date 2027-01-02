// Compte (W17), dans l'ordre de l'application : connexion (Google, mot de passe), pseudo public,
// mon foyer (régimes, Mon frigo dans les courses, prix), IA avancée, langue, appareils, préférences,
// export des données, déconnexion et suppression du compte (delete-account).
import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { Link } from "react-router-dom";
import type { User } from "@supabase/supabase-js";
import { googleLinkReturn, type GoogleLinkError, hasPassword, linkedGoogleEmail, type PasswordError, PSEUDO_MAX, pseudoLengthOk,
  type PseudoError, pseudoValid } from "@shared/account.ts";
import { DIET_FLAGS, type DietFlag } from "@shared/library.ts";
import { PRICE_ADJUST } from "@shared/pricing.ts";
import { MAX_PASSWORD } from "@shared/password.ts";
import { chosenLang, useI18n } from "../i18n.tsx";
import { PLAY_APP_URL, PLAY_MANAGE_URL, type PremiumStatus, premiumView } from "@shared/premium.ts";
import { deviceSessions, type DeviceSession, linkGoogle, myPremium, myPseudo, revokeDevice, savePseudo, setPassword } from "./accountData.ts";
import { deleteAccount, exportAll, savePreferences, type Preferences } from "./data.ts";
import { useFridge } from "./fridgeStore.ts";
import {
  AFTER_COOKING_CHOICES, readAfterCooking, readDevice, readPriceAdjust, writeAfterCooking, writeDevice, writePriceAdjust,
} from "./local.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Toast, type ToastMessage, useShared } from "./ui.tsx";

export const ACCOUNT_DELETED = "faitout.accountDeleted";

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="account-section">
      <h2 className="section-title">{title}</h2>
      <div className="card account-card">{children}</div>
    </section>
  );
}

export function Account() {
  const { t } = useText();
  const { db, user } = useSession();
  const [me, setMe] = useState<User>(user);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const [deleted, setDeleted] = useState(false);

  // Identités relues (une liaison Google a pu se faire depuis l'ouverture de la session).
  useEffect(() => {
    let alive = true;
    db.auth.getUser().then(({ data }) => alive && data.user && setMe(data.user), () => undefined);
    return () => {
      alive = false;
    };
  }, [db]);

  if (deleted) return <p className="notice">{t("account.deleted")}</p>;

  return (
    <div className="stack account">
      <div>
        <h1>{t("account.title")}</h1>
        <p className="muted">{t("account.signedAs", { email: me.email ?? "" })}</p>
        <button className="btn ghost small" type="button" onClick={() => db.auth.signOut({ scope: "local" })}>{t("signin.signOut")}</button>
      </div>

      <Section title={t("account.section.signIn")}>
        <GoogleRow user={me} onLinked={setMe} />
        <PasswordRow user={me} onSaved={() => setToast({ text: t("account.password.saved") })} />
      </Section>

      <Section title={t("account.section.community")}>
        <PseudoRow onSaved={() => setToast({ text: t("account.pseudoSaved") })} />
      </Section>

      <Section title={t("account.section.household")}>
        {/* Famille et groupes ici plutôt que sous « Appareils » (revue utilisateur 2026-12-14). */}
        <div className="account-row">
          <div className="grow">
            <strong>{t("account.households")}</strong>
            <p className="muted small">{t("account.householdsDetail")}</p>
          </div>
          <Link className="btn ghost small" to="/app/family">{t("account.households")}</Link>
        </div>
        <DietsRow />
        <PantryRow />
        <PriceRow />
      </Section>

      <Section title={t("account.section.pinned")}>
        <AfterCookingRow />
      </Section>

      <Section title={t("account.section.ai")}>
        <AiRow />
        <PremiumRow />
      </Section>

      <Section title={t("account.section.language")}>
        <LanguageRow />
      </Section>

      <Section title={t("account.section.devices")}>
        <DevicesRow />
      </Section>

      <PreferencesCard />

      <Section title={t("account.section.data")}>
        <ExportRow />
      </Section>

      <DeleteCard onDeleted={() => setDeleted(true)} />
      <Toast message={toast} onDone={() => setToast(null)} />
    </div>
  );
}

// --- Connexion ---------------------------------------------------------------------------------

function GoogleRow({ user, onLinked }: { user: User; onLinked: (u: User) => void }) {
  const { t } = useText();
  const { db } = useSession();
  const linked = linkedGoogleEmail(user);
  const [linking, setLinking] = useState(false);
  const [error, setError] = useState<GoogleLinkError | null>(null);
  const [justLinked, setJustLinked] = useState(false);

  // Retour de Google : erreur dans l'adresse, sinon identités relues.
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get("linked") !== "google" && !params.has("error_code")) return;
    const failure = googleLinkReturn(window.location.search, window.location.hash);
    window.history.replaceState(null, "", window.location.pathname);
    if (failure) {
      setError(failure);
      return;
    }
    db.auth.refreshSession().then(({ data }) => {
      if (data.user) onLinked(data.user);
      if (data.user && linkedGoogleEmail(data.user) !== null) setJustLinked(true);
    }, () => undefined);
  }, [db, onLinked]);

  const link = async () => {
    setError(null);
    setLinking(true);
    // La page part chez Google ; si elle reste ici, c'est un refus immédiat.
    if (!(await linkGoogle(db))) {
      setLinking(false);
      setError("FAILED");
    }
  };

  return (
    <div className="account-row">
      <div className="grow">
        <strong>{t(linked !== null ? "account.google.linked" : linking ? "account.google.linking" : "account.google.link")}</strong>
        <p className="muted small">
          {linked ? linked : linked === "" ? t("account.google.linkedDetail") : t("account.google.linkDetail")}
        </p>
        {justLinked && <p className="small" role="status">{t("account.google.justLinked")}</p>}
        {error && <p className="error small" role="alert">{t(`account.google.err.${error}`)}</p>}
      </div>
      {linked === null && (
        <button className="btn ghost small" type="button" disabled={linking} onClick={link}>{t("account.google.link")}</button>
      )}
    </div>
  );
}

function PasswordRow({ user, onSaved }: { user: User; onSaved: () => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [known, setKnown] = useState(hasPassword(user));
  const [open, setOpen] = useState(false);
  const [password, setPasswordValue] = useState("");
  const [confirm, setConfirm] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<PasswordError | null>(null);

  useEffect(() => setKnown((k) => k || hasPassword(user)), [user]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    const failure = await setPassword(db, password, confirm);
    setSaving(false);
    if (failure) {
      setError(failure);
      return;
    }
    setKnown(true);
    setOpen(false);
    setPasswordValue("");
    setConfirm("");
    onSaved();
  };

  return (
    <div className="account-row column">
      <div className="account-row">
        <div className="grow">
          <strong>{t(known ? "account.password.change" : "account.password.add")}</strong>
          <p className="muted small">{t(known ? "account.password.changeDetail" : "account.password.addDetail")}</p>
        </div>
        {!open && (
          <button className="btn ghost small" type="button" onClick={() => setOpen(true)}>
            {t(known ? "account.password.change" : "account.password.add")}
          </button>
        )}
      </div>
      {open && (
        <form className="form" onSubmit={submit}>
          <p className="muted small">{t(known ? "account.password.changeHint" : "account.password.addHint")}</p>
          <label>
            {t("account.password.new")}
            <input type="password" autoComplete="new-password" maxLength={MAX_PASSWORD} value={password}
              onChange={(e) => setPasswordValue(e.target.value)} />
          </label>
          <label>
            {t("account.password.confirm")}
            <input type="password" autoComplete="new-password" maxLength={MAX_PASSWORD} value={confirm}
              onChange={(e) => setConfirm(e.target.value)} />
          </label>
          {error && <p className="error" role="alert">{t(`account.password.err.${error}`)}</p>}
          <div className="btn-row">
            <button className="btn primary small" type="submit" disabled={saving || !password}>{t(saving ? "common.saving" : "common.save")}</button>
            <button className="btn ghost small" type="button" disabled={saving} onClick={() => {
              setOpen(false);
              setError(null);
            }}>{t("common.cancel")}</button>
          </div>
        </form>
      )}
    </div>
  );
}

// --- Communauté --------------------------------------------------------------------------------

function PseudoRow({ onSaved }: { onSaved: () => void }) {
  const { t } = useText();
  const { db, user } = useSession();
  const [pseudo, setPseudo] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [value, setValue] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<PseudoError | null>(null);

  useEffect(() => {
    let alive = true;
    myPseudo(db, user.id).then((p) => alive && setPseudo(p), () => alive && setPseudo(""));
    return () => {
      alive = false;
    };
  }, [db, user.id]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!pseudoValid(value)) {
      setError("INVALID");
      return;
    }
    setSaving(true);
    setError(null);
    const result = await savePseudo(db, value);
    setSaving(false);
    if ("error" in result) {
      setError(result.error);
      return;
    }
    setPseudo(result.pseudo);
    setEditing(false);
    onSaved();
  };

  return (
    <div className="account-row column">
      <div className="account-row">
        <div className="grow">
          <strong>{t("account.pseudo")}</strong>
          <p className="muted small">{pseudo === null ? "…" : pseudo ? `@${pseudo}` : t("account.pseudoNone")}</p>
        </div>
        {!editing && pseudo !== null && (
          <button className="btn ghost small" type="button" onClick={() => {
            setValue(pseudo);
            setError(null);
            setEditing(true);
          }}>{t("common.edit")}</button>
        )}
      </div>
      {editing && (
        <form className="inline-form" onSubmit={submit}>
          <input aria-label={t("account.pseudo")} value={value} maxLength={PSEUDO_MAX} autoComplete="nickname"
            onChange={(e) => setValue(e.target.value)} />
          <button className="btn primary small" type="submit" disabled={saving || !pseudoLengthOk(value)}>
            {t(saving ? "common.saving" : "common.save")}
          </button>
          <button className="btn ghost small" type="button" disabled={saving} onClick={() => setEditing(false)}>{t("common.cancel")}</button>
        </form>
      )}
      {editing && <p className={error ? "error small" : "muted small"} role={error ? "alert" : undefined}>
        {error ? t(`account.pseudo.err.${error}`) : t("account.pseudoHint")}
      </p>}
    </div>
  );
}

// --- Mon foyer ---------------------------------------------------------------------------------

function DietsRow() {
  const { t } = useText();
  const { db, user } = useSession();
  const { prefs, setPrefs } = useShared();
  const [failed, setFailed] = useState(false);
  const chosen = new Set(prefs.diet_flags);

  const toggle = async (flag: DietFlag, on: boolean) => {
    const diet_flags = DIET_FLAGS.filter((f) => (f === flag ? on : chosen.has(f)));
    setFailed(false);
    // Affiché tout de suite, rétabli si l'enregistrement échoue.
    setPrefs({ ...prefs, diet_flags });
    try {
      setPrefs(await savePreferences(db, user.id, { ...prefs, diet_flags }));
    } catch {
      setPrefs(prefs);
      setFailed(true);
    }
  };

  return (
    <div className="account-row column">
      <strong>{t("account.diets")}</strong>
      <p className="muted small">
        {chosen.size === 0 ? t("account.dietsNone") : DIET_FLAGS.filter((f) => chosen.has(f)).map((f) => t(`diet.${f}`)).join(", ")}
      </p>
      <div className="diet-choices">
        {DIET_FLAGS.map((flag) => (
          <label key={flag} className="check">
            <input type="checkbox" checked={chosen.has(flag)} onChange={(e) => void toggle(flag, e.target.checked)} />
            {t(`diet.${flag}`)}
          </label>
        ))}
      </div>
      <p className="muted small">{t("account.dietsNote")}</p>
      {failed && <p className="error small" role="alert">{t("common.saveFailed")}</p>}
    </div>
  );
}

function PantryRow() {
  const { t } = useText();
  const fridge = useFridge();
  return (
    <label className="check account-row">
      <input type="checkbox" checked={fridge.enabled} onChange={(e) => fridge.setEnabled(e.target.checked)} />
      <span>
        <strong>{t("account.pantry")}</strong>
        <span className="muted small block">{t("account.pantryDetail")}</span>
      </span>
    </label>
  );
}

/** Que faire d'une recette épinglée une fois terminée (« Ne plus demander » le règle aussi). */
function AfterCookingRow() {
  const { t } = useText();
  const [value, setValue] = useState(readAfterCooking);
  return (
    <fieldset className="account-row column plain-fieldset">
      <legend><strong>{t("pinned.setting")}</strong></legend>
      {AFTER_COOKING_CHOICES.map((choice) => (
        <label key={choice} className="check">
          <input type="radio" name="after-cooking" checked={value === choice} onChange={() => setValue(writeAfterCooking(choice))} />
          <span>{t(`pinned.setting.${choice}`)}</span>
        </label>
      ))}
    </fieldset>
  );
}

function PriceRow() {
  const { t } = useText();
  const [percent, setPercent] = useState(readPriceAdjust());
  const label = percent > 0 ? t("account.priceMore", { n: percent })
    : percent < 0 ? t("account.priceLess", { n: Math.abs(percent) }) : t("account.priceAverage");
  return (
    <div className="account-row column">
      <strong>{t("account.priceAdjust")}</strong>
      <label className="price-adjust">
        <input type="range" min={PRICE_ADJUST.MIN} max={PRICE_ADJUST.MAX} step={PRICE_ADJUST.STEP} value={percent}
          aria-label={t("account.priceAdjust")} onChange={(e) => setPercent(writePriceAdjust(Number(e.target.value)))} />
        <span>{label}</span>
      </label>
      <p className="muted small">{t("account.priceAdjustDetail")}</p>
    </div>
  );
}

// --- IA, langue, appareils ---------------------------------------------------------------------

function AiRow() {
  const { t } = useText();
  const [on, setOn] = useState(readDevice().heavyAi);
  return (
    <label className="check account-row">
      <input type="checkbox" role="switch" checked={on} onChange={(e) => setOn(writeDevice({ heavyAi: e.target.checked }).heavyAi)} />
      <span>
        <strong>{t("account.ai")}</strong>
        <span className="muted small block">{t("account.aiDetail")}</span>
        <span className="muted small block">{t("account.aiDevice")}</span>
      </span>
    </label>
  );
}

/**
 * Faitout Premium (offre-payante.md) : état de l'abonnement lu sur le serveur. L'achat et la gestion
 * passent par Google Play, depuis l'application Android ; le site ne vend rien.
 */
function PremiumRow() {
  const { t, lang } = useText();
  const { db } = useSession();
  const [status, setStatus] = useState<PremiumStatus | null>(null);

  useEffect(() => {
    let alive = true;
    myPremium(db).then((s) => alive && setStatus(s));
    return () => {
      alive = false;
    };
  }, [db]);

  if (!status) return null;
  const view = premiumView(status);
  if (view.kind === "hidden") return null;
  const day = (d: Date) => d.toLocaleDateString(lang === "fr" ? "fr-FR" : "en-GB", { dateStyle: "long" });

  let detail: string | null = null;
  let link: { href: string; label: string } | null = null;
  switch (view.kind) {
    case "active":
      if (view.date) detail = t(view.renews ? "account.premium.renewsOn" : "account.premium.activeUntil", { date: day(view.date) });
      if (view.manage) link = { href: PLAY_MANAGE_URL, label: t("account.premium.manage") };
      break;
    case "pending":
      detail = t("account.premium.pending");
      break;
    case "onHold":
      detail = t("account.premium.onHold");
      link = { href: PLAY_MANAGE_URL, label: t("account.premium.manage") };
      break;
    case "offer":
      detail = t(view.ended ? "account.premium.ended" : "account.premium.offer");
      link = { href: PLAY_APP_URL, label: t("account.premium.getApp") };
      break;
  }

  return (
    <div className="account-row">
      <div className="grow">
        <strong>✨ {t("account.premium")}</strong>
        {view.kind === "active" && <span className="muted small block">{t("account.premium.active")}</span>}
        {detail && <span className="muted small block">{detail}</span>}
      </div>
      {link && <a className="btn ghost small" href={link.href} target="_blank" rel="noopener noreferrer">{link.label}</a>}
    </div>
  );
}

function LanguageRow() {
  const { t } = useText();
  const { setLang } = useI18n();
  const [choice, setChoice] = useState<"fr" | "en" | null>(chosenLang());
  const options: { value: "fr" | "en" | null; label: string }[] = [
    { value: null, label: t("account.siteLanguageBrowser") },
    { value: "fr", label: "Français" },
    { value: "en", label: "English" },
  ];
  return (
    <fieldset className="account-row column plain-fieldset">
      <legend><strong>{t("account.siteLanguage")}</strong></legend>
      {options.map((o) => (
        <label key={o.label} className="check">
          <input type="radio" name="site-language" checked={choice === o.value} onChange={() => {
            setChoice(o.value);
            setLang(o.value);
          }} />
          {o.label}
        </label>
      ))}
    </fieldset>
  );
}

function DevicesRow() {
  const { t, lang } = useText();
  const { db } = useSession();
  const [devices, setDevices] = useState<DeviceSession[] | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [revokeFailed, setRevokeFailed] = useState(false);

  useEffect(() => {
    let alive = true;
    deviceSessions(db).then((list) => alive && setDevices(list), () => {
      if (!alive) return;
      setDevices([]);
      setLoadFailed(true);
    });
    return () => {
      alive = false;
    };
  }, [db]);

  const disconnect = async (id: string) => {
    setBusy(id);
    setRevokeFailed(false);
    const ok = await revokeDevice(db, id);
    setBusy(null);
    if (ok) setDevices((list) => (list ?? []).filter((d) => d.id !== id));
    else setRevokeFailed(true);
  };

  const seen = (iso: string | null) => {
    if (!iso) return null;
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) return null;
    return t("account.devicesLastSeen", {
      date: date.toLocaleString(lang === "fr" ? "fr-FR" : "en-GB", { dateStyle: "medium", timeStyle: "short" }),
    });
  };

  return (
    <div className="account-row column">
      <strong>{t("account.devices")}</strong>
      {devices === null && <p className="muted small">…</p>}
      {loadFailed && <p className="error small" role="alert">{t("account.devicesLoadFailed")}</p>}
      {devices && !loadFailed && devices.length === 0 && (
        <p className="muted small">{t("account.devicesNone")} · {t("account.devicesNoneDetail")}</p>
      )}
      {devices && devices.length > 0 && (
        <ul className="plain-list devices">
          {devices.map((d) => (
            <li key={d.id} className="account-row">
              <div className="grow">
                <span>⌚ {d.device_name}</span>
                {seen(d.last_seen_at) && <span className="muted small block">{seen(d.last_seen_at)}</span>}
              </div>
              <button className="btn ghost small danger" type="button" disabled={busy !== null} onClick={() => void disconnect(d.id)}>
                {t("account.devicesDisconnect")}
              </button>
            </li>
          ))}
        </ul>
      )}
      {revokeFailed && <p className="error small" role="alert">{t("account.devicesRevokeFailed")}</p>}
    </div>
  );
}

// --- Préférences, données, suppression ---------------------------------------------------------

function PreferencesCard() {
  const { t } = useText();
  const { db, user } = useSession();
  const { prefs, setPrefs } = useShared();
  const [draft, setDraft] = useState<Preferences>(prefs);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [failed, setFailed] = useState(false);

  // Les préférences arrivent après l'ouverture de la page (ou changent ailleurs : régimes, frigo).
  useEffect(() => setDraft(prefs), [prefs]);

  const save = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setSaved(false);
    setFailed(false);
    try {
      // Seuls les champs de ce formulaire : les régimes et le frigo se règlent ailleurs.
      const next = await savePreferences(db, user.id, {
        ...prefs, unit_system: draft.unit_system, language: draft.language, default_servings: draft.default_servings,
      });
      setPrefs(next);
      setSaved(true);
    } catch {
      setFailed(true);
    }
    setSaving(false);
  };

  return (
    <section className="card">
      <h2>{t("account.prefs")}</h2>
      <form className="form" onSubmit={save}>
        <label>
          {t("account.units")}
          <select value={draft.unit_system} onChange={(e) => setDraft({ ...draft, unit_system: e.target.value as Preferences["unit_system"] })}>
            <option value="METRIC">{t("account.metric")}</option>
            <option value="IMPERIAL">{t("account.imperial")}</option>
          </select>
        </label>
        <label>
          {t("account.language")}
          <select value={draft.language} onChange={(e) => setDraft({ ...draft, language: e.target.value as Preferences["language"] })}>
            <option value="fr">Français</option>
            <option value="en">English</option>
          </select>
        </label>
        <label>
          {t("account.defaultServings")}
          <input type="number" min={1} max={100} value={draft.default_servings}
            onChange={(e) => setDraft({ ...draft, default_servings: Math.min(100, Math.max(1, Number(e.target.value) || 1)) })} />
        </label>
        {saved && <p className="muted" role="status">{t("account.saved")}</p>}
        {failed && <p className="error" role="alert">{t("common.saveFailed")}</p>}
        <button className="btn primary" type="submit" disabled={saving}>{t(saving ? "common.saving" : "common.save")}</button>
      </form>
    </section>
  );
}

function ExportRow() {
  const { t } = useText();
  const { db, user } = useSession();
  const [exporting, setExporting] = useState(false);
  const [failed, setFailed] = useState(false);

  const download = async () => {
    setExporting(true);
    setFailed(false);
    try {
      const data = await exportAll(db, user.id);
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `faitout-export-${new Date().toISOString().slice(0, 10)}.json`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      setFailed(true);
    }
    setExporting(false);
  };

  return (
    <div className="account-row column">
      <strong>{t("account.export")}</strong>
      <p className="muted small">{t("account.exportLead")}</p>
      <div className="btn-row">
        <button className="btn ghost small" type="button" disabled={exporting} onClick={download}>
          {t(exporting ? "account.exportBusy" : "account.export")}
        </button>
      </div>
      {failed && <p className="error small" role="alert">{t("common.error")}</p>}
    </div>
  );
}

function DeleteCard({ onDeleted }: { onDeleted: () => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [deleteFailed, setDeleteFailed] = useState(false);

  const remove = async () => {
    setDeleting(true);
    setDeleteFailed(false);
    try {
      await deleteAccount(db);
      onDeleted();
      // La page de connexion le dira : la session fermée remplace cet écran.
      sessionStorage.setItem(ACCOUNT_DELETED, "1");
      await db.auth.signOut({ scope: "local" });
    } catch {
      setDeleteFailed(true);
      setDeleting(false);
    }
  };

  return (
    <section className="card danger-zone">
      <h2>{t("account.delete")}</h2>
      <p className="muted">{t("account.deleteLead")}</p>
      <label className="check">
        <input type="checkbox" checked={confirmDelete} onChange={(e) => setConfirmDelete(e.target.checked)} />
        {t("account.deleteCheck")}
      </label>
      {deleteFailed && <p className="error" role="alert">{t("account.deleteFailed")}</p>}
      <button className="btn danger-fill" type="button" disabled={!confirmDelete || deleting} onClick={remove}>
        {t(deleting ? "account.deleteBusy" : "account.delete")}
      </button>
    </section>
  );
}
