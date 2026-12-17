package com.example.data.transfer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.util.Base64
import com.example.data.backup.BackupManager
import com.example.data.backup.RestoreMode
import com.example.data.drive.EncryptedBackupPackage
import com.example.data.drive.SharedDataSnapshot
import com.example.data.local.AppDatabase
import com.example.security.CryptoManager
import com.example.security.EncryptedBlob
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

@Serializable
data class QrPairingPayload(
    val hostIp: String,
    val port: Int,
    val sessionKeyB64: String,
    val deviceName: String,
    val payloadBytes: Long,
    val recordCount: Int
)

sealed class TransferState {
    data object Idle : TransferState()
    data class Hosting(val qrBitmap: Bitmap?, val pairingCode: String, val payload: QrPairingPayload) : TransferState()
    data class Transferring(val progress: Float, val status: String) : TransferState()
    data class Completed(val recordCount: Int) : TransferState()
    data class Failed(val message: String) : TransferState()
}

class WifiTransferManager(
    private val context: Context,
    private val db: AppDatabase,
    private val cryptoManager: CryptoManager,
    private val backupManager: BackupManager
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var serverSocket: ServerSocket? = null

    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()

    fun getLocalWifiIp(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                ?.hostAddress
        }.getOrNull()
    }

    fun generateQrBitmap(content: String, sizePx: Int = 520): Bitmap? {
        return runCatching {
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        }.getOrNull()
    }

    suspend fun startSenderServer(includeNotes: Boolean = true, includeTasks: Boolean = true) = withContext(Dispatchers.IO) {
        stopServer()
        try {
            val ip = getLocalWifiIp() ?: "127.0.0.1"
            val socket = ServerSocket(0)
            serverSocket = socket
            val sessionKey = cryptoManager.generateDek()
            val sessionKeyB64 = Base64.encodeToString(sessionKey, Base64.NO_WRAP)

            val cats = db.categoryDao().getAllActiveSync()
            val tasks = if (includeTasks) db.taskDao().getAllActiveSync() else emptyList()
            val notes = if (includeNotes) db.noteDao().getAllActiveSync() else emptyList()
            val snapshot = SharedDataSnapshot(
                schemaVersion = 1,
                revision = System.currentTimeMillis(),
                deviceId = "p2p-transfer",
                updatedAt = System.currentTimeMillis(),
                categories = cats,
                tasks = tasks,
                notes = notes
            )
            val snapshotBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
            val encryptedBlob = cryptoManager.encryptWithDek(snapshotBytes, sessionKey)
            val payloadBytes = json.encodeToString(encryptedBlob).toByteArray(Charsets.UTF_8)

            val pairing = QrPairingPayload(
                hostIp = ip,
                port = socket.localPort,
                sessionKeyB64 = sessionKeyB64,
                deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                payloadBytes = payloadBytes.size.toLong(),
                recordCount = cats.size + tasks.size + notes.size
            )
            val pairingJson = json.encodeToString(pairing)
            val qr = generateQrBitmap(pairingJson)
            _state.value = TransferState.Hosting(qr, pairingJson, pairing)

            val client = socket.accept()
            _state.value = TransferState.Transferring(0.25f, "Connected to receiver...")
            client.use { s ->
                val out = DataOutputStream(s.getOutputStream())
                out.writeInt(payloadBytes.size)
                val chunk = 16 * 1024
                var offset = 0
                while (offset < payloadBytes.size) {
                    val count = minOf(chunk, payloadBytes.size - offset)
                    out.write(payloadBytes, offset, count)
                    offset += count
                    _state.value = TransferState.Transferring(
                        0.25f + 0.75f * (offset.toFloat() / payloadBytes.size.coerceAtLeast(1)),
                        "Sending encrypted package..."
                    )
                }
                out.flush()
            }
            _state.value = TransferState.Completed(pairing.recordCount)
        } catch (e: Exception) {
            if (_state.value !is TransferState.Idle) {
                _state.value = TransferState.Failed(e.localizedMessage ?: "Transfer interrupted")
            }
        }
    }

    suspend fun receiveFromPairing(pairingJson: String, mode: RestoreMode) = withContext(Dispatchers.IO) {
        try {
            val pairing = json.decodeFromString<QrPairingPayload>(pairingJson)
            val sessionKey = Base64.decode(pairing.sessionKeyB64, Base64.NO_WRAP)
            _state.value = TransferState.Transferring(0.1f, "Connecting to ${pairing.deviceName}...")

            val payloadBytes: ByteArray = Socket(pairing.hostIp, pairing.port).use { socket ->
                val input = DataInputStream(socket.getInputStream())
                val len = input.readInt()
                require(len in 1..(100 * 1024 * 1024)) { "Invalid transfer size" }
                val buf = ByteArray(len)
                var readTotal = 0
                while (readTotal < len) {
                    val r = input.read(buf, readTotal, len - readTotal)
                    if (r <= 0) break
                    readTotal += r
                    _state.value = TransferState.Transferring(
                        0.1f + 0.7f * (readTotal.toFloat() / len.toFloat()),
                        "Receiving data..."
                    )
                }
                buf
            }

            _state.value = TransferState.Transferring(0.85f, "Verifying & importing...")
            val blob = json.decodeFromString<EncryptedBlob>(String(payloadBytes, Charsets.UTF_8))
            val plaintext = cryptoManager.decryptWithDek(blob, sessionKey)
            val snapshot = json.decodeFromString<SharedDataSnapshot>(String(plaintext, Charsets.UTF_8))

            // Apply via BackupManager merge/replace envelope
            val tempPass = cryptoManager.generateRecoveryCode().toCharArray()
            val env = cryptoManager.wrapDekWithPassphrase(sessionKey, tempPass, 1)
            val pkg = EncryptedBackupPackage(
                formatVersion = 1,
                backupId = "p2p-${System.currentTimeMillis()}",
                backupName = "Direct Transfer",
                createdAt = System.currentTimeMillis(),
                deviceId = "p2p",
                deviceName = pairing.deviceName,
                keyVersion = 1,
                keyEnvelopes = listOf(env),
                recordCount = pairing.recordCount,
                categoriesCount = snapshot.categories.size,
                tasksCount = snapshot.tasks.size,
                notesCount = snapshot.notes.size,
                filesCount = snapshot.files.size,
                encryptedBlob = blob
            )
            val res = backupManager.decryptAndApplyPackage(pkg, tempPass, mode)
            if (res.isSuccess) {
                _state.value = TransferState.Completed(res.getOrDefault(0))
            } else {
                _state.value = TransferState.Failed(res.exceptionOrNull()?.message ?: "Import failed")
            }
        } catch (e: Exception) {
            _state.value = TransferState.Failed(e.localizedMessage ?: "Connection failed")
        }
    }

    fun stopServer() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = TransferState.Idle
    }
}
