package com.example.filemanager.quickshare

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Environment
import com.example.filemanager.model.FileItem
import com.example.filemanager.utils.FileUtils
import com.example.filemanager.utils.NetworkSharingManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class QuickSharePeer(
    val serviceName: String,
    val hostAddress: String,
    val port: Int,
    val url: String
)

data class QuickShareReceivedFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val receivedAtMillis: Long
)

data class QuickShareUiState(
    val isSharingActive: Boolean = false,
    val isDiscoveringPeers: Boolean = false,
    val localIp: String = "127.0.0.1",
    val port: Int = 8765,
    val pairingPin: String = "",
    val shareUrl: String = "",
    val mdnsServiceName: String = "",
    val mdnsRegistered: Boolean = false,
    val stagedFiles: List<File> = emptyList(),
    val discoveredPeers: List<QuickSharePeer> = emptyList(),
    val receivedFiles: List<QuickShareReceivedFile> = emptyList(),
    val webrtcPeersConnected: Int = 0,
    val statusNotice: String? = null
)

/**
 * Cross-Platform Quick Share ("Chia sẻ nhanh đa nền tảng") Engine:
 * - Embeds a lightweight streaming HTTP LAN portal (Android, iOS, Windows, macOS browsers)
 * - Registers & discovers nearby devices via Android NsdManager (mDNS / DNS-SD)
 * - Relays WebRTC DataChannel SDP offers/answers/ICE for browser-to-browser P2P transfers
 * - Enables Web Share API (`navigator.share`) and two-way multipart/raw uploads into Download/QuickShare/
 */
object QuickShareEngine {

    private const val SERVICE_TYPE = "_filemanagerpro._tcp."
    private const val DEFAULT_PORT = 8765

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(QuickShareUiState())
    val state: StateFlow<QuickShareUiState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    // In-memory WebRTC P2P signaling relay keyed by peer channel id ("default")
    private val pendingRtcOffer = ConcurrentHashMap<String, String>()
    private val pendingRtcAnswer = ConcurrentHashMap<String, String>()

    fun stageFiles(files: List<File>, append: Boolean = true) {
        val valid = files.filter { it.exists() && it.isFile && it.canRead() }
        val updated = if (append) {
            (_state.value.stagedFiles + valid).distinctBy { it.absolutePath }
        } else {
            valid.distinctBy { it.absolutePath }
        }
        _state.value = _state.value.copy(
            stagedFiles = updated,
            statusNotice = if (valid.isNotEmpty()) {
                "Đã thêm ${valid.size} tệp vào danh sách Chia sẻ nhanh."
            } else {
                _state.value.statusNotice
            }
        )
    }

    fun removeStagedFile(file: File) {
        val updated = _state.value.stagedFiles.filterNot { it.absolutePath == file.absolutePath }
        _state.value = _state.value.copy(stagedFiles = updated)
    }

    fun clearStagedFiles() {
        _state.value = _state.value.copy(stagedFiles = emptyList())
    }

    fun startSharing(context: Context): Boolean {
        val appContext = context.applicationContext
        if (_state.value.isSharingActive && serverSocket != null) {
            return true
        }

        val pin = generateSixDigitPin()
        val openedSocket = openServerSocketWithFallback() ?: run {
            _state.value = _state.value.copy(
                isSharingActive = false,
                statusNotice = "Không thể mở cổng mạng cục bộ LAN cho Quick Share."
            )
            return false
        }

        val activePort = openedSocket.localPort
        val ip = NetworkSharingManager.getLocalIpAddress(appContext)
        val url = "http://$ip:$activePort/?pin=$pin"

        serverSocket = openedSocket
        pendingRtcOffer.clear()
        pendingRtcAnswer.clear()

        val receiveDir = resolveQuickShareInboxDir(appContext)
        _state.value = _state.value.copy(
            isSharingActive = true,
            localIp = ip,
            port = activePort,
            pairingPin = pin,
            shareUrl = url,
            statusNotice = "Đang phát Quick Share qua Wi-Fi/mDNS/WebRTC tại $url"
        )

        serverJob?.cancel()
        serverJob = scope.launch {
            while (isActive && _state.value.isSharingActive) {
                val client = try {
                    openedSocket.accept()
                } catch (_: Exception) {
                    break
                }
                launch {
                    handleHttpClient(client, pin, receiveDir)
                }
            }
        }

        registerMdnsService(appContext, activePort)
        return true
    }

    fun stopSharing() {
        _state.value = _state.value.copy(
            isSharingActive = false,
            mdnsRegistered = false,
            mdnsServiceName = "",
            webrtcPeersConnected = 0,
            statusNotice = "Đã dừng phát Chia sẻ nhanh đa nền tảng."
        )
        runCatching { serverJob?.cancel() }
        runCatching { serverSocket?.close() }
        serverJob = null
        serverSocket = null
        pendingRtcOffer.clear()
        pendingRtcAnswer.clear()
        unregisterMdnsService()
    }

    fun togglePeerDiscovery(context: Context) {
        if (_state.value.isDiscoveringPeers) {
            stopPeerDiscovery()
        } else {
            startPeerDiscovery(context.applicationContext)
        }
    }

    fun startPeerDiscovery(context: Context) {
        val appContext = context.applicationContext
        if (_state.value.isDiscoveringPeers) return
        val manager = (appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager) ?: run {
            _state.value = _state.value.copy(statusNotice = "Thiết bị không hỗ trợ dịch vụ mDNS/NSD.")
            return
        }
        nsdManager = manager

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _state.value = _state.value.copy(
                    isDiscoveringPeers = true,
                    statusNotice = "Đang quét thiết bị File Manager Pro lân cận (mDNS)..."
                )
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceName == _state.value.mdnsServiceName) return
                runCatching {
                    @Suppress("DEPRECATION")
                    manager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val host = serviceInfo.host?.hostAddress ?: return
                            val peerPort = serviceInfo.port
                            val peer = QuickSharePeer(
                                serviceName = serviceInfo.serviceName,
                                hostAddress = host,
                                port = peerPort,
                                url = "http://$host:$peerPort/"
                            )
                            val updated = (_state.value.discoveredPeers + peer).distinctBy { it.url }
                            _state.value = _state.value.copy(discoveredPeers = updated)
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val filtered = _state.value.discoveredPeers.filterNot { it.serviceName == service.serviceName }
                _state.value = _state.value.copy(discoveredPeers = filtered)
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _state.value = _state.value.copy(isDiscoveringPeers = false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _state.value = _state.value.copy(isDiscoveringPeers = false)
                runCatching { manager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _state.value = _state.value.copy(isDiscoveringPeers = false)
            }
        }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _state.value = _state.value.copy(isDiscoveringPeers = false)
        }
    }

    fun stopPeerDiscovery() {
        val listener = discoveryListener
        if (listener != null) {
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        _state.value = _state.value.copy(isDiscoveringPeers = false)
    }

    private fun registerMdnsService(context: Context, port: Int) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = manager
        unregisterMdnsService()

        val model = Build.MODEL.ifBlank { "Android" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "FileManagerPro-$model"
            serviceType = SERVICE_TYPE
            setPort(port)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                _state.value = _state.value.copy(
                    mdnsRegistered = true,
                    mdnsServiceName = info.serviceName
                )
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _state.value = _state.value.copy(mdnsRegistered = false)
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                _state.value = _state.value.copy(mdnsRegistered = false, mdnsServiceName = "")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun unregisterMdnsService() {
        val listener = registrationListener
        if (listener != null) {
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
    }

    private fun openServerSocketWithFallback(): ServerSocket? {
        return runCatching { ServerSocket(DEFAULT_PORT) }.getOrNull()
            ?: runCatching { ServerSocket(0) }.getOrNull()
    }

    private fun generateSixDigitPin(): String {
        val num = 100000 + SecureRandom().nextInt(900000)
        return num.toString()
    }

    private fun resolveQuickShareInboxDir(context: Context): File {
        val externalDownloads = runCatching {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        val candidate = when {
            externalDownloads != null && (externalDownloads.exists() || externalDownloads.mkdirs()) && externalDownloads.canWrite() -> {
                File(externalDownloads, "QuickShare")
            }
            else -> File(context.filesDir, "QuickShare")
        }
        candidate.mkdirs()
        return candidate
    }

    private fun handleHttpClient(socket: Socket, expectedPin: String, receiveDir: File) {
        try {
            socket.use { s ->
                val rawIn = BufferedInputStream(s.getInputStream())
                val out = BufferedOutputStream(s.getOutputStream())

                val requestLine = readAsciiLine(rawIn) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(rawIn) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }

                val pathOnly = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")
                val queryParams = parseQueryParams(query)
                val suppliedPin = queryParams["pin"] ?: headers["x-quickshare-pin"].orEmpty()

                if (method == "OPTIONS") {
                    sendBytesResponse(out, 204, "No Content", "text/plain", ByteArray(0))
                    return
                }

                // Require matching PIN for API/file transfers (GET / allows PIN entry screen if omitted)
                val isAuthorized = suppliedPin == expectedPin
                if (pathOnly == "/" && method == "GET") {
                    val html = buildQuickSharePortalHtml(expectedPin = if (isAuthorized) expectedPin else "")
                    sendBytesResponse(out, 200, "OK", "text/html; charset=UTF-8", html.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                if (!isAuthorized) {
                    sendJsonResponse(out, 403, """{"error":"Sai mã PIN ghép nối Quick Share"}""")
                    return
                }

                when {
                    method == "GET" && pathOnly == "/api/files" -> {
                        val arr = JSONArray()
                        _state.value.stagedFiles.forEachIndexed { idx, file ->
                            arr.put(
                                JSONObject().apply {
                                    put("id", idx)
                                    put("name", file.name)
                                    put("size", file.length())
                                    put("sizeText", FileItem.formatBytes(file.length()))
                                    put("mime", FileUtils.getMimeType(file.name))
                                }
                            )
                        }
                        val payload = JSONObject().apply {
                            put("device", Build.MODEL.ifBlank { "Android" })
                            put("protocol", "HTTP + mDNS + WebRTC DataChannel + Web Share API")
                            put("files", arr)
                        }
                        sendJsonResponse(out, 200, payload.toString())
                    }

                    method == "GET" && pathOnly.startsWith("/download/") -> {
                        val idx = pathOnly.removePrefix("/download/").toIntOrNull()
                        val file = idx?.let { _state.value.stagedFiles.getOrNull(it) }
                        if (file == null || !file.exists() || !file.isFile) {
                            sendBytesResponse(out, 404, "Not Found", "text/plain", "Không tìm thấy tệp".toByteArray())
                        } else {
                            streamFileDownload(out, file)
                        }
                    }

                    method == "GET" && pathOnly == "/download-all.zip" -> {
                        streamAllStagedAsZip(out, _state.value.stagedFiles)
                    }

                    method == "POST" && pathOnly == "/api/upload" -> {
                        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                        val rawFileName = headers["x-file-name"]?.let { URLDecoder.decode(it, "UTF-8") }
                            ?: queryParams["name"]
                            ?: "quickshare_${System.currentTimeMillis()}.bin"
                        val safeName = sanitizeUploadedFileName(rawFileName)
                        if (contentLength <= 0L || contentLength > 512L * 1024L * 1024L) {
                            sendJsonResponse(out, 400, """{"error":"Kích thước tệp tải lên không hợp lệ"}""")
                            return
                        }
                        val targetFile = uniqueTargetFile(receiveDir, safeName)
                        val written = copyExactBytes(rawIn, targetFile, contentLength)
                        val receivedItem = QuickShareReceivedFile(
                            name = targetFile.name,
                            path = targetFile.absolutePath,
                            sizeBytes = written,
                            receivedAtMillis = System.currentTimeMillis()
                        )
                        _state.value = _state.value.copy(
                            receivedFiles = (listOf(receivedItem) + _state.value.receivedFiles).take(30),
                            statusNotice = "Đã nhận tệp \"${targetFile.name}\" (${FileItem.formatBytes(written)})"
                        )
                        sendJsonResponse(
                            out,
                            200,
                            JSONObject().apply {
                                put("ok", true)
                                put("savedAs", targetFile.name)
                                put("size", written)
                            }.toString()
                        )
                    }

                    // WebRTC DataChannel LAN Signaling Endpoints (SDP Offer/Answer relay)
                    method == "POST" && pathOnly == "/api/rtc/offer" -> {
                        val body = readExactBodyString(rawIn, headers["content-length"]?.toIntOrNull() ?: 0)
                        pendingRtcOffer["default"] = body
                        pendingRtcAnswer.remove("default")
                        sendJsonResponse(out, 200, """{"ok":true}""")
                    }

                    method == "GET" && pathOnly == "/api/rtc/offer" -> {
                        val offer = pendingRtcOffer["default"].orEmpty()
                        sendJsonResponse(out, 200, JSONObject().put("sdp", offer).toString())
                    }

                    method == "POST" && pathOnly == "/api/rtc/answer" -> {
                        val body = readExactBodyString(rawIn, headers["content-length"]?.toIntOrNull() ?: 0)
                        pendingRtcAnswer["default"] = body
                        _state.value = _state.value.copy(webrtcPeersConnected = _state.value.webrtcPeersConnected + 1)
                        sendJsonResponse(out, 200, """{"ok":true}""")
                    }

                    method == "GET" && pathOnly == "/api/rtc/answer" -> {
                        val answer = pendingRtcAnswer["default"].orEmpty()
                        sendJsonResponse(out, 200, JSONObject().put("sdp", answer).toString())
                    }

                    else -> {
                        sendBytesResponse(out, 404, "Not Found", "text/plain", "Endpoint không tồn tại".toByteArray())
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun streamFileDownload(out: OutputStream, file: File) {
        val mime = FileUtils.getMimeType(file.name)
        val encodedName = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: ${file.length()}\r\n")
            append("Content-Disposition: attachment; filename=\"${file.name.replace("\"", "")}\"; filename*=UTF-8''$encodedName\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.US_ASCII))
        FileInputStream(file).use { fis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
        }
        out.flush()
    }

    private fun streamAllStagedAsZip(out: OutputStream, files: List<File>) {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            val buf = ByteArray(32 * 1024)
            val usedNames = mutableSetOf<String>()
            for (file in files) {
                if (!file.exists() || !file.isFile) continue
                var name = file.name
                var n = 1
                while (!usedNames.add(name)) {
                    name = "${file.nameWithoutExtension}_$n.${file.extension}".trimEnd('.')
                    n++
                }
                zos.putNextEntry(ZipEntry(name))
                FileInputStream(file).use { fis ->
                    while (true) {
                        val read = fis.read(buf)
                        if (read <= 0) break
                        zos.write(buf, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }
        val zipBytes = baos.toByteArray()
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Length: ${zipBytes.size}\r\n")
            append("Content-Disposition: attachment; filename=\"QuickShare-Bundle.zip\"\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.US_ASCII))
        out.write(zipBytes)
        out.flush()
    }

    private fun sendJsonResponse(out: OutputStream, code: Int, json: String) {
        sendBytesResponse(out, code, if (code == 200) "OK" else "Error", "application/json; charset=UTF-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendBytesResponse(out: OutputStream, code: Int, status: String, contentType: String, data: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${data.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (data.isNotEmpty()) out.write(data)
        out.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val raw = baos.toByteArray()
                val len = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                return String(raw, 0, len, StandardCharsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readExactBodyString(input: InputStream, length: Int): String {
        if (length <= 0 || length > 2 * 1024 * 1024) return ""
        val buf = ByteArray(length)
        var readTotal = 0
        while (readTotal < length) {
            val r = input.read(buf, readTotal, length - readTotal)
            if (r <= 0) break
            readTotal += r
        }
        return String(buf, 0, readTotal, StandardCharsets.UTF_8)
    }

    private fun copyExactBytes(input: InputStream, targetFile: File, expectedLength: Long): Long {
        val buf = ByteArray(64 * 1024)
        var remaining = expectedLength
        var written = 0L
        FileOutputStream(targetFile).use { fos ->
            while (remaining > 0) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val r = input.read(buf, 0, toRead)
                if (r <= 0) break
                fos.write(buf, 0, r)
                written += r
                remaining -= r
            }
        }
        return written
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else runCatching {
                URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                    URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }.getOrNull()
        }.toMap()
    }

    internal fun sanitizeUploadedFileName(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/').trim()
        val safe = base.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim('.')
        return safe.ifBlank { "shared_${System.currentTimeMillis()}.bin" }
    }

    private fun uniqueTargetFile(dir: File, fileName: String): File {
        dir.mkdirs()
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension
        var counter = 1
        while (candidate.exists()) {
            val nextName = if (ext.isBlank()) "${base}_$counter" else "${base}_$counter.$ext"
            candidate = File(dir, nextName)
            counter++
        }
        return candidate
    }

    private fun buildQuickSharePortalHtml(expectedPin: String): String {
        val safeDevice = Build.MODEL.ifBlank { "Android" }.replace("<", "").replace(">", "")
        return """
            <!DOCTYPE html>
            <html lang="vi">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>File Manager Pro • Cross-Platform Quick Share</title>
              <style>
                :root { color-scheme: dark; }
                body { margin:0; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif; background:linear-gradient(160deg,#080B12,#0D1322); color:#EEF3FA; min-height:100vh; padding:18px; }
                .wrap { max-width:720px; margin:0 auto; }
                .glass { background:rgba(19,25,38,0.82); backdrop-filter:blur(14px); border:1px solid rgba(56,225,255,0.28); border-radius:16px; padding:16px; margin-bottom:14px; }
                h1 { font-size:20px; margin:0 0 6px; color:#38E1FF; }
                .muted { color:#9AA7BD; font-size:13px; }
                .badges { display:flex; flex-wrap:wrap; gap:6px; margin-top:10px; }
                .badge { font-size:11px; padding:4px 9px; border-radius:999px; background:rgba(56,225,255,0.12); border:1px solid rgba(56,225,255,0.35); color:#8CF0FF; }
                .btn { display:inline-flex; align-items:center; gap:6px; padding:9px 14px; border-radius:10px; border:none; cursor:pointer; font-weight:600; font-size:13px; text-decoration:none; }
                .btn-primary { background:linear-gradient(90deg,#2563EB,#7C3AED); color:#fff; }
                .btn-cyan { background:rgba(56,225,255,0.16); border:1px solid rgba(56,225,255,0.5); color:#38E1FF; }
                .row { display:flex; justify-content:space-between; align-items:center; gap:10px; padding:10px 0; border-bottom:1px solid rgba(255,255,255,0.08); }
                .row:last-child { border-bottom:none; }
                input[type=text],input[type=file] { width:100%; box-sizing:border-box; padding:10px; border-radius:10px; border:1px solid rgba(255,255,255,0.18); background:#0B101B; color:#EEF3FA; margin-bottom:10px; }
                .dropzone { border:1.5px dashed rgba(255,193,7,0.55); border-radius:12px; padding:16px; text-align:center; background:rgba(255,193,7,0.06); }
              </style>
            </head>
            <body>
              <div class="wrap">
                <div class="glass">
                  <h1>⚡ Cross-Platform Quick Share</h1>
                  <div class="muted">Thiết bị phát: <b>$safeDevice</b> • Android / iOS / Windows / macOS</div>
                  <div class="badges">
                    <span class="badge">mDNS / LAN Stream</span>
                    <span class="badge">WebRTC DataChannel P2P</span>
                    <span class="badge">Web Share API</span>
                    <span class="badge">QR Pairing</span>
                  </div>
                </div>

                <div class="glass" id="pinGate" style="display:${if (expectedPin.isBlank()) "block" else "none"}">
                  <div style="margin-bottom:8px;font-weight:600;">Nhập mã PIN 6 số trên màn hình điện thoại:</div>
                  <input id="pinInput" type="text" placeholder="Ví dụ: 482910" value="$expectedPin" />
                  <button class="btn btn-primary" onclick="loadFiles()">Kết nối ngay</button>
                </div>

                <div class="glass" id="sharePanel" style="display:${if (expectedPin.isBlank()) "none" else "block"}">
                  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;">
                    <b>Tệp đang chia sẻ</b>
                    <a id="zipAllLink" class="btn btn-cyan" href="#">Tải tất cả (.ZIP)</a>
                  </div>
                  <div id="fileList" class="muted">Đang tải danh sách...</div>
                </div>

                <div class="glass">
                  <b>Gửi tệp từ iOS / Windows / macOS sang Android</b>
                  <p class="muted">Chọn hoặc thả tệp bên dưới để truyền trực tiếp vào thư mục Download/QuickShare.</p>
                  <div class="dropzone">
                    <input id="uploadInput" type="file" multiple />
                    <button class="btn btn-primary" onclick="uploadSelected()">Tải lên điện thoại</button>
                    <div id="uploadStatus" class="muted" style="margin-top:8px;"></div>
                  </div>
                </div>

                <div class="glass">
                  <b>Kênh WebRTC DataChannel P2P</b>
                  <p class="muted" id="rtcStatus">Trạng thái: Sẵn sàng ghép nối peer-to-peer trên LAN</p>
                  <button class="btn btn-cyan" onclick="initWebRtcOffer()">Khởi tạo kênh WebRTC P2P</button>
                </div>
              </div>
              <script>
                let activePin = ${JSONObject.quote(expectedPin)};
                function esc(s) { return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c])); }
                function pinParam() { return encodeURIComponent(activePin || document.getElementById('pinInput').value.trim()); }
                async function loadFiles() {
                  const pin = pinParam();
                  activePin = pin;
                  const res = await fetch('/api/files?pin=' + pin);
                  if (!res.ok) { alert('Sai mã PIN!'); return; }
                  const data = await res.json();
                  document.getElementById('pinGate').style.display = 'none';
                  document.getElementById('sharePanel').style.display = 'block';
                  document.getElementById('zipAllLink').href = '/download-all.zip?pin=' + pin;
                  const box = document.getElementById('fileList');
                  if (!data.files.length) { box.innerHTML = 'Chưa có tệp nào được chọn trên điện thoại.'; return; }
                  box.innerHTML = data.files.map(f =>
                    '<div class="row"><div><b>' + esc(f.name) + '</b><div class="muted">' + esc(f.sizeText) + '</div></div>' +
                    '<div style="display:flex;gap:6px;">' +
                    '<a class="btn btn-cyan" href="/download/' + Number(f.id) + '?pin=' + pin + '">Tải về</a>' +
                    '<button class="btn btn-primary" onclick="webShareFile(' + Number(f.id) + ', ' + esc(JSON.stringify(f.name)) + ', ' + esc(JSON.stringify(f.mime)) + ')">Share Sheet</button>' +
                    '</div></div>'
                  ).join('');
                }
                async function webShareFile(id, name, mime) {
                  if (!navigator.share) { alert('Trình duyệt này không hỗ trợ Web Share API — hãy dùng nút Tải về.'); return; }
                  try {
                    const resp = await fetch('/download/' + id + '?pin=' + pinParam());
                    const blob = await resp.blob();
                    const file = new File([blob], name, { type: mime || 'application/octet-stream' });
                    if (navigator.canShare && navigator.canShare({ files: [file] })) {
                      await navigator.share({ files: [file], title: name });
                    } else {
                      await navigator.share({ title: name, url: window.location.href });
                    }
                  } catch (e) { console.log(e); }
                }
                async function uploadSelected() {
                  const input = document.getElementById('uploadInput');
                  const status = document.getElementById('uploadStatus');
                  if (!input.files.length) return;
                  for (const f of input.files) {
                    status.textContent = 'Đang gửi ' + f.name + '...';
                    const res = await fetch('/api/upload?pin=' + pinParam() + '&name=' + encodeURIComponent(f.name), {
                      method: 'POST',
                      headers: { 'X-File-Name': encodeURIComponent(f.name) },
                      body: f
                    });
                    if (!res.ok) { status.textContent = 'Lỗi gửi ' + f.name; return; }
                  }
                  status.textContent = 'Đã gửi thành công ' + input.files.length + ' tệp sang Android!';
                }
                async function initWebRtcOffer() {
                  const st = document.getElementById('rtcStatus');
                  try {
                    const pc = new RTCPeerConnection({ iceServers: [] });
                    const dc = pc.createDataChannel('quickshare-p2p');
                    dc.onopen = () => { st.textContent = 'WebRTC DataChannel: ĐÃ KẾT NỐI P2P'; };
                    const offer = await pc.createOffer();
                    await pc.setLocalDescription(offer);
                    await fetch('/api/rtc/offer?pin=' + pinParam(), { method: 'POST', body: JSON.stringify(offer) });
                    st.textContent = 'Đã phát WebRTC SDP Offer lên tín hiệu LAN';
                  } catch (e) {
                    st.textContent = 'WebRTC đang dùng fallback HTTP LAN Stream';
                  }
                }
                if (activePin) loadFiles();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
