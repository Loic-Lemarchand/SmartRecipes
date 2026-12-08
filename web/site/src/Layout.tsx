import type { ReactNode } from "react";
import { Link } from "react-router-dom";
import logo from "@shared/assets/logo-tile.svg";
import { useI18n } from "./i18n.tsx";

/** En-tête et pied de page communs au site public. */
export function Layout({ children }: { children: ReactNode }) {
  const { t, lang, setLang } = useI18n();
  const legal = (page: string) => `/${lang}/${page}.html`;
  return (
    <>
      <header className="top">
        <div className="wrap">
          <Link className="brand" to="/">
            <img src={logo} alt="" />
            <span>Mijote</span>
          </Link>
          <nav>
            <a className="hide-sm" href="/#features">{t("nav.features")}</a>
            <Link to="/app">{t("nav.signIn")}</Link>
            <button className="linklike" type="button" onClick={() => setLang(lang === "fr" ? "en" : "fr")}>
              {t("nav.lang")}
            </button>
          </nav>
        </div>
      </header>
      <main>{children}</main>
      <footer className="bottom">
        <div className="wrap">
          <span>© Mijote</span>
          <span className="sep" />
          <a href={legal("privacy")}>{t("footer.privacy")}</a>
          <a href={legal("terms")}>{t("footer.terms")}</a>
          <a href={legal("community-rules")}>{t("footer.community")}</a>
          <a href={legal("legal-notice")}>{t("footer.legal")}</a>
          <a href={legal("delete-account")}>{t("footer.delete")}</a>
        </div>
      </footer>
    </>
  );
}
