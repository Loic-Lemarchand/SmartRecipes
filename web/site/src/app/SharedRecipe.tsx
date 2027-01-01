// Recette d'un autre membre (W16) : lisible parce qu'elle est prévue au planning de ma famille ou
// partagée dans un de mes groupes. Lecture seule, avec « Copier dans mes recettes » (copie privée
// « D'après @pseudo », sans photo), comme l'application.
import { useEffect, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { ingredientLine, readIngredient } from "@shared/ingredients.ts";
import { stepWithQuantities } from "@shared/stepQuantities.ts";
import { copyShared, HouseholdFailure, type HouseholdError, sharedRecipe, type SharedRecipe as Shared } from "./householdData.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes, RecipeNotes, useShared } from "./ui.tsx";

export function SharedRecipe() {
  const { id = "" } = useParams();
  const { t, tn, lang } = useText();
  const { db, user } = useSession();
  const { prefs, reloadRecipes } = useShared();
  const navigate = useNavigate();
  const [state, setState] = useState<{ status: "loading" } | { status: "ready"; recipe: Shared | null } | { status: "failed"; error: HouseholdError }>({ status: "loading" });
  const [copying, setCopying] = useState(false);

  useEffect(() => {
    let alive = true;
    sharedRecipe(db, id).then(
      (recipe) => alive && setState({ status: "ready", recipe }),
      (e) => alive && setState({ status: "failed", error: e instanceof HouseholdFailure ? e.error : "UNKNOWN" }),
    );
    return () => {
      alive = false;
    };
  }, [db, id]);

  if (state.status === "loading") return <Loading />;
  if (state.status === "failed") return <p className="notice">{t(`household.err.${state.error}`)}</p>;
  const shared = state.recipe;
  if (!shared) return <p className="notice">{t("shared.unavailable")}</p>;
  const r = shared.recipe;

  const copy = async () => {
    setCopying(true);
    try {
      const newId = await copyShared(db, user.id, shared, lang, t("edit.untitled"));
      reloadRecipes();
      navigate(`/app/recipes/${newId}`);
    } catch {
      setCopying(false);
      window.alert(t("common.saveFailed"));
    }
  };

  const total = r.total_time ?? (((r.prep_time ?? 0) + (r.cook_time ?? 0)) || null);
  let group: string | null = null;
  return (
    <article className="shared-recipe">
      <p className="kicker">{shared.author ? t("group.by", { name: shared.author }) : t("shared.member")}</p>
      <div className="app-head">
        <h1>{r.title}</h1>
        <button className="btn primary small" type="button" disabled={copying} onClick={copy}>{t("shared.copy")}</button>
      </div>
      <p className="muted">
        {[r.servings ? tn("common.servings", r.servings) : null, minutes(t, total)].filter(Boolean).join(" · ")}
      </p>
      {r.description && <p>{r.description}</p>}
      <div className="recipe-body">
        <section>
          <h2>{t("recipe.ingredients")}</h2>
          <ul className="plain-list">
            {shared.ingredients.map((i) => {
              const heading = i.group_name && i.group_name !== group ? i.group_name : null;
              group = i.group_name;
              return (
                <li key={i.id}>
                  {heading && <strong className="book-group">{heading}</strong>}
                  {ingredientLine(readIngredient(i), { system: prefs.unit_system, lang })}
                </li>
              );
            })}
          </ul>
        </section>
        <section>
          <h2>{t("recipe.steps")}</h2>
          <ol className="book-steps">{shared.steps.map((s) => <li key={s.id}>{stepWithQuantities(s.text, shared.ingredients, { system: prefs.unit_system, lang })}</li>)}</ol>
          <RecipeNotes notes={r.notes} />
        </section>
      </div>
      <p className="muted small">{t("shared.note")}</p>
    </article>
  );
}
