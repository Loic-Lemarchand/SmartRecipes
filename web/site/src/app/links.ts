// Adresses du site (mêmes que SiteLinks de l'application).
export const SiteLinks = {
  passwordReset: () => `${window.location.origin}/app/reset`,
  legal: (lang: "fr" | "en", page: "terms" | "privacy") => `/${lang}/${page}.html`,
};

/** Version des conditions acceptée à la connexion (TERMS_VERSION de l'application). */
export const TERMS_VERSION = 1;
