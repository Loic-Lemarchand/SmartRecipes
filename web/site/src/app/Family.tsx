// Famille et groupes : membres, code et lien d'invitation, quitter.
import { useState } from "react";
import { displayInvitationCode } from "@shared/invitation.ts";
import { siteUrl } from "@shared/supabase.ts";
import { inviteCode, leaveHousehold, listHouseholds, type Household } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, useLoad } from "./ui.tsx";

export function Family() {
  const { t } = useText();
  const { db, user } = useSession();
  const [load, retry] = useLoad(() => listHouseholds(db, user.id), [db, user.id]);
  return (
    <>
      <h1>{t("family.title")}</h1>
      <Loaded load={load} retry={retry}>
        {(all) => all.length === 0 ? <p className="notice">{t("family.empty")}</p> : (
          <div className="stack">
            {[...all].sort((a, b) => (a.kind === b.kind ? 0 : a.kind === "FAMILY" ? -1 : 1)).map((h) => (
              <Circle key={h.id} household={h} onLeft={retry} />
            ))}
          </div>
        )}
      </Loaded>
    </>
  );
}

function Circle({ household, onLeft }: { household: Household; onLeft: () => void }) {
  const { t } = useText();
  const { db } = useSession();
  const [code, setCode] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<"tooMany" | "other" | null>(null);
  const [copied, setCopied] = useState(false);
  const link = code ? `${siteUrl}/join/${code}` : null;

  const invite = async () => {
    setBusy(true);
    setError(null);
    setCopied(false);
    try {
      setCode(await inviteCode(db, household.id));
    } catch (failure) {
      setError(String((failure as { message?: string })?.message ?? "").includes("too_many_invitations") ? "tooMany" : "other");
    }
    setBusy(false);
  };

  const leave = async () => {
    const question = household.kind === "FAMILY" ? "family.leaveFamily" : "family.leaveGroup";
    if (!window.confirm(t(question, { name: household.name }))) return;
    try {
      await leaveHousehold(db, household.id);
      onLeft();
    } catch {
      setError("other");
    }
  };

  const copy = async () => {
    if (!link) return;
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };

  return (
    <section className="card">
      <p className="kicker">{t(`family.kind.${household.kind}`)}</p>
      <h2>{household.name}</h2>
      <h3>{t("family.members")}</h3>
      <ul className="plain-list">
        {household.members.map((m) => (
          <li key={m.userId}>
            {m.pseudo ?? <span className="muted">{t("family.noPseudo")}</span>}
            {m.isMe && <span className="tag">{t("family.me")}</span>}
            {m.isOwner && <span className="tag">{t("family.owner")}</span>}
          </li>
        ))}
      </ul>
      {code && link && (
        <div className="code-box">
          <div>
            <div className="label">{t("family.code")}</div>
            <div className="code">{displayInvitationCode(code)}</div>
          </div>
          <div>
            <div className="label">{t("family.link")}</div>
            <a href={link}>{link}</a>
          </div>
          <button className="btn ghost small" type="button" onClick={copy}>{t("family.copy")}</button>
        </div>
      )}
      {code && <p className="muted small">{copied ? t("family.copied") : t("family.codeNote")}</p>}
      {error && <p className="error" role="alert">{t(error === "tooMany" ? "family.err.tooMany" : "family.err.other")}</p>}
      <div className="btn-row">
        <button className="btn primary small" type="button" disabled={busy} onClick={invite}>{t("family.invite")}</button>
        <button className="btn ghost small danger" type="button" onClick={leave}>{t("family.leave")}</button>
      </div>
    </section>
  );
}
