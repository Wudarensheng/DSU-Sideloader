package vegabobo.dsusideloader.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.result.ActivityResult
import androidx.annotation.StringRes

/**
 * File manager (SAF) invocation helper with multiple layers of fallbacks.
 *
 * Custom ROMs (HyperOS/MIUI, stripped AOSP builds, GSI images) may ship
 * without DocumentsUI, ship it disabled, or have file managers which
 * return malformed result intents. The previous approach launched one
 * hardcoded intent: on devices without a usable interface that crashed
 * the app with ActivityNotFoundException (or with a NullPointerException
 * inside the result callback).
 *
 * Instead, callers provide an ordered chain of candidate intents. The
 * system is first asked (PackageManager) which apps actually offer the
 * file-management interface, and the system chooser is used to connect
 * to them (no file manager is invoked directly on the happy path).
 * Direct, package-restricted launches are only a guarded last resort,
 * and when everything is exhausted an error callback is invoked, so the
 * UI shows a message instead of dying.
 */
object FilePicker {

    private val tag = "FilePicker"

    // DocumentsUI implementations known on AOSP/GMS/OEM based ROMs.
    private val documentsUiClients = arrayOf(
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.filemanager",
        "com.miui.filemanager",
        // Material Files (github.com/zhanghai/MaterialFiles): its
        // FileListActivity handles OPEN_DOCUMENT/GET_CONTENT/CREATE_DOCUMENT
        // and returns persistable FileProvider uris. It doesn't implement
        // OPEN_DOCUMENT_TREE, so that candidate is simply skipped by the
        // resolve check in the tree chain.
        "me.zhanghai.android.files",
    )

    fun gsiFileTypes(): Array<String> {
        return arrayOf(
            "application/gzip",
            "application/x-gzip",
            "application/x-xz",
            "application/zip",
            "application/octet-stream",
        )
    }

    /**
     * Ordered candidates to pick a readable file. The first (implicit)
     * entries are handled system-mediated (query + chooser), the
     * package-scoped ones are only ever used as last resort.
     */
    fun openDocumentCandidates(mimetypes: Array<String>): List<Intent> {
        val candidates = arrayListOf<Intent>()
        candidates += buildPickIntent(Intent.ACTION_OPEN_DOCUMENT, mimetypes)
        candidates += buildPickIntent(Intent.ACTION_GET_CONTENT, mimetypes)
        for (client in documentsUiClients) {
            candidates += buildPickIntent(Intent.ACTION_OPEN_DOCUMENT, mimetypes).setPackage(client)
        }
        return candidates
    }

    /**
     * Ordered candidates to pick a folder tree (application storage).
     */
    fun openTreeCandidates(): List<Intent> {
        val candidates = arrayListOf<Intent>()
        candidates += Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        for (client in documentsUiClients) {
            candidates += Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).setPackage(client)
        }
        return candidates
    }

    /**
     * Ordered candidates to create (save) a file through a document provider.
     */
    fun createDocumentCandidates(title: String, mimetype: String): List<Intent> {
        val base = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimetype
            putExtra(Intent.EXTRA_TITLE, title)
        }
        val candidates = arrayListOf<Intent>()
        candidates += base
        for (client in documentsUiClients) {
            candidates += Intent(base).setPackage(client)
        }
        return candidates
    }

    private fun buildPickIntent(action: String, mimetypes: Array<String>): Intent {
        return Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimetypes)
        }
    }

    private fun isImplicit(intent: Intent): Boolean {
        return intent.component == null && intent.`package` == null
    }

    private fun describe(intent: Intent): String {
        val target = intent.component ?: intent.`package` ?: "implicit"
        return "${intent.action} [$target]"
    }

    /**
     * System-mediated layer: instead of invoking a file manager directly,
     * ask the system interface (PackageManager.queryIntentActivities)
     * which apps actually provide a file-management (SAF) interface for
     * this request, and if any exist, hand the request to the system
     * chooser so the system connects to the file manager.
     *
     * Returns false when the system knows no file-management app, or when
     * the system chooser itself cannot start (broken on some ROMs).
     */
    @Suppress("DEPRECATION")
    private fun launchViaSystemPicker(
        launcher: ManagedActivityResultLauncher<Intent, ActivityResult>,
        context: Context,
        request: Intent,
    ): Boolean {
        val handlers = runCatching {
            context.packageManager.queryIntentActivities(
                request,
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        }.getOrNull()
        if (handlers.isNullOrEmpty()) {
            Log.d(tag, "System reports no file-management app for: ${describe(request)}")
            return false
        }
        Log.d(
            tag,
            "System file-management providers found: " +
                handlers.joinToString { it.activityInfo?.packageName ?: "unknown" },
        )
        return try {
            launcher.launch(Intent.createChooser(request, null))
            true
        } catch (e: Throwable) {
            Log.w(tag, "System chooser refused to start: ${e.message}")
            false
        }
    }

    /**
     * Tries the candidates with multiple insurance layers.
     *
     * Layer 1 (system-mediated): for every implicit candidate, the system
     * is asked for apps offering the file-management interface and, when
     * they exist, the system chooser is launched to connect to them — no
     * specific file manager is invoked directly.
     *
     * Layer 2 (direct targeting, last resort): only reached when every
     * system-mediated attempt failed (typically because the ROM ships a
     * broken/disabled chooser while a DocumentsUI client still works);
     * package-restricted candidates are then launched one by one.
     *
     * Returns true if some file picker was launched; otherwise
     * [onNoFileManager] is invoked (no exception ever reaches the caller).
     */
    fun launch(
        launcher: ManagedActivityResultLauncher<Intent, ActivityResult>,
        context: Context,
        candidates: List<Intent>,
        onNoFileManager: () -> Unit,
    ): Boolean {
        val packageManager = context.packageManager

        for (candidate in candidates) {
            if (!isImplicit(candidate)) {
                continue
            }
            if (launchViaSystemPicker(launcher, context, candidate)) {
                return true
            }
        }

        for (candidate in candidates) {
            if (isImplicit(candidate)) {
                continue
            }
            if (candidate.resolveActivity(packageManager) == null) {
                Log.d(tag, "No handler available for: ${describe(candidate)}")
                continue
            }
            try {
                launcher.launch(candidate)
                return true
            } catch (e: ActivityNotFoundException) {
                Log.w(tag, "Activity not found for: ${describe(candidate)}")
            } catch (e: Throwable) {
                Log.w(tag, "Unable to launch: ${describe(candidate)} (${e.message})")
            }
        }

        Log.e(tag, "Every file picker candidate failed, no SAF interface available.")
        onNoFileManager()
        return false
    }

    /**
     * Null-safe uri extraction from a file manager result.
     *
     * Not every file manager sets `data.uri` on RESULT_OK: OEM builds may
     * return a null data intent, or put the uri inside extras/clipData.
     * Returns null when nothing usable is found so the caller can show a
     * message instead of crashing on `!!`.
     */
    @Suppress("DEPRECATION")
    fun uriFromResult(result: ActivityResult): Uri? {
        val data = result.data ?: return null
        data.data?.let { return it }
        runCatching { data.getParcelableExtra<Uri>("uri") }.getOrNull()?.let { return it }
        runCatching { data.clipData?.getItemAt(0)?.uri }.getOrNull()?.let { return it }
        runCatching {
            when (val stream = data.extras?.get(Intent.EXTRA_STREAM)) {
                is Uri -> stream
                is String -> Uri.parse(stream)
                else -> null
            }
        }.getOrNull()?.let { return it }
        runCatching {
            val raw = data.dataString
            if (!raw.isNullOrEmpty() && (raw.startsWith("content://") || raw.startsWith("file://"))) {
                Uri.parse(raw)
            } else {
                null
            }
        }.getOrNull()?.let { return it }
        return null
    }

    fun toast(context: Context, @StringRes resId: Int) {
        Toast.makeText(context, resId, Toast.LENGTH_LONG).show()
    }
}
