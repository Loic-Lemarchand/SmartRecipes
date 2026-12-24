# Contrat des réponses IA « actionnables »

Décidé avec le propriétaire le 2026-12-19 (tâche AI1). Ce document décrit comment une fonction IA
renvoie à Mijote des **actions** : des gestes que l'application propose en un toucher sous une
réponse (lancer un minuteur, ajouter aux courses…).

## Principe

1. **La requête annonce ce que l'appareil sait afficher** : champ `accepts`, liste de types d'action.
   Absent ou vide = aucune action. L'application et le site (`web/shared/assistant.ts`) envoient les six types.
2. **Le serveur fixe le format** : `supabase/functions/_shared/actions.ts` est le catalogue unique.
   Il en tire, pour les seuls types acceptés, le schéma JSON imposé au modèle (Gemini :
   `responseJsonSchema` ; autres fournisseurs : schéma dans la consigne + mode JSON) et la consigne
   de chaque type. Le format ne vient jamais de la requête : un client modifié ne peut pas faire
   produire autre chose à l'IA sur le quota.
3. **Le serveur vérifie** chaque action avant de la renvoyer (`validateActions`) : type accepté,
   valeurs dans les bornes, numéro d'étape ou d'ingrédient existant dans la recette, sans doublon,
   3 au plus.
4. **L'application ignore un type inconnu** et ne montre pas un geste impossible pour la recette
   affichée (étape ou ingrédient absent, recette sans nombre de personnes).

Ajouter un type : une entrée dans `SPECS` (`_shared/actions.ts`) avec son schéma, sa consigne et sa
validation ; le type dans `AssistantAction` (`shared/domain/ai/AssistantReply.kt`), sa conversion
dans `FunctionsRecipeAi.toAction`, son ajout à `AssistantAction.ACCEPTED`, puis son bouton dans
`CookingAssistant.kt` ; côté site, `web/shared/assistant.ts` et `Cooking.tsx`. Une ancienne version de l'application ne l'annonce pas et ne le reçoit donc
jamais.

## Requête (`recipe-ai`, action `ask`)

```json
{
  "action": "ask",
  "recipe": { "title": "…", "ingredients": ["…"], "steps": ["…"], "servings": 4 },
  "question": "Je n'ai pas de beurre ?",
  "step_index": 2,
  "history": [{ "question": "…", "answer": "…" }],
  "accepts": ["timer", "substitute", "shopping", "step", "servings", "oven"],
  "locale": "fr"
}
```

`history` : 4 échanges au plus, du plus ancien au plus récent (questions de suite).

`step_index` (à partir de 0) est absent quand la question est posée depuis la fiche, sans avoir commencé la
recette : l'IA sait alors que l'utilisateur prépare la recette, et « Aller à l'étape » devient « Commencer à l'étape ».

## Réponse

```json
{ "action": "ask", "answer": "Remplacez par 80 g d'huile neutre…", "actions": [ … ] }
```

`actions` est toujours présent (liste vide si rien). Une fonction plus ancienne ne le renvoie pas :
l'application propose alors un minuteur pour la première durée écrite dans la réponse.

## Types d'action

Les numéros sont comptés à partir de 1 dans le JSON (l'application les convertit en index).

| type | champs | geste dans l'application |
|---|---|---|
| `timer` | `seconds` (1 à 86 400), `label` (40 car.) | minuteur libre « Cuisson des pâtes · 10:00 », en plus de celui de l'étape |
| `substitute` | `ingredient` (n°), `replacement` (ligne, 120 car.), `steps` (liste de `{step, text}` : texte complet réécrit des étapes qui nommaient l'ingrédient, 10 au plus, 1 000 car.) | « Remplacer par 80 g d'huile » : dans la recette ou dans une copie, étapes réécrites comprises |
| `shopping` | `item` (ligne, 120 car.) | ajout à la liste de courses (celle de la famille s'il y en a une) |
| `step` | `step` (n°) | ferme la conversation et montre l'étape |
| `servings` | `servings` (1 à 100) | quantités recalculées pour ce nombre de personnes (recette avec un nombre de personnes seulement) |
| `oven` | `temperature_c` (50 à 300), `preheat_seconds` (60 à 3 600, 600 par défaut) | minuteur « Four 180 °C » de préchauffage |

Pour `timer`, une plage (« 10 à 12 min ») donne la borne basse ; pas de minuteur pour une durée de
conservation ni pour une durée donnée à titre d'information.

## Pour les autres fonctions IA

Toutes les fonctions IA imposent déjà un schéma JSON et valident la réponse. Pour rendre une autre
réponse actionnable (ex. « Ranger avec l'IA », nutrition), ajouter `accepts: AcceptsSchema` à son
entrée, `actions: actionsSchema(accepts)` à son schéma, `actionsPrompt(accepts, langue)` à sa
consigne et `validateActions` à sa validation, avec le même catalogue.
