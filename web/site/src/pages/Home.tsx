import { Link } from "react-router-dom";
import mark from "@shared/assets/logo-mark.svg";
import { useI18n, type Key } from "../i18n.tsx";

const FEATURES: { n: 1 | 2 | 3 | 4 | 5 | 6; color: string }[] = [
  { n: 1, color: "var(--primary)" },
  { n: 2, color: "var(--tomato)" },
  { n: 3, color: "var(--amber)" },
  { n: 4, color: "var(--primary)" },
  { n: 5, color: "var(--amber)" },
  { n: 6, color: "var(--tomato)" },
];

export function Home() {
  const { t } = useI18n();
  return (
    <>
      <section className="wrap hero">
        <div>
          <span className="kicker">{t("home.kicker")}</span>
          <h1>{t("home.title")}</h1>
          <p className="lead">{t("home.lead")}</p>
          <div className="btn-row">
            <span className="btn primary" aria-disabled="true">{t("home.play")}</span>
            <Link className="btn ghost" to="/app">{t("home.web")}</Link>
          </div>
        </div>
        <div className="plate" aria-hidden="true">
          <img src={mark} alt="" />
        </div>
      </section>
      <section id="features" className="wrap features">
        {FEATURES.map(({ n, color }) => (
          <article className="card" key={n}>
            <div className="dot" style={{ background: color }} />
            <h3>{t(`home.f${n}.title` as Key)}</h3>
            <p>{t(`home.f${n}.text` as Key)}</p>
          </article>
        ))}
      </section>
    </>
  );
}
