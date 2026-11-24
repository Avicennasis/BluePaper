package com.avicennasis.bluepaper.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun PrintDialog(
    progress: PrintProgress,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!progress.isPrinting) onDismiss() },
        title = {
            Text(
                when {
                    progress.isPrinting -> if (progress.sentOnly) "Sending..." else "Printing..."
                    progress.error != null -> "Print Error"
                    progress.sentOnly -> "Sent"
                    else -> "Print Complete"
                }
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                when {
                    progress.isPrinting -> {
                        LinearProgressIndicator(
                            progress = { if (progress.total > 0) progress.completed.toFloat() / progress.total else 0f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(if (progress.sentOnly) "Sending to the printer..." else "Page ${progress.completed} of ${progress.total}")
                    }
                    progress.error != null -> {
                        Text(progress.error, color = MaterialTheme.colorScheme.error)
                    }
                    // A TSPL printer can't say whether labels came out, only that it took the job.
                    progress.sentOnly -> {
                        Text(if (progress.total == 1) "Sent 1 label to the printer." else "Sent ${progress.total} labels to the printer.")
                    }
                    else -> {
                        Text("All ${progress.total} labels printed successfully.")
                    }
                }
            }
        },
        confirmButton = {
            if (!progress.isPrinting) {
                TextButton(onClick = onDismiss) {
                    Text("OK")
                }
            }
        },
        dismissButton = {
            if (progress.isPrinting) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}
