package com.myobalance.duo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val CompletionInk = Color(0xFF263E36)
private val CompletionMuted = Color(0xFF73877E)
private val CompletionGreen = Color(0xFF5E8C77)

// Page-local rendering only: the existing route owns the report and the return callback.
@Composable
internal fun SportCompletionPage(
    report: SportReport?,
    home: () -> Unit,
    background: @Composable () -> Unit = {}
) {
    val metrics = remember(report) { completionMetricHelp(report) }
    val summary = completionSummary(report)
    var helpId by rememberSaveable(report?.id) { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFFDFEDEA)).testTag("completion_page")) {
        val sheetHeight = maxHeight * .88f
        val topSpace = (maxHeight * .12f).coerceIn(28.dp, 100.dp)
        background()
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color.White.copy(alpha=.08f), Color(0x66EDF6F1)))))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal=20.dp, vertical=18.dp),
            horizontalAlignment=Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(topSpace))
            Surface(
                modifier=Modifier.widthIn(max=480.dp).fillMaxWidth(),
                shape=RoundedCornerShape(28.dp), color=Color.White.copy(alpha=.76f),
                border=BorderStroke(1.dp, Color.White.copy(alpha=.9f)), shadowElevation=8.dp
            ) {
                Column(Modifier.padding(18.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                    Surface(Modifier.size(52.dp), shape=CircleShape, color=Color(0xFFDCEEE3)) {
                        Box(contentAlignment=Alignment.Center) {
                            Text("✓", fontSize=30.sp, fontWeight=FontWeight.Medium, color=CompletionGreen)
                        }
                    }
                    Text("训练完成", Modifier.padding(top=10.dp), fontSize=30.sp, lineHeight=38.sp,
                        fontWeight=FontWeight.Bold, color=CompletionInk)
                    Text("今天的坚持，已经被记录。", Modifier.padding(top=5.dp),
                        fontSize=12.sp, lineHeight=18.sp, color=CompletionMuted, textAlign=TextAlign.Center)
                    Row(Modifier.fillMaxWidth().padding(vertical=17.dp), verticalAlignment=Alignment.CenterVertically) {
                        CompletionStat("${summary.minutes}m", "时长", "completion_duration", Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(34.dp).background(CompletionGreen.copy(alpha=.17f)))
                        CompletionStat("${summary.completion}%", "完成度", "completion_progress", Modifier.weight(1f))
                    }
                    HorizontalDivider(color=CompletionGreen.copy(alpha=.13f))
                    Text("本次训练概览", Modifier.fillMaxWidth().padding(top=13.dp, bottom=10.dp),
                        fontSize=15.sp, lineHeight=21.sp, fontWeight=FontWeight.Bold, color=CompletionInk)
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        metrics.take(6).chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                pair.forEach { metric ->
                                    CompletionMetricTile(metric, Modifier.weight(1f)) { helpId=metric.id }
                                }
                            }
                        }
                        CompletionMetricTile(metrics.last(), Modifier.fillMaxWidth(), wide=true) {
                            helpId=metrics.last().id
                        }
                    }
                    Text(completionCaptureSummary(report), Modifier.testTag("completion_capture_summary").padding(top=12.dp, bottom=13.dp),
                        color=CompletionMuted, fontSize=10.sp, lineHeight=16.sp, textAlign=TextAlign.Center)
                    CompletionButton("回到首页", Modifier.testTag("completion_home"), home)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        metrics.firstOrNull { it.id == helpId }?.let { metric ->
            key(metric.id) { CompletionHelpSheet(metric, sheetHeight) { helpId=null } }
        }
    }
}

@Composable
private fun CompletionStat(value: String, label: String, tag: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment=Alignment.CenterHorizontally) {
        Text(value, Modifier.testTag(tag), fontSize=25.sp, lineHeight=31.sp,
            color=CompletionInk, fontWeight=FontWeight.Bold)
        Text(label, Modifier.padding(top=2.dp), fontSize=11.sp, color=CompletionMuted)
    }
}

@Composable
private fun CompletionQuestionMark() {
    Box(Modifier.size(17.dp).border(1.dp, CompletionMuted.copy(alpha=.65f), CircleShape),
        contentAlignment=Alignment.Center) {
        Text("?", fontSize=11.sp, lineHeight=14.sp, color=CompletionMuted)
    }
}

@Composable
private fun CompletionMetricTile(
    metric: CompletionMetricHelp,
    modifier: Modifier,
    wide: Boolean = false,
    explain: () -> Unit
) {
    // The whole tile is the help target, including the small drawn question mark.
    // This keeps all seven targets larger than 48dp without squeezing the two-column labels.
    Surface(
        modifier=modifier.testTag("completion_metric_${metric.id}")
            .semantics { contentDescription="查看${metric.title}说明" }
            .clickable(role=Role.Button, onClick=explain),
        shape=RoundedCornerShape(14.dp), color=Color(0xBFF7FBF8),
        border=BorderStroke(1.dp, Color.White.copy(alpha=.85f))
    ) {
        if (wide) {
            Row(Modifier.padding(horizontal=12.dp, vertical=11.dp), verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(metric.title, Modifier.weight(1f, fill=false), fontSize=12.sp, lineHeight=17.sp,
                            color=CompletionInk, fontWeight=FontWeight.Medium)
                        CompletionQuestionMark()
                    }
                    Text(metric.subtitle, Modifier.padding(top=4.dp), fontSize=10.sp,
                        lineHeight=15.sp, color=CompletionMuted)
                }
                Spacer(Modifier.width(8.dp))
                CompletionMetricValue(metric)
            }
        } else {
            Box(Modifier.heightIn(min=88.dp).padding(horizontal=9.dp, vertical=8.dp)) {
                Column(Modifier.fillMaxWidth().align(Alignment.Center),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(metric.title, Modifier.fillMaxWidth().padding(horizontal=18.dp),
                        fontSize=11.sp, lineHeight=15.sp, fontWeight=FontWeight.Medium,
                        color=CompletionInk, textAlign=TextAlign.Center)
                    Spacer(Modifier.height(7.dp))
                    CompletionMetricValue(metric)
                }
                Box(Modifier.align(Alignment.TopEnd)) { CompletionQuestionMark() }
            }
        }
    }
}

@Composable
private fun CompletionMetricValue(metric: CompletionMetricHelp) {
    Row(verticalAlignment=Alignment.Bottom, horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(metric.displayValue, color=CompletionInk, fontSize=21.sp, lineHeight=27.sp,
            fontWeight=FontWeight.Bold)
        if (metric.unit.isNotEmpty()) {
            Text(metric.unit, Modifier.padding(bottom=3.dp), color=CompletionMuted, fontSize=10.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompletionHelpSheet(metric: CompletionMetricHelp, maxHeight: Dp, dismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest=dismiss,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        shape=RoundedCornerShape(topStart=28.dp, topEnd=28.dp),
        containerColor=Color(0xFFF1F7F3), contentColor=CompletionInk,
        scrimColor=Color(0xFF20332D).copy(alpha=.36f),
        dragHandle={ BottomSheetDefaults.DragHandle(color=CompletionMuted.copy(alpha=.35f)) }
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight)) {
            Box(Modifier.fillMaxWidth().padding(top=2.dp)) {
                Text(metric.title, Modifier.fillMaxWidth().testTag("completion_help_title")
                    .padding(horizontal=58.dp, vertical=10.dp), textAlign=TextAlign.Center,
                    fontSize=25.sp, lineHeight=33.sp, fontWeight=FontWeight.Bold)
                IconButton(onClick=dismiss, modifier=Modifier.align(Alignment.TopEnd)
                    .testTag("completion_help_close").semantics { contentDescription="关闭说明" }) {
                    Text("×", color=CompletionMuted, fontSize=26.sp)
                }
            }
            Text(metric.subtitle, Modifier.fillMaxWidth().padding(start=20.dp, end=20.dp, top=2.dp, bottom=15.dp),
                fontSize=12.sp, lineHeight=18.sp, color=CompletionMuted, textAlign=TextAlign.Center)
            Column(
                Modifier.weight(1f, fill=false).testTag("completion_help_body")
                    .verticalScroll(rememberScrollState()).padding(horizontal=18.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)
            ) {
                metric.sections.forEachIndexed { index, section ->
                    Surface(shape=RoundedCornerShape(17.dp),
                        color=if(index==0) Color(0xFFE3F0E7) else Color.White.copy(alpha=.85f),
                        border=BorderStroke(1.dp, Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(15.dp)) {
                            Text(section.heading, fontSize=14.sp, lineHeight=21.sp,
                                fontWeight=FontWeight.Bold, color=CompletionInk)
                            Text(section.body, Modifier.padding(top=6.dp), fontSize=13.sp,
                                lineHeight=21.sp, color=CompletionMuted)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal=18.dp, vertical=14.dp)) {
                CompletionButton("我知道了", Modifier.testTag("completion_help_confirm"), dismiss)
            }
        }
    }
}

@Composable
private fun CompletionButton(label: String, modifier: Modifier, action: () -> Unit) {
    Button(onClick=action, modifier=modifier.fillMaxWidth().heightIn(min=48.dp),
        shape=RoundedCornerShape(15.dp), contentPadding=PaddingValues(horizontal=18.dp, vertical=12.dp),
        colors=ButtonDefaults.buttonColors(containerColor=CompletionGreen, contentColor=Color.White)) {
        Text(label, fontSize=14.sp, lineHeight=21.sp, fontWeight=FontWeight.Bold)
    }
}
