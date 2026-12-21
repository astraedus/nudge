package com.astraedus.nudge.ui.feedback

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.astraedus.nudge.BuildConfig
import com.astraedus.nudge.R

/**
 * Settings > Send feedback, and the last card of the recap: one text box, two ways to send it.
 * See [Feedback] for why it hands off to another app instead of sending anything itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var message by rememberSaveable { mutableStateOf("") }
    val noEmailApp = stringResource(R.string.feedback_no_email_app)
    val noBrowser = stringResource(R.string.feedback_no_browser)

    fun body() = Feedback.body(
        message = message,
        appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        androidRelease = Build.VERSION.RELEASE ?: "?",
        device = "${Build.MANUFACTURER} ${Build.MODEL}"
    )

    ModalBottomSheet(onDismissRequest = onDismiss) {
        FeedbackForm(
            message = message,
            onMessageChange = { message = it },
            onEmail = {
                if (open(context, Intent(Intent.ACTION_SENDTO, Uri.parse(Feedback.mailto(body()))), noEmailApp)) {
                    onDismiss()
                }
            },
            onGitHub = {
                if (open(context, Intent(Intent.ACTION_VIEW, Uri.parse(Feedback.issueUrl(body()))), noBrowser)) {
                    onDismiss()
                }
            }
        )
    }
}

/** The sheet's contents from plain state, for the screenshot gallery. */
@Composable
fun FeedbackForm(
    message: String,
    onMessageChange: (String) -> Unit,
    onEmail: () -> Unit,
    onGitHub: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
        Text(stringResource(R.string.feedback_title), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = message,
            onValueChange = onMessageChange,
            label = { Text(stringResource(R.string.feedback_message_label)) },
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onEmail, enabled = message.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.feedback_send_email))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onGitHub, enabled = message.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.feedback_post_github))
        }
    }
}

/** True when another app took the message; a phone with nothing to take it gets a toast. */
private fun open(context: Context, intent: Intent, missing: String): Boolean =
    try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, missing, Toast.LENGTH_LONG).show()
        false
    }
