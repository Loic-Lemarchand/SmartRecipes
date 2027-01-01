package com.smartrecipes.shared.domain.normalization

/**
 * Notes trouvées par [LocalRecipeTextParser] (demandé par Loïc le 2027-01-01) : conseils, astuces,
 * variantes, conservation. Une ligne par note, jamais une étape. Mêmes règles que
 * `web/shared/localParse.ts` : garder les deux alignés (LocalRecipeNotesTest, localParse_test.ts).
 */
internal class LocalRecipeNotes {
    private val notes = mutableListOf<String>()

    /** Intitulé à écrire devant la prochaine note (« Conservation »). */
    private var label: String? = null

    /** La dernière ligne lue est une note isolée, que la suivante peut prolonger. */
    private var open = false
    private var numbered = false

    val text: String? get() = notes.joinToString("\n").ifBlank { null }

    /** Nouvelle rubrique, de notes ou non : une note isolée ne se prolonge plus. */
    fun close() {
        open = false
    }

    /** Rubrique de notes ; un intitulé parlant (« Conservation ») est gardé devant la première note. */
    fun openSection(heading: String) {
        val title = heading.trim().removeSuffix(":").trim()
        label = title.takeUnless { key(it) in PLAIN_HEADINGS }
        numbered = false
    }

    /**
     * « Astuce : … » au milieu de la recette, même entre deux étapes, et sa suite coupée par la mise en
     * page ; vrai si [line] est rangée dans les notes.
     */
    fun readInline(line: String, inSection: Boolean): Boolean {
        val item = line.replace(BULLET, "")
        val inline = INLINE.find(item)
        if (inline != null) {
            val before = notes.size
            val note = if (KEPT_LABEL.containsMatchIn(item)) item else inline.groupValues[1]
            add(note.replaceFirstChar { it.uppercase() })
            open = !inSection && notes.size > before
            return true
        }
        if (!open) return false
        val last = notes.last()
        open = !BULLET.containsMatchIn(line) && !NUMBERED_STEP.containsMatchIn(line) &&
            LocalRecipeTextParser.isWrapped(last, line)
        if (open) notes[notes.lastIndex] = LocalRecipeTextParser.join(last, line)
        return open
    }

    /** Une ligne de la rubrique « Notes ». */
    fun add(line: String) {
        val bulleted = BULLET.containsMatchIn(line)
        val item = line.replace(BULLET, "").trim()
        if (item.isEmpty() || RATING.containsMatchIn(item)) return
        if (LEADING_NUMBER.containsMatchIn(line)) numbered = true
        val last = notes.lastOrNull()?.takeUnless { bulleted || label != null }
        if (last != null && LocalRecipeTextParser.isWrapped(last, item)) {
            notes[notes.lastIndex] = LocalRecipeTextParser.join(last, item)
            return
        }
        val note = label?.let { "$it : $item" } ?: item
        label = null
        if (note !in notes) notes += note
    }

    /** Encadré « Astuce » entre les étapes 3 et 4 : « 4. … » reprend la préparation. */
    fun resumesSteps(line: String, stepCount: Int): Boolean =
        !numbered && stepCount > 0 && LEADING_NUMBER.find(line)?.groupValues?.get(1)?.toIntOrNull() == stepCount + 1

    companion object {
        /** Rubriques de notes dont l'intitulé n'apprend rien ; les autres (« Conservation ») le gardent. */
        private val PLAIN_HEADINGS = setOf(
            "notes", "note", "conseils", "conseil", "astuces", "astuce", "tips", "tip", "remarques", "remarque",
            "nota bene", "nb", "notes de la recette", "notes de recette", "recipe notes", "recipe tips",
            "cook's notes", "chef's tips", "chef's notes", "conseil du chef", "conseils du chef",
            "le conseil du chef", "astuce du chef", "astuces du chef", "l'astuce du chef", "l'astuce",
            "trucs et astuces", "conseils et astuces", "astuces et conseils", "notes et conseils",
            "notes et astuces", "petits conseils", "petites astuces", "mes conseils", "mes astuces",
            "nos conseils", "nos astuces", "bon a savoir", "le petit plus", "tips and tricks", "expert tips"
        )
        val HEADINGS = PLAIN_HEADINGS +
            setOf("conservation", "variante", "variantes", "variations", "storage", "how to store")

        private val INLINE = Regex(
            "^(?:notes?|n\\.?b\\.?|nota(?: bene)?|remarques?|" +
                "(?:petite?s?\\s|mes\\s|mon\\s|notre\\s|nos\\s|les?\\s|la\\s|l['’])*(?:conseils?|astuces?)" +
                "(?:\\s(?:du|de|des)\\s[\\p{L}\\s'’]{1,25})?|" +
                "(?:chef['’]?s?\\s|cook['’]?s?\\s|recipe\\s|pro\\s)?(?:tips?|notes?)|bon à savoir|" +
                "variantes?|variations?|conservation|storage)\\s*:[\\s*_]*(.+)$",
            RegexOption.IGNORE_CASE
        )

        /** L'intitulé fait partie de la note : « Conservation : 3 jours au frais ». */
        private val KEPT_LABEL = Regex("^(?:variant|variation|conservation|storage)", RegexOption.IGNORE_CASE)

        /** « Note : 4,5/5 » : la note des internautes, pas un conseil. */
        private val RATING =
            Regex("^\\d(?:[.,]\\d+)?\\s*(?:/|sur\\b|étoile|star|★|\\(|$)", RegexOption.IGNORE_CASE)
        private val BULLET = Regex("^(?:[-–—•*·▪●]+|\\d{1,2}\\s*[.)](?=\\s))\\s*")
        private val NUMBERED_STEP = Regex("^(?:etape|étape|step)\\s*\\d{1,2}", RegexOption.IGNORE_CASE)
        private val LEADING_NUMBER = Regex("^(\\d{1,2})\\s*[.)]")
        private val META = Regex(
            "^(?:source|url|lien|tags|cat[ée]gor(?:ies?|y)|mots-cl[ée]s)\\s*:",
            RegexOption.IGNORE_CASE
        )

        fun isInline(line: String): Boolean = INLINE.containsMatchIn(line)

        /** Métadonnée à lire même dans les notes : « Pour 8 personnes, doubler » y est un conseil. */
        fun isMetadata(line: String): Boolean = META.containsMatchIn(line)

        /** Intitulé comparable : minuscules, sans accents, apostrophe droite, sans deux-points. */
        fun key(line: String): String =
            TextNormalization.lowerNoAccents(line).replace('’', '\'').trim().removeSuffix(":").trim()
    }
}
