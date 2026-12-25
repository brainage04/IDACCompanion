package com.brainage04.idaccompanion.domain

import androidx.compose.runtime.Immutable

/** Which language game text is shown in. [Both] puts English and Japanese side by side. */
enum class DisplayLanguage(val label: String) {
    Both("Both"),
    English("English"),
    Japanese("Japanese"),
}

private const val SEPARATOR = " · "

/** One piece of game text in both languages. [en] and [ja] may be the same string, for example a car code. */
@Immutable
data class Bilingual(val en: String, val ja: String) {
    /** The text in [language]. Identical or empty halves show once. */
    fun render(language: DisplayLanguage): String = when (language) {
        DisplayLanguage.English -> en.ifEmpty { ja }
        DisplayLanguage.Japanese -> ja.ifEmpty { en }
        DisplayLanguage.Both -> if (en == ja || ja.isEmpty()) en else if (en.isEmpty()) ja else "$en$SEPARATOR$ja"
    }

    /** The primary line for a two-line row: English in [DisplayLanguage.Both] and [DisplayLanguage.English], Japanese otherwise. */
    fun primary(language: DisplayLanguage): String = if (language == DisplayLanguage.Japanese) ja.ifEmpty { en } else en.ifEmpty { ja }

    companion object {
        fun same(text: String) = Bilingual(text, text)
    }
}
