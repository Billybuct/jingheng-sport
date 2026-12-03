package com.myobalance.duo

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

data class DeviceState(val connected:Boolean=false, val message:String="尚未连接", val paired:List<PairedDevice> = emptyList(),
    val frame:Frame?=null, val ecg:Packet.Ecg?=null, val calibrated:Boolean=false, val fresh:Boolean=false,
    val generation:Int=0, val simulated:Boolean=false, val notice:String?=null, val points:List<Frame> = emptyList(),
    /** 心电波形：每条 E 帧的 (下沿,上沿)，板子屏坐标 0..159 —— 和板子屏幕上那条曲线同源。 */
    val ecgPoints:List<Pair<Int,Int>> = emptyList(),
    val transport:String="", val host:String=WifiLink.DEFAULT_HOST, val discovering:Boolean=false,
    val board:Packet.Board? = null,
    val firmware:String?=null,val bootId:String?=null,val protocolEpoch:Long?=null,val devicePhase:Int?=null,
    val controlBusy:Boolean=false,val configuredChannels:Int?=null,val source:String="unknown",
    val timing:Packet.Timing?=null,val rawSamplesReceived:Long=0,val rawLast:Packet.RawSample?=null,
    val historyGaps:Long=0)

private fun saturatedAdd(value:Long, delta:Long):Long =
    if(delta <= 0) value else if(value > Long.MAX_VALUE-delta) Long.MAX_VALUE else value+delta

/**
 * 只有传输状态。康复处方和运动训练都不在这里。
 *
 * Sport 使用 BLE 或设备热点；旧 SPP 通道保留给旧入口。1.5.0 固件三种无线方式互斥。
 * 换通道时 [TransportEpoch] 会作废旧通道的所有在途回调，界面不会混进上一条链路的数据。
 */
class DeviceModel(app:Application):AndroidViewModel(app) {
    private val clock=TransportEpoch()
    private val mutable=MutableStateFlow(DeviceState())
    val state=mutable.asStateFlow()
    private val gate=TimestampGate()
    private val calibrationBoundary=CalibrationBoundary()
    private var family=""
    private var last=0L
    private data class SampleObserver(val sample:(DeviceSample)->Unit,val boundary:()->Unit)
    private val sampleObservers=java.util.concurrent.CopyOnWriteArraySet<SampleObserver>()
    private val sampleRun=java.util.UUID.randomUUID().toString()
    private var sampleSequence=0L
    /** Direct callbacks avoid collecting only the latest, conflated display state. No replay. */
    fun observeSamples(onSample:(DeviceSample)->Unit,onBoundary:()->Unit={}):AutoCloseable {
        val observer=SampleObserver(onSample,onBoundary)
        sampleObservers.add(observer)
        return AutoCloseable { sampleObservers.remove(observer) }
    }
    private fun sampleBoundary(){sampleObservers.forEach{it.boundary()}}
    private fun publishSample(frame:Frame){
        val s=mutable.value
        val transport=when(active){ble->"ble";wifi->"wifi_snapshot";bluetooth->"spp";else->return}
        val sample=DeviceSample(++sampleSequence,"$sampleRun:${clock.current()}:${s.generation}",last,frame,
            transport,s.firmware,s.bootId,s.protocolEpoch,s.configuredChannels,s.source,s.calibrated,s.simulated)
        sampleObservers.forEach{it.sample(sample)}
    }
    private val controls=Mutex()
    private val scans=AtomicLong()
    private var boardRevision=0L
    private var controlInvalidations=0L
    /** 最近一次「确认板子在哪一页」的时刻（elapsedRealtime）。WiFi 每 200ms 轮询一次都会刷新；
     *  蓝牙只在板子主动打行时刷新 —— 所以这个值可能很旧，判断前必须看时间戳。 */
    @Volatile private var boardAt=0L
    private val bluetooth=BluetoothLink(app,clock,::onState,::onPacket)
    private val ble=BleLink(app,clock,::onState,::onPacket)
    private val wifi=WifiLink(app,clock,::onState,::onPacket)
    @Volatile private var active:DuoLink?=null
    init { viewModelScope.launch { while(true) { delay(250); mutable.update { it.copy(fresh=it.connected&&last>0&&SystemClock.elapsedRealtime()-last<=3000) } } } }
    fun notice(value:String?) { mutable.update { it.copy(notice=value) } }

    /** 只读已配对列表（不触发搜索，历史入口保持原语义）。 */
    fun paired() { runCatching { bluetooth.paired() }.onSuccess { list->mutable.update { it.copy(paired=list) } }.onFailure { notice(if(it is SecurityException)"没有蓝牙权限，请在系统设置里允许「附近的设备」。" else it.message?:"无法读取蓝牙，请检查系统权限。") } }

    /** 已配对 + 扫到的附近设备，合并去重；DuoSport 排最前。 */
    fun discover() {
        if (mutable.value.discovering) return
        mutable.update { it.copy(discovering=true) }
        fun fail(e: Throwable) { mutable.update { it.copy(discovering=false) }
            notice(if(e is SecurityException)"没有扫描权限，请在系统设置里允许「附近的设备」。" else e.message?:"搜索蓝牙失败。") }
        runCatching { bluetooth.discover(onFound = { found -> mutable.update { s->
            s.copy(discovering=false, paired=(found+s.paired).distinctBy { it.address }
                .sortedWith(compareBy({ it.name!="DuoSport" }, { !it.bonded }, { it.name })))
        } }, onError = ::fail) }.onFailure(::fail)
    }

    fun discoverBle() {
        if(mutable.value.discovering)return
        val request=scans.incrementAndGet()
        mutable.update{it.copy(discovering=true,paired=emptyList())}
        fun fail(error:Exception) {
            if(request!=scans.get())return
            mutable.update{it.copy(discovering=false)}
            notice(if(error is SecurityException)"没有 BLE 扫描权限，请允许附近设备/定位权限。" else error.message?:"BLE 扫描失败。")
        }
        runCatching{ble.discover(onFound={found->
            if(request==scans.get())mutable.update{it.copy(discovering=false,paired=found.distinctBy{row->row.address}.sortedBy{row->row.name})}
        },onError=::fail)}.onFailure{fail(it as? Exception?:IllegalStateException("BLE 扫描失败"))}
    }

    private fun reset() { sampleBoundary();gate.reset();family="";last=0;mutable.update { it.copy(frame=null,ecg=null,fresh=false,calibrated=false,
        points=emptyList(),ecgPoints=emptyList(),timing=null,rawSamplesReceived=0,rawLast=null,historyGaps=0,
        generation=it.generation+1) } }

    private fun start(link:DuoLink, host:String?) {
        val old=active
        active=link
        if(old!=null&&old!==link) old.disconnect(false)
        if(link!==ble&&old!==ble)ble.disconnect(false)
        scans.incrementAndGet()
        clock.next()
        calibrationBoundary.clear()
        reset()
        boardAt=0
        mutable.update { it.copy(connected=false,discovering=false,simulated=false,transport=link.label,host=host?:it.host,message="正在连接${link.label}…",
            board=null,firmware=null,bootId=null,protocolEpoch=null,devicePhase=null,controlBusy=false,configuredChannels=null,source="unknown") }
    }
    fun connect(address:String) { start(bluetooth,null); bluetooth.connect(address) }
    fun connectBle(address:String) { start(ble,null); ble.connect(address) }
    fun connectWifi(host:String) { val h=host.trim().ifEmpty{WifiLink.DEFAULT_HOST}; start(wifi,h); wifi.connect(h) }
    fun disconnect() { val old=active;active=null;old?.disconnect();ble.disconnect(false);clock.next();scans.incrementAndGet();calibrationBoundary.clear();reset();boardAt=0
        mutable.update{it.copy(connected=false,discovering=false,board=null,firmware=null,bootId=null,protocolEpoch=null,devicePhase=null,controlBusy=false,message="已断开设备连接。")}
    }
    fun send(command:String) {
        if(!DeviceControlGuard.userCommandAllowed(mutable.value.controlBusy))return
        sendControl(command)
    }
    private fun sendControl(command:String) { val link=active?:return; if(!link.connected)return
        if(link===ble&&!FirmwareContract.supportsModern(mutable.value.firmware)){notice("BLE 已订阅，但尚未确认兼容的固件身份，暂不发送控制命令。");return}
        if((link===ble||link===wifi)&&!FirmwareContract.acceptsSingleCommand(command)){notice("BLE/Wi-Fi 只接受单个 ASCII 命令。");return}
        // 1/2/3/5 都会换页（菜单里 5 = 进入当前项），所以"板子现在在哪一页"的缓存立刻作废，
        // 否则紧接着 0.5 s 内还会拿旧页面下判断 —— 正是"点运动却进了心电"的老路
        if(command in setOf("1","2","3","5","i")){
            val current=mutable.value
            if(FirmwareContract.supportsModern(current.firmware))calibrationBoundary.changingPage(current.protocolEpoch,
                startsSport=current.board?.page=="menu"&&(command=="3"||(command=="5"&&current.board.selected==2)))
            reset();boardAt=0;mutable.update{it.copy(board=null,devicePhase=null)}
        }
        link.send(command) }

    // ---------------------------------------------------------------- 遥控（实体按键那一套）

    private fun live():Boolean = active?.connected==true&&(active!==ble||FirmwareContract.supportsModern(mutable.value.firmware))

    /**
     * 用单调接收序号等待新页面信息，避免同一毫秒的有效反馈被漏掉。
     * 不能只读 `board.page` —— 蓝牙上它是"最后一次听到的"，可能已经过时几十秒
     * （运动模式的静息校准期间板子一行都不打）。
     */
    private fun sameLink(expected:Long)=DeviceControlGuard.sameLink(expected,clock.current(),live())

    private suspend fun awaitBoard(after:Long, ms:Long, expected:Long, failures:Long):Packet.Board? {
        val t0=SystemClock.elapsedRealtime()
        while(SystemClock.elapsedRealtime()-t0<ms) {
            if(!sameLink(expected)||!DeviceControlGuard.commandUnchanged(failures,controlInvalidations))return null
            if(DeviceControlGuard.freshBoard(expected,clock.current(),live(),after,boardRevision))return mutable.value.board
            delay(25)
        }
        return if(DeviceControlGuard.commandUnchanged(failures,controlInvalidations)&&DeviceControlGuard.freshBoard(expected,clock.current(),live(),after,boardRevision))mutable.value.board else null
    }

    private suspend fun awaitPage(page:String, after:Long, ms:Long, expected:Long, failures:Long):Boolean {
        val t0=SystemClock.elapsedRealtime()
        while(SystemClock.elapsedRealtime()-t0<ms) {
            if(!sameLink(expected)||!DeviceControlGuard.commandUnchanged(failures,controlInvalidations))return false
            if(DeviceControlGuard.freshBoard(expected,clock.current(),live(),after,boardRevision)&&mutable.value.board?.page==page)return true
            delay(25)
        }
        return DeviceControlGuard.commandUnchanged(failures,controlInvalidations)&&DeviceControlGuard.freshBoard(expected,clock.current(),live(),after,boardRevision)&&mutable.value.board?.page==page
    }

    /**
     * 1.5.0 用全局 i 回菜单；未知旧版本保留原探针。必须等到本连接的新菜单反馈。
     *
     * ⚠️ **绝不能在主菜单上发 `5`**：固件里菜单页的 `5` 是「进入当前项」
     * （sport_esp32.ino:711 → onLongPress → enterMenuItem）。旧代码靠一个可能过时的
     * `board.page` 猜自己在不在菜单，猜错时这一颗 `5` 直接把板子送进了错误模式。
     *
     * 安全探针是 `4`（上一项）：在菜单上只挪一格光标并回一行 `MENU,sel`；
     * 在连接页回 `CONN,sel`；其它页面固件直接忽略（`handleKey` 里 `phase != ModeSelect` 就 return）。
     * 只有**确认不在菜单**时才发 `5`，那时它才是「长按返回」的同义键。
     */
    private suspend fun ensureMenu(expected:Long):Boolean {
        if(!sameLink(expected))return false
        FirmwareContract.menuCommand(mutable.value.firmware)?.let{command->
            val marker=boardRevision
            val failures=controlInvalidations
            sendControl(command)
            return awaitPage("menu",marker,if(active is WifiLink)7000 else 3500,expected,failures)
        }
        if(SystemClock.elapsedRealtime()-boardAt<=500 && mutable.value.board?.page=="menu") return true

        val t0=boardRevision
        val failures=controlInvalidations
        sendControl("4")                                                   // 安全探针
        if(awaitBoard(t0,1200,expected,failures)?.page=="menu"&&sameLink(expected)) { sendControl("6"); return true }
        repeat(2) {
            if(!sameLink(expected)||!DeviceControlGuard.commandUnchanged(failures,controlInvalidations))return false
            val t=boardRevision
            sendControl("5")                                               // 已确认不在菜单，此时 5 = 返回
            if(awaitPage("menu",t,2000,expected,failures)) return true
        }
        return false
    }

    /** 回主菜单。成败只看板子自己回的那行页面信息，不再信缓存里的 `board.page`。 */
    fun goMenu():kotlinx.coroutines.Job {
        val expected=clock.current()
        val expectedBoot=mutable.value.bootId
        return viewModelScope.launch {
            if(controls.isLocked)return@launch
            controls.withLock {
            if(!sameLink(expected)||!DeviceControlGuard.sameControlIdentity(expectedBoot,mutable.value.bootId))return@withLock
            mutable.update{it.copy(controlBusy=true)}
            try {
                if(!ensureMenu(expected)&&sameLink(expected))notice("未收到新的主菜单反馈；请查看设备屏幕，不会自动重发。")
            } finally { if(clock.current()==expected)mutable.update{it.copy(controlBusy=false)} }
        } }
    }

    /**
     * 直接进菜单第 [item] 项（0 连接 / 1 心电 / 2 运动）。
     *
     * 到菜单以后**发数字键**，让固件自己选：`handleKey` 里菜单页的 `1/2/3` 是
     * 「`menuSel = k-'1'` 然后 `enterMenuItem()`」，和光标当前停在哪一格无关。
     *
     * 旧实现按三次 `4` 想把光标顶回第 0 项 —— 那是错的：菜单是 mod 3 循环
     * （`menuMove` 里 `(menuSel+3+d)%3`），按三次正好回到原处。于是最终落点变成
     * 「原光标 + item」，只有光标恰好在「连接」时才碰巧对，其余全进错模式。
     */
    fun goTo(item:Int):kotlinx.coroutines.Job {
        val expected=clock.current()
        val expectedBoot=mutable.value.bootId
        return viewModelScope.launch {
            if(controls.isLocked)return@launch
            controls.withLock {
            if(!sameLink(expected)||!DeviceControlGuard.sameControlIdentity(expectedBoot,mutable.value.bootId))return@withLock
            mutable.update{it.copy(controlBusy=true)}
            try {
            val target=item.coerceIn(0,2)
            val want=when(target){0->"conn";1->"ecg";else->"sport"}
            if(SystemClock.elapsedRealtime()-boardAt<=800&&mutable.value.board?.page==want)return@withLock
            if(!ensureMenu(expected)) {
                if(sameLink(expected))notice("没有确认设备回到主菜单，已停止后续切换。")
                return@withLock
            }
            if(!sameLink(expected)||!DeviceControlGuard.sameControlIdentity(expectedBoot,mutable.value.bootId))return@withLock
            val marker=boardRevision
            val failures=controlInvalidations
            sendControl(('1'+target).toString())
            if(awaitPage(want,marker,if(active is WifiLink)7000 else 2000,expected,failures)||!sameLink(expected))return@withLock
            if(!DeviceControlGuard.commandUnchanged(failures,controlInvalidations))return@withLock
            notice(if(target==2&&active !is WifiLink)"已发送运动切换命令；校准期间可能暂无模式帧，请查看设备屏幕。"
                else "未收到「${modeName(target)}」页面反馈，请查看设备屏幕；不会自动重发。")
            } finally { if(clock.current()==expected)mutable.update{it.copy(controlBusy=false)} }
        } }
    }

    /** 校准失败页上的重试键。 */
    fun retryCal() {
        val current=mutable.value
        if(!DeviceControlGuard.userCommandAllowed(current.controlBusy))return
        if(!DeviceControlGuard.canRetry(FirmwareContract.supportsModern(current.firmware),current.devicePhase,current.notice?.contains("校准失败")==true)){
            notice("当前不是校准失败页，不发送重试命令。")
            return
        }
        if(FirmwareContract.supportsModern(current.firmware))calibrationBoundary.changingPage(current.protocolEpoch,startsSport=true)
        send("n")
        if(FirmwareContract.supportsModern(current.firmware))mutable.update{it.copy(devicePhase=null)}
    }

    private fun modeName(item:Int)=when(item){0->"连接";1->"心电";2->"运动";else->"?"}

    private fun onState(epoch:Long, message:String, connected:Boolean) {
        viewModelScope.launch {
            if(epoch!=clock.current())return@launch
            if(!connected)sampleBoundary()
            mutable.update { it.copy(connected=connected,message=message,
                frame=if(connected)it.frame else null,ecg=if(connected)it.ecg else null,
                board=if(connected)it.board else null,
                controlBusy=connected&&it.controlBusy,
                fresh=connected&&it.fresh,calibrated=connected&&it.calibrated) }
        }
    }
    private fun onPacket(epoch:Long, packet:Packet) {
        viewModelScope.launch { if(epoch==clock.current())accept(packet) }
    }
    private fun accept(packet:Packet) {
        when(packet) {
            is Packet.Board->{
                val current=mutable.value
                calibrationBoundary.page(packet.page,current.protocolEpoch)
                if(DeviceControlGuard.invalidatesSamples(packet.page,family)&&
                    (current.calibrated||current.frame!=null||current.ecg!=null||current.fresh||current.points.isNotEmpty()||current.ecgPoints.isNotEmpty()))reset()
                boardAt=SystemClock.elapsedRealtime();boardRevision++
                mutable.update { it.copy(board=packet,
                    devicePhase=when(packet.page){"menu"->0;"conn"->1;"ecg"->7;else->it.devicePhase}) }
            }
            is Packet.Banner->{controlInvalidations++;calibrationBoundary.clear();reset();boardAt=0;mutable.update { it.copy(simulated=packet.simulated,firmware=packet.firmware,
                bootId=null,protocolEpoch=null,devicePhase=null,board=null,configuredChannels=null,source=if(packet.simulated)"demo"else"unknown") }}
            is Packet.Identity->{
                if(packet.bootId!=mutable.value.bootId){controlInvalidations++;calibrationBoundary.clear();reset();boardAt=0;mutable.update{it.copy(board=null,devicePhase=null,simulated=false,source="unknown")}}
                mutable.update{it.copy(firmware=packet.firmware,bootId=packet.bootId,
                    protocolEpoch=if(it.bootId==packet.bootId)it.protocolEpoch else null,configuredChannels=packet.channels)}
            }
            is Packet.FirmwareStatus->{
                val before=mutable.value
                if(before.bootId!=packet.bootId){controlInvalidations++;calibrationBoundary.clear()}
                calibrationBoundary.page(if(packet.phase in 2..6)"sport" else "other",packet.epoch)
                val valid=packet.calibrationValid&&packet.source=="adc"&&calibrationBoundary.accepts(packet.epoch)
                if(before.bootId!=packet.bootId||before.protocolEpoch!=packet.epoch||before.simulated!=(packet.source=="demo")||
                    (before.calibrated&&!valid)){
                    reset();boardAt=0
                }
                mutable.update{it.copy(firmware=packet.firmware,bootId=packet.bootId,protocolEpoch=packet.epoch,
                    devicePhase=packet.phase,simulated=packet.source=="demo",calibrated=valid,source=packet.source)}
            }
            is Packet.CalibrationV2->{
                val current=mutable.value
                if(FirmwareContract.supportsModern(current.firmware)&&!current.simulated&&
                    DeviceControlGuard.sameDeviceSession(current.bootId,current.protocolEpoch,packet.bootId,packet.epoch)&&calibrationBoundary.accepts(packet.epoch)){
                    reset();mutable.update{it.copy(protocolEpoch=packet.epoch,calibrated=true)}
                }
            }
            is Packet.CalibrationInvalid->{
                val current=mutable.value
                if(DeviceControlGuard.sameDeviceSession(current.bootId,current.protocolEpoch,packet.bootId,packet.epoch)){
                    calibrationBoundary.revoke(packet.epoch)
                    reset();mutable.update{it.copy(protocolEpoch=packet.epoch)}
                    if(packet.reason=="transport_gap")notice("设备报告传输缺口；已作废旧校准，不会自动重发控制命令。")
                }
            }
            is Packet.Timing->{
                val current=mutable.value
                if(DeviceControlGuard.sameDeviceSession(current.bootId,current.protocolEpoch,packet.bootId,packet.epoch)) {
                    mutable.update{it.copy(timing=packet)}
                }
            }
            is Packet.RawSample->{
                val current=mutable.value
                if(DeviceControlGuard.sameDeviceSession(current.bootId,current.protocolEpoch,packet.bootId,packet.epoch)) {
                    mutable.update{it.copy(rawSamplesReceived=saturatedAdd(it.rawSamplesReceived,1),rawLast=packet)}
                }
            }
            is Packet.RawBatch->{
                val current=mutable.value
                val rows=packet.samples.filter{
                    DeviceControlGuard.sameDeviceSession(current.bootId,current.protocolEpoch,it.bootId,it.epoch)
                }
                if(rows.isNotEmpty())mutable.update{state->state.copy(
                    rawSamplesReceived=saturatedAdd(state.rawSamplesReceived,rows.size.toLong()),
                    rawLast=rows.last())}
            }
            is Packet.HistoryGap->{
                val amount=packet.dropped.coerceAtMost(Long.MAX_VALUE.toULong()).toLong()
                if(packet.channel=="stream")sampleBoundary()
                mutable.update{it.copy(historyGaps=saturatedAdd(it.historyGaps,amount),
                    fresh=if(packet.channel=="stream")false else it.fresh)}
                notice(if(packet.channel=="stream")"设备连续帧出现缺口，训练采集已标记中断。"
                    else "设备原始采样历史出现缺口；不会把缺失数据补成连续信号。")
            }
            is Packet.CommandAck->{if(packet.result!="ok"){
                controlInvalidations++
                notice(if(packet.result=="not_subscribed")"设备未完成 BLE 通知订阅，命令未执行，请重新连接。" else "设备拒绝命令，当前页面不允许该操作。")
            }}
            is Packet.CommandError->{controlInvalidations++;notice("设备拒绝命令：${packet.reason}")}
            is Packet.Calibration->{if(!FirmwareContract.supportsModern(mutable.value.firmware)){reset();mutable.update { it.copy(calibrated=true) }}}
            is Packet.CalibrationFailed->{calibrationBoundary.revoke(mutable.value.protocolEpoch);reset();mutable.update{it.copy(devicePhase=5)};notice("设备校准失败（${packet.reason}），请核对贴片和设备屏幕。")}
            is Packet.Muscle->{
                if(family!="F") { if(family.isNotEmpty())reset();gate.reset();family="F" }
                if(!gate.accept(packet.frame.timestamp))return
                last=SystemClock.elapsedRealtime();boardAt=last;boardRevision++
                mutable.update { it.copy(frame=packet.frame,ecg=null,fresh=true,points=(it.points+packet.frame).takeLast(120),
                    board=if(it.board?.page=="sport")it.board else Packet.Board("sport"),devicePhase=6) }
                publishSample(packet.frame)
            }
            is Packet.Ecg->{
                if(family!="E") { reset();family="E" }
                if(!gate.accept(packet.timestamp))return
                last=SystemClock.elapsedRealtime();boardAt=last;boardRevision++
                mutable.update { it.copy(ecg=packet,frame=null,fresh=true,
                    // 每列都留着，画成瀑布/曲线；260 列 ≈ 12 秒，和派上那块遥控器的窗口一样长
                    ecgPoints=if(packet.low!=null&&packet.high!=null)(it.ecgPoints+(packet.low to packet.high)).takeLast(260) else it.ecgPoints,
                    board=if(it.board?.page=="ecg")it.board else Packet.Board("ecg"),devicePhase=7) }
            }
        }
    }
    fun background()=disconnect()
    override fun onCleared(){bluetooth.close();ble.close();wifi.close();super.onCleared()}
}
