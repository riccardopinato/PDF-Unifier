package com.example

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun PdfComparisonDialog(controller: PdfComparisonController) {
    val state = controller.state
    if (state == PdfComparisonState.Hidden) return
    AlertDialog(
        onDismissRequest = controller::dismiss,
        title = { Text(stringResource(R.string.compare_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.compare_scope))
                when (state) {
                    PdfComparisonState.Running -> {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.compare_loading))
                    }
                    is PdfComparisonState.Failed -> Text(stringResource(state.resource))
                    is PdfComparisonState.Result -> {
                        if (state.lines.isEmpty()) Text(stringResource(R.string.compare_equal_text))
                        else {
                            val removed = state.lines.count { it.kind == PdfDiffKind.REMOVED }
                            Text(stringResource(R.string.compare_counts, removed, state.lines.size - removed))
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                                items(state.lines) { line ->
                                    Column(Modifier.padding(vertical = 6.dp)) {
                                        Text(stringResource(
                                            if (line.kind == PdfDiffKind.REMOVED) R.string.compare_removed_line
                                            else R.string.compare_added_line, line.lineNumber
                                        ), style = MaterialTheme.typography.labelMedium)
                                        SelectionContainer { Text(line.text) }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                    PdfComparisonState.Hidden -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(onClick = controller::dismiss) {
                Text(stringResource(if (state == PdfComparisonState.Running) R.string.compare_cancel else R.string.compare_close))
            }
        }
    )
}
