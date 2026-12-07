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
