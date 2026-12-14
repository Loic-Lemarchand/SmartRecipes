import { useEffect, useMemo } from "react";
import { confirmationLinkState } from "@shared/password.ts";
import { useI18n } from "../i18n.tsx";

/**
 * Adresse confirmée (`/app/confirmed`), ouverte depuis l'e-mail de validation d'un nouveau compte
 * (confirmation obligatoire). Supabase a déjà validé l'adresse avant de rediriger ici : la page
 * n'ouvre aucune session, elle retire le jeton de l'adresse et renvoie vers l'application.
 */
export function Confirmed() {
  const { t } = useI18n();
  const state = useMemo(() => confirmationLinkState(window.location.hash, window.location.search), []);

  useEffect(() => {
    // Le jeton ne doit pas rester dans l'historique ni être copié avec l'adresse.
    if (window.location.hash || window.location.search) {
      window.history.replaceState(null, "", window.location.pathname);
    }
  }, []);

  return (
    <section className="wrap narrow page">
      <h1>{t(state === "confirmed" ? "confirmed.title" : "confirmed.problemTitle")}</h1>
      <p className={state === "confirmed" ? "lead" : "notice"}>{t(`confirmed.${state}` as const)}</p>
    </section>
  );
}
