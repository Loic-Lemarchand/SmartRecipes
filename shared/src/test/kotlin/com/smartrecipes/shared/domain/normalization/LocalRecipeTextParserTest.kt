package com.smartrecipes.shared.domain.normalization

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Analyse locale de repli, sans IA (formats d'export et de blog courants). */
class LocalRecipeTextParserTest {

    @Test
    fun `export a rubriques anglaises avec nutrition et notes`() {
        val text = """
            Sauce Katsudon

            Description:
            Une sauce sucrée-salée pour le katsudon.

            Servings: 2
            Prep Time: 10 minutes
            Cook Time: 1 h 15
            Source: https://example.com/katsudon

            Ingredients:
            - 2 tori katsu cuits
            - 1 oignon
            Sauce:
            - 10 cl de dashi
            - 2 c. à soupe de sauce soja

            Instructions:
            1. Émincer l'oignon et le faire revenir
            dans un peu d'huile.
            2. Ajouter la sauce et cuire 5 minutes.

            Nutrition:
            Serving Size: 1 portion
            Calories: estimé

            Notes:
            Se conserve 1 semaine au frigo.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals("Sauce Katsudon", r.title)
        assertEquals(2, r.servings)
        assertEquals(10, r.prepTimeMin)
        assertEquals(75, r.cookTimeMin)
        assertEquals("https://example.com/katsudon", r.sourceUrl)
        assertEquals(
            listOf(
                "2 tori katsu cuits",
                "1 oignon",
                "10 cl de dashi",
                "2 c. à soupe de sauce soja"
            ),
            r.ingredients.map {
                it.name
            }
        )
        assertEquals(listOf(null, null, "Sauce", "Sauce"), r.ingredients.map { it.group })
        assertEquals(
            listOf("Émincer l'oignon et le faire revenir dans un peu d'huile.", "Ajouter la sauce et cuire 5 minutes."),
            r.steps.map { it.text }
        )
        assertTrue(r.description!!.contains("sucrée-salée"))
        assertEquals("Se conserve 1 semaine au frigo.", r.notes)
        assertFalse(r.description!!.contains("conserve"), "les notes ne sont plus dans la description")
        assertTrue("Calories" !in r.description!!, "la rubrique nutrition est ignorée")
        assertTrue(r.confidence < 0.6, "confiance basse : bandeau « vérifiez »")
    }

    @Test
    fun `blog francais avec personnes dans la rubrique et sections`() {
        val text = """
            Tarte aux pommes

            Ingrédients pour 6 personnes :
            Pour la pâte :
            • 250 g de farine
            • 125 g de beurre
            Pour la garniture :
            • 4 pommes

            Préparation :
            Étape 1 : Préparer la pâte.
            Étape 2 : Cuire 35 min à 180 °C.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals(6, r.servings)
        assertEquals(listOf("Pour la pâte", "Pour la pâte", "Pour la garniture"), r.ingredients.map { it.group })
        assertEquals(listOf("Préparer la pâte.", "Cuire 35 min à 180 °C."), r.steps.map { it.text })
    }

    @Test
    fun `sans rubrique, quantites en ingredients et phrases en etapes`() {
        val text = """
            Pâtes au pesto pour 2 personnes
            200 g de spaghetti, 3 cuillères à soupe de pesto, 30 g de parmesan.
            Cuire les pâtes 9 minutes. Égoutter, ajouter le pesto et le parmesan.
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals("Pâtes au pesto pour 2 personnes", r.title)
        assertEquals(
            listOf(
                "200 g de spaghetti",
                "3 cuillères à soupe de pesto",
                "30 g de parmesan"
            ),
            r.ingredients.map {
                it.name
            }
        )
        assertEquals(1, r.steps.size)
    }

    @Test
    fun `description sur une ligne sans son intitule`() {
        val text = """
            Sauce curry
            Description: Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.
            Ingredients:
            40 g de beurre
        """.trimIndent()

        val r = LocalRecipeTextParser.parse(text)!!
        assertEquals(
            "Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.",
            r.description
        )
    }

    @Test
    fun `un texte sans recette ne donne rien`() {
        assertNull(LocalRecipeTextParser.parse("Bonjour, à demain pour le dîner !"))
        assertNull(LocalRecipeTextParser.parse(""))
        assertNull(LocalRecipeTextParser.parse("#recette #cookies 🍪\n@moncompte"))
    }

    // --- Premier essai des imports gratuits (2026-11-09) : analyse complète ou non ---

    @Test
    fun `legende Instagram avec emojis, chiffres-emojis et mots-diese`() {
        val text = """
            Cookies au chocolat 🍪
            La recette parfaite pour le goûter ! 😍

            📝 Ingrédients (12 cookies) :
            ✅ 125 g de beurre mou
            ✅ 100 g de sucre roux
            ✅ 1 œuf
            ✅ 200 g de farine
            ✅ 1 sachet de levure chimique
            ✅ 150 g de pépites de chocolat

            👩‍🍳 Préparation :
            1️⃣ Préchauffez le four à 180 °C.
            2️⃣ Mélangez le beurre et le sucre, puis ajoutez l'œuf.
            3️⃣ Incorporez la farine, la levure et les pépites.
            4️⃣ Formez des boules et enfournez 10 minutes.

            #cookies #recettefacile #gouter
            @moncompte
        """.trimIndent()

        val analysis = LocalRecipeTextParser.analyze(text)!!
        val r = analysis.recipe
        assertTrue(analysis.complete)
        assertEquals("Cookies au chocolat", r.title)
        assertEquals(12, r.servings)
        assertEquals("fr", r.language)
        assertEquals(
            listOf(
                "125 g de beurre mou",
                "100 g de sucre roux",
                "1 œuf",
                "200 g de farine",
                "1 sachet de levure chimique",
                "150 g de pépites de chocolat"
            ),
            r.ingredients.map { it.name }
        )
        assertEquals(4, r.steps.size)
        assertEquals("Préchauffez le four à 180 °C.", r.steps.first().text)
        assertEquals("La recette parfaite pour le goûter !", r.description)
    }

    @Test
    fun `page de livre lue par l'OCR - lignes coupees, cesures, majuscules, pointilles`() {
        val text = """
            QUICHE LORRAINE
            Pour 6 personnes
            Préparation : 20 min
            Cuisson 40 min
            INGRÉDIENTS
            1 pâte brisée
            200 g de lardons fumés
            3 œufs
            20 cl de crème fraîche
            100 g de chocolat noir à
            pâtisser
            Sucre : 10 g
            Sel, poivre
            Muscade ..... 1 pincée
            PRÉPARATION
            Préchauffez le four à 200 °C. Étalez la pâte dans un moule et piquez le fond
            avec une fourchette.
            Faites revenir les lardons à sec dans une poêle, puis répartissez-les sur la
            pâte.
            Battez les œufs avec la crème. Salez peu, poivrez et ajoutez la mus-
            cade. Versez sur les lardons et enfournez 40 minutes.
        """.trimIndent()

        val analysis = LocalRecipeTextParser.analyze(text)!!
        val r = analysis.recipe
        assertTrue(analysis.complete)
        assertEquals("Quiche lorraine", r.title)
        assertEquals(6, r.servings)
        assertEquals(20, r.prepTimeMin)
        assertEquals(40, r.cookTimeMin)
        assertEquals(
            listOf(
                "1 pâte brisée",
                "200 g de lardons fumés",
                "3 œufs",
                "20 cl de crème fraîche",
                "100 g de chocolat noir à pâtisser",
                "10 g sucre",
                "Sel, poivre",
                "1 pincée muscade"
            ),
            r.ingredients.map { it.name }
        )
        assertEquals(
            listOf(
                "Préchauffez le four à 200 °C. Étalez la pâte dans un moule et piquez le fond avec une fourchette.",
                "Faites revenir les lardons à sec dans une poêle, puis répartissez-les sur la pâte.",
                "Battez les œufs avec la crème. Salez peu, poivrez et ajoutez la muscade. Versez sur les lardons " +
                    "et enfournez 40 minutes."
            ),
            r.steps.map { it.text }
        )
        assertTrue("rapide" !in r.tags, "60 minutes en tout")
    }

    @Test
    fun `etapes numerotees sans rubrique apres la liste des ingredients`() {
        val text = """
            Velouté de potimarron
            Ingrédients
            - 1 potimarron
            - 1 oignon
            - 50 cl de bouillon de légumes
            - 10 cl de crème
            1. Épluchez et coupez le potimarron en cubes.
            2. Faites revenir l'oignon, ajoutez le potimarron et le bouillon.
            3. Laissez cuire 25 minutes puis mixez avec la crème.
        """.trimIndent()

        val analysis = LocalRecipeTextParser.analyze(text)!!
        assertTrue(analysis.complete)
        assertEquals(4, analysis.recipe.ingredients.size)
        assertEquals(3, analysis.recipe.steps.size)
        assertEquals("Épluchez et coupez le potimarron en cubes.", analysis.recipe.steps.first().text)
    }

    @Test
    fun `recette anglaise avec Serves et Method`() {
        val text = """
            Banana bread
            Serves 8
            Prep time: 15 minutes
            Cook time: 1 hour
            Ingredients
            3 ripe bananas
            75 g melted butter
            150 g sugar
            1 egg, beaten
            1 tsp baking soda
            190 g flour
            Method
            Preheat the oven to 180 °C.
            Mash the bananas and mix in the butter.
            Stir in the sugar, egg, baking soda and flour.
            Pour into a loaf tin and bake for 1 hour.
        """.trimIndent()

        val analysis = LocalRecipeTextParser.analyze(text)!!
        val r = analysis.recipe
        assertTrue(analysis.complete)
        assertEquals(8, r.servings)
        assertEquals(15, r.prepTimeMin)
        assertEquals(60, r.cookTimeMin)
        assertEquals("en", r.language)
        assertEquals("1 egg, beaten", r.ingredients[3].name)
        assertEquals(4, r.steps.size)
    }

    @Test
    fun `un seul long paragraphe d'etapes est decoupe en phrases, recette rapide etiquetee`() {
        val text = """
            Crêpes
            Temps total : 25 min
            Ingrédients :
            250 g de farine
            4 œufs
            50 cl de lait
            Préparation :
            Versez la farine dans un saladier et creusez un puits au centre. Ajoutez les œufs et mélangez. Versez le lait petit à petit en fouettant pour éviter les grumeaux. Laissez reposer la pâte. Faites cuire les crêpes dans une poêle chaude et beurrée, une minute de chaque côté.
        """.trimIndent()

        val r = LocalRecipeTextParser.analyze(text)!!.recipe
        assertEquals(
            listOf(
                "Versez la farine dans un saladier et creusez un puits au centre.",
                "Ajoutez les œufs et mélangez.",
                "Versez le lait petit à petit en fouettant pour éviter les grumeaux. Laissez reposer la pâte.",
                "Faites cuire les crêpes dans une poêle chaude et beurrée, une minute de chaque côté."
            ),
            r.steps.map { it.text }
        )
        assertTrue("rapide" in r.tags)
    }

    @Test
    fun `texte libre ou incomplet - l'IA prend le relais`() {
        val loose = """
            Pâtes au pesto pour 2 personnes
            200 g de spaghetti, 3 cuillères à soupe de pesto, 30 g de parmesan.
            Cuire les pâtes 9 minutes. Égoutter, ajouter le pesto et le parmesan.
        """.trimIndent()
        assertFalse(LocalRecipeTextParser.analyze(loose)!!.complete, "aucune rubrique")

        val noSteps = """
            Salade
            Ingrédients :
            1 salade
            2 tomates
        """.trimIndent()
        assertFalse(LocalRecipeTextParser.analyze(noSteps)!!.complete, "pas d'étapes")

        val vague = """
            Soupe de grand-mère
            Ingrédients :
            des légumes du jardin
            de l'eau
            du sel
            Préparation :
            Tout cuire longtemps.
        """.trimIndent()
        assertFalse(LocalRecipeTextParser.analyze(vague)!!.complete, "presque aucune quantité")
    }

    @Test
    fun `un ingredient qui ressemble a une action reste un ingredient`() {
        val text = """
            Pizza
            Ingrédients :
            1 pâte à pizza
            Papier sulfurisé pour la plaque
            Préparation :
            Étalez la pâte.
        """.trimIndent()
        val r = LocalRecipeTextParser.analyze(text)!!.recipe
        assertEquals(listOf("1 pâte à pizza", "Papier sulfurisé pour la plaque"), r.ingredients.map { it.name })
        assertEquals(1, r.steps.size)
    }

    @Test
    fun `captures d ecran - interface ignoree, etape repetee gardee une fois`() {
        val text = """
            17:42 5G 82%
            ← cuisine_de_camille
            ♥ 12,4 k 💬 342 ↗ Partager
            Le vrai tiramisu italien 🇮🇹
            6 parts · 25 min · repos 6 h
            INGRÉDIENTS
            • 500 g de mascarpone
            • 4 œufs
            PRÉPARATION
            1. Fouetter les jaunes avec le sucre.
            2. Ajouter le mascarpone.
            17:43 5G 82%
            2. Ajouter le mascarpone.
            3. Réserver 6 heures au frais.
            Commentaires
            julie.b Trop bon, je l'ai fait hier !!
        """.trimIndent()
        val r = LocalRecipeTextParser.analyze(text)!!.recipe
        assertEquals("Le vrai tiramisu italien", r.title)
        assertEquals(6, r.servings)
        assertEquals(25, r.totalTimeMin)
        assertEquals(3, r.steps.size)
    }

    @Test
    fun `metadonnees sur une ligne et dans le titre`() {
        val oneLine = LocalRecipeTextParser.analyze(
            "Quiche\nPour 6 personnes. Préparation : 20 min. Cuisson : 40 min.\n" +
                "Ingrédients\n- 3 œufs\n- 20 cl de lait\nPréparation\n1. Mélanger.\n2. Cuire."
        )!!.recipe
        assertEquals(listOf(6, 20, 40), listOf(oneLine.servings, oneLine.prepTimeMin, oneLine.cookTimeMin))

        val inTitle = LocalRecipeTextParser.analyze(
            "Curry de pois chiches (végan) — 4 portions — 35 min\nIngrédients\n- 400 g de pois chiches\n- 1 oignon\n" +
                "Préparation\n1. Cuire."
        )!!.recipe
        assertEquals("Curry de pois chiches (végan)", inTitle.title)
        assertEquals(4, inTitle.servings)
        assertEquals(35, inTitle.totalTimeMin)
    }

    @Test
    fun `meme ingredient dans deux sections garde, ligne repetee dans la meme section retiree`() {
        val text = "Tarte\nIngrédients\nCrème :\n- 150 g de sucre\n- 3 œufs\nMeringue :\n- 150 g de sucre\n" +
            "Meringue :\n- 150 g de sucre\nPréparation\n1. Cuire."
        val r = LocalRecipeTextParser.analyze(text)!!.recipe
        assertEquals(3, r.ingredients.size)
    }
}
