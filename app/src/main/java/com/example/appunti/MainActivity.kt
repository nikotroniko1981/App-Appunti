package com.example.appunti

import android.Manifest
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val code = i?.data?.takeIf { it.scheme == "appunti" }?.getQueryParameter("code") ?: return
        Thread {
            val ok = Dropbox.finishLogin(this, code)
            runOnUiThread {
                Toast.makeText(this, if (ok) "Dropbox collegato" else "Collegamento a Dropbox non riuscito", Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App() {
    val c = LocalContext.current
    var screen by remember { mutableStateOf("list") }
    var editId by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    val back: () -> Unit = { screen = "list"; editId = null; version++ }
    BackHandler(enabled = screen != "list") { back() }

    when (screen) {
        "doc" -> NoteEditor(editId, back)
        "audio" -> AudioScreen(editId, back)
        "settings" -> SettingsScreen(back)
        else -> Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
            Text("Appunti", style = MaterialTheme.typography.headlineMedium)
            Row(
                Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(onClick = { editId = null; screen = "doc" }) { Text("Nuova nota") }
                FilledTonalButton(onClick = { editId = null; screen = "audio" }) { Text("Voce") }
                OutlinedButton(onClick = { screen = "settings" }) { Text("Dropbox") }
            }
            Text("Tocca per aprire o modificare, tieni premuto per eliminare", style = MaterialTheme.typography.bodySmall)
            val files = remember(version) { Store.list(c) }
            LazyVerticalGrid(
                GridCells.Adaptive(110.dp),
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(files) { f ->
                    val bmp = remember(f, version) { Store.thumb(f, 300) }
                    if (bmp != null) Image(
                        bmp.asImageBitmap(), null,
                        Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(14.dp)).background(Color.White)
                            .combinedClickable(
                                onClick = {
                                    val id = f.nameWithoutExtension
                                    editId = id
                                    screen = if (Store.audio(c, id).exists()) "audio" else "doc"
                                },
                                onLongClick = { Store.delete(c, f); version++ }
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun AudioScreen(id: String?, onDone: () -> Unit) {
    val c = LocalContext.current
    val rid = remember { id ?: System.currentTimeMillis().toString() }
    var recording by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    @Suppress("DEPRECATION")
    fun start() {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setOutputFile(Store.audio(c, rid).path)
        r.prepare()
        r.start()
        recorder = r
        recording = true
    }

    fun stop() {
        try { recorder?.stop() } catch (e: Exception) { }
        recorder?.release()
        recorder = null
        recording = false
        if (Store.audio(c, rid).exists()) Store.save(c, Store.audioBitmap(rid), null, rid)
    }

    fun stopPlay() { player?.release(); player = null; playing = false }

    fun play() {
        val p = MediaPlayer()
        p.setDataSource(Store.audio(c, rid).path)
        p.prepare()
        p.setOnCompletionListener { playing = false }
        p.start()
        player = p
        playing = true
    }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start()
    }

    DisposableEffect(Unit) {
        onDispose {
            try { recorder?.release() } catch (e: Exception) { }
            player?.release()
        }
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(onClick = onDone) { Text("Indietro") }
        Text(
            if (recording) "Registrazione in corso..." else if (Store.audio(c, rid).exists()) "Nota vocale salvata" else "Premi Registra per iniziare",
            style = MaterialTheme.typography.titleMedium
        )
        if (recording) {
            Button(onClick = { stop() }) { Text("Stop e salva") }
        } else {
            Button(onClick = {
                stopPlay()
                if (c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) start()
                else perm.launch(Manifest.permission.RECORD_AUDIO)
            }) { Text(if (Store.audio(c, rid).exists()) "Registra di nuovo" else "Registra") }
        }
        if (!recording && Store.audio(c, rid).exists()) {
            Button(onClick = { if (playing) stopPlay() else play() }) { Text(if (playing) "Ferma" else "Ascolta") }
        }
    }
}

@Composable
fun SettingsScreen(onDone: () -> Unit) {
    val c = LocalContext.current
    var key by remember { mutableStateOf(Dropbox.appKey(c)) }
    var status by remember { mutableStateOf(if (Dropbox.connected(c)) "Dropbox collegato" else "Dropbox non collegato") }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onDone) { Text("Indietro") }
        Text(status)
        OutlinedTextField(key, { key = it }, label = { Text("App key di Dropbox") }, singleLine = true)
        Button(onClick = { Dropbox.setAppKey(c, key); Dropbox.startLogin(c) }, enabled = key.isNotBlank()) { Text("Collega Dropbox") }
        Button(onClick = { status = "Invio in corso..."; Dropbox.syncAll(c) { m -> status = m } }) { Text("Invia tutti gli appunti a Dropbox") }
        Text("Ogni appunto salvato viene inviato in automatico: l'immagine della nota, il testo come .txt, i vocali come .m4a.")
        Text("Li trovi in Dropbox, nella cartella Apps, dentro la cartella con il nome della tua app.")
        val last = Dropbox.lastResult(c)
        if (last.isNotEmpty()) Text(last)
    }
}
