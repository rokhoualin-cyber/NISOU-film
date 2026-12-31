package com.example.core.voice

import com.example.core.model.AppSection
import com.example.core.model.VoiceCommandAction

/**
 * Local multilingual (Arabic, French, English) voice command parser.
 * Works completely offline without any paid AI service or cloud API key.
 */
object VoiceCommandParser {

    fun parse(rawInput: String): VoiceCommandAction {
        val text = rawInput.trim().lowercase()
        if (text.isEmpty()) return VoiceCommandAction.Unknown(rawInput)

        // Direct section navigation intents (AR / FR / EN)
        val section = when {
            containsAny(text, "رياض", "sport", "football", "كرة", "match") -> AppSection.SPORTS
            containsAny(text, "أفلام", "فيلم", "movie", "film", "films") -> AppSection.MOVIES
            containsAny(text, "مسلسل", "series", "série", "séries") -> AppSection.SERIES
            containsAny(text, "مباشر", "قنوات", "live", "direct", "tv") -> AppSection.LIVE_TV
            containsAny(text, "nisou kids", "nisoukids", "نيسو كيدز") -> AppSection.NISOU_KIDS
            containsAny(text, "أطفال", "طفل", "kids", "enfant", "cartoon") -> AppSection.KIDS
            containsAny(text, "وثائق", "document", "discovery") -> AppSection.DOCUMENTARIES
            containsAny(text, "سينما", "cinema", "cinéma") -> AppSection.CINEMA
            containsAny(text, "عالم", "international", "world", "monde") -> AppSection.INTERNATIONAL
            containsAny(text, "عربي", "arab", "arabe") -> AppSection.ARABIC
            containsAny(text, "فرنس", "french", "français", "france") -> AppSection.FRENCH
            containsAny(text, "مفضل", "favorite", "favoris", "fav") -> AppSection.FAVORITES
            containsAny(text, "سجل", "history", "historique") -> AppSection.HISTORY
            containsAny(text, "متابعة", "continue", "reprendre", "resume") -> AppSection.CONTINUE_WATCHING
            containsAny(text, "تنزيل", "تحميل", "download", "télécharg") -> AppSection.DOWNLOADS
            containsAny(text, "اشتراك", "subscription", "abonnement") -> AppSection.SUBSCRIPTIONS
            containsAny(text, "إعداد", "اعداد", "setting", "paramètre", "parametre") -> AppSection.SETTINGS
            containsAny(text, "مساعد", "دعم", "help", "aide", "support") -> AppSection.HELP
            containsAny(text, "ذكي", "smart", "hub") -> AppSection.SMART_HUB
            containsAny(text, "رئيسي", "home", "accueil") -> AppSection.HOME
            else -> null
        }

        val isSearchIntent = containsAny(text, "ابحث", "بحث", "search", "cherch", "trouv", "find")
        if (isSearchIntent) {
            val cleaned = text
                .replace(Regex("^(ابحث عن|ابحث|بحث عن|بحث|search for|search|chercher|cherche|find|trouve)\\s*"), "")
                .trim()
            val langFilter = when {
                containsAny(cleaned, "عربي", "arabic", "arabe") -> "AR"
                containsAny(cleaned, "فرنس", "french", "français") -> "FR"
                containsAny(cleaned, "انجليز", "english", "anglais") -> "EN"
                else -> null
            }
            return if (cleaned.isNotEmpty()) {
                VoiceCommandAction.SearchQuery(cleaned, langFilter)
            } else {
                VoiceCommandAction.OpenSection(AppSection.SEARCH)
            }
        }

        if (section != null) return VoiceCommandAction.OpenSection(section)
        return VoiceCommandAction.SearchQuery(rawInput.trim())
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
