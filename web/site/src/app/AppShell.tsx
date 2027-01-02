// Espace connecté (`/app/*`) : connexion, puis onglets Recettes, Collections, Courses, Planning,
// Famille, Compte (site-web.md §3).
import { useState, type FormEvent } from "react";
import { Navigate, NavLink, Route, Routes } from "react-router-dom";
import { AuthApiError } from "@supabase/supabase-js";
import { siteClient, SessionProvider, useSessionState } from "./session.tsx";
import { useText } from "./text.ts";
import { SharedProvider, Loading } from "./ui.tsx";
import { CuissonsProvider } from "./cuissons.tsx";
import { KitchenProvider } from "./kitchen.tsx";
import { RecipeEdit } from "./RecipeEdit.tsx";
import { RecipeImport } from "./Import.tsx";
import { RecipeList } from "./Library.tsx";
import { RecipeView } from "./Recipes.tsx";
import { SharedRecipe } from "./SharedRecipe.tsx";
import { Fridge } from "./Fridge.tsx";
import { Cookbook } from "./Cookbook.tsx";
import { CollectionList, CollectionView } from "./Collections.tsx";
import { Shopping } from "./Shopping.tsx";
import { Planning } from "./Planning.tsx";
import { Family } from "./Family.tsx";
import { Community } from "./Community.tsx";
import { PublicRecipe } from "./PublicRecipe.tsx";
import { Review } from "./Review.tsx";
import { Account, ACCOUNT_DELETED } from "./Account.tsx";
import { SiteLinks } from "./links.ts";

export function AppShell() {
  return (
    <SessionProvider>
      <Gate />
    </SessionProvider>
  );
}

function Gate() {
  const state = useSessionState();
  const { t } = useText();
  if (state.kind === "missing") {
    return <section className="wrap narrow page"><p className="notice">{t("common.missing")}</p></section>;
  }
  if (state.kind === "loading") return <section className="wrap page"><Loading /></section>;
  if (state.kind === "signedOut") return <SignIn guestRefused={state.guestRefused} />;
  return (
    <SharedProvider>
      <AppTabs />
      <KitchenProvider>
        <CuissonsProvider>
        <section className="wrap app-page">
          <Routes>
            <Route index element={<Navigate to="recipes" replace />} />
            <Route path="recipes" element={<RecipeList />} />
            <Route path="recipes/new" element={<RecipeEdit />} />
            <Route path="recipes/import" element={<RecipeImport />} />
            <Route path="recipes/:id" element={<RecipeView />} />
            <Route path="recipes/:id/edit" element={<RecipeEdit />} />
            <Route path="collections" element={<CollectionList />} />
            <Route path="collections/:id" element={<CollectionView />} />
            <Route path="collections/:id/book" element={<Cookbook />} />
            <Route path="list" element={<Shopping />} />
            <Route path="fridge" element={<Fridge />} />
            <Route path="plan" element={<Planning />} />
            <Route path="community" element={<Community />} />
            <Route path="community/review" element={<Review />} />
            <Route path="community/:id" element={<PublicRecipe />} />
            <Route path="family" element={<Family />} />
            <Route path="shared/:id" element={<SharedRecipe />} />
            <Route path="account" element={<Account />} />
            {/* Chemin absolu : « recipes » relatif ajouterait un segment à chaque redirection (boucle). */}
            <Route path="*" element={<Navigate to="/app/recipes" replace />} />
          </Routes>
        </section>
        </CuissonsProvider>
      </KitchenProvider>
    </SharedProvider>
  );
}

function AppTabs() {
  const { t } = useText();
  const tabs = [
    ["recipes", t("nav.recipes")], ["collections", t("nav.collections")], ["list", t("nav.list")],
    ["fridge", t("nav.fridge")], ["plan", t("nav.plan")], ["community", t("nav.community")], ["family", t("nav.family")], ["account", t("nav.account")],
  ] as const;
  return (
    <nav className="tabs" aria-label="Faitout">
      <div className="wrap">
        {tabs.map(([path, label]) => (
          <NavLink key={path} to={`/app/${path}`} className={({ isActive }) => (isActive ? "active" : undefined)}>
            {label}
          </NavLink>
        ))}
      </div>
    </nav>
  );
}

type SignInError = "invalid" | "notConfirmed" | "googleOnly" | "failed" | "forgotEmail";

function SignIn({ guestRefused }: { guestRefused: boolean }) {
  const { t, lang } = useText();
  const db = siteClient()!;
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<SignInError | null>(null);
  const [resetSent, setResetSent] = useState(false);
  const [accountDeleted] = useState(() => {
    const flag = sessionStorage.getItem(ACCOUNT_DELETED) === "1";
    sessionStorage.removeItem(ACCOUNT_DELETED);
    return flag;
  });

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setResetSent(false);
    const address = email.trim();
    const { error: failure } = await db.auth.signInWithPassword({ email: address, password });
    if (failure) {
      const code = failure instanceof AuthApiError ? failure.code : undefined;
      if (code === "email_not_confirmed") setError("notConfirmed");
      else if (code === "invalid_credentials") {
        // Même indice que l'application : compte créé avec Google, sans mot de passe.
        const { data } = await db.rpc("sign_in_hint", { p_email: address });
        setError(data === "google" ? "googleOnly" : "invalid");
      } else setError("failed");
    }
    setBusy(false);
  };

  const google = async () => {
    setError(null);
    const { error: failure } = await db.auth.signInWithOAuth({
      provider: "google",
      // Revient sur la page demandée (ex. `/app/family?code=…` depuis une invitation).
      options: { redirectTo: `${window.location.origin}${window.location.pathname}${window.location.search}` },
    });
    if (failure) setError("failed");
  };

  const forgot = async () => {
    const address = email.trim();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)) {
      setError("forgotEmail");
      return;
    }
    setError(null);
    // Même lien que l'application : la page /app/reset choisit le nouveau mot de passe.
    await db.auth.resetPasswordForEmail(address, { redirectTo: SiteLinks.passwordReset() });
    setResetSent(true);
  };

  return (
    <section className="wrap narrow page">
      <h1>{t("signin.title")}</h1>
      <p className="lead">{t("signin.lead")}</p>
      {accountDeleted && <p className="notice" role="status">{t("account.deleted")}</p>}
      {guestRefused && <p className="notice">{t("signin.guest")}</p>}
      <div className="signin">
        <button className="btn ghost google" type="button" onClick={google}>
          <svg aria-hidden="true" viewBox="0 0 48 48" width="20" height="20">
            <path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z" />
            <path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z" />
            <path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z" />
            <path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z" />
          </svg>
          {t("signin.google")}
        </button>
        <p className="or"><span>{t("signin.or")}</span></p>
        <form className="form" onSubmit={submit}>
          <label>
            {t("signin.email")}
            <input type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
          </label>
          <label>
            {t("signin.password")}
            <input
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </label>
          {error && <p className="error" role="alert">{t(`signin.${error}`)}</p>}
          {resetSent && <p className="notice" role="status">{t("signin.forgotSent")}</p>}
          <div className="btn-row">
            <button className="btn primary" type="submit" disabled={busy}>
              {t(busy ? "signin.busy" : "signin.submit")}
            </button>
            <button className="linklike" type="button" onClick={forgot}>{t("signin.forgot")}</button>
          </div>
        </form>
        <p className="muted small">
          {t("signin.terms")} <a href={SiteLinks.legal(lang, "terms")}>{t("signin.termsLink")}</a> ·{" "}
          <a href={SiteLinks.legal(lang, "privacy")}>{t("signin.privacyLink")}</a>
        </p>
        <p className="muted">{t("signin.noAccount")}</p>
      </div>
    </section>
  );
}
