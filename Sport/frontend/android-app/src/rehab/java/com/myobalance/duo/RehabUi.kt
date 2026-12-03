package com.myobalance.duo

import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.sin

val LocalElder=staticCompositionLocalOf{false}
// Dialog windows can replace LocalConfiguration with the system locale. Keep the app's
// chosen Resources in a separate composition local so every modal uses the same language.
val LocalRehabResources=staticCompositionLocalOf<android.content.res.Resources?>{null}
val RehabInk=Color(0xFF123D43)
val RehabAccent=Color(0xFF107D7D)
val RehabCyan=Color(0xFF138888)
val RehabOrange=Color(0xFFF18A32)

@Composable fun RehabPresentation(state:RehabState,content:@Composable ()->Unit){
    val base=LocalContext.current;val system=LocalConfiguration.current
    val context=remember(base,state.language,system){
        if(state.language=="system")base else base.createConfigurationContext(Configuration(base.resources.configuration).apply{setLocales(LocaleList(Locale.forLanguageTag(state.language)))})
    }
    CompositionLocalProvider(LocalContext provides context,LocalConfiguration provides context.resources.configuration,LocalRehabResources provides context.resources,LocalElder provides state.elder,LocalDuoColors provides RehabColors){
        PortalVisualTheme(content)
    }
}
@Composable fun rs(id:Int,vararg args:Any)=(LocalRehabResources.current?:LocalContext.current.resources).getString(id,*args)
@Composable fun RPage(tag:String="page",content:@Composable ColumnScope.()->Unit){VPage(tag,content)}
@Composable fun RTitle(text:String){Text(text,style=MaterialTheme.typography.headlineLarge)}
@Composable fun RHeading(text:String){Text(text,style=MaterialTheme.typography.titleLarge)}
@Composable fun RCopy(text:String){Text(text,style=MaterialTheme.typography.bodyLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)}
@Composable fun RCard(content:@Composable ColumnScope.()->Unit){VCard(content)}
@Composable fun RBadge(text:String=rs(R.string.rehab_demo)){Surface(shape=RoundedCornerShape(10.dp),border=BorderStroke(1.dp,Color(0xFF8B5A12)),color=Color(0xFFFFF8EC),contentColor=Color(0xFF78500E)){Text(text,Modifier.padding(horizontal=12.dp,vertical=5.dp),style=MaterialTheme.typography.labelMedium)}}
@Composable fun RButton(text:String,enabled:Boolean=true,tag:String="action",danger:Boolean=false,onClick:()->Unit){if(!danger)VPrimary(text,tag,enabled,onClick)else Button(onClick,Modifier.fillMaxWidth().heightIn(min=if(LocalElder.current)60.dp else 52.dp).testTag(tag),enabled=enabled,shape=RoundedCornerShape(12.dp),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E),contentColor=Color.White),contentPadding=PaddingValues(14.dp)){Text(text,style=MaterialTheme.typography.labelLarge)}}
@Composable fun RLink(text:String,tag:String="link",enabled:Boolean=true,onClick:()->Unit){VQuickLink(text,tag,enabled,onClick)}
@Composable fun RDialog(title:String,text:String,confirm:String,onConfirm:()->Unit,onDismiss:()->Unit){AlertDialog(onDismissRequest=onDismiss,title={Text(title)},text={Text(text,Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState()),style=MaterialTheme.typography.bodyLarge)},confirmButton={TextButton(onClick=onConfirm,modifier=Modifier.heightIn(min=56.dp)){Text(confirm)}},dismissButton={TextButton(onClick=onDismiss,modifier=Modifier.heightIn(min=56.dp)){Text(rs(R.string.rehab_cancel))}})}
@Composable fun RValue(label:String,value:String){Column(verticalArrangement=Arrangement.spacedBy(4.dp)){Text(label,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant);Text(value,style=MaterialTheme.typography.titleLarge)}}
@Composable fun PainInput(title:Int,value:Int?,change:(Int?)->Unit){RCard{RHeading(rs(title));Text(if(value==null)rs(R.string.rehab_not_recorded)else rs(R.string.rehab_pain_value,value),style=MaterialTheme.typography.titleLarge)
    if(value==null)RLink(rs(R.string.rehab_record_pain)){change(0)} else {Slider(value.toFloat(),{change(it.toInt())},valueRange=0f..10f,steps=9,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp));RLink(rs(R.string.rehab_clear_pain)){change(null)}}
    Text(rs(R.string.rehab_pain_hint),style=MaterialTheme.typography.bodyMedium)}}
@Composable fun modeName(mode:RehabMode)=rs(when(mode){RehabMode.BILATERAL_BICEPS->R.string.rehab_mode_biceps;RehabMode.BILATERAL_TRICEPS->R.string.rehab_mode_triceps;RehabMode.LEFT_PAIR->R.string.rehab_mode_left;RehabMode.RIGHT_PAIR->R.string.rehab_mode_right})
@Composable fun channelName(mode:RehabMode,ch:Int)=rs(if(ch==1)when(mode){RehabMode.BILATERAL_TRICEPS->R.string.rehab_ch1_triceps_left;RehabMode.RIGHT_PAIR->R.string.rehab_ch1_biceps_right;else->R.string.rehab_ch1_biceps_left}else when(mode){RehabMode.BILATERAL_BICEPS->R.string.rehab_ch2_biceps_right;RehabMode.LEFT_PAIR->R.string.rehab_ch2_triceps_left;else->R.string.rehab_ch2_triceps_right})
@Composable fun stageName(stage:RehabStage,index:Int):String {val ids=listOf(R.string.rehab_stage_1,R.string.rehab_stage_2,R.string.rehab_stage_3,R.string.rehab_stage_4,R.string.rehab_stage_5,R.string.rehab_stage_6,R.string.rehab_stage_7);return if(index in rehabTemplate.indices&&stage.title==rehabTemplate[index].title)rs(ids[index])else stage.title}
@Composable fun eventName(name:String):String=rs(when{name=="开始演示训练"->R.string.rehab_event_start;name=="暂停"->R.string.rehab_event_pause;name=="恢复"->R.string.rehab_event_resume;name.startsWith("演示跳过")->R.string.rehab_event_skip;name=="提前结束"->R.string.rehab_event_end;name=="取消准备"->R.string.rehab_event_cancel;name=="方案阶段完成"->R.string.rehab_event_complete;else->R.string.rehab_event_stage})
@Composable fun DemoWave(seconds:Int,running:Boolean){Column{Canvas(Modifier.fillMaxWidth().height(if(LocalElder.current)160.dp else 180.dp).testTag("demo-wave")){
    repeat(5){val y=size.height*it/4f;drawLine(Color(0xFFEBF0F2),Offset(0f,y),Offset(size.width,y))}
    listOf(RehabCyan,RehabOrange).forEachIndexed{c,color->val path=Path();for(i in 0..100){val x=i/100f*size.width;val y=size.height*(.32f+c*.38f)+sin((i+seconds*3).toFloat()*.14f+c)*size.height*.06f;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};drawPath(path,color,style=Stroke(2.dp.toPx(),pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f,8f))))}}
    Text(rs(R.string.rehab_demo_wave),style=MaterialTheme.typography.bodySmall,color=Color(0xFF78500E))
    if(!running)Text(rs(R.string.rehab_paused),style=MaterialTheme.typography.bodySmall)}}
