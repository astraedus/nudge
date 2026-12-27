package com.astraedus.nudge.ui.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.ui.theme.NudgeTheme
import com.astraedus.nudge.ui.trust.RunningTrust
import com.astraedus.nudge.ui.trust.TrustReminderSheet
import com.astraedus.nudge.ui.trust.TrustSessionViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * "You're here to ...": a sheet over the app during a timed session (#261). Launched by the
 * accessibility service, on its timer or, in a long session, when one of the apps is opened.
 *
 * Not a block: it writes no `UsageEvent` and either button is available at once. Translucent, so the
 * app stays visible behind it; that is also why "Done?" is its own, opaque, activity.
 *
 * The session can run out while the sheet is up. The service then sees Nudge in front and leaves it
 * alone, so this screen moves on to "Done?" by itself.
 */
@AndroidEntryPoint
class TrustReminderActivity : ComponentActivity() {

    private val viewModel: TrustSessionViewModel by viewModels()
    private val sessionId get() = intent.getLongExtra(EXTRA_SESSION_ID, -1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.show(sessionId)
        setContent {
            NudgeTheme {
                var shown by remember { mutableStateOf<RunningTrust?>(null) }
                val notes by viewModel.notes.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    viewModel.running.collect { current -> if (current == null) openDone() else shown = current }
                }
                BackHandler { keepGoing() }
                shown?.let { current ->
                    TrustReminderSheet(
                        reason = current.session.reason,
                        leftMs = current.leftMs,
                        notes = notes,
                        note = viewModel.note,
                        onNoteChange = { viewModel.note = it },
                        onKeepGoing = ::keepGoing,
                        onDone = ::openDone
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.show(sessionId)
    }

    private fun keepGoing() = viewModel.saveNote(then = ::finish)

    private fun openDone() = viewModel.saveNote {
        if (!isFinishing) {
            startActivity(TrustDoneActivity.intent(this, sessionId, fromNudge = false))
            finish()
        }
    }

    companion object {
        private const val EXTRA_SESSION_ID = "trust_session_id"

        fun intent(context: Context, sessionId: Long): Intent =
            Intent(context, TrustReminderActivity::class.java)
                .putExtra(EXTRA_SESSION_ID, sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
