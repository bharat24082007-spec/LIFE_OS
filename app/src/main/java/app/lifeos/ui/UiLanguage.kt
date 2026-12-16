package app.lifeos.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.lifeos.data.InterfaceLanguage
import java.util.Locale

private val LocalLifeResources = compositionLocalOf<Resources?> { null }

internal fun localizedResources(context: Context, language: InterfaceLanguage): Resources {
    if (language.tag == null) return context.resources
    val copy = Configuration(context.resources.configuration)
    copy.setLocale(Locale.forLanguageTag(language.tag))
    return context.createConfigurationContext(copy).resources
}

@Composable
internal fun InterfaceStrings(language: InterfaceLanguage, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val resources = remember(context, language, config) { localizedResources(context, language) }
    CompositionLocalProvider(LocalLifeResources provides resources, content = content)
}

@Composable
internal fun uiText(id: Int): String = (LocalLifeResources.current ?: LocalContext.current.resources).getString(id)

@Composable
internal fun uiLocale(): Locale = (LocalLifeResources.current ?: LocalContext.current.resources).configuration.locales[0]
