package vegabobo.dsusideloader.ui.sdialogs

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import vegabobo.dsusideloader.R
import vegabobo.dsusideloader.ui.cards.LogcatCard
import vegabobo.dsusideloader.ui.components.CustomBottomSheet
import vegabobo.dsusideloader.ui.components.buttons.PrimaryButton
import vegabobo.dsusideloader.ui.util.FilePicker
import vegabobo.dsusideloader.ui.util.launcherAcResult

@Composable
fun ViewLogsBottomSheet(
    logs: String,
    onClickSaveLogs: (Uri) -> Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val logsSavedText = stringResource(id = R.string.saved_logs)
    val saveLogsFailedText = stringResource(id = R.string.save_logs_failed)
    val createDocumentCandidates = remember {
        FilePicker.createDocumentCandidates("logs", "text/plain")
    }

    val saveLogsResult = launcherAcResult(
        result = {
            if (onClickSaveLogs(it)) {
                Toast.makeText(context, logsSavedText, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, saveLogsFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onInvalidResult = { FilePicker.toast(context, R.string.file_picker_invalid_result) },
    )

    CustomBottomSheet(
        title = stringResource(id = R.string.installation_logs),
        icon = Icons.Outlined.Description,
        onDismiss = onDismiss,
    ) {
        LogcatCard(logs = logs)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            Spacer(modifier = Modifier.weight(1F))
            PrimaryButton(
                text = stringResource(id = R.string.save_logs),
                onClick = {
                    FilePicker.launch(
                        launcher = saveLogsResult,
                        context = context,
                        candidates = createDocumentCandidates,
                    ) {
                        FilePicker.toast(context, R.string.no_file_manager_available)
                    }
                },
            )
        }
    }
}
