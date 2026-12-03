package com.myobalance.duo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Patient task-first presentation only. No acquisition, calibration or persistence rules. */
@Composable internal fun jc(zh:String,en:String):String = if((LocalRehabResources.current?:androidx.compose.ui.platform.LocalContext.current.resources).configuration.locales[0].language=="zh")zh else en

@Composable internal fun JourneyNote(text:String){Surface(color=Color(0xFFFFF3E8),shape=RoundedCornerShape(12.dp)){Text(text,Modifier.padding(14.dp),style=MaterialTheme.typography.bodyMedium,color=Color(0xFF795534))}}
@Composable internal fun JourneySecondary(text:String,tag:String,onClick:()->Unit){OutlinedButton(onClick,Modifier.fillMaxWidth().heightIn(min=52.dp).testTag(tag),shape=RoundedCornerShape(14.dp)){Text(text,style=MaterialTheme.typography.labelLarge)}}
@Composable internal fun JourneyHeading(label:String,title:String,body:String){Column(verticalArrangement=Arrangement.spacedBy(6.dp)){Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary);RTitle(title);Text(body,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}}

@Composable internal fun JourneyHome(name:String,demo:Boolean,mode:RehabMode,minutes:Int?,frequency:Int?,pending:Boolean,saving:Boolean,start:()->Unit,plan:()->Unit,messages:()->Unit,records:()->Unit,profile:()->Unit,hasFeedback:Boolean){
    VPage("patient-home"){
        JourneyHeading(pc("visual_greeting",name),jc("今天，按计划来。","Today, follow your plan."),jc("先完成准备，再安心开始。","Get ready, then begin with confidence."))
        VCard{
            Text(pc(if(demo)"demo" else "plan_title"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
            RHeading(jc("上肢屈伸训练","Upper-limb training"));Text(modeName(mode),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(minutes!=null&&frequency!=null)Text(jc("每次 $minutes 分钟 · 每周 $frequency 次","$minutes min/session · $frequency times/week"),style=MaterialTheme.typography.bodyMedium)
            if(minutes==null)Text(pc("no_plan"),style=MaterialTheme.typography.bodyMedium)
            VPrimary(if(saving)jc("完成记录保存","Finish saving your record")else if(pending)pc("continue")else jc("开始准备","Get ready"),"start-plan",onClick=start)
            Text(if(demo)jc("演示流程 · 不计真实有效训练","Demo flow · not valid real training")else jc("按已下发方案执行，不自行增加训练量。","Follow the issued plan; do not increase the workload yourself."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column{VQuickLink(jc("查看完整方案与训练模式","Plan and comparison modes"),"home-plan",onClick=plan)}
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)){RHeading(jc("医生的反馈","Clinician feedback"));Text(if(hasFeedback)jc("有已审核内容可查看。","Reviewed feedback is available.")else pc("no_advice"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant);JourneySecondary(jc("查看消息","View messages"),"home-messages",messages)}
        Column{VQuickLink(pc("records"),"my-records",onClick=records);HorizontalDivider();VQuickLink(pc("profile"),"my-profile",onClick=profile)}
    }
}

@Composable internal fun JourneyTask(mode:RehabMode,onMode:(RehabMode)->Unit,plan:RehabPlan?,prescription:JSONObject?,demo:Boolean,startText:String,start:()->Unit,pending:RehabFlow?=null){
    var details by rememberSaveable{mutableStateOf(false)}
    VPage("task-page"){
        JourneyHeading(jc("本次安排","Your next session"),jc("先确认，再开始。","Review before you begin."),if(demo)jc("本机演示方案，不作为个人医疗处方。","Local demo plan, not a personal prescription.")else jc("训练内容以负责医生下发的方案为准。","Use the plan issued by your clinician."))
        VCard{
            val duration=plan?.duration?:prescription?.optInt("duration_minutes")
            val frequency=plan?.frequency?:prescription?.optInt("frequency_per_week")
            val total=plan?.totalSessions?:prescription?.optInt("total_sessions")
            RHeading(pc("plan_title"))
            if(duration!=null&&frequency!=null&&total!=null){Text(pc("plan_detail",duration,frequency,total),style=MaterialTheme.typography.bodyLarge);Text(plan?.note?:pc("plan_version"),style=MaterialTheme.typography.bodyMedium)}else RCopy(pc("no_plan"))
            VQuickLink(if(details)jc("收起阶段内容","Hide stages")else jc("查看阶段内容","View stages"),"task-stages"){details=!details}
            if(details){if(plan!=null)plan.stages.forEachIndexed{i,s->Column{RHeading("${i+1}. ${stageName(s,i)}");Text(jc("${s.minutes} 分钟","${s.minutes} min"),style=MaterialTheme.typography.bodySmall);Text(s.target,style=MaterialTheme.typography.bodyMedium);Text(s.instruction,style=MaterialTheme.typography.bodyMedium)}}else prescription?.optJSONArray("timeline")?.rows()?.forEach{j->Column{RHeading(j.optString("title"));Text(j.optString("target"),style=MaterialTheme.typography.bodyMedium);Text(j.optString("instruction"),style=MaterialTheme.typography.bodyMedium)}}}
        }
        if(pending==null)JourneyModes(mode,onMode)else JourneyNote(jc("有未完成的会话：${modeName(pending.mode)}。先继续并保存或放弃该会话，不能覆盖为新的训练。","Pending session: ${modeName(pending.mode)}. Continue and save or discard it before choosing a new session."))
        VPrimary(startText,"task-start",onClick=start)
    }
}
@Composable internal fun JourneyModes(mode:RehabMode,onMode:(RehabMode)->Unit){Column(verticalArrangement=Arrangement.spacedBy(10.dp)){RHeading(rs(R.string.rehab_choose_mode));RehabMode.entries.forEach{m->VChoice(modeName(m),mode==m,"mode-${m.name}"){onMode(m)}}}}

@Composable internal fun JourneyMessages(session:PortalSession,state:PortalState,local:RehabState,refresh:()->Unit,advice:()->Unit,report:(String)->Unit){
    val reviewed=if(session.demo)local.reports.filter{it.patientId==session.user.id&&!it.review.isNullOrBlank()}else emptyList()
    val approved=state.advice.filter{it.optString("status")=="approved"}
    VPage("messages-page"){
        JourneyHeading(jc("医生反馈 · 指导建议","Clinician feedback · guidance"),jc("需要知道的，放一起。","What matters, in one place."),jc("只显示已经审核的内容。","Only reviewed content appears here."))
        VQuickLink(pc("refresh"),"messages-refresh",onClick=refresh)
        if(approved.isEmpty()&&reviewed.isEmpty())JourneyNote(pc("no_advice"))
        approved.forEach{a->VCard{Text(pc("approved_advice"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary);Text(a.optString("content"),style=MaterialTheme.typography.bodyLarge);Text(a.optString("created_at"),style=MaterialTheme.typography.bodySmall)}}
        reviewed.forEach{r->VCard{RHeading(modeName(r.mode));Text(r.review.orEmpty(),style=MaterialTheme.typography.bodyLarge);VQuickLink(jc("查看关联记录","View linked record"),"message-report-${r.id}"){report(r.id)}}}
        VQuickLink(pc("advice"),"messages-guidance",onClick=advice)
        if(session.demo)Text(pc("demo_hint"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun JourneyPreparationHeader(step:Int){
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(jc("训练准备","Get ready"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            listOf(jc("确认安排","Plan"),jc("电极检查","Electrodes"),jc("校准准备","Calibration")).forEachIndexed{i,label->
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text("${i+1} · $label",style=MaterialTheme.typography.labelMedium,color=if(i==step)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(progress={if(i<=step)1f else 0f},modifier=Modifier.fillMaxWidth().height(4.dp),drawStopIndicator={})
                }
            }
        }
    }
}
@Composable internal fun JourneySignalPlaceholder(mode:RehabMode){Surface(shape=RoundedCornerShape(18.dp),color=Color(0xFFF0F5F2),border=BorderStroke(1.dp,Color(0xFFE1E9E5))){Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
    RHeading(jc("双通道采集","Two-channel acquisition"));Text(jc("本次为演示，未接入训练采集，不生成波形或激活指标。","This demo has no training acquisition. No waveforms or activation metrics are generated."),style=MaterialTheme.typography.bodyMedium)
    listOf(1,2).forEach{ch->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(channelName(mode,ch),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium);Text("—",style=MaterialTheme.typography.titleLarge)}}
}}}
