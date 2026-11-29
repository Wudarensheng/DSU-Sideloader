package vegabobo.dsusideloader.ui.cards.installation

import android.net.Uri
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import vegabobo.dsusideloader.R
import vegabobo.dsusideloader.ui.components.CardBox
import vegabobo.dsusideloader.ui.screen.home.InstallationCardState
import vegabobo.dsusideloader.ui.util.FilePicker
import vegabobo.dsusideloader.ui.util.launcherAcResult

@Composable
fun InstallationCard(
    uiState: InstallationCardState,
    modifier: Modifier = Modifier,
    minPercentageOfFreeStorage: String,
    onClickClear: () -> Unit,
    onClickInstall: () -> Unit,
    onClickRetryInstallation: () -> Unit,
    onClickUnmountSdCardAndRetry: () -> Unit,
    onClickSetSeLinuxPermissive: () -> Unit,
    onClickCancelInstallation: () -> Unit,
    onClickDiscardInstalledGsiAndInstall: () -> Unit,
    onClickDiscardDsu: () -> Unit,
    onClickRebootToDynOS: () -> Unit,
    onSelectFileSuccess: (Uri) -> Unit,
    onClickViewLogs: () -> Unit,
    onClickViewCommands: () -> Unit,
) {
    val context = LocalContext.current

    // Multiple insurance layers: ACTION_OPEN_DOCUMENT -> ACTION_GET_CONTENT
    // -> explicit known DocumentsUI packages. If the system really has no
    // usable SAF interface, a message is shown instead of crashing with
    // ActivityNotFoundException.
    val pickerCandidates = remember { FilePicker.openDocumentCandidates(FilePicker.gsiFileTypes()) }

    val launcherSelectFile = launcherAcResult(
        result = { onSelectFileSuccess(it) },
        onInvalidResult = { FilePicker.toast(context, R.string.file_picker_invalid_result) },
    )

    val textFieldInteraction = remember { MutableInteractionSource() }
    val isPressed = textFieldInteraction.collectIsPressedAsState().value

    LaunchedEffect(isPressed) {
        if (isPressed) {
            FilePicker.launch(
                launcher = launcherSelectFile,
                context = context,
                candidates = pickerCandidates,
            ) {
                FilePicker.toast(context, R.string.no_file_manager_available)
            }
        }
    }

    CardBox(
        cardTitle = stringResource(R.string.installation),
        addToggle = false,
        modifier = modifier,
    ) {
        InstallationCardStep(
            uiState = uiState,
            textFieldInteraction = textFieldInteraction,
            onClickClear = onClickClear,
            onClickInstall = onClickInstall,
            onClickRetryInstallation = onClickRetryInstallation,
            onClickUnmountSdCardAndRetry = onClickUnmountSdCardAndRetry,
            onClickSetSeLinuxPermissive = onClickSetSeLinuxPermissive,
            onClickCancelInstallation = onClickCancelInstallation,
            onClickDiscardInstalledGsiAndInstall = onClickDiscardInstalledGsiAndInstall,
            onClickDiscardDsu = onClickDiscardDsu,
            onClickRebootToDynOS = onClickRebootToDynOS,
            onClickViewLogs = onClickViewLogs,
            onClickViewCommands = onClickViewCommands,
            minPercentageOfFreeStorage = minPercentageOfFreeStorage,
        )
    }
}
