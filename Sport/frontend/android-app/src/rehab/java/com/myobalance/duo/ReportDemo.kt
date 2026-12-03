package com.myobalance.duo

import java.util.Locale

/**
 * 演示记录的示例内容 —— 与 `D:\肌衡Duo_SES-DEMO-001_训练报告_副本.pdf` 逐字对齐
 * （同一份数据也在 `_preview/report_preview2.py` 的 `DEMO` 字典里，改一处请改两处）。
 *
 * 这些数字是演示数据，不是真实采集结果；真实记录的指标见 `onlineReportView`。
 */
internal object ReportDemo {
    private val CH1 = floatArrayOf(
        0.2f, 0.73f, 0.34f, 0.2f, -0.6f, -0.9f, -0.07f, 0.2f, 0.58f, 0.63f, -0.57f, -0.63f, -0.6f, -0.33f, 0.73f, 0.51f,
        -0.07f, -0.33f, -0.95f, -0.44f, 0.47f, 0.47f, 0.47f, -0.07f, -1f, -0.48f, -0.07f, 0.31f, 1f, -0.07f, -0.6f, -0.6f,
        -0.73f, 0.28f, 0.73f, 0.2f, 0.14f, -0.76f, -0.87f, -0.02f, 0.2f, 0.62f, 0.45f, -0.61f, -0.6f, -0.47f, -0.07f, 0.73f)
    private val CH2 = floatArrayOf(
        0.29f, 0.29f, -0.85f, -0.72f, 0.13f, 0.29f, 0.86f, 0.33f, -0.69f, -0.57f, -0.57f, 0f, 1f, 0.36f, 0f, -0.38f, -1f,
        -0.1f, 0.57f, 0.57f, 0.57f, -0.36f, -0.86f, -0.29f, 0f, 0.64f, 0.86f, -0.2f, -0.43f, -0.63f, -0.52f, 0.67f, 0.71f,
        0.29f, 0f, -0.89f, -0.68f, 0.29f, 0.29f, 0.86f, 0.24f, -0.86f, -0.57f, -0.29f, 0.29f, 1f, 0.29f, -0.14f)

    private const val TEAL = 0xFF127F81.toInt()
    private const val ORANGE = 0xFFE5834B.toInt()

    fun view(r:RehabReport, stamp:String, advice:String?):ReportView {
        val biceps = r.mode == RehabMode.BILATERAL_BICEPS
        val title = if (biceps) "左右二头肌对称训练" else "${r.mode.label}对称训练"
        val ch1 = if (biceps) "左侧二头肌" else r.mode.ch1
        val ch2 = if (biceps) "右侧二头肌" else r.mode.ch2
        val metricName = if (biceps) "左右对称性" else r.mode.metric
        val minutes = String.format(Locale.ROOT, "%02d:00", r.plan.duration)
        val pain = if (r.painBefore != null && r.painAfter != null) "${r.painBefore} → ${r.painAfter}" else "— → —"
        val quote = advice?.takeIf { it.isNotBlank() }
            ?: if (biceps) "今天继续完成左右二头肌对称训练。动作以稳定、缓慢为主，出现疼痛或明显代偿请立即停止。"
            else "今天继续完成${r.mode.label}训练。动作以稳定、缓慢为主，出现疼痛或明显代偿请立即停止。"
        return ReportView(
            title = title, reportNo = r.id, generatedAt = stamp,
            status = "有效记录", statusNote = "信号可靠度 96%",
            bannerTitle = "请结合临床诊断",
            bannerBody = "本报告仅提供双通道肌电包络的训练过程证据，须由医生结合病史、查体、功能量表与康复目标综合解读。",
            metrics = listOf(
                ReportMetric("训练时长", minutes, "完成度需结合当期医生处方"),
                ReportMetric("训练模式", title, "$ch1 + $ch2"),
                ReportMetric(metricName, "88%", "相对趋势指标"),
                ReportMetric("疼痛变化", pain, if (r.painBefore != null && r.painAfter != null) "未见记录性升高" else "未完整记录")),
            qualityBadge = "通过", qualityTitle = "本次信号是否可靠", qualityScore = "96%", qualityScoreLabel = "可靠度",
            qualityRows = listOf(
                "展示采样" to "20 Hz双通道包络趋势",
                "估算总帧数" to "14,400 帧",
                "估算有效帧" to "13,824 帧",
                "静息校准" to "已通过"),
            qualityNote = "有效帧数据根据训练时长、20 Hz输出和可靠度估算；报告不包含原始高频肌电频谱。",
            channelsBadge = "20 Hz包络", channelsTitle = "肌肉激活与相对关系",
            channels = listOf(
                ReportChannel("CH1 · $ch1", "本次观察：参与激活", TEAL, 237.13f, 0.73f, CH1),
                ReportChannel("CH2 · $ch2", "本次观察：参与激活", ORANGE, 263.33f, 0.68f, CH2)),
            stats = listOf(
                ReportStat(metricName, "88%"),
                ReportStat("患侧/健侧激活比", "0.84"),
                ReportStat("共同收缩趋势", "不适用")),
            stagesBadge = "已存档", stagesTitle = "开始、持续与结束阶段记录",
            stages = listOf(
                ReportStage("01", "训练开始", "完成静息校准后进入目标动作，系统开始同步双通道包络与计时。", "已记录"),
                ReportStage("02", "持续训练", "按医生处方分阶段完成目标动作，组间休息和功能动作衔接。", "已记录"),
                ReportStage("03", "训练结束", "主动结束并归档；指标与疼痛记录已同步医生端等待复核。", "已同步")),
            trendBadge = "68% → 88%", trendTitle = "近7次对称性变化",
            trendPoints = listOf(514.1f, 509.1f, 506.4f, 501.3f, 497.5f, 493.7f, 488.6f),
            trendFirst = "首次 68%", trendNow = "当前 88%", trendNote = "只比较同模式记录",
            adviceBadge = "医生端同步", adviceTitle = "已审核康复指导",
            adviceQuote = quote,
            adviceFoot = "AI训练助手只负责解释流程、节奏和安全停止提示；医生建议优先。",
            scopeTitle = "结果适用边界",
            scopeBody = "本报告反映双通道 20 Hz肌电包络的相对激活和训练趋势，用于康复过程记录。它不能直接代表绝对肌力，不能自动生成MMT/MRC肌力等级，也不用于独立诊断、疗效判定或替代医生的功能性康复评估。")
    }
}
