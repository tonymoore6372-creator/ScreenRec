@file:OptIn(ExperimentalMaterial3Api::class)

package com.bongiemahn.screenrec

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ScreenRecTheme {
                ScreenRecApp()
            }
        }
    }
}

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

@Composable
fun ScreenRecApp() {
    val ctx = LocalContext.current
    val recording by RecState.recording.collectAsState()
    val startedAt by RecState.startedAt.collectAsState()
    val savedTick by RecState.savedTick.collectAsState()
    val error by RecState.error.collectAsState()

    var audio by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var recordings by remember { mutableStateOf(listOf<Rec>()) }
    val snackbar = remember { SnackbarHostState() }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        audio = granted
        if (!granted) {
            Toast.makeText(ctx, "Microphone permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            val i = Intent(ctx, ScreenRecordService::class.java).apply {
                action = ScreenRecordService.ACTION_START
                putExtra(ScreenRecordService.EXTRA_CODE, res.resultCode)
                putExtra(ScreenRecordService.EXTRA_DATA, data)
                putExtra(ScreenRecordService.EXTRA_AUDIO, audio)
                putExtra(ScreenRecordService.EXTRA_SCALE, scale)
            }
            ContextCompat.startForegroundService(ctx, i)
            Toast.makeText(ctx, "Recording starts in 3 seconds…", Toast.LENGTH_SHORT).show()
            (ctx as? Activity)?.moveTaskToBack(true)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(savedTick) {
        recordings = withContext(Dispatchers.IO) { Recordings.load(ctx) }
    }

    LaunchedEffect(recording, startedAt) {
        while (recording) {
            elapsed = System.currentTimeMillis() - startedAt
            delay(500)
        }
        elapsed = 0L
    }

    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it)
            RecState.error.value = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { Footer() }
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "ScreenRec",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            fmtTime(elapsed),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Light,
                            color = if (recording) RecRed else MaterialTheme.colorScheme.onSurface
                        )
                        Box(Modifier.padding(vertical = 18.dp)) {
                            RecordButton(recording) {
                                if (recording) {
                                    ctx.startService(
                                        Intent(ctx, ScreenRecordService::class.java)
                                            .setAction(ScreenRecordService.ACTION_STOP)
                                    )
                                } else {
                                    val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
                                    projectionLauncher.launch(mpm.createScreenCaptureIntent())
                                }
                            }
                        }
                        Text(
                            if (recording) "Tap to stop" else "Tap to start recording",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider(Modifier.padding(vertical = 16.dp))

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Record microphone", color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    "Adds your voice to the video",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = audio,
                                enabled = !recording,
                                onCheckedChange = { want ->
                                    if (!want) {
                                        audio = false
                                    } else if (ContextCompat.checkSelfPermission(
                                            ctx, Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                    ) {
                                        audio = true
                                    } else {
                                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            )
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Quality",
                                Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            listOf("Full" to 1f, "75%" to 0.75f, "50%" to 0.5f).forEach { (label, v) ->
                                FilterChip(
                                    selected = scale == v,
                                    enabled = !recording,
                                    onClick = { scale = v },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "Recordings",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            if (recordings.isEmpty()) {
                item {
                    Text(
                        "No recordings yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(recordings, key = { it.id }) { rec ->
                    RecordingRow(
                        rec = rec,
                        onDelete = {
                            if (Recordings.delete(ctx, rec)) {
                                recordings = recordings.filterNot { it.id == rec.id }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordButton(recording: Boolean, onClick: () -> Unit) {
    val inner by animateDpAsState(if (recording) 40.dp else 78.dp, label = "inner")
    val corner by animateDpAsState(if (recording) 10.dp else 40.dp, label = "corner")
    Box(
        modifier = Modifier
            .size(112.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(inner)
                .background(RecRed, RoundedCornerShape(corner))
        )
    }
}

@Composable
private fun RecordingRow(rec: Rec, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val date = remember(rec.addedSec) {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(rec.addedSec * 1000))
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    rec.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "$date · ${Formatter.formatShortFileSize(ctx, rec.size)} · ${fmtTime(rec.durationMs)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = {
                val i = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(rec.uri, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    ctx.startActivity(i)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(ctx, "No video player found", Toast.LENGTH_SHORT).show()
                }
            }) {
                Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = {
                val i = Intent(Intent.ACTION_SEND)
                    .setType("video/mp4")
                    .putExtra(Intent.EXTRA_STREAM, rec.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                ctx.startActivity(Intent.createChooser(i, "Share recording"))
            }) {
                Icon(Icons.Default.Share, "Share", tint = MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, "Delete", tint = RecRed)
            }
        }
    }
}

@Composable
private fun Footer() {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "@bongiemahn",
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
