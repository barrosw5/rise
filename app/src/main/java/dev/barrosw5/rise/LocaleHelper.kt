package dev.barrosw5.rise

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

// The languages the user can choose. SYSTEM follows the phone.
enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    ENGLISH("en"),
    PORTUGUESE("pt");

    companion object {
        fun fromCode(code: String?): AppLanguage = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

// Gives a Context that reads texts, dates and numbers in the language chosen in the Profile.
object LocaleHelper {

    // Read straight from the preferences file: this runs very early (before the Application
    // finished starting), when the SettingsRepository object may not exist yet.
    fun savedLanguage(context: Context): AppLanguage =
        AppLanguage.fromCode(
            context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("language", null)
        )

    // "pt" or "en": the language the texts are really shown in (SYSTEM resolved)
    fun effectiveCode(context: Context): String =
        when (savedLanguage(context)) {
            AppLanguage.ENGLISH -> "en"
            AppLanguage.PORTUGUESE -> "pt"
            AppLanguage.SYSTEM ->
                if (Resources.getSystem().configuration.locales[0].language == "pt") "pt" else "en"
        }

    fun wrap(context: Context): Context {
        val locale = when (savedLanguage(context)) {
            AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.PORTUGUESE -> Locale.forLanguageTag("pt-PT")
            // The phone's own language (not the one we may have set before)
            AppLanguage.SYSTEM -> Resources.getSystem().configuration.locales[0]
        }
        // Dates (DateFormat) and numbers (DecimalFormat) follow the default locale
        Locale.setDefault(locale)

        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        return context.createConfigurationContext(configuration)
    }
}
