package vegabobo.dsusideloader.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
 * Instead, callers provide an ordered chain of candidate intents. Each
 * candidate is only used if it actually resolves on the device, every
 * launch attempt is guarded, and when all candidates are exhausted an
 * error callback is invoked, so the UI shows a message instead of dying.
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
     * Ordered candidates to pick a readable file:
     * ACTION_OPEN_DOCUMENT -> ACTION_GET_CONTENT (some OEM file managers
     * only implement the latter) -> explicit documentsui package targets.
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

    // System chooser is preferred for implicit intents (better UX and it
    // shows every handler the user installed); package-restricted
    // candidates are launched directly.
    private fun wrapInChooserIfImplicit(intent: Intent): Intent {
        if (intent.component != null || intent.`package` != null) {
            return intent
        }
        return Intent.createChooser(intent, null)
    }

    private fun describe(intent: Intent): String {
        val target = intent.component ?: intent.`package` ?: "implicit"
        return "${intent.action} [$target]"
    }

    /**
     * Tries to launch the candidates in order. Implicit candidates are
     * wrapped in a system chooser (better UX, and it hides which backend
     * answered), package-restricted candidates are launched directly.
     *
     * Returns true if some file picker was launched; if every candidate
     * fails/unresolvable, [onNoFileManager] is invoked and false returned
     * (no exception ever reaches the caller).
     */
    fun launch(
        launcher: ManagedActivityResultLauncher<Intent, ActivityResult>,
        context: Context,
        candidates: List<Intent>,
        onNoFileManager: () -> Unit,
    ): Boolean {
        val packageManager = context.packageManager
        for (candidate in candidates) {
            if (candidate.resolveActivity(packageManager) == null) {
                Log.d(tag, "No handler available for: ${describe(candidate)}")
                continue
            }
            val toLaunch = wrapInChooserIfImplicit(candidate)
            try {
                launcher.launch(toLaunch)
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
