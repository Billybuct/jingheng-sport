package com.myobalance.duo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** DuoSport 1.5 BLE UART. No bonding, command retries, or automatic mode changes.
 * All mutable state and Android operations are serialized by this instance's monitor.
 * The default ATT MTU (20 payload bytes) is sufficient; LineFramer preserves fragments.
 */
@SuppressLint("MissingPermission")
class BleLink(
    private val context: Context,
    private val clock: TransportEpoch,
    private val onState: (Long, String, Boolean) -> Unit,
    private val onPacket: (Long, Packet) -> Unit
) : DuoLink {
    override val label = "蓝牙 BLE"
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val timer = Executors.newSingleThreadScheduledExecutor()
    private val session = BleSession()
    private var closed = false
    private var generation = 0L
    private var epoch = 0L
    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var cccd: BluetoothGattDescriptor? = null
    private var framer = LineFramer()
    private var watchdog: ScheduledFuture<*>? = null
    private var scan: Search? = null

    override val connected: Boolean
        @Synchronized get() = !closed && session.ready && isCurrent(epoch)

    @Synchronized override fun isCurrent(epoch: Long): Boolean =
        epoch != 0L && epoch == this.epoch && epoch == clock.current() &&
            session.stage != BleSession.Stage.IDLE && session.stage != BleSession.Stage.FAILED && !closed

    private class Search(
        val scanner: BluetoothLeScanner,
        val epoch: Long,
        val onFound: (List<PairedDevice>) -> Unit,
        val onError: (Exception) -> Unit
    ) {
        val found = LinkedHashMap<String, PairedDevice>()
        lateinit var callback: ScanCallback
        var timeout: ScheduledFuture<*>? = null
    }

    /** Nearby BLE devices, not paired devices. Completion is delivered once unless cancelled. */
    @Synchronized fun discover(
        seconds: Long = 8,
        onFound: (List<PairedDevice>) -> Unit,
        onError: (Exception) -> Unit = {}
    ) {
        stopScan()
        try {
            check(!closed) { "BLE 通道已关闭。" }
            val adapter = manager?.adapter ?: error("此设备没有蓝牙适配器。")
            check(adapter.isEnabled) { "请先打开蓝牙。" }
            val scanner = adapter.bluetoothLeScanner ?: error("无法开始 BLE 扫描。")
            val search = Search(scanner, clock.current(), onFound, onError)
            search.callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) = collect(search, result)
                override fun onBatchScanResults(results: MutableList<ScanResult>) {
                    results.forEach { collect(search, it) }
                }
                override fun onScanFailed(errorCode: Int) {
                    synchronized(this@BleLink) {
                        if (scan !== search) return
                        val report = search.epoch == clock.current()
                        stopScan()
                        if (report) search.onError(IllegalStateException("BLE 扫描失败：$errorCode"))
                    }
                }
            }
            scan = search
            search.timeout = timer.schedule({
                synchronized(this@BleLink) {
                    if (scan === search) {
                        val report = search.epoch == clock.current()
                        val rows = search.found.values.sortedBy { it.name }
                        stopScan()
                        if (report) search.onFound(rows)
                    }
                }
            }, seconds.coerceIn(1, 30), TimeUnit.SECONDS)
            scanner.startScan(emptyList(), ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), search.callback)
        } catch (e: Exception) {
            stopScan()
            onError(e)
        }
    }

    @Synchronized private fun collect(search: Search, result: ScanResult) {
        if (scan !== search || closed) return
        if (search.epoch != clock.current()) { stopScan(); return }
        try {
            val record = result.scanRecord
            val name = record?.deviceName ?: result.device.name
            if (name?.startsWith("DuoSport-") != true &&
                record?.serviceUuids?.contains(ParcelUuid(SERVICE_UUID)) != true) return
            val address = result.device.address
            if (search.found.size < 64 || search.found.containsKey(address)) {
                search.found[address] = PairedDevice(name ?: "DuoSport BLE", address, bonded = false)
            }
        } catch (e: Exception) {
            stopScan()
            search.onError(e)
        }
    }

    private fun stopScan() {
        val old = scan ?: return
        scan = null
        old.timeout?.cancel(false)
        runCatching { old.scanner.stopScan(old.callback) }
    }

    @Synchronized fun connect(address: String) {
        check(!closed) { "BLE 通道已关闭。" }
        release()
        epoch = clock.next()
        val id = generation
        val owner = epoch
        session.begin(id, SystemClock.elapsedRealtime())
        try {
            val adapter = manager?.adapter ?: error("此设备没有蓝牙适配器。")
            check(adapter.isEnabled) { "请先打开蓝牙。" }
            onState(owner, "正在连接 BLE 并订阅数据…（最长 20 秒，无需配对）", false)
            // A reentrant consumer may cancel or replace this attempt from onState.
            if (!live(id)) return
            watchdog = timer.scheduleAtFixedRate({
                synchronized(this@BleLink) {
                    if (id != generation || closed) return@synchronized
                    if (owner != clock.current()) { release(); return@synchronized }
                    session.tick(id, SystemClock.elapsedRealtime())
                    checkFailure(id)
                }
            }, 250, 250, TimeUnit.MILLISECONDS)
            val local = adapter.getRemoteDevice(address)
                .connectGatt(context, false, callback(id), BluetoothDevice.TRANSPORT_LE)
                ?: error("系统拒绝创建 BLE GATT 连接。")
            if (!live(id)) { runCatching { local.close() }; return }
            gatt = local
        } catch (e: Exception) {
            fail(id, "BLE 连接失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun live(id: Long): Boolean = !closed && id == generation && isCurrent(epoch)
    private fun accepts(id: Long, local: BluetoothGatt): Boolean = live(id) && gatt === local

    private fun callback(id: Long) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(local: BluetoothGatt, status: Int, newState: Int) {
            synchronized(this@BleLink) {
                if (!accepts(id, local)) return
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    fail(id, "BLE 已断开（GATT $status）；未确认命令已取消，不会自动重试。")
                } else if (newState == BluetoothProfile.STATE_CONNECTED && session.connected(id)) {
                    try {
                        check(local.discoverServices()) { "系统拒绝发现 BLE 服务。" }
                    } catch (e: Exception) { fail(id, "BLE 服务发现失败：${e.message}") }
                }
            }
        }

        override fun onServicesDiscovered(local: BluetoothGatt, status: Int) {
            synchronized(this@BleLink) {
                if (!accepts(id, local) || session.stage != BleSession.Stage.SERVICES) return
                try {
                    check(status == BluetoothGatt.GATT_SUCCESS) { "GATT $status" }
                    val service = local.getService(SERVICE_UUID) ?: error("找不到 DuoSport BLE 服务。")
                    val input = service.getCharacteristic(RX_UUID) ?: error("找不到 RX。")
                    val output = service.getCharacteristic(TX_UUID) ?: error("找不到 TX。")
                    check(input.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) { "RX 不支持有响应写入。" }
                    check(output.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) { "TX 不支持通知。" }
                    val descriptor = output.getDescriptor(CCCD_UUID) ?: error("TX 缺少 CCCD。")
                    check(local.setCharacteristicNotification(output, true)) { "系统拒绝开启 TX 通知。" }
                    rx = input; tx = output; cccd = descriptor
                    check(session.services(id))
                    check(writeSubscription(local, descriptor)) { "系统拒绝写入 CCCD。" }
                } catch (e: Exception) { fail(id, "BLE 订阅失败：${e.message}") }
            }
        }

        override fun onDescriptorWrite(local: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            synchronized(this@BleLink) {
                if (!accepts(id, local) || descriptor !== cccd || session.stage != BleSession.Stage.SUBSCRIBING) return
                if (status != BluetoothGatt.GATT_SUCCESS) { fail(id, "BLE CCCD 订阅失败：$status"); return }
                if (session.subscribed(id)) onState(epoch, "BLE 已连接并订阅，无需配对。", true)
                // Firmware sends identity on subscription. Do not send mode/radio commands.
            }
        }

        override fun onCharacteristicWrite(local: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            synchronized(this@BleLink) {
                if (!accepts(id, local) || characteristic !== rx) return
                session.writeComplete(id, status == BluetoothGatt.GATT_SUCCESS)
                if (!checkFailure(id)) drain(id)
            }
        }

        @Deprecated("Only used on Android before API 33")
        override fun onCharacteristicChanged(local: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                @Suppress("DEPRECATION")
                val value = characteristic.value?.copyOf() ?: return
                notification(id, local, characteristic, value)
            }
        }

        override fun onCharacteristicChanged(local: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (Build.VERSION.SDK_INT >= 33) notification(id, local, characteristic, value.copyOf())
        }
    }

    @Suppress("DEPRECATION")
    private fun writeSubscription(local: BluetoothGatt, descriptor: BluetoothGattDescriptor): Boolean {
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE.copyOf()
        return if (Build.VERSION.SDK_INT >= 33) {
            local.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = value
            local.writeDescriptor(descriptor)
        }
    }

    @Synchronized private fun notification(id: Long, local: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray) {
        if (!accepts(id, local) || characteristic !== tx) return
        // Identity notifications may precede the descriptor callback; still inspect gap lines.
        val dropped = framer.dropped
        val lines = framer.feed(bytes)
        if (framer.dropped != dropped) { fail(id, "BLE 数据行损坏或过长，已断开；请重连。 "); return }
        for (line in lines) {
            if (!accepts(id, local)) return
            session.line(id, line)
            val packet = DuoProtocol.parse(line)
            if (packet != null && id == generation && epoch == clock.current() && !closed) onPacket(epoch, packet)
            if (id != generation) return
            if (checkFailure(id) || !live(id)) return
        }
        if (!checkFailure(id)) drain(id)
    }

    @Synchronized override fun send(command: String) {
        val id = generation
        if (!connected) return
        if (!BleSession.validCommand(command)) {
            onState(epoch, "BLE 仅接受单个可打印 ASCII 字符（不能为逗号）；未发送。", true)
            return
        }
        session.enqueue(id, command)
        if (!checkFailure(id)) drain(id)
    }

    @Suppress("DEPRECATION")
    private fun drain(id: Long) {
        if (!live(id)) return
        val command = session.takeWrite(id, SystemClock.elapsedRealtime()) ?: return
        try {
            val local = gatt ?: error("GATT 已关闭。")
            val characteristic = rx ?: error("RX 不可用。")
            val bytes = command.toByteArray(Charsets.US_ASCII)
            val accepted = if (Build.VERSION.SDK_INT >= 33) {
                local.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                characteristic.value = bytes
                local.writeCharacteristic(characteristic)
            }
            check(accepted) { "系统拒绝写入。" }
        } catch (e: Exception) {
            fail(id, "BLE 写入失败：${e.message}；结果未知，后续命令已取消，未重试。")
        }
    }

    private fun checkFailure(id: Long): Boolean {
        val reason = session.failure ?: return false
        fail(id, reason)
        return true
    }

    private fun fail(id: Long, reason: String) {
        if (id != generation) return
        val owner = epoch
        val report = owner != 0L && owner == clock.current() && !closed
        release()
        // NEVER advance the shared epoch from a callback: another link may already own it.
        if (report && owner == clock.current()) onState(owner, reason, false)
    }

    /** Invalidate callbacks before Android disconnect/close (which can trigger callbacks). */
    private fun release() {
        stopScan()
        generation++
        session.cancel(session.generation)
        watchdog?.cancel(false)
        watchdog = null
        val old = gatt
        gatt = null; rx = null; tx = null; cccd = null
        framer = LineFramer()
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.close() }
        }
    }

    @Synchronized override fun disconnect(announce: Boolean) {
        val owner = epoch
        val hadAttempt = session.stage != BleSession.Stage.IDLE || gatt != null
        release()
        if (announce && hadAttempt && owner != 0L && owner == clock.current() && !closed) {
            onState(owner, "已断开本应用的 BLE 连接。", false)
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        release()
        timer.shutdownNow()
    }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val RX_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val TX_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        val INFO_UUID: UUID = UUID.fromString("6e400004-b5a3-f393-e0a9-e50e24dcca9e")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
