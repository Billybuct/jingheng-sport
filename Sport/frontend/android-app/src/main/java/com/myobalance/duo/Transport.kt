package com.myobalance.duo

import java.util.concurrent.atomic.AtomicLong

/**
 * 所有传输共用的一枚单调计数器。
 *
 * 只有"最近一次连接/断开时领到的号码"才算当前连接：蓝牙读线程和 WiFi 轮询线程都可能晚一拍，
 * 换了传输以后旧通道的回调必须被丢掉，否则界面会显示上一条链路的状态。
 */
class TransportEpoch {
    private val value = AtomicLong(0)
    fun next(): Long = value.incrementAndGet()
    fun current(): Long = value.get()
}

/** 能把板子的文本协议搬上来的通道。蓝牙 SPP 和板子自带热点各实现一次，上层不用分支。 */
interface DuoLink {
    val label: String
    val connected: Boolean

    /** 这条通道刚发出来的状态/数据包，现在还算不算数。 */
    fun isCurrent(epoch: Long): Boolean

    /** 发一条按键命令（不加换行：固件把 '\n' 也当按键收，连接页里那是"确认"）。 */
    fun send(command: String)

    fun disconnect(announce: Boolean = true)
    fun close()
}

/** 板上那台设备。discovered=true 表示是刚扫到的、还没配对。 */
data class PairedDevice(val name: String, val address: String, val bonded: Boolean = true)
