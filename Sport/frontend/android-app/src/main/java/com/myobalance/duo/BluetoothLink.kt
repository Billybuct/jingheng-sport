package com.myobalance.duo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 经典蓝牙 SPP。板子是 ESP32（不是 BLE），固件里 `SerialBT.begin("DuoSport")`。
 *
 * 三件事是"连不上"的常见原因，这里各挡一层：
 *  1. 板上「连接」页选的必须是 **蓝牙**（选 WiFi 时固件根本不开 SPP）—— 蓝牙和热点互斥。
 *  2. 手机得先和 `DuoSport` 配对。已配对的直接连；扫到没配对的，这里会先 createBond()。
 *  3. 有些 ROM 的 SDP 查询查不到 ESP32 的串口服务，`createRfcommSocketToServiceRecord` 直接抛
 *     "read failed, socket might closed"。所以按 服务记录 → 不安全服务记录 → 反射通道 1 依次退。
 */
@SuppressLint("MissingPermission")
class BluetoothLink(
    private val context: Context,
    private val clock: TransportEpoch,
    private val onState: (Long, String, Boolean) -> Unit,
    private val onPacket: (Long, Packet) -> Unit
) : DuoLink {

    override val label = "蓝牙 SPP"
    @Volatile override var connected = false
        private set

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()
    private val writer = Executors.newSingleThreadExecutor()
    private val timer = Executors.newSingleThreadScheduledExecutor()

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var candidate: BluetoothSocket? = null
    @Volatile private var watchdog: ScheduledFuture<*>? = null
    @Volatile private var failure: Exception? = null

    private fun adapter(): BluetoothAdapter? = manager?.adapter

    override fun isCurrent(epoch: Long): Boolean = epoch != 0L && epoch == clock.current()

    // ---------------------------------------------------------------- 列表 / 搜索

    /** 已配对的设备。没配过对就抛异常（调用方转成提示）。 */
    fun paired(): List<PairedDevice> {
        val adapter = adapter() ?: throw IllegalStateException("此设备没有可用的蓝牙适配器。")
        check(adapter.isEnabled) { "请先在系统设置中打开蓝牙。" }
        return adapter.bondedDevices.orEmpty()
            .map { PairedDevice(it.name ?: "未命名设备", it.address, true) }
            .sortedWith(compareBy({ it.name != DUO_NAME }, { it.name }))
    }

    /**
     * 扫 `DuoSport` 这类没配过对的设备。扫完（[seconds] 秒）回调一次。
     * 蓝牙关闭 / 没给 BLUETOOTH_SCAN 权限时走 [onError]。
     */
    fun discover(seconds: Long = 8, onFound: (List<PairedDevice>) -> Unit, onError: (Exception) -> Unit = {}) {
        worker.execute {
            val found = LinkedHashMap<String, PairedDevice>()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.action != BluetoothDevice.ACTION_FOUND) return
                    @Suppress("DEPRECATION")
                    val device = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    val name = runCatching { device.name }.getOrNull() ?: return
                    val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
                    synchronized(found) { found[device.address] = PairedDevice(name, device.address, bonded) }
                }
            }
            val adapter = adapter()
            try {
                if (adapter == null || !adapter.isEnabled) error("蓝牙未打开，无法搜索附近设备。")
                context.registerReceiver(receiver, IntentFilter(BluetoothDevice.ACTION_FOUND))
            } catch (e: Exception) {
                onError(e)
                return@execute
            }
            try {
                adapter.cancelDiscovery()
                if (!adapter.startDiscovery()) error("系统拒绝开始搜索（检查「附近的设备」权限）")
                Thread.sleep(seconds * 1000)
                runCatching { adapter.cancelDiscovery() }
            } catch (e: Exception) {
                onError(e)
                return@execute
            } finally {
                runCatching { context.unregisterReceiver(receiver) }
            }
            onFound(synchronized(found) { found.values.toList() })
        }
    }

    // ---------------------------------------------------------------- 连接

    fun connect(address: String) {
        disconnect(false)
        val epoch = clock.next()
        onState(epoch, "正在连接…（最长等 20 秒）", false)
        worker.execute { attempt(address, epoch) }
    }

    private fun attempt(address: String, epoch: Long) {
        val adapter = adapter()
        var local: BluetoothSocket? = null
        try {
            if (adapter == null) error("此设备没有可用的蓝牙适配器。")
            if (!adapter.isEnabled) error("请先在系统设置中打开蓝牙。")
            val device = adapter.getRemoteDevice(address)
            val name = runCatching { device.name }.getOrNull() ?: address

            ensureBonded(device, name, epoch)
            if (!isCurrent(epoch)) return

            watchdog = timer.schedule({
                if (isCurrent(epoch) && !connected) {
                    clock.next()
                    runCatching { candidate?.close() }
                    onState(clock.current(), timeoutMessage(name), false)
                }
            }, TIMEOUT_S, TimeUnit.SECONDS)

            runCatching { adapter.cancelDiscovery() }
            val s = openSocket(device, epoch)
            local = s
            if (!isCurrent(epoch)) { runCatching { s.close() }; return }
            val out = s.outputStream
            synchronized(this) {
                if (!isCurrent(epoch)) { runCatching { s.close() }; return }
                socket = s
                output = out
                connected = true
            }
            watchdog?.cancel(false)
            onState(epoch, "蓝牙已连接：$name。板上不进 DEMO / ECG / SPORT 就不会有数据。", true)
            pump(s.inputStream, epoch)
        } catch (e: Exception) {
            if (isCurrent(epoch)) {
                connected = false
                runCatching { socket?.close() }
                socket = null
                output = null
                onState(epoch, explain(e), false)
            }
        } finally {
            watchdog?.cancel(false)
            watchdog = null
            candidate = null
            synchronized(this) {
                if (!isCurrent(epoch)) {
                    connected = false
                    runCatching { local?.close() }
                    if (socket === local) { socket = null; output = null }
                }
            }
        }
    }

    private fun pump(input: InputStream, epoch: Long) {
        val framer = LineFramer()
        val buffer = ByteArray(1024)
        while (isCurrent(epoch)) {
            val n = try {
                input.read(buffer)
            } catch (e: Exception) {
                if (isCurrent(epoch)) error("蓝牙读断了：${e.message}")
                return
            }
            if (n < 0) { if (isCurrent(epoch)) error("设备已断开（SPP 连接被另一端关闭）"); return }
            if (n == 0) continue
            for (line in framer.feed(buffer.copyOf(n))) {
                val packet = DuoProtocol.parse(line) ?: continue
                if (isCurrent(epoch)) onPacket(epoch, packet)
            }
        }
    }

    /** 没配对就先 createBond()，等系统配对对话框走完（ESP32 默认 PIN 1234）。 */
    private fun ensureBonded(device: BluetoothDevice, name: String, epoch: Long) {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        if (!isCurrent(epoch)) return
        onState(epoch, "「$name」还没配对，正在配对…手机弹出配对码时输入 1234（ESP32 默认）。", false)
        val latch = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                @Suppress("DEPRECATION")
                val changed = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (changed.address != device.address) return
                val state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (state == BluetoothDevice.BOND_BONDED || state == BluetoothDevice.BOND_NONE) latch.countDown()
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching { context.registerReceiver(receiver, filter) }
        try {
            if (!device.createBond()) error("系统不接受这次配对请求（可能已有别的配对在进行）")
            latch.await(45, TimeUnit.SECONDS)
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
        if (device.bondState != BluetoothDevice.BOND_BONDED) error("配对没有完成（超时或被取消）")
    }

    /**
     * 依次试三条路。任何一条 `connect()` 抛异常就换下一条 —— ESP32 的手机端兼容问题几乎都在这一步。
     */
    @Suppress("UNCHECKED_CAST")
    private fun openSocket(device: BluetoothDevice, epoch: Long): BluetoothSocket {
        val makers: List<() -> BluetoothSocket> = listOf(
            { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            {
                val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                method.invoke(device, 1) as BluetoothSocket
            }
        )
        var last: Exception? = null
        for (make in makers) {
            if (!isCurrent(epoch)) break
            val s = try {
                make()
            } catch (e: Exception) {
                last = e
                continue
            }
            candidate = s
            // ESP32 偶尔第一次 connect() 立刻回 "read failed"，隔 300ms 原样再试一次常就好了
            if (tryConnect(s)) return s
            last = failure
            runCatching { Thread.sleep(300) }
            if (isCurrent(epoch) && tryConnect(s)) return s
            last = failure
            runCatching { s.close() }
        }
        throw last ?: IllegalStateException("打不开 SPP 通道")
    }

    private fun tryConnect(s: BluetoothSocket): Boolean = try {
        s.connect()
        true
    } catch (e: Exception) {
        failure = e
        false
    }

    private fun timeoutMessage(name: String) =
        "连接「$name」超时（20 秒）。请确认：板上「连接」页选的是蓝牙、固件已经启动并且没显示 DEMO/ECG 以外的界面；" +
            "这台手机或电脑没占着这条 SPP（ESP32 同一时间只给一个客户端）。"

    private fun explain(e: Exception): String {
        val detail = e.message ?: e.javaClass.simpleName
        return "蓝牙连接失败：$detail\n" +
            "常见原因：板子「连接」页选的是 WiFi（这是与热点互斥的二选一）、没配对、被电脑的桥或另一台手机占着。"
    }

    // ---------------------------------------------------------------- 收发

    override fun send(command: String) {
        val out = output ?: return
        val epoch = clock.current()
        writer.execute {
            try {
                // 不带换行：固件 handleKey() 把 '\n' 也当按键，在连接页里那是"确认"
                out.write(command.toByteArray(Charsets.US_ASCII))
                out.flush()
            } catch (e: Exception) {
                if (isCurrent(epoch)) onState(epoch, "命令写入失败：${e.message}，请重连。", false)
                runCatching { socket?.close() }
            }
        }
    }

    override fun disconnect(announce: Boolean) {
        val was = connected || socket != null
        watchdog?.cancel(false)
        watchdog = null
        candidate = null
        connected = false
        output = null
        runCatching { socket?.close() }
        socket = null
        if (was) {
            val epoch = clock.next()
            if (announce) onState(epoch, "已断开本应用的蓝牙连接。", false)
        }
    }

    override fun close() {
        disconnect(false)
        worker.shutdownNow()
        writer.shutdownNow()
        timer.shutdownNow()
    }

    companion object {
        /** 标准串口服务 UUID；ESP32 arduino 的 BluetoothSerial 用的就是它。 */
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val DUO_NAME = "DuoSport"
        private const val TIMEOUT_S = 20L
    }
}
