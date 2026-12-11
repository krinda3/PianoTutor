package com.javier.pianotutor

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.javier.pianotutor.midi.Song
import com.javier.pianotutor.ui.PlayerScreen
import com.javier.pianotutor.ui.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PianoTutorApp()
                }
            }
        }
    }
}

@Composable
private fun PianoTutorApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<PlayerState?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var folder by remember { mutableStateOf(savedFolder(context)) }
    var files by remember { mutableStateOf<List<MidiEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun open(uri: Uri) {
        scope.launch {
            message = null
            try {
                val song: Song = withContext(Dispatchers.IO) { loadSong(context, uri) }
                player = PlayerState(song)
            } catch (e: Exception) {
                message = e.message ?: "No se pudo leer el archivo"
            }
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) open(uri)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            saveFolder(context, uri)
            folder = uri
        }
    }

    LaunchedEffect(folder) {
        val f = folder ?: return@LaunchedEffect
        loading = true
        files = withContext(Dispatchers.IO) { listMidiFiles(context, f) }
        loading = false
    }

    val current = player
    if (current != null) {
        BackHandler { player = null }
        PlayerScreen(current, onBack = { player = null })
    } else {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("PianoTutor", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pickFile.launch(arrayOf("*/*")) }) { Text("Abrir archivo") }
                OutlinedButton(onClick = { pickFolder.launch(null) }) {
                    Text(if (folder == null) "Elegir carpeta" else "Cambiar carpeta")
                }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (folder != null) {
                Text(
                    if (loading) "Buscando MIDI…" else "Canciones en tu carpeta (${files.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!loading && files.isEmpty()) {
                    Text("No hay archivos .mid en esa carpeta.")
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(files) { f ->
                        Text(
                            f.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { open(f.uri) }.padding(vertical = 14.dp),
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text("Elige la carpeta donde guardas tus MIDI y la app recordará la elección.")
            }
        }
    }
}
