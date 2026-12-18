package com.onip.cartoonip.data

import android.content.Context

/**
 * Liens avec le chef de ménage : la liste fixe de la fiche, plus ceux que les agents ont saisis
 * eux-mêmes sur ce téléphone (option « Autre lien »), proposés ensuite comme les autres.
 */
object RelationOptions {
    val STANDARD = listOf(
        "Époux/Épouse",
        "Fils/Fille",
        "Père/Mère",
        "Frère/Sœur",
        "Petit-fils/Petite-fille",
        "Beau-fils/Belle-fille",
        "Neveu/Nièce",
        "Autre parent",
        "Employé(e) de maison",
        "Sans lien de parenté",
    )
    const val MAX_LENGTH = 60
    private const val PREFS = "carto_onip_relations"
    private const val KEY = "custom"
    private const val SEPARATOR = "\u001F"

    fun custom(context: Context): List<String> =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)?.split(SEPARATOR)?.filter { it.isNotBlank() } ?: emptyList()

    /** Texte saisi nettoyé (espaces, longueur), ou null s'il est vide. */
    fun clean(raw: String): String? =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH).ifBlank { null }

    /** Lien déjà connu (liste fixe ou ajouts), sans tenir compte des majuscules. */
    fun find(context: Context, value: String): String? =
        (STANDARD + custom(context)).firstOrNull { it.equals(value, ignoreCase = true) }

    fun add(context: Context, value: String) {
        if (find(context, value) != null) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY, (custom(context) + value).joinToString(SEPARATOR)).apply()
    }
}
