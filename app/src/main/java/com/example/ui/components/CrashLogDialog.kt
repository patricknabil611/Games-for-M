package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow

/**
 * Shown on next app launch whenever [com.example.diagnostics.CrashLogManager] detects
 * a saved `crash_last.txt` from a previous crash or caught ViewModel failure.
 */
@Composable
fun CrashLogDialog(
    crashLogText: String,
    onDismissAndDelete: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismissAndDelete) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, theme.chipLine),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 24.dp)
                .testTag("crash_log_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = theme.red
                    )
                    Text(
                        text = "The game crashed last time",
                        style = MaterialTheme.typography.titleLarge,
                        color = theme.surfaceText,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Text(
                    text = if (copied) {
                        "Full crash report copied to clipboard."
                    } else {
                        "Copy the error log below to share what happened, or dismiss to clear it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.surfaceMutedText
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = theme.surfaceVariant,
                    border = BorderStroke(1.dp, theme.chipLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                ) {
                    Text(
                        text = crashLogText.take(6000),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = theme.surfaceText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CartoonButton(
                        text = if (copied) "Copied!" else "Copy error",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("Games for M Crash Log", crashLogText)
                            )
                            copied = true
                        },
                        tag = "crash_dialog_copy_button",
                        icon = Icons.Filled.ContentCopy,
                        containerColor = theme.blue,
                        contentColor = theme.onPrimaryAction,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CartoonButton(
                        text = "Dismiss",
                        onClick = onDismissAndDelete,
                        tag = "crash_dialog_dismiss_button",
                        containerColor = theme.surfaceVariant,
                        contentColor = theme.surfaceText,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
