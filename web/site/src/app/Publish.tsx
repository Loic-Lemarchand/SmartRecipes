// « Publier » depuis la fiche (W15), comme RecipeCommunityViewModel : pseudo public et règles de la
// communauté d'abord si besoin, puis `community-publish` (relecture par l'IA), message selon le
// statut obtenu. La limite de publication est affichée avant le bouton.
import { useState, type FormEvent } from "react";
import { PSEUDO_MAX, pseudoLengthOk } from "@shared/account.ts";
import { errorFromDatabase } from "@shared/community.ts";
import { myPseudo } from "./accountData.ts";
import { CommunityFailure, publish } from "./communityData.ts";
import type { PublishQuota } from "./detail.ts";
import { readRulesAccepted, writeRulesAccepted } from "./local.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Modal } from "./ui.tsx";

const DAY_HOURS = 24;
const WEEK_HOURS = 168;
const RULES_VERSION = 1;

export function QuotaLine({ quota }: { quota: PublishQuota | null }) {
  const { t, tn, lang } = useText();
  if (!quota) return null;
  let text: string;
  if (quota.unlimited) text = t("cm.quotaUnlimited");
  else if (!quota.allowed) {
    text = quota.next_at
      ? t("cm.quotaReachedUntil", {
        date: new Date(quota.next_at).toLocaleString(lang === "fr" ? "fr-FR" : "en-GB", { dateStyle: "medium", timeStyle: "short" }),
      })
      : t("cm.quotaReached");
  } else {
    if (quota.max_count === null) return null;
    const left = Math.max(0, quota.max_count - quota.used);
    text = quota.window_hours === DAY_HOURS ? tn("cm.quotaDay", left)
      : quota.window_hours === WEEK_HOURS ? tn("cm.quotaWeek", left)
      : quota.window_hours === null ? tn("cm.quotaLeft", left)
      : tn("cm.quotaHours", left, { h: quota.window_hours });
  }
  return <p className={quota.allowed ? "muted small" : "error small"}>{text}</p>;
}

export function PublishButton({ recipeId, updatedAt, quota, label, onPublished, onMessage }: {
  recipeId: string;
  updatedAt: string;
  quota: PublishQuota | null;
  label: "cm.publish" | "cm.publishResend" | "cm.publishUpdate";
  onPublished: () => void;
  onMessage: (text: string) => void;
}) {
  const { t } = useText();
  const { db, user } = useSession();
  const [busy, setBusy] = useState(false);
  const [asking, setAsking] = useState<string | null>(null);

  const send = async () => {
    setBusy(true);
    try {
      const result = await publish(db, recipeId, updatedAt, null);
      onMessage(t(result.status === "VERIFIED" ? "cm.publishedVerified" : result.status === "UNVERIFIED" ? "cm.publishedPending"
        : result.status === "AI_REJECTED" ? "cm.publishedAiRejected" : "cm.publishedSent"));
      onPublished();
    } catch (e) {
      const error = e instanceof CommunityFailure ? e.error : "NETWORK";
      if (error === "PSEUDO_REQUIRED") setAsking("");
      else onMessage(t(`cm.err.${error}`));
      if (error === "LIMIT") onPublished();
    }
    setBusy(false);
  };

  const start = async () => {
    if (busy) return;
    setBusy(true);
    const pseudo = await myPseudo(db, user.id).catch(() => "");
    setBusy(false);
    if (!pseudo || !readRulesAccepted()) {
      setAsking(pseudo);
      return;
    }
    await send();
  };

  return (
    <>
      <button className="btn primary small" type="button" disabled={busy || quota?.allowed === false} onClick={() => void start()}>
        {busy ? t("cm.publishing") : t(label)}
      </button>
      {asking !== null && (
        <PseudoRulesDialog initial={asking} onClose={() => setAsking(null)} onDone={() => {
          setAsking(null);
          void send();
        }} />
      )}
    </>
  );
}

/** Pseudo public et règles de la communauté, demandés au premier « Publier » (PseudoDialog, askRules). */
function PseudoRulesDialog({ initial, onClose, onDone }: { initial: string; onClose: () => void; onDone: () => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [pseudo, setPseudo] = useState(initial);
  const [accepted, setAccepted] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      if (pseudo.trim() !== initial) {
        const { error: failure } = await db.rpc("community_set_pseudo", { p_pseudo: pseudo.trim() });
        if (failure) {
          setError(t(`cm.err.${errorFromDatabase(`${failure.message} ${failure.details ?? ""}`)}`));
          setSaving(false);
          return;
        }
      }
      writeRulesAccepted();
      void db.rpc("accept_legal", { p_document: "community_rules", p_version: RULES_VERSION });
      onDone();
    } catch {
      setError(t("cm.err.NETWORK"));
      setSaving(false);
    }
  };

  return (
    <Modal title={t("cm.publishTitle")} onClose={() => !saving && onClose()}>
      <form className="form" onSubmit={submit}>
        <label>
          {t("account.pseudo")}
          <input value={pseudo} maxLength={PSEUDO_MAX} autoComplete="nickname" onChange={(e) => setPseudo(e.target.value)} />
        </label>
        <p className={error ? "error small" : "muted small"} role={error ? "alert" : undefined}>{error ?? t("account.pseudoHint")}</p>
        <p className="muted small pre-line">{t("cm.publishRules")}</p>
        <label className="check">
          <input type="checkbox" checked={accepted} onChange={(e) => setAccepted(e.target.checked)} />
          {t("cm.acceptRules")}
        </label>
        <div className="btn-row">
          <button className="btn primary small" type="submit" disabled={saving || !accepted || !pseudoLengthOk(pseudo)}>{t("cm.publish")}</button>
          <button className="btn ghost small" type="button" disabled={saving} onClick={onClose}>{t("common.cancel")}</button>
        </div>
      </form>
    </Modal>
  );
}
