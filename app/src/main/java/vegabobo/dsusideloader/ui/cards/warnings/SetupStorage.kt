package vegabobo.dsusideloader.ui.cards.warnings

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import vegabobo.dsusideloader.R
import vegabobo.dsusideloader.ui.components.SimpleCard
import vegabobo.dsusideloader.ui.components.buttons.PrimaryButton
import vegabobo.dsusideloader.ui.util.FilePicker
import vegabobo.dsusideloader.ui.util.launcherAcResult

@Composable
fun SetupStorage(
    onSetupStorageSuccess: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val treeCandidates = remember { FilePicker.openTreeCandidates() }
    val launcherSetupStorage = launcherAcResult(
        result = { onSetupStorageSuccess(it) },
        onInvalidResult = { FilePicker.toast(context, R.string.file_picker_invalid_result) },
    )

    SimpleCard(
        modifier = Modifier.fillMaxWidth(),
        cardTitle = stringResource(id = R.string.setup_storage),
        text = stringResource(id = R.string.setup_storage_description),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            PrimaryButton(
                text = stringResource(id = R.string.setup),
                onClick = {
                    FilePicker.launch(
                        launcher = launcherSetupStorage,
                        context = context,
                        candidates = treeCandidates,
                    ) {
                        FilePicker.toast(context, R.string.no_file_manager_available)
                    }
                },
            )
        }
    }
}
