package com.example

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun PdfSendSizeLimitDialog(onPrepare: (Int) -> Unit, onClose: () -> Unit) {
    var selectedMb by rememberSaveable { mutableIntStateOf(5) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pdf_send_size_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(stringResource(R.string.pdf_send_size_choose))
                pdfSendSizeOptionsMb.forEach { mb ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                            selected = mb == selectedMb,
                            onClick = { selectedMb = mb },
                            role = Role.RadioButton,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = mb == selectedMb, onClick = null)
                        Text(stringResource(R.string.pdf_send_size_unit, mb))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPrepare(selectedMb) }) {
                Text(stringResource(R.string.pdf_send_size_prepare))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.info_close_button)) }
        },
    )
}

@Composable
internal fun PdfSendSizePreviewDialog(
    preview: PdfSendSizePreview,
    canSave: Boolean,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val report = preview.report
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pdf_send_size_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.pdf_send_size_stats,
                    report.beforeBytes, report.afterBytes, preview.limitBytes))
                Text(if (report.keptOriginal) stringResource(R.string.pdf_send_size_unchanged)
                    else stringResource(R.string.pdf_send_size_recompressed, report.optimizedImages))
                if (!preview.fits) Text(stringResource(R.string.pdf_send_size_limit_missed))
            }
        },
        confirmButton = {
            if (canSave) TextButton(onClick = onSave) {
                Text(stringResource(R.string.pdf_save_as))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.info_close_button)) }
        },
    )
}
