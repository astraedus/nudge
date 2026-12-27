package com.astraedus.nudge.ui.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.astraedus.nudge.MainActivity
import com.astraedus.nudge.R
import com.astraedus.nudge.ui.components.rule.MirrorCameraNote
import com.astraedus.nudge.ui.components.rule.rememberMirrorCameraAccess
import com.astraedus.nudge.ui.theme.NudgeTheme
import com.astraedus.nudge.ui.trust.ReceiptPhoto
import com.astraedus.nudge.ui.trust.TakePhoto
import com.astraedus.nudge.ui.trust.TrustDoneContent
import com.astraedus.nudge.ui.trust.TrustDoneState
import com.astraedus.nudge.ui.trust.TrustSessionViewModel
import com.astraedus.nudge.ui.widget.WidgetDeepLink
import dagger.hilt.android.AndroidEntryPoint

/**
 * "Done?": the end of a timed session (#261). Opening it ENDS the session if it still runs, so every
 * "I'm done" button only has to open this.
 *
 * It comes up over the app when the time runs out there, and from Nudge's own screens. Over an app,
 * every way out goes home: what is underneath is blocked again. From Nudge it goes back to Nudge.
 *
 * Opaque like the block screens, so the app underneath stops playing. `singleTask`, not
 * `singleInstance` like them, because it asks for the camera permission and that dialog is an
 * activity that has to open in this one's task.
 */
@AndroidEntryPoint
class TrustDoneActivity : ComponentActivity() {

    private val viewModel: TrustSessionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.show(intent.getLongExtra(EXTRA_SESSION_ID, -1L))
        setContent {
            NudgeTheme {
                val state by viewModel.done.collectAsStateWithLifecycle()
                BackHandler { save() }
                state?.let { Done(it) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.show(intent.getLongExtra(EXTRA_SESSION_ID, -1L))
    }

    @Composable
    private fun Done(state: TrustDoneState) {
        val camera = rememberMirrorCameraAccess()
        var cameraWanted by rememberSaveable { mutableStateOf(false) }

        if (cameraWanted && camera.granted) {
            TakePhoto(
                onTaken = {
                    cameraWanted = false
                    viewModel.setPhoto(it)
                },
                onFailed = {
                    cameraWanted = false
                    Toast.makeText(this, R.string.trust_camera_failed, Toast.LENGTH_LONG).show()
                },
                onClose = { cameraWanted = false }
            )
            return
        }
        TrustDoneContent(
            state = state.copy(offerPhoto = state.offerPhoto && packageManager.hasSystemFeature(CAMERA_ANY)),
            note = viewModel.note,
            onNoteChange = { viewModel.note = it },
            onAddNote = viewModel::addNote,
            onTakePhoto = {
                cameraWanted = true
                camera.requestIfNeeded()
            },
            onRemovePhoto = viewModel::removePhoto,
            onSave = ::save,
            onNeedLonger = {
                viewModel.answer {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .putExtra(WidgetDeepLink.EXTRA_ROUTE, WidgetDeepLink.ROUTE_TRUST)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    finish()
                }
            },
            cameraNote = {
                if (camera.blocked) MirrorCameraNote(camera, text = stringResource(R.string.trust_camera_off))
            },
            photo = state.photo?.let { file -> { ReceiptPhoto(file) } }
        )
    }

    private fun save() = viewModel.answer {
        if (!intent.getBooleanExtra(EXTRA_FROM_NUDGE, false)) {
            startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
    }

    companion object {
        private const val EXTRA_SESSION_ID = "trust_session_id"
        private const val EXTRA_FROM_NUDGE = "trust_from_nudge"
        private const val CAMERA_ANY = "android.hardware.camera.any"

        fun intent(context: Context, sessionId: Long, fromNudge: Boolean): Intent =
            Intent(context, TrustDoneActivity::class.java)
                .putExtra(EXTRA_SESSION_ID, sessionId)
                .putExtra(EXTRA_FROM_NUDGE, fromNudge)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
