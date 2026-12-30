// The app's own words. The iPhone app has them in Localizable.xcstrings, and Android reads
// the same file, so that every translation is made once.

package com.trapnewz.rusttube

import android.content.Context
import java.util.Locale
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private var translations: Map<String, String> = emptyMap()
private var read: String? = null

fun readWords(context: Context) {
    val language = context.resources.configuration.locales[0]
    val name = when (language.language) {
        "fr" -> "fr"
        "zh" -> "zh-Hans"
        else -> "en"
    }
    // Turning the phone asks again, and the file is large.
    if (name == read) return
    read = name
    if (name == "en") return translate(emptyMap())
    fun load(file: String) = json.parseToJsonElement(context.assets.open(file).use { it.readBytes().decodeToString() }).jsonObject
    val shared = load("Localizable.xcstrings")["strings"]?.jsonObject.orEmpty().mapNotNull { (words, entry) ->
        val value = entry.jsonObject["localizations"]?.jsonObject?.get(name)?.jsonObject?.get("stringUnit")?.jsonObject?.get("value")
        value?.let { words to it.jsonPrimitive.content }
    }
    // What only Android says
    translate(shared.toMap() + load("words.json")[name]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content })
}

private fun translate(new: Map<String, String>) {
    translations = new
}

/** What isn't in the file stays as it is. */
fun said(words: String): String = translations[words] ?: words

/** For words with something in them: "%@" for words, "%lld" for whole numbers. */
fun said(words: String, vararg parts: Any): String {
    var next = 0
    return Regex("%(@|lld|%)").replace(said(words)) { if (it.value == "%%") "%" else parts.getOrNull(next++)?.toString().orEmpty() }
}

fun languageName(code: String): String = Locale.forLanguageTag(code).let { it.getDisplayName(it).replaceFirstChar { first -> first.uppercase() } }
