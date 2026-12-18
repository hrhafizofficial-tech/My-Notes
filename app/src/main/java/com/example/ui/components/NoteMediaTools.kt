package com.example.ui.components

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun isAudioMemoFile(nameOrPath: String, mimeType: String = ""): Boolean {
    val ext = nameOrPath.substringAfterLast('.', "").lowercase()
    return mimeType.startsWith("audio/") || ext in setOf("m4a", "mp3", "aac", "wav", "ogg", "3gp")
}

fun formatDurationSeconds(totalSeconds: Int): String {
    val mins = totalSeconds.coerceAtLeast(0) / 60
    val secs = totalSeconds.coerceAtLeast(0) % 60
    return "%02d:%02d".format(Locale.US, mins, secs)
}

class VoiceMemoRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(): Result<File> {
        return runCatching {
            stopRecording()
            val dir = File(context.filesDir, "note_audio").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "VoiceMemo_$stamp.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = mr
            currentFile = outFile
            outFile
        }.onFailure {
            releaseInternal()
            currentFile?.delete()
            currentFile = null
        }
    }

    fun stopRecording(): File? {
        val mr = recorder ?: return null
        val file = currentFile
        recorder = null
        currentFile = null
        return try {
            mr.stop()
            mr.release()
            file?.takeIf { it.exists() && it.length() > 0L }
        } catch (_: Exception) {
            runCatching { mr.release() }
            runCatching { file?.delete() }
            null
        }
    }

    fun cancelRecording() {
        val file = currentFile
        releaseInternal()
        runCatching { file?.delete() }
        currentFile = null
    }

    private fun releaseInternal() {
        val mr = recorder
        recorder = null
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
    }
}

object OfflineTextRecognizer {
    suspend fun recognizeFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val text = try {
                suspendCancellableCoroutine { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { visionText ->
                            if (cont.isActive) cont.resume(visionText.text.trim())
                        }
                        .addOnFailureListener { ex ->
                            if (cont.isActive) cont.resumeWithException(ex)
                        }
                }
            } finally {
                runCatching { recognizer.close() }
            }
            Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

@Composable
fun AudioMemoPlayerDialog(
    isBn: Boolean,
    title: String,
    filePath: String,
    onShare: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val file = remember(filePath) { File(filePath) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(filePath) {
        val mp = if (file.exists()) {
            runCatching {
                MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    prepare()
                    durationMs = duration.coerceAtLeast(0)
                    setOnCompletionListener {
                        isPlaying = false
                        positionMs = 0
                        seekTo(0)
                    }
                }
            }.onFailure {
                errorMsg = it.message ?: "Unable to play audio memo"
            }.getOrNull()
        } else {
            errorMsg = if (isBn) "অডিও ফাইলটি পাওয়া যায়নি।" else "Audio file not found."
            null
        }
        mediaPlayer = mp
        onDispose {
            runCatching { mp?.stop() }
            runCatching { mp?.release() }
            mediaPlayer = null
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying && mediaPlayer != null) {
            positionMs = runCatching { mediaPlayer?.currentPosition ?: 0 }.getOrDefault(0)
            delay(200)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = {
            Text(
                text = title.ifBlank { if (isBn) "ভয়েস মেমো" else "Voice Memo" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (errorMsg != null) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error)
                } else {
                    val safeDuration = durationMs.coerceAtLeast(1)
                    Slider(
                        value = positionMs.coerceIn(0, safeDuration).toFloat(),
                        onValueChange = { next ->
                            positionMs = next.toInt()
                            runCatching { mediaPlayer?.seekTo(positionMs) }
                        },
                        valueRange = 0f..safeDuration.toFloat(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatDurationSeconds(positionMs / 1000), style = MaterialTheme.typography.labelSmall)
                        Text(formatDurationSeconds(durationMs / 1000), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                val nextPos = (positionMs - 5000).coerceAtLeast(0)
                                positionMs = nextPos
                                runCatching { mediaPlayer?.seekTo(nextPos) }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Replay5, contentDescription = "Back 5 seconds")
                        }
                        Spacer(Modifier.width(12.dp))
                        FilledIconButton(
                            onClick = {
                                val mp = mediaPlayer ?: return@FilledIconButton
                                if (isPlaying) {
                                    runCatching { mp.pause() }
                                    isPlaying = false
                                } else {
                                    runCatching { mp.start() }
                                    isPlaying = true
                                }
                            },
                            modifier = Modifier.size(56.dp).testTag("audio_play_pause_btn")
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play"
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        FilledTonalIconButton(
                            onClick = {
                                val nextPos = (positionMs + 5000).coerceAtMost(durationMs)
                                positionMs = nextPos
                                runCatching { mediaPlayer?.seekTo(nextPos) }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Forward5, contentDescription = "Forward 5 seconds")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(if (isBn) "বন্ধ করুন" else "Close") }
        },
        dismissButton = {
            if (onShare != null && file.exists()) {
                TextButton(onClick = onShare) { Text(if (isBn) "শেয়ার" else "Share") }
            }
        }
    )
}

@Composable
fun OcrResultDialog(
    isBn: Boolean,
    initialText: String,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.DocumentScanner, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(if (isBn) "ছবি থেকে সংগৃহীত লেখা (অফলাইন OCR)" else "Extracted Text (Offline OCR)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isBn) {
                            "নোট: অফলাইন OCR ইংরেজি/সংখ্যা (Latin script) নির্ভুলভাবে পড়ে। বাংলা লেখার জন্য টুলবারের ভয়েস টাইপিং (🎤) ব্যবহার করুন।"
                        } else {
                            "Note: On-device offline OCR recognizes English/Latin text & numbers. For Bangla dictation, use Voice Typing (🎤)."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    minLines = 4,
                    maxLines = 10,
                    label = { Text(if (isBn) "সম্পাদনাযোগ্য টেক্সট" else "Editable text") },
                    modifier = Modifier.fillMaxWidth().testTag("ocr_result_input")
                )
            }
        },
        confirmButton = {
            Button(
                enabled = text.isNotBlank(),
                onClick = { onInsert(text.trim()) },
                modifier = Modifier.testTag("ocr_insert_btn")
            ) {
                Text(if (isBn) "নোটে যোগ করুন" else "Insert")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        clipboard.setText(AnnotatedString(text.trim()))
                    }
                ) {
                    Text(if (isBn) "কপি" else "Copy")
                }
                TextButton(onClick = onDismiss) {
                    Text(if (isBn) "বাতিল" else "Cancel")
                }
            }
        }
    )
}
