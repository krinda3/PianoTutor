package com.javier.pianotutor

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.javier.pianotutor.midi.MidiParser
import com.javier.pianotutor.midi.Song

data class MidiEntry(val name: String, val uri: Uri)

private const val PREFS = "pianotutor"
private const val KEY_FOLDER = "folder_uri"

fun savedFolder(context: Context): Uri? =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FOLDER, null)?.let(Uri::parse)

fun saveFolder(context: Context, uri: Uri) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FOLDER, uri.toString()).apply()
}

fun displayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) return c.getString(0) ?: "MIDI"
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "MIDI"
}

fun loadSong(context: Context, uri: Uri): Song {
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("No se pudo abrir el archivo")
    val title = displayName(context, uri).substringBeforeLast('.')
    return MidiParser.parse(bytes, title)
}

/** Lista los .mid/.midi de una carpeta (SAF) y sus subcarpetas. */
fun listMidiFiles(context: Context, treeUri: Uri): List<MidiEntry> {
    val result = mutableListOf<MidiEntry>()
    val resolver = context.contentResolver
    fun walk(docId: String, depth: Int) {
        if (depth > 6 || result.size >= 1000) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        runCatching {
            resolver.query(children, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, depth + 1)
                    } else if (name.endsWith(".mid", true) || name.endsWith(".midi", true)) {
                        result += MidiEntry(name, DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
                    }
                }
            }
        }
    }
    walk(DocumentsContract.getTreeDocumentId(treeUri), 0)
    return result.sortedBy { it.name.lowercase() }
}
