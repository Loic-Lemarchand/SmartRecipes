# Prix estimés : construction du catalogue

Conception : `.kiro/specs/smart-recipes/prix-estimes.md`.

Avant chaque version publiée, sur le PC (Node 18 ou plus, aucune dépendance) :

```
node tools/prices/build-prices.mjs --dry-run   # affiche les prix trouvés, n'écrit rien
node tools/prices/build-prices.mjs             # écrit shared/src/main/resources/ingredient_prices_fr.json
node --test tools/prices/build-prices.test.mjs # tests hors ligne du script
```

- `mapping.json` : les ingrédients reconnus (mots-clés, exclusions, poids d'une pièce, densité) et leurs
  sources. `insee.idbank` (séries mensuelles actives des « prix moyens de vente de détail ») est **à
  compléter** : sans lui, l'ingrédient est chiffré avec Open Prices, ou reste non estimé.
- Le script n'écrit rien si moins de 80 % des ingrédients gardent un prix, ou si un prix varie de plus
  de ×2 (`--allow cle1,cle2` pour l'accepter).
- Le fichier livré tant que le script n'a pas tourné ne contient aucun prix : l'application n'affiche
  alors aucune estimation.
- Licences : Insee (Licence Ouverte 2.0, citer la source) ; Open Prices (ODbL) : le fichier produit est
  une base dérivée, à diffuser sous ODbL (voir prix-estimes.md §8).

## Recherche web (dernier repli, 2026-12-07)

Pour les ingrédients que ni l'Insee ni Open Prices ne chiffrent (cèpes, nori, guanciale…) :

```
$env:GEMINI_API_KEY = "…"                       # saisie par le propriétaire, jamais enregistrée
node tools/prices/build-prices.mjs --web --dry-run
```

- Une question par ingrédient encore sans prix (Gemini avec Google Search) : prix moyen en grande
  surface, en euros par kilo, litre ou pièce, avec une fourchette. Seuls les noms du catalogue partent,
  jamais de données d'utilisateur. Modèle : `GEMINI_MODEL` (par défaut `gemini-2.5-flash`).
- Garde-fous : unité demandée, 0,05 à 500 €, fourchette au plus ×3, au moins 2 sites cités ; sinon la
  réponse est écartée (raison affichée).
- Résultats dans `web-prices.json` (même avec `--dry-run`, pour ne pas repayer les recherches) : à relire
  dans le diff ; un prix faux se corrige ou se supprime à la main. Réutilisés 12 mois, recherchés à
  nouveau après 6 mois. Dans l'application : source « Estimation web », confiance faible.
- Sans `--web`, le cache est utilisé tel quel : aucun appel.
- Avant le premier lancement : vérifier les conditions d'utilisation de « Grounding with Google Search »
  (Gemini API, Service Specific Terms) pour la conservation des résultats, et le coût par requête.

Sans clé d'API, par un chat avec recherche web (ChatGPT, Gemini, Claude…) :

```
node tools/prices/build-prices.mjs --prompt > question.txt     # question pour les ingrédients encore sans prix
# coller la question dans le chat, enregistrer sa réponse (tableau JSON) dans reponse.json
node tools/prices/build-prices.mjs --import reponse.json       # garde-fous, puis web-prices.json
node tools/prices/build-prices.mjs                             # met ces prix dans le fichier des prix
```

Deux pages du même site comptent pour une seule source.
