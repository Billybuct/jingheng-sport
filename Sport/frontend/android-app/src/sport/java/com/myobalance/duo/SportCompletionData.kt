package com.myobalance.duo

/** Values come only from the saved report, never the device's current display snapshot. */
internal fun completionMetricHelp(report: SportReport?): List<CompletionMetricHelp> = completionMetricHelp().map { base ->
    val emg=report?.emg
    val result=emg?.metrics?.get(base.id)
    val value=result?.value?.takeIf { usableMetric(report,base.id,it,result.reason) }
    val reason=when {
        emg==null || emg.observedFrames==0 -> "no_samples"
        emg.truncated -> "capture_limit"
        emg.source=="demo" -> "simulated"
        result?.value!=null && value==null -> "invalid_signal"
        else -> result?.reason ?: "invalid_signal"
    }
    val status=if(value!=null) "本次显示已保存的分析值；服务端不重算这些客户端报告值。" else completionMissingReason(reason)
    base.copy(
        displayValue=value?.let(::formatEmgNumber) ?: base.displayValue,
        unit=if(value!=null && base.id in setOf("ratio","trend")) "%" else base.unit,
        availability=status,
        sections=if(emg==null) base.sections else base.sections.mapIndexed { index,section ->
            if(index!=base.sections.lastIndex) section else section.copy(body=section.body.substringBefore("当前")+"\n本次："+status)
        }
    )
}

private fun usableMetric(report:SportReport?,id:String,value:Double,reason:String?):Boolean {
    val emg=report?.emg?:return false
    if(emg.version!=1 || emg.source!="adc" || emg.transport=="none" || emg.validFrames<=0 || emg.configuredChannels!=2 ||
        emg.truncated || reason!=null || !value.isFinite())return false
    val last=emg.lastFrame?:return false
    if(!last.calibrated || last.simulated || last.source!="adc" || !sportEmgFrameMatchesPlan(last,report.plan))return false
    return when(id){
        "ratio","asymmetry","coactivation" -> value in 0.0..100.0
        "difference" -> value in -100.0..100.0
        "trend","rms" -> value in -100.0..1.0e12
        "iemg" -> value in 0.0..1.0e12
        else -> false
    }
}

private fun formatEmgNumber(value:Double):String =
    if(kotlin.math.abs(value)>=10_000.0) String.format(java.util.Locale.ROOT,"%.2e",value)
    else String.format(java.util.Locale.ROOT,"%.1f",value).removeSuffix(".0")

internal fun completionMissingReason(reason:String?):String=when(reason){
    "no_samples" -> "本次未采集到设备信号，旧报告不会补造数据。"
    "simulated" -> "收到的是模拟数据，不作为真实测量结果。"
    "invalid_signal" -> "来源、校准、通道或信号质量条件不足，暂不计算。"
    "channel_roles_unknown" -> "尚未确认左右或主动／拮抗肌映射，不能直接使用目标／观察通道代替。"
    "rms_unavailable" -> "当前协议未提供已确认的 RMS 数据，不能把设备字段直接当作 RMS。"
    "raw_emg_required" -> "缺少已标定幅度及明确时间单位的完整肌电数据，不能计算 μV·s。"
    "comparison_unavailable" -> "没有同条件、同处理方法的有效前后对比片段。"
    "capture_limit" -> "已达到采集上限，结果不完整，暂不输出分析值。"
    "mixed_context" -> "来源或采集条件发生变化，不能合并为同一分析结果。"
    "unit_unknown" -> "信号单位与处理方式尚未确认，不能换算成物理量。"
    else -> "缺少可用分析结果，暂不显示数值。"
}

internal fun completionCaptureSummary(report:SportReport?):String {
    val emg=report?.emg?:return "当前报告暂无有效肌电分析数据。"
    if(emg.observedFrames==0)return "本次未采集到设备信号。"
    val source=when(emg.source){"adc"->"设备标记 ADC";"demo"->"模拟数据，非真实测量";"mixed"->"混合来源";else->"来源未确认"}
    val transport=when(emg.transport){"ble"->"BLE";"wifi_snapshot"->"Wi-Fi 设备链路，可能漏帧";"spp"->"经典蓝牙";"mixed"->"混合传输";else->"传输未确认"}
    val limits=if(emg.truncated) "\n已达采集上限，记录不完整。" else ""
    return "已观察 ${emg.observedFrames} 帧 · 可用 ${emg.validFrames} 帧 · 接收观察 ${formatEmgNumber(emg.durationMs/1000.0)} 秒\n"+
        "$source · $transport\n间断 ${emg.gaps} 次 · 分段 ${emg.interruptions} 次；非原始波形记录，未证明 μV 标定。"+limits
}
