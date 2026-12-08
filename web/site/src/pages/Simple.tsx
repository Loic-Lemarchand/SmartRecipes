import { Link } from "react-router-dom";
import { useI18n } from "../i18n.tsx";

/** Espace connecté : arrive avec les lots W4 et W5 (site-web.md §6). */
export function AppSoon() {
  const { t } = useI18n();
  return (
    <section className="wrap narrow page">
      <h1>{t("app.soon.title")}</h1>
      <p className="lead">{t("app.soon.text")}</p>
      <Link className="btn ghost" to="/">{t("app.back")}</Link>
    </section>
  );
}

export function NotFound() {
  const { t } = useI18n();
  return (
    <section className="wrap narrow page">
      <h1>{t("notFound.title")}</h1>
      <p className="lead">{t("notFound.text")}</p>
      <Link className="btn ghost" to="/">{t("app.back")}</Link>
    </section>
  );
}
