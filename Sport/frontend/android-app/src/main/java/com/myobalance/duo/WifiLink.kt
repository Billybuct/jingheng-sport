package com.myobalance.duo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Captured before starting work; late callbacks never acquire a newer transport's token. */
internal class WifiAttemptGate(private val clock: TransportEpoch) {
    class Attempt(val epoch: Long, val host: String) {
        val decoder = WifiSnapshotDecoder()
        val snapshotLock = Any() // Poller and post-command refresh must not apply responses out of order.
        val connections = java.util.concurrent.ConcurrentHashMap.newKeySet<HttpURLConnection>()
        @Volatile var connected = false
        var lastMode: String? = null
        var commandSerial = 0L
        var pendingCommands = 0
        var historyBoot: String? = null
        var streamCursor: ULong? = null
        var rawCursor: ULong? = null
        var historyFailures = 0
    }
    @Volatile private var active: Attempt? = null

    fun begin(host: String): Attempt {
        val (old, attempt) = synchronized(this) {
            val old = active
            val attempt = Attempt(clock.next(), host)
            active = attempt
            old to attempt
        }
        closeRequests(old)
        return attempt
    }

    fun current(): Attempt? = active?.takeIf { it.epoch == clock.current() }

    @Synchronized fun ifCurrent(attempt: Attempt, action: () -> Unit): Boolean {
        if (active !== attempt || attempt.epoch != clock.current()) return false
        action()
        return true
    }

    @Synchronized fun beginSnapshot(attempt: Attempt): Long? =
        if (current() === attempt && attempt.pendingCommands == 0) attempt.commandSerial else null

    @Synchronized fun enqueueCommand(attempt: Attempt): Boolean {
        if (current() !== attempt || !attempt.connected) return false
        ++attempt.commandSerial
        ++attempt.pendingCommands
        return true
    }

    @Synchronized fun finishCommand(attempt: Attempt): Boolean {
        if (attempt.pendingCommands > 0) {
            ++attempt.commandSerial
            --attempt.pendingCommands
        }
        return current() === attempt && attempt.connected && attempt.pendingCommands == 0
    }

    @Synchronized fun acceptSnapshot(attempt: Attempt, serial: Long, action: () -> Unit): Boolean {
        if (current() !== attempt || attempt.pendingCommands != 0 || attempt.commandSerial != serial) return false
        action()
        return true
    }

    fun cancel(): Long? {
        val (old, token) = synchronized(this) {
            val old = active
            active = null
            old to if (old != null && old.epoch == clock.current()) clock.next() else null
        }
        closeRequests(old)
        return token
    }

    private fun closeRequests(attempt: Attempt?) {
        attempt?.connected = false
        attempt?.connections?.forEach { runCatching { it.disconnect() } }
        attempt?.connections?.clear()
    }
}

internal object WifiHttpCommand {
    fun body(command: String): ByteArray? = if (FirmwareContract.acceptsSingleCommand(command))
        command.toByteArray(Charsets.US_ASCII) else null

    fun result(command: String, code: Int): Packet = when (code) {
        200 -> Packet.CommandAck(command, "ok")
        400 -> Packet.CommandError("HTTP 400：设备拒绝命令格式")
        409 -> Packet.CommandError("HTTP 409：当前页面不接受该命令")
        else -> Packet.CommandError("HTTP $code：命令未获确认")
    }
}

/**
 * 固件 BLE / Wi-Fi / 经典蓝牙 SPP 三选一，连接方式切换后重启。
 * Wi-Fi 热点名为 DuoSport-<suffix>，默认设备地址 192.168.4.1。
 * GET /state 负责身份与页面，ESP32-S3 1.2.x 另外按游标读取 /stream 与 /raw。
 * POST /cmd 只发送单个 ASCII 命令。历史过期会显式报告缺口，不伪装成连续采集。
 * 每个请求优先由实际 Wi-Fi Network 打开，避免无外网热点被默认蜂窝路由绕过。
 */
class WifiLink(
    private val context: Context,
    private val clock: TransportEpoch,
    private val onState: (Long, String, Boolean) -> Unit,
    private val onPacket: (Long, Packet) -> Unit,
    private val pollMs: Long = 200
) : DuoLink {

    override val label = "WiFi 热点"
    private val attempts = WifiAttemptGate(clock)
    override val connected: Boolean get() = attempts.current()?.connected == true
    /** A single queue preserves command order. No command is automatically retried. */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun isCurrent(epoch: Long): Boolean = epoch != 0L && epoch == clock.current()

    fun connect(host: String) {
        val attempt = attempts.begin(host.trim().ifEmpty { DEFAULT_HOST })
        Thread({ open(attempt) }, "wifi-open").apply { isDaemon = true }.start()
    }

    private fun open(attempt: WifiAttemptGate.Attempt) {
        try {
            synchronized(attempt.snapshotLock) {
                val serial = attempts.beginSnapshot(attempt) ?: return
                consume(attempt, serial, fetch(attempt))
                drainHistorySafely(attempt, serial)
            }
        } catch (e: Exception) {
            attempts.ifCurrent(attempt) {
                attempt.connected = false
                onState(attempt.epoch, unreachable(e), false)
            }
            return
        }
        poll(attempt)
    }

    private fun poll(attempt: WifiAttemptGate.Attempt) {
        var fails = 0
        while (attempts.current() === attempt && attempt.connected) {
            try {
                Thread.sleep(pollMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
            synchronized(attempt.snapshotLock) {
                val serial = attempts.beginSnapshot(attempt) ?: return@synchronized
                try {
                    if (consume(attempt, serial, fetch(attempt))) {
                        fails = 0
                        drainHistorySafely(attempt, serial)
                    }
                } catch (_: Exception) {
                    // Ignore errors from a GET fenced out by a command too: it is not current evidence.
                    attempts.acceptSnapshot(attempt, serial) {
                        ++fails
                        if (fails > 40) {
                            attempt.connected = false
                            onState(attempt.epoch, "WiFi 已断开：未收到有效设备状态。", false)
                        } else if (fails == 8) {
                            onState(attempt.epoch, "WiFi 断断续续：暂未收到有效设备状态。", true)
                        }
                    }
                    if (fails > 40) {
                        attempt.connections.forEach { runCatching { it.disconnect() } }
                        return
                    }
                }
            }
        }
    }

    private fun manager(): ConnectivityManager? =
        runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()

    /** Include unvalidated Wi-Fi: device access points need not provide internet. */
    @Suppress("DEPRECATION")
    private fun wifiNetwork(): Network? {
        val cm = manager() ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            }
        }.getOrNull()
    }

    private fun localIpv4(network: Network): String? = runCatching {
        manager()?.getLinkProperties(network)?.linkAddresses
            ?.mapNotNull { it.address.hostAddress }
            ?.firstOrNull { it.contains('.') && !it.contains(':') }
    }.getOrNull()

    private fun <T> request(attempt: WifiAttemptGate.Attempt, path: String, action: (HttpURLConnection) -> T): T {
        if (attempts.current() !== attempt) throw java.io.InterruptedIOException("cancelled")
        val url = URL("http://${attempt.host}$path")
        val wifi = wifiNetwork()
        val conn = (if (wifi != null) wifi.openConnection(url) else url.openConnection()) as HttpURLConnection
        try {
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            if (!attempts.ifCurrent(attempt) { attempt.connections.add(conn) }) throw java.io.InterruptedIOException("cancelled")
            return action(conn)
        } finally {
            attempt.connections.remove(conn)
            runCatching { conn.disconnect() }
        }
    }

    private fun fetch(attempt: WifiAttemptGate.Attempt): WifiSnapshot = request(attempt, "/state") { conn ->
        conn.requestMethod = "GET"
        val code = conn.responseCode
        if (code != 200) throw java.io.IOException("HTTP $code")
        val json = conn.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        snapshot(json)
    }

    /** No optString/optBoolean coercion: an unrelated backend must not look like an actual device. */
    private fun snapshot(json: JSONObject): WifiSnapshot {
        fun text(key: String): String? = json.opt(key) as? String
        fun integer(key: String): Long? = when (val n = json.opt(key)) {
            is Int -> n.toLong()
            is Long -> n
            else -> null
        }
        fun smallInteger(key: String): Int? = integer(key)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        fun decimal(value: Any?): ULong? = (value as? String)?.takeIf {
            it.isNotEmpty() && it.all { c -> c in '0'..'9' }
        }?.toULongOrNull()
        val acquisition = json.optJSONObject("acquisition")
        return WifiSnapshot(
            connected = json.opt("connected") as? Boolean,
            hasModernFields = listOf("bootId", "epoch", "source", "phase", "calibrationValid", "configuredChannels",
                "last_calibration_v2").any { json.has(it) },
            mode = text("mode"), conn = text("conn"), firmware = text("fw"), bootId = text("bootId"),
            epoch = integer("epoch"), source = text("source"), phase = smallInteger("phase"),
            calibrationValid = json.opt("calibrationValid") as? Boolean,
            configuredChannels = smallInteger("configuredChannels"),
            streamNext = decimal(acquisition?.opt("streamNext")),
            rawNext = decimal(acquisition?.opt("rawNext")),
            lastCalibrationV2 = text("last_calibration_v2") ?: "",
            lastFrame = text("last_frame") ?: "", lastEcg = text("last_ecg") ?: "",
        )
    }

    private fun consume(attempt: WifiAttemptGate.Attempt, serial: Long, state: WifiSnapshot): Boolean {
        var packets: List<Packet> = emptyList()
        if (!attempts.acceptSnapshot(attempt, serial) {
            packets = attempt.decoder.decode(state) // Validate before claiming connection; cache belongs to this attempt.
            attempt.connected = true
            if (FirmwareContract.supportsS3(state.firmware)) {
                val boot = state.bootId ?: throw IllegalArgumentException("S3 history identity missing")
                val stream = state.streamNext ?: throw IllegalArgumentException("S3 stream cursor missing")
                val raw = state.rawNext ?: throw IllegalArgumentException("S3 raw cursor missing")
                if (!boot.equals(attempt.historyBoot, ignoreCase = true)) {
                    attempt.historyBoot = boot
                    attempt.streamCursor = stream
                    attempt.rawCursor = raw
                } else {
                    if (attempt.streamCursor == null) attempt.streamCursor = stream
                    if (attempt.rawCursor == null) attempt.rawCursor = raw
                }
            } else {
                attempt.historyBoot = null
                attempt.streamCursor = null
                attempt.rawCursor = null
            }
            if (state.mode != attempt.lastMode) {
                attempt.lastMode = state.mode
                onState(attempt.epoch, "WiFi 已连接 · 板子在「${modeOf(state.mode)}」", true)
            }
        }) return false
        for (packet in packets) {
            // A callback can enqueue a command; recheck the fence before every status/frame/Board.
            if (!attempts.acceptSnapshot(attempt, serial) { onPacket(attempt.epoch, packet) }) return false
        }
        return true
    }

    private data class HttpReply(val code: Int, val body: String)

    private fun historyReply(attempt: WifiAttemptGate.Attempt, path: String,
        cursor: ULong, boot: String): HttpReply = request(attempt, "$path?cursor=$cursor&boot=$boot") { conn ->
        conn.requestMethod = "GET"
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        require(body.length <= 65536) { "device history response too large" }
        HttpReply(code, body)
    }

    private fun drainHistorySafely(attempt: WifiAttemptGate.Attempt, serial: Long) {
        if (attempt.historyBoot == null) return
        try {
            drainStream(attempt, serial)
            drainRaw(attempt, serial)
            attempt.historyFailures = 0
        } catch (_: Exception) {
            ++attempt.historyFailures
            if (attempt.historyFailures == 3) attempts.ifCurrent(attempt) {
                onState(attempt.epoch, "WiFi 已连接，但连续采集暂不可用；正在重试 /stream 与 /raw。", true)
            }
        }
    }

    private fun drainStream(attempt: WifiAttemptGate.Attempt, serial: Long) {
        val boot = attempt.historyBoot ?: return
        val cursor = attempt.streamCursor ?: return
        val reply = historyReply(attempt, "/stream", cursor, boot)
        if (reply.code == 410) {
            val expired = WifiHistoryDecoder.expired(JSONObject(reply.body), boot)
            if (attempts.acceptSnapshot(attempt, serial) { attempt.streamCursor = expired.oldest }) {
                onPacket(attempt.epoch, Packet.HistoryGap("stream", expired.dropped))
            }
            return
        }
        if (reply.code == 409) {
            attempts.acceptSnapshot(attempt, serial) { attempt.streamCursor = null }
            return
        }
        require(reply.code == 200) { "stream HTTP ${reply.code}" }
        val batch = WifiHistoryDecoder.stream(JSONObject(reply.body), boot, cursor)
        if (!attempts.acceptSnapshot(attempt, serial) { attempt.streamCursor = batch.cursor }) return
        if (batch.lost) onPacket(attempt.epoch, Packet.HistoryGap("stream", 1uL))
        batch.packets.forEach { packet ->
            if (!attempts.acceptSnapshot(attempt, serial) { onPacket(attempt.epoch, packet) }) return
        }
    }

    private fun drainRaw(attempt: WifiAttemptGate.Attempt, serial: Long) {
        val boot = attempt.historyBoot ?: return
        val cursor = attempt.rawCursor ?: return
        val reply = historyReply(attempt, "/raw", cursor, boot)
        if (reply.code == 410) {
            val expired = WifiHistoryDecoder.expired(JSONObject(reply.body), boot)
            if (attempts.acceptSnapshot(attempt, serial) { attempt.rawCursor = expired.oldest }) {
                onPacket(attempt.epoch, Packet.HistoryGap("raw", expired.dropped))
            }
            return
        }
        if (reply.code == 409) {
            attempts.acceptSnapshot(attempt, serial) { attempt.rawCursor = null }
            return
        }
        require(reply.code == 200) { "raw HTTP ${reply.code}" }
        val batch = WifiHistoryDecoder.raw(JSONObject(reply.body), boot, cursor)
        if (!attempts.acceptSnapshot(attempt, serial) { attempt.rawCursor = batch.cursor }) return
        if (batch.lost) onPacket(attempt.epoch, Packet.HistoryGap("raw", 1uL))
        if (batch.samples.isNotEmpty()) onPacket(attempt.epoch,
            Packet.RawBatch(boot, batch.samples, batch.lost))
    }

    private fun modeOf(mode: String?): String = when (mode) {
        "menu" -> "菜单"
        "conn" -> "连接方式选择页"
        "ecg" -> "心电模式"
        "sport" -> "运动模式"
        else -> "未知页面"
    }

    private fun unreachable(e: Exception): String {
        if (e is IllegalArgumentException || e is org.json.JSONException) {
            return "地址有响应，但 /state 不是受支持的设备状态；请核对设备热点与固件协议。"
        }
        val wifi = wifiNetwork() ?: return "手机尚未连接 Wi-Fi。请先在系统设置连接设备热点「DuoSport-<suffix>」，再回来连接。"
        val ip = localIpv4(wifi)
        if (ip != null && !ip.startsWith("192.168.4.")) {
            return "当前 Wi-Fi 可能不是设备热点（设备网段为 192.168.4.x）；请核对「DuoSport-<suffix>」。"
        }
        return "设备热点暂未响应。请核对地址，并在设备连接页选择 Wi-Fi 后重启；BLE、Wi-Fi、经典蓝牙 SPP 三选一。"
    }

    override fun send(command: String) {
        val attempt = attempts.current()?.takeIf { it.connected } ?: return
        val body = WifiHttpCommand.body(command)
        if (body == null) {
            commandResult(attempt, Packet.CommandError("Wi-Fi 只接受单个 ASCII 命令，不加换行；请参照固件 protocol.md。"))
            return
        }
        // Fence at enqueue, not at writer start: even queued commands invalidate in-flight GETs.
        if (!attempts.enqueueCommand(attempt)) return
        try {
            writer.execute {
                var success = false
                var refresh = false
                try {
                    if (attempts.current() !== attempt || !attempt.connected) return@execute
                    val result = request(attempt, "/cmd") { conn ->
                        conn.requestMethod = "POST"
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "text/plain; charset=us-ascii")
                        conn.setFixedLengthStreamingMode(body.size)
                        if (attempts.current() !== attempt || !attempt.connected) throw java.io.InterruptedIOException("cancelled")
                        conn.outputStream.use { it.write(body) }
                        WifiHttpCommand.result(command, conn.responseCode)
                    }
                    success = result is Packet.CommandAck
                    commandResult(attempt, result)
                } catch (_: Exception) {
                    commandResult(attempt, Packet.CommandError("命令未获确认，未自动重发；请查看设备状态。"))
                } finally {
                    // Failure/rejection advances the fence too. Only a later GET may confirm a page.
                    refresh = attempts.finishCommand(attempt)
                }
                if (success && refresh) {
                    synchronized(attempt.snapshotLock) {
                        val serial = attempts.beginSnapshot(attempt) ?: return@execute
                        try {
                            consume(attempt, serial, fetch(attempt))
                        } catch (_: Exception) {
                            // POST is already acknowledged. Polling will get a new snapshot, not retry the command.
                        }
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            commandResult(attempt, Packet.CommandError("命令未发送：Wi-Fi 写入队列已关闭。"))
            attempts.finishCommand(attempt)
        }
    }

    private fun commandResult(attempt: WifiAttemptGate.Attempt, result: Packet) {
        attempts.ifCurrent(attempt) { if (attempt.connected) onPacket(attempt.epoch, result) }
        if (result is Packet.CommandError) {
            attempts.ifCurrent(attempt) { if (attempt.connected) onState(attempt.epoch, result.reason, true) }
        }
    }

    override fun disconnect(announce: Boolean) {
        val epoch = attempts.cancel() ?: return
        if (announce && isCurrent(epoch)) onState(epoch, "已断开 WiFi。", false)
    }

    override fun close() { disconnect(false); writer.shutdownNow() }

    companion object { const val DEFAULT_HOST = "192.168.4.1" }
}
