package com.myobalance.duo

/** Pure state machine; caller serializes access and owns the monotonic clock. */
internal class BleSession {
    companion object {
        fun validCommand(command: String) = command.length == 1 && command[0] in ' '..'~' && command[0] != ','
    }
    enum class Stage { IDLE, CONNECTING, SERVICES, SUBSCRIBING, READY, FAILED }
    var stage = Stage.IDLE; private set
    var generation = 0L; private set
    val ready get() = stage == Stage.READY

    private var setupStarted = 0L
    fun begin(id: Long, now: Long) {
        setupStarted = now
        generation = id
        queue.clear()
        pending = null
        failure = null
        stage = Stage.CONNECTING
    }
    fun connected(id: Long) = transition(id, Stage.CONNECTING, Stage.SERVICES)
    fun services(id: Long) = transition(id, Stage.SERVICES, Stage.SUBSCRIBING)
    fun subscribed(id: Long) = transition(id, Stage.SUBSCRIBING, Stage.READY)
    private val queue = java.util.ArrayDeque<String>()
    private data class Pending(val command: String, val started: Long, var written: Boolean = false, var acked: Boolean = false)
    private var pending: Pending? = null

    fun enqueue(id: Long, command: String): Boolean {
        if (id != generation || !ready || !validCommand(command)) return false
        if (queue.size + (if (pending == null) 0 else 1) >= 8) {
            fail(id, "命令队列已满；后续命令已取消，未重试。")
            return false
        }
        queue.addLast(command)
        return true
    }
    fun takeWrite(id: Long, now: Long): String? {
        if (id != generation || !ready || pending != null) return null
        val command = queue.pollFirst() ?: return null
        pending = Pending(command, now)
        return command
    }
    fun writeComplete(id: Long, success: Boolean) {
        if (id != generation || !ready) return
        if (!success) { fail(id, "GATT 写入失败；命令结果未知，未重试。 "); return }
        pending?.written = true
        complete()
    }
    fun line(id: Long, line: String) {
        if (id != generation || stage == Stage.IDLE || stage == Stage.FAILED) return
        if (line == "BLEGAP" || line.startsWith("BLEGAP,")) {
            fail(id, "BLE 数据流出现缺口；已丢弃残行并断开，请重连，勿使用旧校准。")
            return
        }
        val p = line.split(',')
        if (p.size == 4 && p[0] == "BLEACK" && p[1] == "1") {
            if (p[3] == "not_subscribed" || (ready && p[2] == pending?.command && p[3] != "ok")) {
                fail(id, "固件拒绝命令：${p[3]}；后续命令已取消，未重试。")
            } else if (p[2] == pending?.command && p[3] == "ok") {
                pending?.acked = true
                complete()
            }
        }
    }
    fun tick(id: Long, now: Long): Boolean {
        if (id != generation) return false
        if (stage in listOf(Stage.CONNECTING, Stage.SERVICES, Stage.SUBSCRIBING) && now - setupStarted >= 20_000) {
            fail(id, "BLE 连接/订阅超时，请重连。")
            return true
        }
        if (ready && pending?.let { now - it.started >= 5_000 } == true) {
            fail(id, "BLE 命令确认超时；结果未知，后续命令已取消，未重试。")
            return true
        }
        return false
    }
    fun cancel(id: Long) {
        if (id != generation) return
        queue.clear()
        pending = null
        failure = null
        stage = Stage.IDLE
    }
    var failure: String? = null; private set
    fun fail(id: Long, reason: String) {
        if (id != generation || stage == Stage.IDLE || stage == Stage.FAILED) return
        failure = reason
        queue.clear()
        pending = null
        stage = Stage.FAILED
    }
    private fun complete() {
        if (pending?.let { it.written && it.acked } == true) pending = null
    }

    private fun transition(id: Long, from: Stage, to: Stage): Boolean {
        if (id != generation || stage != from) return false
        stage = to
        return true
    }
}
