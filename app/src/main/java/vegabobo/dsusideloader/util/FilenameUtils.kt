package vegabobo.dsusideloader.util

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import java.io.IOException

class FilenameUtils {

    companion object {
        private val tag = "FilenameUtils"

        /**
         * Append text to the end of all digits containing in a string
         * @param input String containing digits
         * @param textToAppend Text that will be appended
         * @return Formatted string, if there is no digits in "input", a empty string will be returned.
         */
        fun appendToDigitsToString(input: String, textToAppend: String): String {
            var newText = input.filter { it.isDigit() } + textToAppend
            if (newText == textToAppend) {
                newText = ""
            }
            return newText
        }

        /**
         * Tries to convert DocumentFile uri to real path
         * isn't guaranteed that will work with all kinds of path
         *
         * Malformed/unexpected uris (which some OEM file managers return)
         * are passed through untouched instead of crashing on split().
         */
        fun getFilePath(uri: Uri, addQuotes: Boolean = false): String {
            val input = uri.path ?: uri.toString()
            // The app workspace (/sdcard/gsi/ds) uses plain file uris:
            // their path already is the real path, only the historical
            // "file://" prefix has to be restored for the install script.
            if (uri.scheme == "file") {
                return quoteIfNeeded("file://$input", addQuotes)
            }
            val documentSplit = input.split("/document/")
            if (documentSplit.size < 2) {
                return quoteIfNeeded(input, addQuotes)
            }
            val safStorage = documentSplit[1].replace("/tree/", "")
            val storageSplit = safStorage.split(":")
            if (storageSplit.size < 2) {
                return quoteIfNeeded(input, addQuotes)
            }
            val path = storageSplit[1]
            if (path.contains("/storage/emulated")) {
                return if (addQuotes) "'file://'$path" else "file://$path"
            }
            return if (safStorage.contains("primary")) {
                val storagePath = "file:///storage/emulated/0/"
                val finalPath = "$storagePath$path"
                if (addQuotes) "'$finalPath'" else finalPath
            } else {
                val storagePath = "file:///storage/"
                val finalPath = storagePath + safStorage.replace(":", "/")
                if (addQuotes) "'$finalPath'" else finalPath
            }
        }

        private fun quoteIfNeeded(path: String, addQuotes: Boolean): String {
            return if (addQuotes) "'$path'" else path
        }

        /**
         * Queries the display name of an uri.
         *
         * Some file managers/providers don't implement
         * OpenableColumns.DISPLAY_NAME (or throw on query()); every
         * failure falls back to the uri path segment instead of
         * crashing with a NullPointerException.
         */
        fun queryName(resolver: ContentResolver, uri: Uri): String {
            runCatching {
                val returnCursor: Cursor? = resolver.query(uri, null, null, null, null)
                returnCursor?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) {
                            cursor.getString(nameIndex)?.let { return it }
                        }
                    }
                }
            }.onFailure { Log.w(tag, "queryName failed for $uri: ${it.message}") }
            return uri.lastPathSegment?.substringAfterLast('/')
                ?: uri.path?.substringAfterLast('/')
                ?: uri.toString()
        }

        fun getDigits(input: String): String {
            return appendToDigitsToString(input, "")
        }

        /**
         * Gets the file size of an uri, with fallbacks:
         * document provider metadata -> file descriptor metadata.
         * Only throws a (catchable) IOException if both fail.
         */
        fun getLengthFromFile(context: Context, uri: Uri): Long {
            val documentSize = runCatching {
                DocumentFile.fromSingleUri(context, uri)?.length()
            }.getOrNull()
            if (documentSize != null && documentSize > 0) {
                return documentSize
            }
            val descriptorSize = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.onFailure { Log.w(tag, "Unable to read size descriptor of $uri: ${it.message}") }
                .getOrNull()
            if (descriptorSize != null && descriptorSize > 0) {
                return descriptorSize
            }
            throw IOException("Unable to determine file size for: $uri")
        }
    }
}
