import { useState } from "react";
import { useParams } from "react-router-dom";
import { appInvitationLink, displayInvitationCode, normalizeInvitationCode } from "@shared/invitation.ts";
import { useI18n } from "../i18n.tsx";

/**
 * Invitation famille ou groupe (`/join/<code>`). Quand les App Links seront actifs (lot W2), le lien
 * https ouvre directement l'application ; cette page ne s'affiche alors qu'à ceux qui ne l'ont pas.
 */
export function Join() {
  const { t } = useI18n();
  const params = useParams();
  const code = normalizeInvitationCode(params.code ?? "");
  const [copied, setCopied] = useState(false);

  if (!code) {
    return (
      <section className="wrap narrow page">
        <h1>{t("join.title")}</h1>
        <p className="notice">{t("join.invalid")}</p>
      </section>
    );
  }

  const copy = async () => {
    await navigator.clipboard.writeText(displayInvitationCode(code));
    setCopied(true);
  };

  return (
    <section className="wrap narrow page">
      <h1>{t("join.title")}</h1>
      <p className="lead">{t("join.lead")}</p>
      <a className="btn primary" href={appInvitationLink(code)}>{t("join.open")}</a>
      <div className="code-box">
        <div>
          <div className="label">{t("join.code")}</div>
          <div className="code">{displayInvitationCode(code)}</div>
        </div>
        <button className="btn ghost" type="button" onClick={copy}>
          {copied ? t("join.copied") : t("join.copy")}
        </button>
      </div>
      <p>
        <a className="linklike" href={`/app/family?code=${encodeURIComponent(code)}`}>{t("join.web")}</a>
      </p>
      <h2>{t("join.noApp")}</h2>
      <ol className="steps">
        <li>{t("join.step1")}</li>
        <li>{t("join.step2")}</li>
        <li>{t("join.step3")}</li>
      </ol>
    </section>
  );
}
