package dev.neki

import java.util.Locale

internal enum class Engine(val title: String) {
    ML("Google ML Kit (офлайн)"), SYSTEM("Система"), DEEPL("DeepL")
}

internal enum class TranslationPage { SOURCE, TARGET, PACKAGES, ENGINES, INFO, ACTIONS }

// Stable text languages supported by the existing DeepL integration.
internal val deepLanguages = "ar bg cs da de el en es et fi fr hu id it ja ko lt lv nb nl pl pt ro ru sk sl sv tr uk zh".split(" ").toSet()

internal fun languageTitle(tag: String): String =
    Locale.forLanguageTag(tag).getDisplayName(Locale.forLanguageTag("ru")).replaceFirstChar { it.uppercase() }.ifBlank { tag }

internal data class Direction(val from: String,val to: String) {
    constructor(from: Language,to: Language): this(from.code,to.code)
    fun swap() = Direction(to,from)
    fun choose(source: Boolean,language: Language) = choose(source,language.code)
    fun choose(source: Boolean,language: String) = when {
        source && language == to || !source && language == from -> swap()
        source -> copy(from = language)
        else -> copy(to = language)
    }
    val code get() = "$from:$to"
    // English is the pivot, not a separately downloadable language model.
    fun required() = setOf(from,to) - "en"

    companion object {
        fun load(raw: String?,current: Language,available: Set<String> = emptySet()): Direction {
            fun valid(tag: String?) = tag != null && tag.isNotBlank() && (available.isEmpty() || tag in available)
            val first = listOfNotNull(raw?.substringBefore(':'),current.code,"ru","en").firstOrNull(::valid)
                ?: available.first()
            val second = listOfNotNull(raw?.substringAfter(':'),"en","ru").firstOrNull { it != first && valid(it) }
                ?: available.first { it != first }
            return Direction(first,second)
        }
    }
}

internal interface ModelProvider {
    val badge: Int? get() = null
    val darkBadge: Int? get() = badge
    fun errorCode(error: Throwable): Int? = null
    val languages: Set<String>
    suspend fun installed(): Set<String>
    suspend fun download(code: String,wifi: Boolean)
    suspend fun delete(code: String)
    suspend fun translate(pair: Direction,input: String): String
}

internal fun missingModels(pair: Direction,supported: Set<String>,installed: Set<String>): Set<String> {
    if (pair.from == pair.to || pair.from !in supported || pair.to !in supported)
        throw TranslationError("Выберите два поддерживаемых языка.")
    return pair.required() - installed
}
