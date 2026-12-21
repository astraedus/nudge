package com.astraedus.nudge.ui.text

import android.content.Context
import com.astraedus.nudge.domain.text.UiText
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent

/**
 * Turns a [UiText] into the words the user reads, for the rare view model that must compare text
 * rather than only show it (Manage Apps' search matches a row by the title on screen, in the user's
 * language). Composables use [asString]; everything that only displays text keeps a [UiText].
 *
 * An interface so a JVM test can hand in the English (`testing/EnglishStrings`) without a Context.
 */
fun interface TextResolver {
    fun resolve(text: UiText): String
}

@Module
@InstallIn(SingletonComponent::class)
object TextResolverModule {

    /**
     * Reads the application's resources at each call, not once, so a per-app language change is
     * picked up by the next search.
     */
    @Provides
    fun textResolver(@ApplicationContext context: Context): TextResolver =
        TextResolver { it.resolve(context) }
}
