// Textes du site, en français et en anglais (comme l'application). La langue suit le navigateur ;
// le choix fait sur le site est gardé.
import { createContext, useContext, useMemo, useState, type ReactNode } from "react";

export type Lang = "fr" | "en";

const fr = {
  "nav.features": "Fonctionnalités",
  "nav.signIn": "Se connecter",
  "nav.mySpace": "Mon espace",
  "nav.lang": "English",
  "home.kicker": "Carnet de recettes",
  "home.title": "Toutes vos recettes au même endroit. Et la semaine est prête.",
  "home.lead":
    "Faitout range les recettes que vous trouvez partout (sites, Instagram, photos de livres), prépare la liste de courses et le planning, et se partage en famille.",
  "home.play": "Bientôt sur Google Play",
  "home.web": "Ouvrir l'espace web",
  "home.f1.title": "Importer de partout",
  "home.f1.text": "Un lien, une vidéo, une photo de livre ou un texte copié : la recette arrive rangée, avec ses ingrédients et ses étapes.",
  "home.f2.title": "En cuisine",
  "home.f2.text": "Étapes en grand, minuteurs, portions ajustées, et la montre au poignet quand on a les mains prises.",
  "home.f3.title": "Courses et planning",
  "home.f3.text": "Les ingrédients de la semaine regroupés par rayon, avec une estimation du prix. Ce qui est déjà au frigo est mis de côté.",
  "home.f4.title": "En famille",
  "home.f4.text": "Une liste de courses et un planning communs, et des groupes pour s'échanger des recettes entre amis.",
  "home.f5.title": "Depuis l'ordinateur",
  "home.f5.text": "Retrouvez vos recettes, votre liste et votre planning dans le navigateur, avec le même compte.",
  "home.f6.title": "À vous",
  "home.f6.text": "Vos recettes restent privées. Vous décidez de ce que vous partagez, et vous pouvez tout exporter ou tout supprimer.",
  "footer.privacy": "Confidentialité",
  "footer.terms": "Conditions",
  "footer.legal": "Mentions légales",
  "footer.community": "Règles de la Communauté",
  "footer.delete": "Supprimer son compte",
  "join.title": "Vous êtes invité à rejoindre une famille ou un groupe",
  "join.lead": "Ouvrez l'invitation dans Faitout sur votre téléphone Android.",
  "join.open": "Ouvrir dans Faitout",
  "join.code": "Code d'invitation",
  "join.copy": "Copier le code",
  "join.copied": "Code copié",
  "join.web": "Ou rejoindre depuis le site, avec votre compte Faitout",
  "join.noApp": "Vous n'avez pas encore Faitout ?",
  "join.step1": "Installez Faitout sur votre téléphone Android.",
  "join.step2": "Ouvrez Compte, puis Famille et groupes, puis « Rejoindre avec un code ».",
  "join.step3": "Saisissez le code ci-dessus.",
  "join.invalid": "Ce lien d'invitation n'est pas valide. Demandez-en un nouveau à la personne qui vous a invité.",
  "app.back": "Retour à l'accueil",
  "reset.title": "Nouveau mot de passe",
  "reset.checking": "Vérification du lien…",
  "reset.lead": "Choisissez le nouveau mot de passe de votre compte Faitout (8 caractères au moins).",
  "reset.password": "Nouveau mot de passe",
  "reset.confirm": "Confirmez le mot de passe",
  "reset.save": "Enregistrer",
  "reset.saving": "Enregistrement…",
  "reset.done": "C'est fait. Retournez dans l'application Faitout et connectez-vous avec votre nouveau mot de passe.",
  "reset.expired": "Ce lien a expiré ou a déjà servi. Dans l'application, touchez de nouveau « Mot de passe oublié ? » pour en recevoir un autre.",
  "reset.invalid": "Ce lien n'est pas valide. Dans l'application, touchez « Mot de passe oublié ? » pour en recevoir un nouveau.",
  "reset.failed": "Le mot de passe n'a pas pu être changé. Réessayez, ou demandez un nouveau lien depuis l'application.",
  "reset.problem.short": "Le mot de passe doit faire au moins 8 caractères.",
  "reset.problem.long": "Le mot de passe doit faire 72 caractères au plus.",
  "reset.problem.mismatch": "Les deux mots de passe ne sont pas identiques.",
  "confirmed.title": "Adresse confirmée",
  "confirmed.problemTitle": "Confirmation de l'adresse",
  "confirmed.confirmed": "Votre compte Faitout est prêt. Retournez dans l'application et touchez « Se connecter ».",
  "confirmed.expired": "Ce lien a expiré ou a déjà servi. Si vous ne pouvez pas vous connecter, touchez de nouveau « Créer un compte » dans l'application pour recevoir un nouveau lien.",
  "confirmed.invalid": "Ce lien n'est pas valide. Ouvrez le lien de l'e-mail de confirmation reçu après la création de votre compte.",
  "notFound.title": "Page introuvable",
  "notFound.text": "Cette adresse ne mène à rien. Le lien est peut-être incomplet ou a été retiré.",
};

const en: typeof fr = {
  "nav.features": "Features",
  "nav.signIn": "Sign in",
  "nav.mySpace": "My space",
  "nav.lang": "Français",
  "home.kicker": "Recipe book",
  "home.title": "All your recipes in one place. And the week is ready.",
  "home.lead":
    "Faitout keeps the recipes you find everywhere (websites, Instagram, photos of cookbooks), builds the shopping list and the meal plan, and is shared with your family.",
  "home.play": "Coming soon to Google Play",
  "home.web": "Open the web space",
  "home.f1.title": "Import from anywhere",
  "home.f1.text": "A link, a video, a photo of a book or some copied text: the recipe arrives tidy, with its ingredients and steps.",
  "home.f2.title": "In the kitchen",
  "home.f2.text": "Large steps, timers, adjusted servings, and the watch on your wrist when your hands are busy.",
  "home.f3.title": "Shopping and planning",
  "home.f3.text": "The week's ingredients grouped by aisle, with an estimated price. What's already in the fridge is set aside.",
  "home.f4.title": "With your family",
  "home.f4.text": "A shared shopping list and meal plan, and groups to swap recipes with friends.",
  "home.f5.title": "From your computer",
  "home.f5.text": "Find your recipes, your list and your meal plan in the browser, with the same account.",
  "home.f6.title": "Yours",
  "home.f6.text": "Your recipes stay private. You decide what you share, and you can export or delete everything.",
  "footer.privacy": "Privacy",
  "footer.terms": "Terms",
  "footer.legal": "Legal notice",
  "footer.community": "Community rules",
  "footer.delete": "Delete your account",
  "join.title": "You're invited to join a family or a group",
  "join.lead": "Open the invitation in Faitout on your Android phone.",
  "join.open": "Open in Faitout",
  "join.code": "Invitation code",
  "join.copy": "Copy the code",
  "join.copied": "Code copied",
  "join.web": "Or join from the website, with your Faitout account",
  "join.noApp": "Don't have Faitout yet?",
  "join.step1": "Install Faitout on your Android phone.",
  "join.step2": "Open Account, then Family and groups, then “Join with a code”.",
  "join.step3": "Enter the code above.",
  "join.invalid": "This invitation link isn't valid. Ask the person who invited you for a new one.",
  "app.back": "Back to the home page",
  "reset.title": "New password",
  "reset.checking": "Checking the link…",
  "reset.lead": "Choose a new password for your Faitout account (at least 8 characters).",
  "reset.password": "New password",
  "reset.confirm": "Confirm the password",
  "reset.save": "Save",
  "reset.saving": "Saving…",
  "reset.done": "Done. Go back to the Faitout app and sign in with your new password.",
  "reset.expired": "This link has expired or was already used. In the app, tap “Forgot password?” again to get a new one.",
  "reset.invalid": "This link isn't valid. In the app, tap “Forgot password?” to get a new one.",
  "reset.failed": "The password couldn't be changed. Try again, or ask for a new link from the app.",
  "reset.problem.short": "The password must be at least 8 characters long.",
  "reset.problem.long": "The password must be 72 characters at most.",
  "reset.problem.mismatch": "The two passwords don't match.",
  "confirmed.title": "Address confirmed",
  "confirmed.problemTitle": "Address confirmation",
  "confirmed.confirmed": "Your Faitout account is ready. Go back to the app and tap “Sign in”.",
  "confirmed.expired": "This link has expired or was already used. If you can't sign in, tap “Create an account” again in the app to get a new link.",
  "confirmed.invalid": "This link isn't valid. Open the link from the confirmation email you received after creating your account.",
  "notFound.title": "Page not found",
  "notFound.text": "This address leads nowhere. The link may be incomplete or may have been removed.",
};

export type Key = keyof typeof fr;
const dictionaries: Record<Lang, typeof fr> = { fr, en };
const STORAGE_KEY = "faitout.lang";

function browserLang(): Lang {
  return navigator.language.toLowerCase().startsWith("fr") ? "fr" : "en";
}

function initialLang(): Lang {
  const saved = localStorage.getItem(STORAGE_KEY);
  if (saved === "fr" || saved === "en") return saved;
  return browserLang();
}

/** Langue choisie sur ce navigateur, null : celle du navigateur (comme « Langue du téléphone »). */
export function chosenLang(): Lang | null {
  const saved = localStorage.getItem(STORAGE_KEY);
  return saved === "fr" || saved === "en" ? saved : null;
}

interface I18n {
  lang: Lang;
  t: (key: Key) => string;
  /** null : revenir à la langue du navigateur. */
  setLang: (lang: Lang | null) => void;
}

const I18nContext = createContext<I18n | null>(null);

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLangState] = useState<Lang>(initialLang);
  const value = useMemo<I18n>(() => {
    document.documentElement.lang = lang;
    return {
      lang,
      t: (key) => dictionaries[lang][key],
      setLang: (next) => {
        if (next) localStorage.setItem(STORAGE_KEY, next);
        else localStorage.removeItem(STORAGE_KEY);
        setLangState(next ?? browserLang());
      },
    };
  }, [lang]);
  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}

export function useI18n(): I18n {
  const ctx = useContext(I18nContext);
  if (!ctx) throw new Error("useI18n hors de I18nProvider");
  return ctx;
}
