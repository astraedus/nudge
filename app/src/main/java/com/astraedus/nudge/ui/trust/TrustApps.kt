package com.astraedus.nudge.ui.trust

import android.icu.text.ListFormatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.ConfigurationCompat
import com.astraedus.nudge.data.repository.InstalledAppsRepository
import com.astraedus.nudge.data.repository.TrustSessionRepository
import com.astraedus.nudge.di.IoDispatcher
import com.astraedus.nudge.domain.trust.TrustSession
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/** An app as the session screens draw it: its name, and its icon already rasterised. */
@Immutable
data class TrustApp(val packageName: String, val label: String, val icon: ImageBitmap?)

/** Names and icons for the packages a session stores. */
class TrustAppResolver @Inject constructor(
    private val installedApps: InstalledAppsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun resolve(packages: List<String>): List<TrustApp> = withContext(ioDispatcher) {
        packages.map { pkg ->
            val icon = installedApps.resolveIcon(pkg)
            TrustApp(
                packageName = pkg,
                label = installedApps.resolveAppName(pkg),
                icon = runCatching { icon?.toBitmap(ICON_PX, ICON_PX)?.asImageBitmap() }.getOrNull()
            )
        }
    }

    private companion object {
        /** 28dp on the densest screens. */
        const val ICON_PX = 112
    }
}

/** A running session and how long it has left. */
data class RunningTrust(val session: TrustSession, val leftMs: Long)

/**
 * The running session, re-emitted whenever the minute it shows changes, and null as soon as none
 * runs. Writes the end down itself when the time runs out, so a screen is right even with the
 * accessibility service off.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TrustSessionRepository.runningWithTimeLeft(): Flow<RunningTrust?> = open.flatMapLatest { session ->
    flow {
        while (session != null) {
            val left = session.remainingMs(now())
            if (left <= 0) {
                settle()
                break
            }
            emit(RunningTrust(session, left))
            delay(((left - 1) % 60_000L + 1).coerceAtLeast(250L))
        }
        emit(null)
    }
}.distinctUntilChanged()

@Composable
fun TrustAppIcon(app: TrustApp, size: Dp) {
    if (app.icon != null) {
        Image(
            bitmap = app.icon,
            contentDescription = app.label,
            modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4))
        )
    } else {
        Icon(Icons.Default.Android, contentDescription = app.label, modifier = Modifier.size(size))
    }
}

/** "Twitter and Instagram", the way the reader's language joins a list. */
@Composable
@ReadOnlyComposable
fun joinedNames(names: List<String>): String {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    return ListFormatter.getInstance(locale).format(names)
}

/** The icons beside a receipt: enough to recognise it, never a second row. */
internal val RECEIPT_ICON = 24.dp
internal const val RECEIPT_ICONS_MAX = 6
