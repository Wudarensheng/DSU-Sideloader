package vegabobo.dsusideloader.core

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.apache.commons.compress.utils.IOUtils
import vegabobo.dsusideloader.util.FilenameUtils

/**
 * Application storage, now hardcoded to /sdcard/gsi/ds.
 *
 * Previously the user had to pick a folder through SAF (a DocumentsUI
 * dependency, one more interface that custom ROMs may not have). Now the
 * workspace is a fixed directory and the app grants itself "All files
 * access" through the privileged service (root/shizuku/system), so every
 * file operation is plain java.io on a real path:
 *
 *   /sdcard/gsi/ds (Environment.getExternalStorageDirectory()/gsi/ds)
 *
 * The GSI tooling convention of keeping images under /sdcard/gsi/ is
 * kept, with a private "ds" (DSU Sideloader) subfolder. If no privileged
 * channel exists (pure ADB mode), HomeViewModel asks the user to grant
 * the permission (settings page or adb command hint), and the very same
 * workspace is then usable.
 */
class StorageManager(
    private val appContext: Context,
    preferences: DataStore<Preferences>,
) {

    companion object {
        private const val GSI_FOLDER = "gsi"
        private const val WORKSPACE_FOLDER = "ds"

        fun workspaceDir(): File {
            return File(Environment.getExternalStorageDirectory(), "$GSI_FOLDER/$WORKSPACE_FOLDER")
        }
    }

    private val tag = "StorageManager"

    /**
     * Ensures the hardcoded workspace exists and is readable/writable.
     * Replaces the old persisted-URI (SAF) permission probing.
     */
    fun isStorageReady(): Boolean {
        val dir = workspaceDir()
        return runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) {
                return false
            }
            if (!dir.canRead() || !dir.canWrite()) {
                return false
            }
            val probe = File(dir, ".dsuhelper_probe")
            probe.writeBytes(byteArrayOf(0))
            probe.delete()
            true
        }.getOrElse {
            Log.w(tag, "Workspace ${dir.absolutePath} unusable: ${it.message}")
            false
        }
    }

    fun cleanWorkspaceFolder(deleteAlsoGzFile: Boolean) {
        val files = workspaceDir().listFiles() ?: return
        for (file in files) {
            if (deleteAlsoGzFile || !file.name.endsWith("gz")) {
                runCatching { file.delete() }
                    .onFailure { Log.w(tag, "Unable to delete ${file.name}: ${it.message}") }
            }
        }
    }

    fun createWorkspaceFile(filename: String): File {
        val dir = workspaceDir()
        if (!dir.isDirectory && !dir.mkdirs()) {
            throw IOException("Unable to create workspace directory: ${dir.absolutePath}")
        }
        return File(dir, filename)
    }

    private fun copyToWorkspace(inputFile: Uri): Uri {
        val target = createWorkspaceFile(getFilenameFromUri(inputFile))
        IOUtils.copy(openInputStream(inputFile), openOutputStream(Uri.fromFile(target)))
        return Uri.fromFile(target)
    }

    fun writeStringToFile(content: String, filename: String): String {
        val file = createWorkspaceFile(filename)
        file.writeBytes(content.toByteArray())
        return file.absolutePath
    }

    fun writeStringToExternalFileDir(content: String, filename: String): String {
        val externalFilesDir = appContext.getExternalFilesDir(null)
            ?: throw IOException("externalFilesDir cannot be null.")
        val newFile = File(externalFilesDir.absolutePath + "/$filename")
        if (newFile.exists()) {
            newFile.delete()
        }
        newFile.createNewFile()
        newFile.writeBytes(content.toByteArray())
        return newFile.absolutePath
    }

    fun writeStringToUri(content: String, uri: Uri): String {
        val outputStream = appContext.contentResolver.openOutputStream(uri)
            ?: throw IOException("Unable to open output stream for $uri")
        outputStream.write(content.toByteArray())
        outputStream.close()
        return FilenameUtils.getFilePath(uri, false).replace("file://", "")
    }

    fun readFileFromAssets(filename: String): String {
        return appContext.assets.open(filename).bufferedReader()
            .use { it.readText() }
    }

    fun getFilenameFromUri(uri: Uri): String {
        return FilenameUtils.queryName(appContext.contentResolver, uri)
    }

    fun getFilesizeFromUri(uri: Uri): Long {
        return FilenameUtils.getLengthFromFile(appContext, uri)
    }

    fun openInputStream(uri: Uri): InputStream {
        return appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream for $uri")
    }

    fun openOutputStream(uri: Uri): OutputStream {
        return appContext.contentResolver.openOutputStream(uri)
            ?: throw IOException("Unable to open output stream for $uri")
    }

    /**
     * Returns an uri that is safe to use for every installation mode:
     * readable by other processes and convertible to a real path.
     */
    fun getUriSafe(uri: Uri): Uri {
        if (isPathWrong(uri)) {
            return copyToWorkspace(uri)
        }
        return uri
    }

    private fun isPathWrong(uri: Uri): Boolean {
        // Workspace files (and any plain file uri) are directly usable now
        // that the app holds all files access.
        if (uri.scheme == "file") {
            return false
        }
        val path = uri.path ?: return true
        // MIUI's file manager returns "msf:" uris, and third-party file
        // managers (eg. Material Files) or MediaStore pickers return uris
        // backed by their own providers without a SAF "/document/"
        // segment. None of them can be converted to a real path nor read
        // by other processes, so copy the file into the app storage.
        return path.contains("msf:") || !path.contains("/document/")
    }
}
