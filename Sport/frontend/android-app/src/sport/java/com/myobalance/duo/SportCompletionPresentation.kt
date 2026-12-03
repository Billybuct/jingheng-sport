package com.myobalance.duo

internal data class CompletionHelpSection(val heading: String, val body: String)

internal data class CompletionMetricHelp(
    val id: String,
    val title: String,
    val subtitle: String,
    val displayValue: String = "—",
    val unit: String = "",
    val sections: List<CompletionHelpSection>,
    val availability: String = ""
)

internal data class CompletionSummary(val minutes: Int, val completion: Int)

internal fun completionSummary(report: SportReport?): CompletionSummary = CompletionSummary(
    minutes = ((report?.seconds ?: 0) + 59) / 60,
    completion = report?.let { r ->
        if (r.plan.sumOf { it.sets } == 0) 0 else r.logs.size * 100 / r.plan.sumOf { it.sets }
    } ?: 0
)

private fun helpSections(look: String, why: String, _how: String, _note: String) = listOf(
    CompletionHelpSection("这项指标看什么", look),
    CompletionHelpSection("为什么要看它", why)
)

internal fun completionMetricHelp(): List<CompletionMetricHelp> = listOf(
    CompletionMetricHelp(
        id = "ratio", title = "反应比值", subtitle = "左右肌电反应对比",
        sections = helpSections(
            "比较左右两侧 RMS 的相对大小，观察同一动作、同一时间段内肌电反应的接近程度；它描述的是信号，不是肌力。",
            "将两侧信号放在同一尺度下看，便于记录重复训练时的相对差异；比例本身不提供医学判断，也不是训练达标线。",
            "弱侧 RMS÷强侧 RMS×100%。这里的弱侧、强侧仅指该片段 RMS 较小、较大的一侧；两侧信号须有效且分母大于零。",
            "应在相同动作、时间段与贴片条件下比较，不能把信号比值当作肌力比值。当前报告暂无对应分析数据，页面仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "difference", title = "左右差值", subtitle = "左右肌电幅度差", unit = "%",
        sections = helpSections(
            "观察左右两侧 RMS 的相对幅度差，并保留方向：左侧较高为正，右侧较高为负；正负号不表示训练表现的好坏。",
            "带方向的差值有助于分辨哪侧信号较高，并在相同条件下记录变化；它不是左右肌力差，也不构成好坏评分。",
            "(左 RMS−右 RMS)÷(左 RMS+右 RMS)×100%。保留计算结果的正负号；只有两侧信号有效且总和非零时才有意义。",
            "比较时须保持动作、时间段与贴片条件一致，不把正负号解释为优劣。当前报告暂无对应分析数据，页面仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "trend", title = "相对变化趋势", subtitle = "同条件下的变化", displayValue = "待对比",
        sections = helpSections(
            "比较训练前后肌电信号的变化模式，观察在可比条件下反应如何改变；这里呈现的是变化线索，不是肌肉疲劳诊断。",
            "连续记录可帮助回看相似训练中的信号变化，但动作方式、时长和贴片变化也会影响结果，不能仅凭趋势解释原因。",
            "选取训练前后可比较的信号片段，使用同一处理方法比较变化模式；没有稳定且一致的对比条件时，不生成趋势结论。",
            "应保持动作、时长与贴片条件相似，不可跨条件直接比较，也不能据此诊断疲劳。当前暂无可比分析数据，仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "rms", title = "RMS 相对变化", subtitle = "较本次初始的变化", unit = "%",
        sections = helpSections(
            "以本次初始 RMS 为参照，观察当前肌电幅度相对起点的变化；它描述幅度变化，不直接表示力量或训练成效。",
            "使用同一次训练的有效初始值作为参照，便于回看信号随训练过程的变化；幅度下降本身不能单独证明肌肉疲劳。",
            "(当前 RMS−初始 RMS)÷初始 RMS×100%。初始 RMS 须有效且大于零，当前信号也须有效，否则不应给出变化百分比。",
            "应保持动作与贴片条件一致；幅度下降只说明信号变化，不能单凭这一项判断疲劳。当前报告暂无对应分析数据，仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "asymmetry", title = "左右不对称百分比", subtitle = "左右差异占比", unit = "%",
        sections = helpSections(
            "观察左右 RMS 差异占两侧总量的比例，关注差异程度而非哪侧较高；绝对值处理后，不再保留左右方向信息。",
            "用统一比例描述两侧信号差异，便于在同条件下回看变化；它不是肌力评估，单个百分比也不能作为合格或异常判断。",
            "|左 RMS−右 RMS|÷(左 RMS+右 RMS)×100%。两侧信号均须有效且总和非零；公式中的绝对值只保留差异大小。",
            "应在同动作、同时间段与同贴片条件下比较，不能从该百分比推断哪侧更高。当前报告暂无对应分析数据，页面仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "coactivation", title = "共激活指数", subtitle = "两路肌肉的共同活动", unit = "%",
        sections = helpSections(
            "观察两个相关肌群在同一时间内共同活动的情况，用于理解肌群协同；它不是左右平衡指标，也不直接评价训练质量。",
            "主动肌和拮抗肌可能同时参与动作，记录共同活动有助于回看配合模式；同步放电并不意味着指数越高越好。",
            "先确定主动肌、拮抗肌与两路信号的对应关系，再对信号归一化，使用固定且一致的公式；处理方法不同的结果不可直接比较。",
            "不能仅凭同侧两肌同时放电推断协同好坏；肌群对应或贴片不正确时不能解释指数。当前暂无对应分析数据，仅展示说明。"
        )
    ),
    CompletionMetricHelp(
        id = "iemg", title = "iEMG 累计肌电活动", subtitle = "本次累计肌肉使用量", unit = "μV·s",
        sections = helpSections(
            "将一段时间内肌电信号的绝对值累计起来，描述该片段的累计肌电活动；结果同时受信号幅度和持续时长影响。",
            "在可比训练片段中回看累计活动量，可补充单一时刻幅度的信息；它不是力量、热量或训练成效评分，不能作这些量的替代。",
            "iEMG=∫|EMG(t)|dt，即对信号绝对值随时间积分。积分区间应明确；比较时需保持动作、贴片与时长条件一致。",
            "μV·s 仅适用于幅度真实标定且时间单位有效的情况；当前占位不表示已标定。报告暂无对应分析数据，页面仅展示说明。"
        )
    )
)
