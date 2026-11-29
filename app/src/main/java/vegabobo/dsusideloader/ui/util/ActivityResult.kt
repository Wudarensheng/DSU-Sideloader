package vegabobo.dsusideloader.ui.util

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/**
 * Activity result launcher used for file manager (SAF) calls.
 *
 * Result handling is defensive on purpose: the previous implementation
 * (`it.data!!.data!!`) crashed whenever a file manager returned
 * RESULT_OK with a null data intent or a null uri, which happens on
 * several OEM builds (HyperOS/MIUI included). Now the uri is extracted
 * through [FilePicker.uriFromResult] (multi-source fallback) and, when
 * nothing valid is found, [onInvalidResult] is invoked instead.
 */
@Composable
fun launcherAcResult(
    result: (Uri) -> Unit,
    onInvalidResult: () -> Unit = {},
): ManagedActivityResultLauncher<Intent, ActivityResult> {
    return rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK) {
            return@rememberLauncherForActivityResult
        }
        val uri = FilePicker.uriFromResult(activityResult)
        if (uri == null) {
            onInvalidResult()
        } else {
            result(uri)
        }
    }
}
