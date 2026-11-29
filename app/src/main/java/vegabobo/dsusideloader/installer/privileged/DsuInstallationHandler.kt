package vegabobo.dsusideloader.installer.privileged

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.VolumeInfo
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vegabobo.dsusideloader.BuildConfig
import vegabobo.dsusideloader.model.Session
import vegabobo.dsusideloader.service.PrivilegedProvider

/**
 * Install images via DSU app
 * Supported modes are: Shizuku (as shell or root), root and system
 *
 * The system interfaces used here may simply not exist (com.android.dynsystem
 * removed/disabled by the ROM, dead privileged binder, denied calls). All of
 * this work happens on a background scope and every failure path reports
 * through the [onError] callback instead of throwing back to the UI and
 * crashing the app.
 */
open class DsuInstallationHandler(
    private val session: Session,
    private val context: Context,
    private val onError: (String) -> Unit = {},
) {

    companion object {
        private const val DSU_PACKAGE = "com.android.dynsystem"
        private const val DSU_VERIFICATION_ACTIVITY = "com.android.dynsystem.VerificationActivity"
        private const val DSU_START_INSTALL_ACTION = "android.os.image.action.START_INSTALL"
    }

    private val tag = this.javaClass.simpleName
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun startInstallation() {
        scope.launch {
            try {
                if (session.preferences.isUnmountSdCard) {
                    // Sdcard unmounting is best-effort: never abort the
                    // installation flow if the volume interface misbehaves.
                    runCatching { unmountSdTemporary() }
                        .onFailure { Log.w(tag, "Unable to temporary unmount sd: ${it.stackTraceToString()}") }
                }
                forwardInstallationToDSU()
            } catch (e: Throwable) {
                Log.e(tag, "Failed to forward installation to DSU: ${e.stackTraceToString()}")
                onError("Unable to start the system DSU installer: ${e.message}")
            }
        }
    }

    private fun isDsuInterfaceAvailable(): Boolean {
        return try {
            val info = context.packageManager.getPackageInfo(DSU_PACKAGE, 0)
            info.applicationInfo?.enabled ?: true
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * The hardcoded workspace (/sdcard/gsi/ds) yields plain file:// uris.
     * External processes cannot open those paths on their own (scoped
     * storage applies to them regardless of our all-files grant), so
     * convert them to a FileProvider uri owned by this app — combined with
     * FLAG_GRANT_READ_URI_PERMISSION the DSU app reads it through us,
     * exactly like it reads third-party picker uris.
     */
    private fun shareableFileUri(uri: Uri): Uri {
        if (uri.scheme != "file") {
            return uri
        }
        val file = uri.path?.let { File(it) } ?: return uri
        return runCatching {
            FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.provider",
                file,
            )
        }.getOrElse {
            Log.w(tag, "FileProvider refused ${file.absolutePath}: ${it.message}")
            uri
        }
    }

    private fun forwardInstallationToDSU() {
        if (!isDsuInterfaceAvailable()) {
            Log.e(tag, "$DSU_PACKAGE is missing or disabled on this system")
            onError(
                "The system DSU installer ($DSU_PACKAGE) is missing or disabled, " +
                    "try the built-in installer (root) or the ADB method.",
            )
            return
        }

        val userdataSize = session.userSelection.userSelectedUserdata
        val fileUri = session.dsuInstallation.uri
        val length = session.dsuInstallation.fileSize

        PrivilegedProvider.run(
            onFail = { onError("Privileged service is unavailable, cannot start DSU installer.") },
        ) {
            setDynProp()
            forceStopPackage(DSU_PACKAGE)

            val dynIntent = Intent()
            dynIntent.setClassName(DSU_PACKAGE, DSU_VERIFICATION_ACTIVITY)
            dynIntent.flags += Intent.FLAG_ACTIVITY_NEW_TASK
            dynIntent.action = DSU_START_INSTALL_ACTION
            dynIntent.data = shareableFileUri(fileUri)
            // Third-party file managers (eg. Material Files) return uris
            // backed by their own content providers; without propagating
            // the read grant the DSU app cannot open the selected file.
            dynIntent.flags += Intent.FLAG_GRANT_READ_URI_PERMISSION
            dynIntent.putExtra("KEY_USERDATA_SIZE", userdataSize)
            dynIntent.putExtra("KEY_SYSTEM_SIZE", length)

            Log.d(tag, "Starting DSU VerificationActivity: $dynIntent")
            runCatching { startActivity(dynIntent) }
                .onFailure {
                    Log.e(tag, "DSU VerificationActivity refused to start: ${it.stackTraceToString()}")
                    onError("DSU installer refused to start: ${it.message}")
                }
        }
    }

    private fun unmountSdTemporary() {
        val volumes: List<VolumeInfo> =
            PrivilegedProvider.getService().volumes
        val volumesUnmount: ArrayList<String> = ArrayList()
        for (volume in volumes)
            if (volume.id.contains("public")) {
                // PrivilegedProvider.run already guards/report exceptions via onFail
                PrivilegedProvider.run(onFail = { Log.w(tag, "Unable to unmount ${volume.id}") }) {
                    unmount(volume.id)
                }
                volumesUnmount.add(volume.id)
                Log.d(tag, "Volume unmounted: ${volume.id}")
            }
        if (volumesUnmount.size > 0) {
            scope.launch {
                delay(30 * 1000)
                for (volume in volumesUnmount) {
                    Log.d(tag, "Volume remounted: $volume")
                    PrivilegedProvider.run(onFail = { Log.w(tag, "Unable to remount $volume") }) {
                        mount(volume)
                    }
                }
            }
        }
    }
}
