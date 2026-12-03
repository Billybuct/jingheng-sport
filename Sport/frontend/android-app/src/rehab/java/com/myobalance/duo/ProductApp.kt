package com.myobalance.duo

import androidx.activity.compose.BackHandler
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import org.json.JSONArray
import java.text.DateFormat

@Composable internal fun NavGlyph(id:String){val ink=LocalContentColor.current;Canvas(Modifier.size(25.dp)){
    val w=size.width;val h=size.height;val stroke=2.dp.toPx()
    when(id){
        "today","patient","doctor"->{drawLine(ink,Offset(w*.15f,h*.4f),Offset(w*.5f,h*.1f),stroke);drawLine(ink,Offset(w*.5f,h*.1f),Offset(w*.85f,h*.4f),stroke);drawRect(ink,Offset(w*.25f,h*.4f),androidx.compose.ui.geometry.Size(w*.5f,h*.5f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke))}
        "trends"->{listOf(.1f to .8f,.35f to .5f,.58f to .65f,.9f to .2f).zipWithNext().forEach{(a,b)->drawLine(ink,Offset(w*a.first,h*a.second),Offset(w*b.first,h*b.second),stroke)}}
        "records","task","admin-tasks","admin-audit"->{drawRect(ink,Offset(w*.18f,h*.12f),androidx.compose.ui.geometry.Size(w*.64f,h*.76f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));repeat(3){drawLine(ink,Offset(w*.3f,h*(.35f+it*.18f)),Offset(w*.7f,h*(.35f+it*.18f)),stroke)}}
        "advice","messages","doctor-advice"->{drawRoundRect(ink,Offset(w*.1f,h*.15f),androidx.compose.ui.geometry.Size(w*.8f,h*.55f),androidx.compose.ui.geometry.CornerRadius(w*.1f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawLine(ink,Offset(w*.3f,h*.7f),Offset(w*.25f,h*.9f),stroke)}
        "admin"->{drawCircle(ink,w*.13f,Offset(w*.36f,h*.25f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawCircle(ink,w*.10f,Offset(w*.74f,h*.30f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawArc(ink,180f,180f,false,Offset(w*.06f,h*.5f),androidx.compose.ui.geometry.Size(w*.62f,h*.65f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawArc(ink,270f,90f,false,Offset(w*.5f,h*.53f),androidx.compose.ui.geometry.Size(w*.45f,h*.6f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke))}
        "admin-devices"->{drawRoundRect(ink,Offset(w*.25f,h*.08f),androidx.compose.ui.geometry.Size(w*.5f,h*.84f),androidx.compose.ui.geometry.CornerRadius(w*.08f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawLine(ink,Offset(w*.39f,h*.22f),Offset(w*.61f,h*.22f),stroke);drawCircle(ink,w*.04f,Offset(w*.5f,h*.78f))}
        else->{drawCircle(ink,w*.15f,Offset(w*.5f,h*.25f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawArc(ink,180f,180f,false,Offset(w*.15f,h*.5f),androidx.compose.ui.geometry.Size(w*.7f,h*.7f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke))}
    }
}}
@Composable private fun MissingScreen(home:()->Unit){RPage{RTitle(rs(R.string.rehab_missing));RCopy(rs(R.string.rehab_missing_hint));RButton(rs(R.string.rehab_home),onClick=home)}}
@Composable internal fun TrainingScreen(f:RehabFlow,model:RehabModel,saved:(RehabReport)->Unit,home:()->Unit){
    var after by rememberSaveable(f.id){mutableStateOf<Int?>(null)};var discard by remember{mutableStateOf(false)};var ending by remember{mutableStateOf(false)};var planDetails by rememberSaveable(f.id){mutableStateOf(false)}
    key(f.step){RPage("training-step-${f.step}"){
        RBadge()
        if(f.step in 0..2)JourneyPreparationHeader(f.step)
        when(f.step){
            0->{JourneyHeading(jc("第 1 步","Step 1"),jc("确认这次的安排","Review your session"),jc("核对训练内容，准备好再继续。","Check your plan before continuing."));RCard{RHeading(modeName(f.mode));Text(rs(R.string.rehab_plan_detail,f.plan.duration,f.plan.frequency,f.plan.totalSessions),style=MaterialTheme.typography.bodyLarge);Text(f.plan.note,style=MaterialTheme.typography.bodyMedium);VQuickLink(jc("查看完整阶段","View all stages"),"prepare-stages"){planDetails=!planDetails};if(planDetails)f.plan.stages.forEachIndexed{i,s->Text("${i+1}. ${stageName(s,i)} · ${s.minutes}",style=MaterialTheme.typography.bodyMedium)}};PainInput(R.string.rehab_pain_before,f.painBefore,model::painBefore);RButton(rs(R.string.rehab_next),tag="confirm-plan",onClick=model::confirm)}
            1->{JourneyHeading(jc("第 2 步","Step 2"),jc("核对两条通道","Check both channels"),jc("当前是演示流程，不会连接或校准真实采集设备。","This demo does not connect or calibrate real training acquisition."));RCard{RHeading(channelName(f.mode,1));RHeading(channelName(f.mode,2));Text(rs(R.string.rehab_placement_hint),style=MaterialTheme.typography.bodyMedium)};Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp).clickable{model.check(!f.checked)}.testTag("placement-check")){Checkbox(f.checked,{model.check(it)});Text(rs(R.string.rehab_checked),Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)};JourneyNote(rs(R.string.rehab_demo_calibration));RButton(rs(R.string.rehab_rest_start),f.checked,"start-rest",onClick=model::rest)}
            2->{val rest=f.calibration==RehabCalibration.REST;val waiting=f.calibration==RehabCalibration.REFERENCE_WAIT;val ready=f.calibration==RehabCalibration.READY
                RTitle(rs(if(rest)R.string.rehab_rest else if(waiting)R.string.rehab_reference_wait else if(ready)R.string.rehab_demo_ready else R.string.rehab_reference));Text(jc("静息与参考准备分开显示，不混用完成状态。","Rest and reference preparation have separate states."),style=MaterialTheme.typography.bodyMedium)
                RCard{RHeading(rs(if(rest)R.string.rehab_rest else if(waiting)R.string.rehab_reference_wait else if(ready)R.string.rehab_demo_ready else R.string.rehab_reference));Box(Modifier.fillMaxWidth().heightIn(min=160.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(progress={when{ready->1f;waiting->.5f;rest->(5-f.remaining)/10f;else->.5f+(4-f.remaining)/8f}},modifier=Modifier.size(140.dp),strokeWidth=6.dp);Text(if(f.remaining>0)f.remaining.toString()else if(ready)"✓"else "—",style=MaterialTheme.typography.displayLarge)};Text(jc("静息演示：","Rest demo: ")+if(rest)jc("进行中","Running")else jc("已完成","Complete"),style=MaterialTheme.typography.bodyMedium);Text(jc("参考演示：","Reference demo: ")+if(ready)jc("已完成","Complete")else if(waiting)jc("等待开始","Waiting")else if(rest)jc("未开始","Not started")else jc("进行中","Running"),style=MaterialTheme.typography.bodyMedium)}
                JourneyNote(rs(R.string.rehab_demo_calibration))
                if(waiting)RButton(rs(R.string.rehab_reference_start),tag="start-reference",onClick=model::reference)
                if(ready)RButton(rs(R.string.rehab_begin_training),tag="begin-training",onClick=model::start)
            }
            3->{val stage=f.plan.stages[f.stageIndex];Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){Text(rs(R.string.rehab_stage_progress,f.stageIndex+1,f.plan.stages.size),style=MaterialTheme.typography.bodyMedium);Text(timeText(f.seconds),style=MaterialTheme.typography.displayLarge,modifier=Modifier.testTag("training-timer"));Text(jc("演示计时 / 计划 ${timeText(f.plan.duration*60)}","Demo timer / plan ${timeText(f.plan.duration*60)}"),style=MaterialTheme.typography.bodySmall);RTitle(if(f.active)stageName(stage,f.stageIndex)else rs(R.string.rehab_paused));Text(stage.target,style=MaterialTheme.typography.titleMedium);Text(stage.instruction,style=MaterialTheme.typography.bodyMedium)}
                Row(Modifier.fillMaxWidth().testTag("training-stage-track"),horizontalArrangement=Arrangement.spacedBy(5.dp)){f.plan.stages.forEachIndexed{i,s->LinearProgressIndicator(progress={when{f.stageIndex>i->1f;f.stageIndex<i->0f;else->f.stageSeconds.toFloat()/(s.minutes*60)}},modifier=Modifier.weight(1f).height(6.dp),drawStopIndicator={})}}
                Text(if(f.stageIndex<f.plan.stages.lastIndex)jc("下一阶段：","Next: ")+stageName(f.plan.stages[f.stageIndex+1],f.stageIndex+1)else jc("最后阶段，结束后请确认保存。","Final stage. Save your record when finished."),style=MaterialTheme.typography.bodySmall)
                JourneySignalPlaceholder(f.mode);RButton(rs(if(f.active)R.string.rehab_pause else R.string.rehab_resume),tag="pause-resume"){if(f.active)model.pause()else model.resume()};JourneySecondary(jc("结束并查看记录","Finish and view record"),"end-training"){model.pause();ending=true};TextButton(onClick={model.end()},modifier=Modifier.fillMaxWidth().heightIn(min=56.dp).testTag("stop-now"),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text(rs(R.string.rehab_stop),style=MaterialTheme.typography.labelLarge)};if(!LocalElder.current)RLink(rs(R.string.rehab_skip),"skip-stage",onClick=model::skip)
            }
            4->{JourneyHeading(jc("本次训练","This session"),jc("结束了，还差保存。","Finished. Save your record."),jc("确认保存成功后，再开始下一次。","Save successfully before starting another session."));RCard{RHeading(modeName(f.mode));RValue(rs(R.string.rehab_duration),timeText(f.seconds));Text(rs(R.string.rehab_no_metrics),style=MaterialTheme.typography.bodyMedium)};PainInput(R.string.rehab_pain_after,after,{after=it});RButton(rs(R.string.rehab_save),f.seconds>0,"save-report"){model.save(after)?.let(saved)};if(f.seconds==0)RCopy(rs(R.string.rehab_empty_duration));RLink(rs(R.string.rehab_discard),"discard-session"){discard=true}}
        }
        if(f.step in 0..2)RLink(rs(R.string.rehab_discard),"discard-session"){discard=true}
    }}
    if(discard)RDialog(rs(R.string.rehab_discard_title),rs(R.string.rehab_discard_body),rs(R.string.rehab_discard),{if(model.discard())home();discard=false},{discard=false})
    if(ending)RDialog(rs(R.string.rehab_end_title),rs(R.string.rehab_end_body),rs(R.string.rehab_end),{model.end();ending=false},{ending=false})
}
@Composable internal fun RecordList(state:RehabState,pid:String,open:(RehabReport)->Unit){RPage("records-page"){
    RTitle(rs(R.string.rehab_records));val rows=state.reports.filter{it.patientId==pid};if(rows.isEmpty())RCopy(rs(R.string.rehab_empty));rows.forEach{r->RCard{RBadge();RHeading(modeName(r.mode));Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT,LocalContext.current.resources.configuration.locales[0]).format(java.util.Date(r.at)),style=MaterialTheme.typography.bodyMedium);RValue(rs(R.string.rehab_duration),timeText(r.seconds));RLink(rs(R.string.rehab_open_report),"report-${r.id}"){open(r)}}}
}}
@Composable internal fun ReportScreen(r:RehabReport?,doctor:Boolean,model:RehabModel,done:()->Unit,records:(()->Unit)?=null,again:(()->Unit)?=null){
    if(r==null){MissingScreen(done);return};var review by rememberSaveable(r.id){mutableStateOf(r.review?:"")};var details by rememberSaveable(r.id){mutableStateOf(false)}
    RPage("report-page"){
        if(doctor){RTitle(rs(R.string.rehab_doctor));RCopy(rs(R.string.rehab_doctor_boundary))}else JourneyHeading(jc("本次记录","Your record"),jc("已保存，随时能回看。","Saved, ready to revisit."),jc("保存在本机演示档案，没有上传为真实训练证据。","Saved locally as a demo, not uploaded as real training evidence."));RBadge(rs(R.string.rehab_review))
        RCard{RHeading(modeName(r.mode));RValue(rs(R.string.rehab_duration),timeText(r.seconds));Text(jc("疼痛记录：","Pain record: ")+(r.painBefore?.toString()?:rs(R.string.rehab_not_recorded))+" → "+(r.painAfter?.toString()?:rs(R.string.rehab_not_recorded)),style=MaterialTheme.typography.bodyMedium);Text(pc("not_evaluated")+" · "+pc("metrics"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        if(doctor)RCard{RHeading(rs(R.string.rehab_review_note));OutlinedTextField(review,{review=it},modifier=Modifier.fillMaxWidth(),label={Text(rs(R.string.rehab_review_note))});RLink(rs(R.string.rehab_save_note),enabled=review.isNotBlank()){model.review(r.patientId,r.id,review)}}else if(!r.review.isNullOrBlank())RCard{RHeading(rs(R.string.rehab_review_note));RCopy(r.review)}
        RButton(rs(if(doctor)R.string.rehab_back else R.string.rehab_home),tag="report-home",onClick=done)
        if(records!=null)JourneySecondary(jc("查看全部记录","View all records"),"report-records",records)
        if(again!=null)RLink(jc("再准备一次","Prepare another session"),"report-again",onClick=again)
        RLink(if(details)jc("收起完整记录","Hide full record")else jc("查看完整记录与过程事件","Full record and events"),"report-details"){details=!details}
        if(details||doctor){RCard{Text(r.patientId,style=MaterialTheme.typography.bodyMedium);Text(r.id,style=MaterialTheme.typography.bodySmall);RValue(rs(R.string.rehab_pain_before),r.painBefore?.toString()?:rs(R.string.rehab_not_recorded));RValue(rs(R.string.rehab_pain_after),r.painAfter?.toString()?:rs(R.string.rehab_not_recorded));RHeading(rs(R.string.rehab_source));Text(rs(R.string.rehab_no_metrics),style=MaterialTheme.typography.bodyMedium);RHeading(rs(R.string.rehab_events));r.events.forEach{Text("${timeText(it.seconds)} · ${eventName(it.name)}",style=MaterialTheme.typography.bodyMedium)}}}
    }
}
@Composable internal fun HistoryScreen(){val context=LocalContext.current;val rows=remember{runCatching{val a=JSONArray(context.getSharedPreferences("local_preview_records_v1",0).getString("records","[]"));(0 until a.length()).map{a.getJSONObject(it)}}.getOrNull()}
    RPage{RTitle(rs(R.string.rehab_history));RCopy(rs(R.string.rehab_history_hint));if(rows==null)RCopy(rs(R.string.rehab_history_error))else if(rows.isEmpty())RCopy(rs(R.string.rehab_empty))else rows.forEach{r->RCard{Text(r.optString("name"),style=MaterialTheme.typography.titleMedium);Text(r.optString("feeling"),style=MaterialTheme.typography.bodyLarge);RValue(rs(R.string.rehab_duration),timeText(r.optInt("seconds")))}}}}
@Composable internal fun PlanEditor(plan:RehabPlan,model:RehabModel,done:()->Unit,registerExit:((()->Unit)?)->Unit){
    var duration by rememberSaveable(plan.patientId){mutableStateOf(plan.duration.toString())};var frequency by rememberSaveable(plan.patientId){mutableStateOf(plan.frequency.toString())};var total by rememberSaveable(plan.patientId){mutableStateOf(plan.totalSessions.toString())};var minutes by rememberSaveable(plan.patientId){mutableStateOf(plan.stages.map{it.minutes.toString()})};var note by rememberSaveable(plan.patientId){mutableStateOf(plan.note)};var leaving by remember{mutableStateOf(false)}
    var titles by rememberSaveable(plan.patientId){mutableStateOf(plan.stages.map{it.title})}
    var targets by rememberSaveable(plan.patientId){mutableStateOf(plan.stages.map{it.target})}
    var instructions by rememberSaveable(plan.patientId){mutableStateOf(plan.stages.map{it.instruction})}
    val dirty=duration!=plan.duration.toString()||frequency!=plan.frequency.toString()||total!=plan.totalSessions.toString()||minutes!=plan.stages.map{it.minutes.toString()}||note!=plan.note||titles!=plan.stages.map{it.title}||targets!=plan.stages.map{it.target}||instructions!=plan.stages.map{it.instruction}
    DisposableEffect(dirty){registerExit{if(dirty)leaving=true else done()};onDispose{registerExit(null)}}
    BackHandler(dirty){leaving=true}
    RPage("plan-editor"){
        RTitle(rs(R.string.rehab_edit_plan));RCopy(rs(R.string.rehab_plan_snapshot))
        @Composable fun input(id:Int,value:String,change:(String)->Unit){OutlinedTextField(value,change,label={Text(rs(id))},modifier=Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))}
        input(R.string.rehab_plan_minutes,duration,{duration=it});input(R.string.rehab_plan_frequency,frequency,{frequency=it});input(R.string.rehab_plan_total,total,{total=it});plan.stages.forEachIndexed{i,s->RCard{RHeading(stageName(s,i));input(R.string.rehab_stage_minutes,minutes[i],{v->minutes=minutes.mapIndexed{j,x->if(j==i)v else x}})
            OutlinedTextField(titles[i],{v->titles=titles.mapIndexed{j,x->if(j==i)v else x}},label={Text(rs(R.string.rehab_stage_title))},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(targets[i],{v->targets=targets.mapIndexed{j,x->if(j==i)v else x}},label={Text(rs(R.string.rehab_stage_target))},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(instructions[i],{v->instructions=instructions.mapIndexed{j,x->if(j==i)v else x}},label={Text(rs(R.string.rehab_stage_instruction))},modifier=Modifier.fillMaxWidth())
        }}
        OutlinedTextField(note,{note=it},label={Text(rs(R.string.rehab_plan_note))},modifier=Modifier.fillMaxWidth());RButton(rs(R.string.rehab_publish),tag="publish-plan"){val p=plan.copy(duration=duration.toIntOrNull()?:0,frequency=frequency.toIntOrNull()?:0,totalSessions=total.toIntOrNull()?:0,stages=plan.stages.mapIndexed{i,s->s.copy(minutes=minutes[i].toIntOrNull()?:0,title=titles[i],target=targets[i],instruction=instructions[i])},note=note);if(model.publish(p))done()};RLink(rs(R.string.rehab_back)){if(dirty)leaving=true else done()}
    }
    if(leaving)RDialog(rs(R.string.rehab_unsaved_edit),rs(R.string.rehab_plan_snapshot),rs(R.string.rehab_discard),{leaving=false;done()},{leaving=false})
}
@Composable internal fun RehabDeviceScreen(s:DeviceState,model:DeviceModel,load:()->Unit,settings:()->Unit){var host by rememberSaveable(s.host){mutableStateOf(s.host)};val context=LocalContext.current;val channel=if(s.transport.isEmpty())rs(R.string.rehab_transport_none)else s.transport
    RPage("device-page"){
        RTitle(rs(R.string.rehab_device));RCopy(rs(R.string.rehab_bt_hint));RCopy(rs(R.string.rehab_transport_hint,channel))
        WavePanel(s)
        RCard{RButton(if(s.discovering)rs(R.string.rehab_searching)else rs(R.string.rehab_paired),tag="load-paired",enabled=!s.discovering,onClick=load);RLink(rs(R.string.rehab_bt_settings),onClick=settings);s.paired.forEach{d->RLink(if(d.bonded)rs(R.string.rehab_connect,d.name)else rs(R.string.rehab_connect_pending,d.name),enabled=!s.connected){model.connect(d.address)}};RLink(rs(R.string.rehab_disconnect),onClick=model::disconnect)}
        RCard{RHeading(rs(R.string.rehab_wifi_title));RCopy(rs(R.string.rehab_wifi_hint));OutlinedTextField(host,{host=it},label={Text(rs(R.string.rehab_wifi_host))},modifier=Modifier.fillMaxWidth());RButton(rs(R.string.rehab_wifi_connect),tag="connect-wifi"){model.connectWifi(host)};RLink(rs(R.string.rehab_wifi_settings)){runCatching{context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))}}}
        RemotePad(s,model,rs(R.string.rehab_remote))
        RCard{RHeading(rs(R.string.rehab_device_data));if(!s.fresh)RCopy(rs(R.string.rehab_no_data))else{s.frame?.let{f->Text("target: ${f.target?:"—"}\nwatch: ${f.watch?:"—"}\nratio: ${f.ratio?:"—"}",style=MaterialTheme.typography.bodyLarge)};s.ecg?.let{e->Text("ECG: ${if(e.leads)e.bpm?:"—"else "—"}",style=MaterialTheme.typography.bodyLarge)}};RCopy(rs(R.string.rehab_raw_required))};RCopy(rs(R.string.rehab_safety))
    }
}
