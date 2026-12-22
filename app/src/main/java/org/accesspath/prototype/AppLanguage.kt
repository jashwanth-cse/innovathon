package org.accesspath.prototype

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage(val code: String, val speechTag: String, val nativeName: String, val promptName: String) {
    ENGLISH("en", "en-IN", "English", "English"),
    TAMIL("ta", "ta-IN", "தமிழ்", "Tamil"),
    HINDI("hi", "hi-IN", "हिन्दी", "Hindi");

    companion object {
        fun selected(context: Context): AppLanguage {
            val code = context.getSharedPreferences("accesspath_preferences", Context.MODE_PRIVATE).getString("language", "en")
            return entries.firstOrNull { it.code == code } ?: ENGLISH
        }
        fun set(context: Context, language: AppLanguage) {
            context.getSharedPreferences("accesspath_preferences", Context.MODE_PRIVATE).edit().putString("language", language.code).apply()
        }
        fun localized(context: Context): Context {
            val locale = Locale.forLanguageTag(selected(context).speechTag)
            val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
            return context.createConfigurationContext(configuration)
        }
    }
}
