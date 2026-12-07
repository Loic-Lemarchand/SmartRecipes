# Conception : prix estimés des recettes et de la liste de courses

État : **proposition** (2026-12-07), rien n'est codé. Issue de la découverte produit du 2026-12-07
(idée « coût par portion », la récupération des prix des drives ayant été écartée : fragile, interdite par
les CGU des enseignes, droit des bases de données).

## 1. Objectif

Afficher un **ordre de grandeur** du coût :
- d'une recette : « ≈ 2,40 € par portion », « ≈ 9,60 € pour 4 » ;
- de la liste de courses : « ≈ 38 € » (articles estimables seulement).

Ce n'est **pas** un prix de magasin : ce sont des moyennes nationales. Toujours affiché avec « ≈ », jamais
présenté comme le montant du panier. Tâche utilisateur visée : « Je veux savoir combien coûte un repas avant
de le prévoir. »

Hors périmètre : prix par enseigne ou par magasin, commande en drive, promotions, prix bio séparés (V2).

## 2. Les deux sources

| | Source principale : **INSEE, prix moyens de vente de détail** | Source de secours : **Open Prices** (Open Food Facts) |
|---|---|---|
| Ce que c'est | Prix moyens mensuels en métropole, calculés à partir des relevés de l'indice des prix (IPC) | Prix saisis par les contributeurs (tickets de caisse, étiquettes), par produit et par magasin |
| Accès | `https://api.insee.fr/series/BDM/V1/data/SERIES_BDM/{idbank}` ; ouvert, **sans clé** (vérifié le 2026-12-07) ; jusqu'à 400 séries par appel ; 30 appels/min/IP ; réponse SDMX XML (`<Obs TIME_PERIOD="2026-10" OBS_VALUE="4.12">`) | `https://prices.openfoodfacts.org/api/v1/prices` ; lecture **sans compte** (vérifié) ; JSON paginé (`items`, `total`, `pages`) |
| Couverture | Environ 138 séries, surtout des produits frais : fruits, légumes, viandes, poissons, pain. Beaucoup sont **arrêtées** (pâtes, beurre, lait, yaourt…) | Produits bruts via `category_tag` (`en:carrots`, prix `KILOGRAM` ou `UNIT`) et produits emballés via `product__categories_tags__contains` (`en:butters`, avec `product_quantity`) |
| Fiabilité | Élevée : échantillon national représentatif, méthode stable | Variable : peu de contributeurs, biais d'enseigne (beaucoup de tickets Lidl), bio mélangé au conventionnel |
| Fraîcheur | Mensuelle, environ 1 mois de retard (octobre 2026 publié le 13 novembre) | Au fil de l'eau |
| Licence | Licence Ouverte 2.0 : citer « Source : Insee » | **ODbL** : citer « Open Prices, Open Food Facts » ; une base dérivée diffusée doit rester sous ODbL (voir §8) |
| Volume FR mesuré le 2026-12-07 | — | 9 226 prix « catégorie » en France ; sur 12 mois : carottes 96 prix (10 contributeurs), citrons 69 (9), beurre 784 (9) |

**Pourquoi cet ordre :** l'INSEE est la référence la plus juste, mais couvre peu de produits. Open Prices
couvre l'épicerie (beurre, farine, pâtes, crème…) que l'INSEE ne suit plus, au prix d'une fiabilité moindre,
d'où des seuils de qualité stricts (§4).

## 3. Où les prix sont calculés : un catalogue préparé hors de l'application

Le téléphone **n'interroge jamais** l'INSEE ni Open Prices. Raisons : limite de 30 appels/min/IP de
l'INSEE, latence, fonctionnement hors ligne, et pas de dépendance réseau dans l'écran recette.

**Phase 1 (recommandée, aucun changement en production)** : un script `tools/prices/build-prices.mjs`
(Node, comme `supabase/selftest`) produit `shared/src/main/resources/ingredient_prices_fr.json`, embarqué
dans l'application comme `aisles_fr_en.json`. On le relance avant chaque version publiée (au moins une
fois par trimestre). Les prix ont donc l'âge de la version installée, ce qui suffit pour des moyennes.

**Phase 2 (facultative)** : même script en Edge Function `refresh-prices` lancée chaque mois par pg_cron,
qui remplit une table `ingredient_prices` en lecture seule pour les utilisateurs ; l'application prend la
version la plus récente entre la table synchronisée et le fichier embarqué. Demande une migration, un
déploiement et des écritures en production : **accord du propriétaire à chaque étape**, `--dry-run` d'abord.

## 4. Construction du catalogue (le script)

### 4.1 Table de correspondance écrite à la main

`tools/prices/mapping.json`, environ 150 à 200 ingrédients courants :

```json
{
  "key": "tomate",
  "keywords": ["tomate"],
  "exclude": ["concentre de tomate", "tomate cerise"],
  "basis": "KG",
  "pieceGrams": 120,
  "insee": { "idbank": "000641429", "unit": "KG" },
  "openPrices": { "category": "en:tomatoes" }
},
{
  "key": "beurre",
  "keywords": ["beurre"],
  "exclude": ["beurre de cacahuete"],
  "basis": "KG",
  "densityGPerMl": 0.91,
  "openPrices": { "productCategory": "en:butters" }
},
{
  "key": "citron",
  "keywords": ["citron"],
  "exclude": ["citron vert"],
  "basis": "KG",
  "pieceGrams": 120,
  "insee": { "idbank": "…", "unit": "KG" },
  "openPrices": { "category": "en:lemons" }
}
```

- `keywords` / `exclude` : même logique de mots que `AisleClassifier`, appliquée au nom normalisé
  (`IngredientNameNormalizer`).
- `basis` : unité du prix de référence, `KG`, `L` ou `PIECE`.
- `pieceGrams` : poids moyen d'une pièce, pour passer de « 3 citrons » à des kilos (et inversement quand la
  source donne un prix à la pièce).
- `densityGPerMl` : pour les recettes en volume (« 2 cuillères à soupe de farine »).
- Ingrédients **sans prix** volontairement (`"skip": true`) : sel, poivre, eau, épices au gramme. Leur coût
  est négligeable et ils fausseraient le pourcentage « estimé ».

### 4.2 Calcul pour chaque ingrédient

1. **INSEE** si l'entrée a un `idbank` de série **mensuelle** non arrêtée (certaines séries, comme les
   carottes, ne sont qu'annuelles : les éviter ou les traiter comme une seule observation) :
   - moyenne des **3 dernières observations mensuelles** (lisse les saisons courtes) ;
   - dernière observation de moins de **6 mois**, sinon on passe à Open Prices ;
   - conversion vers `basis` (prix à la pièce + `pieceGrams` → prix au kilo, ou l'inverse) ;
   - `source = "INSEE"`, `confidence = "HIGH"`.
2. **Open Prices** sinon :
   - requête France, euros, **12 derniers mois** (`location__osm_address_country_code=FR`, `currency=EUR`,
     `date__gte=…`), par `category_tag` (prix au kilo ou à l'unité) ou par
     `product__categories_tags__contains` (prix ÷ `product_quantity` → prix au kilo ou au litre) ;
   - retirer les prix remisés (`price_is_discounted`) et, en V1, les produits bio (`labels_tags` contenant
     `en:organic`) ;
   - garder seulement si **au moins 8 prix et au moins 3 contributeurs** différents (`owner`) ;
   - retirer les valeurs aberrantes (hors de 0,5× à 2× la médiane), puis prendre la **médiane** ;
   - `source = "OPEN_PRICES"`, `confidence = "MEDIUM"`, avec le nombre de prix gardés.
3. **Recherche web** (ajoutée le 2026-12-07, demande du propriétaire) : dernier repli, seulement avec
   `--web`. Gemini avec Google Search, une question par ingrédient du catalogue encore sans prix (aucune
   donnée d'utilisateur) : prix moyen en grande surface, fourchette, au moins 2 sites cités, unité demandée,
   fourchette au plus ×3. Résultats gardés et relus dans `tools/prices/web-prices.json` (réutilisés
   12 mois) ; `source = "WEB"`, `confidence = "LOW"`, affichés « Estimation web ». Ce n'est pas un
   aspirateur de prix d'enseigne : une moyenne par ingrédient, et un mois de référence.
4. **Aucun prix** sinon : l'ingrédient n'est pas dans le fichier et l'application le compte comme « non
   estimé ».

Garde-fous du script : il **échoue** (rien n'est écrit) si moins de 80 % des entrées qui avaient un prix
dans la version précédente en ont encore un, ou si un prix varie de plus de ×2 par rapport à la version
précédente sans y être autorisé à la main. On évite ainsi de publier un catalogue cassé par un changement
d'API.

### 4.3 Fichier produit

```json
{
  "version": "2026-12",
  "generatedAt": "2026-12-07",
  "attribution": ["Insee, prix moyens de vente de détail", "Open Prices, Open Food Facts (ODbL)"],
  "items": [
    { "key": "tomate", "keywords": ["tomate"], "exclude": ["concentre de tomate", "tomate cerise"],
      "basis": "KG", "price": 3.10, "pieceGrams": 120, "source": "INSEE", "confidence": "HIGH",
      "asOf": "2026-10" },
    { "key": "beurre", "keywords": ["beurre"], "exclude": ["beurre de cacahuete"], "basis": "KG",
      "price": 9.80, "densityGPerMl": 0.91, "source": "OPEN_PRICES", "confidence": "MEDIUM",
      "samples": 41, "asOf": "2026-11" }
  ]
}
```

Taille attendue : moins de 50 Ko. (Les prix ci-dessus sont des exemples, pas des valeurs relevées.)

## 5. Côté application (module `shared`)

Nouveau paquet `shared/.../domain/pricing/` :

- **`PriceCatalog`** : charge `ingredient_prices_fr.json` (comme `AisleClassifier.fromResources()`), trouve
  l'entrée d'un nom normalisé (mots-clés, exclusions, la correspondance la plus longue gagne).
- **`IngredientCostEstimator`** : `estimate(ingredient, servingsFactor): IngredientCost?`
  - masse (`G`, `KG`, `OZ`, `LB`) → kilos via `UnitCode.baseFactor` ;
  - volume (`ML`, `L`, `TBSP`, `CUP`…) → litres, ou kilos avec `densityGPerMl` si le prix est au kilo ;
  - `PIECE` ou sans unité → `pieceGrams`, ou prix à la pièce directement ;
  - `CLOVE`, `PINCH`, `BUNCH`, `CAN`, `PACKET`, `customUnit` (« pot », « verre ») : petite table de
    conversions par défaut (une gousse d'ail ≈ 5 g, une boîte ≈ 400 g, un pot de yaourt ≈ 125 g) ;
    au-delà, non estimé ;
  - quantité absente ou fourchette : on prend `quantity` (ou le milieu de `quantity`…`quantityMax`) ;
  - renvoie `null` si l'ingrédient est introuvable ou non convertible ; ne lève jamais d'erreur.
- **`RecipeCostEstimator`** : somme des ingrédients estimés, mise à l'échelle des portions affichées
  (`servings` de la recette, sinon 1), puis :
  - `perServing`, `total` ;
  - `coverage` = part des ingrédients (hors `skip`) qui ont un prix ;
  - `confidence` = la plus faible des sources utilisées ;
  - **pas d'affichage** si `coverage` < 60 % (on montrerait un chiffre trop bas).
- **`ShoppingListCostEstimator`** : même calcul sur les articles non cochés de la liste, avec le nombre
  d'articles non estimés.

Tout passe par des fonctions pures, testées comme `ShoppingUseCasesTest` (cas : unités, pièces, volumes
avec densité, fourchettes, ingrédient inconnu, couverture < 60 %, portions doublées).

## 6. Interface

**Fiche recette** (onglet Ingrédients, sous la liste, près de « Ajouter aux courses ») :
- « ≈ 2,40 € par portion · ≈ 9,60 € pour 4 » ;
- en dessous, en petit : « Moyennes nationales, 9 ingrédients sur 11 estimés » ;
- un appui ouvre une feuille de détail : chaque ingrédient avec son coût, sa source (« Insee » ou « Open
  Prices »), le mois, et les ingrédients non estimés.

**Liste de courses** (en-tête) : « ≈ 38 € · 4 articles non estimés ».

**Planning de la semaine** (V2) : total de la semaine.

**Compte → Mentions légales** : ligne d'attribution des deux sources (obligatoire, §8).

Textes en `values/` **et** `values-fr/`, messages en `UiText`. Prix formatés avec la locale (virgule en
français). Exemples de chaînes : `price_per_serving`, `price_total`, `price_coverage`, `price_sources`.

**Prix modifiable** (petite extension conseillée) : dans la feuille de détail, « Je paie plutôt… » enregistre
le prix de l'utilisateur pour cet ingrédient (préférences locales). Il passe alors avant les deux sources
pour cet utilisateur. C'est la meilleure correction des écarts régionaux et d'enseigne.

## 7. Montre

Rien en V1. Possible plus tard : le coût par portion sur la fiche compacte.

## 8. Licences et mentions

- **INSEE** (Licence Ouverte 2.0) : mentionner la source et la date de mise à jour. Aucune autre contrainte.
- **Open Prices** (ODbL) :
  - mentionner « Open Prices, Open Food Facts » dans l'application ;
  - `ingredient_prices_fr.json` est une base dérivée diffusée avec l'application. Par prudence, le placer
    sous ODbL et le rendre accessible (par exemple publié dans le dépôt ou sur le site `docs/site/`).
    C'est sans effet sur le code de l'application, qui n'est pas une base de données. **À confirmer avant
    la publication** (le dépôt est-il public ?).
- Aucune donnée personnelle n'est envoyée à ces services : le script tourne sur le PC du propriétaire
  (ou en Edge Function en phase 2), jamais avec des données d'utilisateur.
- Pas de nouvelle mention nécessaire dans la politique de confidentialité en phase 1 (aucun appel depuis
  le téléphone).

## 9. Risques

| Risque | Parade |
|---|---|
| Une série INSEE est arrêtée | Le script la détecte (dernière observation de plus de 6 mois) et passe à Open Prices |
| Open Prices trop peu fourni pour un ingrédient | Seuils de 8 prix / 3 contributeurs ; sinon non estimé |
| Biais d'enseigne ou de région (beaucoup de tickets d'un même discounter) | Médiane, plafond par contributeur (au plus 5 prix par `owner` par ingrédient) |
| Chiffre lu comme un vrai prix | « ≈ », mention « moyennes nationales », couverture affichée, pas d'affichage sous 60 % |
| Changement de format d'une API | Le script échoue sans écrire ; l'application garde l'ancien fichier |
| Conversions approximatives (pièces, volumes) | Poids moyens écrits à la main et testés ; non estimé plutôt qu'un chiffre faux |

## 10. Tâches et estimation

| # | Tâche | Effort |
|---|---|---|
| P1 | `mapping.json` : 150–200 ingrédients, idbanks INSEE actifs, catégories Open Prices, poids et densités | 3–4 j |
| P2 | `build-prices.mjs` : INSEE (SDMX), Open Prices (pagination, filtres, médiane), garde-fous, fichier | 2–3 j |
| P3 | `domain/pricing` (catalogue, estimateurs) + tests unitaires | 2–3 j |
| P4 | Interface fiche recette, liste de courses, feuille de détail, chaînes FR/EN, attribution | 2 j |
| P5 | Prix saisi par l'utilisateur | 1 j |
| P6 | (Phase 2) table, Edge Function mensuelle, sync | 3–4 j, avec accords en production |

Phase 1 : **environ 2 semaines**. Entretien : relancer le script avant chaque version (quelques minutes),
compléter `mapping.json` quand des ingrédients fréquents restent non estimés.

## 11. Questions ouvertes pour le propriétaire

1. Gratuit ou premium ? (La découverte du 2026-12-07 range le coût par portion dans le premium, le total
   de la liste pourrait rester gratuit.)
2. Le dépôt sera-t-il public, pour publier le fichier de prix sous ODbL ?
3. Afficher le coût dans la bibliothèque (tri « les moins chers ») dès la V1, ou seulement sur la fiche ?
