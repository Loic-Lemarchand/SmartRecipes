// Compte : préférences, export des données, déconnexion, suppression du compte (delete-account).
import { useEffect, useState, type FormEvent } from "react";
import { deleteAccount, exportAll, savePreferences, type Preferences } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { useShared } from "./ui.tsx";

export const ACCOUNT_DELETED = "mijote.accountDeleted";

export function Account() {
  const { t } = useText();
  const { db, user } = useSession();
  const { prefs, setPrefs } = useShared();
  const [draft, setDraft] = useState<Preferences>(prefs);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [deleteFailed, setDeleteFailed] = useState(false);
  const [deleted, setDeleted] = useState(false);

  // Les préférences arrivent après l'ouverture de la page.
  useEffect(() => setDraft(prefs), [prefs]);

  const save = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setSaved(false);
    try {
      const next = await savePreferences(db, user.id, draft);
      setPrefs(next);
      setDraft(next);
      setSaved(true);
    } catch {
      window.alert(t("common.saveFailed"));
    }
    setSaving(false);
  };

  const download = async () => {
    setExporting(true);
    try {
      const data = await exportAll(db, user.id);
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `mijote-export-${new Date().toISOString().slice(0, 10)}.json`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      window.alert(t("common.error"));
    }
    setExporting(false);
  };

  const remove = async () => {
    setDeleting(true);
    setDeleteFailed(false);
    try {
      await deleteAccount(db);
      setDeleted(true);
      // La page de connexion le dira : la session fermée remplace cet écran.
      sessionStorage.setItem(ACCOUNT_DELETED, "1");
      await db.auth.signOut({ scope: "local" });
    } catch {
      setDeleteFailed(true);
      setDeleting(false);
    }
  };

  if (deleted) return <p className="notice">{t("account.deleted")}</p>;

  return (
    <div className="stack">
      <div>
        <h1>{t("account.title")}</h1>
        <p className="muted">{t("account.signedAs", { email: user.email ?? "" })}</p>
        <button className="btn ghost small" type="button" onClick={() => db.auth.signOut({ scope: "local" })}>{t("signin.signOut")}</button>
      </div>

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
          <button className="btn primary" type="submit" disabled={saving}>{t(saving ? "common.saving" : "common.save")}</button>
        </form>
      </section>

      <section className="card">
        <h2>{t("account.password")}</h2>
        <p className="muted">{t("account.passwordLead")}</p>
      </section>

      <section className="card">
        <h2>{t("account.export")}</h2>
        <p className="muted">{t("account.exportLead")}</p>
        <button className="btn ghost" type="button" disabled={exporting} onClick={download}>
          {t(exporting ? "account.exportBusy" : "account.export")}
        </button>
      </section>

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
    </div>
  );
}
