package com.myobalance.duo

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

data class DuoColors(val accent:Color,val dark:Color,val bright:Color,val background:Color)
val RehabColors=DuoColors(Color(0xFF16748A),Color(0xFF153F52),Color(0xFFD8F1F2),Color(0xFFF2F7FA))
val SportColors=DuoColors(Color(0xFF11766C),Color(0xFF173D36),Color(0xFFD5FF44),Color(0xFFF5F7F3))
val LocalDuoColors=staticCompositionLocalOf { SportColors }
private val ProductTypography=Typography(
    headlineLarge=TextStyle(fontSize=28.sp,lineHeight=36.sp,fontWeight=FontWeight.Bold),
    headlineMedium=TextStyle(fontSize=24.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold),
    titleLarge=TextStyle(fontSize=20.sp,lineHeight=28.sp,fontWeight=FontWeight.SemiBold),
    titleMedium=TextStyle(fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold),
    titleSmall=TextStyle(fontSize=14.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold),
    bodyLarge=TextStyle(fontSize=16.sp,lineHeight=25.sp,fontWeight=FontWeight.Medium),
    bodyMedium=TextStyle(fontSize=14.sp,lineHeight=22.sp,fontWeight=FontWeight.Medium),
    bodySmall=TextStyle(fontSize=12.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium),
    labelLarge=TextStyle(fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold),
    labelMedium=TextStyle(fontSize=12.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold),
    labelSmall=TextStyle(fontSize=11.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold),
)

@Composable fun ProductTheme(colors:DuoColors,content:@Composable ()->Unit) {
    CompositionLocalProvider(LocalDuoColors provides colors) {
        MaterialTheme(colorScheme=lightColorScheme(primary=colors.accent,onPrimary=Color.White,
            background=colors.background,surface=Color.White,onSurface=colors.dark,onBackground=colors.dark,
            secondaryContainer=colors.bright,onSecondaryContainer=colors.dark),typography=ProductTypography,content=content)
    }
}
@Composable fun ProductFrame(product:String,title:String,role:String,back:(()->Unit)?=null,
    tabs:List<Pair<String,String>> = emptyList(),selected:String="",navigate:(String)->Unit={},content:@Composable ()->Unit) {
    val c=LocalDuoColors.current
    Scaffold(containerColor=c.background,topBar={
        Column(Modifier.statusBarsPadding().fillMaxWidth().background(c.background).padding(horizontal=20.dp,vertical=10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(back!=null)TextButton(onClick=back,contentPadding=PaddingValues(end=10.dp)){Text("‹ 返回")}
                Column(Modifier.weight(1f)){Text("肌衡 · $product",fontWeight=FontWeight.Bold,fontSize=19.sp);Text(role,fontSize=12.sp,color=c.accent)}
                Text("V0.2",fontSize=12.sp,color=c.accent)
            }
            Text(title,fontSize=12.sp,color=Color(0xFF6A7D80),modifier=Modifier.padding(top=4.dp))
        }
    },bottomBar={if(tabs.isNotEmpty())NavigationBar(containerColor=Color.White){tabs.forEachIndexed{i,(id,label)->
        NavigationBarItem(selected=selected==id,onClick={navigate(id)},icon={Text(listOf("◉","▤","▥","✧","○")[i%5],fontSize=21.sp)},label={Text(label)})
    }}}){insets->Box(Modifier.padding(insets)){content()}}
}
@Composable fun Page(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=10.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}
@Composable fun Heading(text:String){Text(text,style=MaterialTheme.typography.titleMedium)}
@Composable fun Title(text:String){Text(text,style=MaterialTheme.typography.headlineLarge)}
@Composable fun Copy(text:String){Text(text,style=MaterialTheme.typography.bodyMedium,color=Color(0xFF45594E))}
@Composable fun Field(label:String,value:String,change:(String)->Unit,numeric:Boolean=false){OutlinedTextField(value=value,onValueChange=change,label={Text(label)},modifier=Modifier.fillMaxWidth(),keyboardOptions=KeyboardOptions(keyboardType=if(numeric)KeyboardType.Decimal else KeyboardType.Text),singleLine=true)}
@Composable fun Tick(label:String,checked:Boolean,change:(Boolean)->Unit){Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=checked,onCheckedChange=change);Text(label,modifier=Modifier.weight(1f),fontSize=14.sp)}}
@Composable fun MessageDialog(text:String?,close:()->Unit){if(text!=null)AlertDialog(onDismissRequest=close,title={Text("提示")},text={Text(text)},confirmButton={TextButton(onClick=close){Text("知道了")}})}
@Composable fun LegacyRecords(){
    val context=LocalContext.current
    val rows=remember{runCatching{val array=JSONArray(context.getSharedPreferences("local_preview_records_v1",0).getString("records","[]"));(0 until array.length()).map{array.getJSONObject(it)}}.getOrNull()}
    Note("V0.1历史数据只读保留，不混入V0.2康复档案或组次记录；更新请覆盖安装，不要卸载。")
    if(rows==null)Copy("旧数据无法解析，原文件未改动。")
    else if(rows.isEmpty())Copy("没有V0.1本机历史记录。")
    else rows.forEach{r->Panel{Heading(r.optString("name","历史观察"));Copy("${dateText(r.optLong("at"))} · ${r.optString("source")}\n观察时长 ${timeText(r.optInt("seconds"))}\n${r.optString("feeling")}");Copy("旧版观察摘要，不用于新的康复评价或完成度统计。")}}
}
@Composable fun Eyebrow(text:String){Text(text,fontSize=11.sp,color=LocalDuoColors.current.accent,fontWeight=FontWeight.Bold,letterSpacing=1.sp)}
@Composable fun Note(text:String){Surface(color=LocalDuoColors.current.accent.copy(alpha=.07f),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()){Text(text,fontSize=12.sp,lineHeight=19.sp,color=Color(0xFF526E76),modifier=Modifier.padding(14.dp))}}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit){Card(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=Color.White),elevation=CardDefaults.cardElevation(1.dp)){Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)}}
@Composable fun Hero(title:String,copy:String,content:@Composable ColumnScope.()->Unit={}){
    val c=LocalDuoColors.current
    Surface(color=c.dark,contentColor=Color.White,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text(title,fontSize=28.sp,lineHeight=36.sp,fontWeight=FontWeight.Bold)
            Text(copy,fontSize=13.sp,lineHeight=21.sp,color=Color(0xFFCAE0DF));content()
        }
    }
}
@Composable fun Action(text:String,enabled:Boolean=true,onClick:()->Unit){val focus=LocalFocusManager.current;val keyboard=LocalSoftwareKeyboardController.current;Button(onClick={focus.clearFocus();keyboard?.hide();onClick()},enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),shape=RoundedCornerShape(12.dp),elevation=ButtonDefaults.buttonElevation(0.dp,0.dp)){Text(text,style=MaterialTheme.typography.labelLarge)}}
@Composable fun Link(text:String,onClick:()->Unit){TextButton(onClick=onClick,contentPadding=PaddingValues(0.dp)){Text(text)}}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Choices(options:List<String>,selected:String,onSelect:(String)->Unit){FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){options.forEach{value->FilterChip(selected=selected==value,onClick={onSelect(value)},label={Text(value)})}}}
@Composable fun EntryCard(title:String,body:String,onClick:()->Unit){Panel{Heading(title);Copy(body);Action("进入$title",onClick=onClick)}}
@Composable fun PauseOnBackground(pause:()->Unit){val lifecycle=LocalLifecycleOwner.current.lifecycle;val callback by rememberUpdatedState(pause);DisposableEffect(lifecycle){val observer=LifecycleEventObserver{_,e->if(e==Lifecycle.Event.ON_STOP)callback()};lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}}}
@Composable fun ShareSummary(text:String){val context=LocalContext.current;OutlinedButton(onClick={context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,text)},"分享本机演示摘要"))},modifier=Modifier.fillMaxWidth()){Text("分享本机演示摘要")}}
fun timeText(seconds:Int)="%02d:%02d".format(Locale.ROOT,seconds/60,seconds%60)
fun dateText(at:Long)=SimpleDateFormat("MM月dd日 HH:mm",Locale.CHINA).format(Date(at))

/* ------------------------------------------------------------------
 * 示波器面板（心电 / 运动）
 *
 * 板子的 `E,ts,bpm,leads,lo,hi` 里，lo/hi 是**这一列在板子屏上的上下沿**（0..159）。
 * 香橙派上那块遥控器就是把这些列画成瀑布、再把中线连成曲线；这里用同一套数据重画，
 * 网格、辉光、状态标签做细一点，手机上看起来就是一块示波器。
 * ------------------------------------------------------------------ */

private val ScopeSky = Color(0xFF4FC2F7)
private val ScopeTeal = Color(0xFF5FE3C0)
private val ScopeAmber = Color(0xFFFFA45C)
private val ScopeGridColor = Color(0x14FFFFFF)
private val ScopeTextDim = Color(0xFF9FB8B4)
private val ScopeWarn = Color(0xFFFF8A6B)

private fun DrawScope.scopeGrid(step:Float){
    var x=0f
    while(x<=size.width+0.5f){drawLine(ScopeGridColor,Offset(x,0f),Offset(x,size.height),1.1.dp.toPx());x+=step}
    var y=0f
    while(y<=size.height+0.5f){drawLine(ScopeGridColor,Offset(0f,y),Offset(size.width,y),1.1.dp.toPx());y+=step}
}

@Composable private fun ScopeBox(height:Dp,content:@Composable BoxScope.()->Unit){
    val c=LocalDuoColors.current
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(18.dp))
        .background(Brush.verticalGradient(listOf(c.dark,lerp(c.dark,Color.Black,.62f)))),content=content)
}

@Composable private fun ScopePill(text:String,tone:Color){
    Surface(color=tone.copy(alpha=.16f),shape=RoundedCornerShape(50),border=BorderStroke(1.dp,tone.copy(alpha=.5f))){
        Row(Modifier.padding(horizontal=9.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.size(6.dp).clip(CircleShape).background(tone))
            Spacer(Modifier.width(6.dp))
            Text(text,fontSize=10.sp,fontWeight=FontWeight.Bold,color=tone)
        }
    }
}

@Composable private fun ScopeLegend(label:String,value:String,tone:Color){
    Row(verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
        Spacer(Modifier.width(6.dp))
        Text("$label $value",fontSize=12.sp,fontWeight=FontWeight.Bold,color=Color.White.copy(alpha=.86f))
    }
}

@Composable private fun ScopeHint(text:String,alpha:Float){
    Box(Modifier.fillMaxSize().padding(horizontal=28.dp),contentAlignment=Alignment.Center){
        Text(text,fontSize=13.sp,color=Color.White.copy(alpha=alpha),textAlign=TextAlign.Center)
    }
}

/** 心电示波：每列的上下沿画成瀑布，中线连成曲线，最新一点带光点。 */
@Composable fun EcgScope(points:List<Pair<Int,Int>>,bpm:Int?,leads:Boolean,fresh:Boolean){
    val pulse by rememberInfiniteTransition().animateFloat(.3f,.85f,
        infiniteRepeatable(tween(950,easing=LinearEasing),RepeatMode.Reverse))
    val alive=fresh&&points.size>=2
    ScopeBox(178.dp){
        Canvas(Modifier.fillMaxSize()){
            scopeGrid(24.dp.toPx())
            if(points.size>=2){
                val pad=size.height*.08f
                val unit=(size.height-2*pad)/159f
                fun y(v:Int)=pad+v*unit
                val step=size.width/(points.size-1)
                val dim=if(fresh)1f else .32f
                points.forEachIndexed{i,p->val x=i*step
                    drawLine(ScopeSky.copy(alpha=.26f*dim),Offset(x,y(p.first)),Offset(x,y(p.second)),1.5.dp.toPx())}
                val path=Path()
                points.forEachIndexed{i,p->val x=i*step;val v=y((p.first+p.second)/2)
                    if(i==0)path.moveTo(x,v) else path.lineTo(x,v)}
                drawPath(path,ScopeSky.copy(alpha=.10f*dim),style=Stroke(10.dp.toPx(),cap=StrokeCap.Round))
                drawPath(path,ScopeSky.copy(alpha=.22f*dim),style=Stroke(4.5.dp.toPx(),cap=StrokeCap.Round))
                drawPath(path,ScopeSky.copy(alpha=dim),style=Stroke(1.9.dp.toPx(),cap=StrokeCap.Round))
                if(fresh){
                    val p=points.last();val x=(points.size-1)*step;val v=y((p.first+p.second)/2)
                    drawCircle(ScopeSky.copy(alpha=.16f),11.dp.toPx(),Offset(x,v))
                    drawCircle(Color.White,2.2.dp.toPx(),Offset(x,v))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=11.dp),verticalAlignment=Alignment.Top){
            ScopePill("心电 ECG",ScopeSky)
            Spacer(Modifier.width(7.dp))
            ScopePill(when{!fresh->"无数据";leads->"导联接触";else->"导联脱落"},
                when{!fresh->ScopeTextDim;leads->ScopeTeal;else->ScopeWarn})
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment=Alignment.End){
                Text(if(alive&&leads)bpm?.toString()?:"—" else "—",fontSize=32.sp,fontWeight=FontWeight.Bold,color=Color.White)
                Text("bpm",fontSize=10.sp,color=ScopeTextDim)
            }
        }
        if(!alive) ScopeHint(if(points.size>=2)"信号已停 —— 板子可能离开了心电模式" else "等待心电数据…",pulse)
    }
}

private fun statusLabel(s:String)=when(s){"rest"->"静息";"obs"->"观察";"high"->"偏高";"recov"->"恢复";"leadoff"->"电极脱落";else->s.ifEmpty{"待机"}}
private fun qualityLabel(q:String)=when(q){"ok"->"信号正常";"review"->"待复核";"noise"->"噪声偏大";"reflow"->"参考偏低";"leadoff"->"电极脱落";else->q}

/** 运动示波：目标 / 观察两路百分比（F 帧）滚动走势。 */
@Composable fun SportScope(points:List<Frame>,frame:Frame?,fresh:Boolean){
    val pulse by rememberInfiniteTransition().animateFloat(.3f,.85f,
        infiniteRepeatable(tween(950,easing=LinearEasing),RepeatMode.Reverse))
    val alive=fresh&&points.size>=2
    ScopeBox(178.dp){
        Canvas(Modifier.fillMaxSize()){
            scopeGrid(24.dp.toPx())
            if(points.size>=2){
                val max=maxOf(100.0,points.maxOf{maxOf(it.target?:0.0,it.watch?:0.0)})
                val step=size.width/(points.size-1).coerceAtLeast(1)
                val dim=if(fresh)1f else .32f
                listOf(ScopeTeal to {f:Frame->f.target},ScopeAmber to {f:Frame->f.watch}).forEach{(ink,value)->
                    val path=Path();var prior:Frame?=null
                    points.forEachIndexed{i,f->
                        val v=value(f)
                        if(v==null)prior=null else{
                            val x=i*step;val y=size.height*(1-v/max).toFloat()
                            if(prior==null||((f.timestamp-prior!!.timestamp)and 0xffffffffL)>500)path.moveTo(x,y) else path.lineTo(x,y)
                            prior=f
                        }
                    }
                    drawPath(path,ink.copy(alpha=.09f*dim),style=Stroke(9.dp.toPx(),cap=StrokeCap.Round))
                    drawPath(path,ink.copy(alpha=dim),style=Stroke(1.9.dp.toPx(),cap=StrokeCap.Round))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=11.dp),verticalAlignment=Alignment.Top){
            ScopePill("运动 SPORT",ScopeTeal)
            Spacer(Modifier.width(7.dp))
            ScopePill(when{!fresh->"无数据";frame==null->"待机";else->statusLabel(frame.status)+" · "+qualityLabel(frame.quality)},
                when{!fresh->ScopeTextDim;frame!=null&&frame.quality!="ok"->ScopeWarn;else->ScopeTeal})
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment=Alignment.End){
                Text(frame?.ratio?.let{"%.2f".format(Locale.ROOT,it)}?:"—",fontSize=32.sp,fontWeight=FontWeight.Bold,color=Color.White)
                Text("目标 ÷ 观察",fontSize=10.sp,color=ScopeTextDim)
            }
        }
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal=12.dp,vertical=11.dp),
            horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
            ScopeLegend("目标",frame?.target?.let{"${it.toInt()}%"}?:"—",ScopeTeal)
            ScopeLegend("观察",frame?.watch?.let{"${it.toInt()}%"}?:"—",ScopeAmber)
            Spacer(Modifier.weight(1f))
            Text("F 帧",fontSize=10.sp,color=ScopeTextDim)
        }
        if(!alive) ScopeHint(if(points.size>=2)"数据已停 —— 板子可能离开了运动模式" else "等待运动数据…（要先在板子上完成参考校准）",pulse)
    }
}

/** 按板子现在停的页面选波形；没进模式时给一块带网格的空屏和一句人话。 */
@Composable fun WavePanel(s:DeviceState){
    val page=s.board?.page
    val ecgMode=page=="ecg"||(page==null&&s.ecg!=null)
    val sportMode=!ecgMode&&(page=="sport"||(page==null&&s.frame!=null))
    Panel{
        Heading(when{ecgMode->"心电波形";sportMode->"运动波形";else->"波形"})
        when{
            ecgMode->{
                EcgScope(s.ecgPoints,s.ecg?.bpm,s.ecg?.leads==true,s.fresh)
                if(s.transport.contains("WiFi",true))
                    Copy("WiFi 通道是每 200 ms 抓一帧的快照，曲线会比蓝牙稀疏；心率和导联状态是准的。蓝牙是逐列来的，曲线最完整。")
                else Copy("曲线来自板子每列给的上下沿（板子屏坐标 0..159），和板子屏幕上那条同源；只做设备原始显示，非诊断用途。")
            }
            sportMode->{
                SportScope(s.points,s.frame,s.fresh)
                Copy("目标 / 观察是 F 帧里的两个百分比字段，比值 = 目标 ÷ 观察。它是设备算的相对活动量，不是力量，也不是康复评分。")
            }
            else->{
                ScopeBox(150.dp){
                    Canvas(Modifier.fillMaxSize()){scopeGrid(24.dp.toPx())}
                    ScopeHint(when{
                        !s.connected->"还没连上板子"
                        s.fresh->"板子刚切页，等一下波形就出来"
                        else->"板子现在停在「${when(page){"menu"->"主菜单";"conn"->"连接设置";else->"未知页"}}」，这一页不输出数据 —— 用上面的键进「心电」或「运动」"
                    },.55f)
                }
            }
        }
    }
}

/** 旧名字保留：运动走势那条线。 */
@Composable fun SignalWave(points:List<Frame>,fresh:Boolean){SportScope(points,null,fresh)}
/** 实体按键手感：大圆角、有阴影、按下即发，不再弹确认框。 */
@Composable fun KeyCap(label:String,key:String,enabled:Boolean=true,modifier:Modifier=Modifier,
    solid:Boolean=false,tone:Color?=null,ink:Color?=null,tag:String?=null,onClick:()->Unit){
    val c=LocalDuoColors.current
    val bg=when{!enabled->Color(0xFFEDEFEA);tone!=null->tone;solid->c.dark;else->Color.White}
    val fg=when{!enabled->Color(0xFFA9B3AC);ink!=null->ink;solid||tone!=null->Color.White;else->c.dark}
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(16.dp),color=bg,
        border=if(!solid&&tone==null&&enabled)BorderStroke(1.dp,Color(0xFFD5DED3))else null,
        shadowElevation=if(enabled)3.dp else 0.dp,modifier=modifier.heightIn(min=62.dp).then(if(tag==null)Modifier else Modifier.testTag(tag))){
        Column(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=10.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(label,fontSize=17.sp,fontWeight=FontWeight.Bold,color=fg)
            Text(key,fontSize=10.sp,color=fg.copy(alpha=.6f))
        }
    }
}

/** 板子屏幕的镜像：一眼看出板子停在哪一页、光标在哪、当前走哪条通道。 */
@Composable private fun BoardStrip(s:DeviceState){
    val c=LocalDuoColors.current
    val page=s.board?.page
    val name=when(page){"menu"->"主菜单";"conn"->"连接设置";"ecg"->"心电模式";"sport"->"运动模式";else->"未知（还没收到）"}
    Surface(color=c.dark,contentColor=Color.White,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(horizontal=16.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("板子现在停在",fontSize=12.sp,color=Color(0xFFB9D2CF))
                Spacer(Modifier.weight(1f))
                val lane=when{ s.board?.activeConn==2->"BLE"; s.board?.activeConn==1->"WiFi"; s.board?.activeConn==0->"SPP"; s.transport.isEmpty()->"—"; s.transport.contains("BLE")->"BLE"; s.transport.contains("WiFi")->"WiFi"; else->"SPP" }
                Text(lane,fontSize=11.sp,color=Color(0xFFB9D2CF))
            }
            Text(name,fontSize=21.sp,fontWeight=FontWeight.Bold)
            when(page){
                "menu"->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("连接","心电","运动").forEachIndexed{i,item->
                        val on=s.board?.selected==i
                        Surface(color=if(on)c.bright else Color(0x22FFFFFF),contentColor=if(on)c.dark else Color.White,shape=RoundedCornerShape(8.dp)){
                            Text((if(on)"▶ " else "")+item,fontSize=12.sp,fontWeight=if(on)FontWeight.Bold else FontWeight.Normal,
                                modifier=Modifier.padding(horizontal=9.dp,vertical=4.dp))
                        }
                    }
                }
                "conn"->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    (when { FirmwareContract.supportsS3(s.firmware)->listOf("WiFi")
                        FirmwareContract.supports150(s.firmware)->listOf("SPP","WiFi","BLE")
                        else->listOf("蓝牙 SPP","WiFi 热点") }).forEachIndexed{i,item->
                        val on=s.board?.selected==i
                        Surface(color=if(on)c.bright else Color(0x22FFFFFF),contentColor=if(on)c.dark else Color.White,shape=RoundedCornerShape(8.dp)){
                            Text((if(on)"▶ " else "")+item+(if(s.board?.activeConn==i)" ✓" else ""),fontSize=12.sp,modifier=Modifier.padding(horizontal=9.dp,vertical=4.dp))
                        }
                    }
                }
                else->{}
            }
            if(s.board!=null&&s.board.selected==null&&(page=="menu"||page=="conn"))
                Text("WiFi 快照未提供光标；下方按键可选择，但界面不会猜测光标位置。",fontSize=10.sp,color=Color(0xFFB9D2CF))
        }
    }
}

/**
 * 遥控器：板子镜像 + 方向键 + 直接进模式。
 * 按下去就发，不再弹「是否发送 4」—— 遥控器本来就是一按就走。
 */
@Composable fun RemotePad(s:DeviceState,model:DeviceModel,title:String="板上遥控器",allowClassic:Boolean=true){
    val modern=FirmwareContract.supportsModern(s.firmware)
    val live=s.connected&&!s.controlBusy&&(!s.transport.contains("BLE")||modern)
    val page=s.board?.page
    val canSelect=live&&(!modern||page in listOf("menu","conn"))
    Panel{
        Heading(title)
        if(s.controlBusy)Copy("正在确认设备页面，请稍候；不会并发发送模式切换。")
        if(s.connected&&s.transport.contains("BLE")&&!modern)Copy("BLE 通知已订阅，固件身份尚未确认，控制暂不可用。")
        BoardStrip(s)
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            KeyCap("▲ 上一项","4",canSelect,Modifier.weight(1f)){model.send("4")}
            KeyCap("▼ 下一项","6",canSelect,Modifier.weight(1f)){model.send("6")}
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            KeyCap(if(page=="conn")"● 返回菜单" else "● 确认 / 返回","5",live,Modifier.weight(1f),solid=true,tag="command-5"){model.send("5")}
            KeyCap("↩ 回菜单",if(modern)"i" else "长按 B",live,Modifier.weight(1f)){model.goMenu()}
        }
        Spacer(Modifier.height(2.dp))
        Copy("直接进（不需要管板子现在停在哪一页）")
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            KeyCap("连接页","1",live,Modifier.weight(1f),tag="command-1"){model.goTo(0)}
            KeyCap("心电","2",live,Modifier.weight(1f)){model.goTo(1)}
            KeyCap("运动","3",live,Modifier.weight(1f),tag="command-3"){model.goTo(2)}
        }
        if(page=="conn"){
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(allowClassic)KeyCap("选 SPP","1",live,Modifier.weight(1f)){model.send("1")}
                KeyCap("选 WiFi","2",live,Modifier.weight(1f)){model.send("2")}
                if(modern)KeyCap("选 BLE","3",live,Modifier.weight(1f)){model.send("3")}
            }
            KeyCap("确认并重启板子","y",live,Modifier.fillMaxWidth(),tone=Color(0xFFC8763F)){model.send("y")}
            Copy("⚠️ 只有真的换了连接方式才会重启；重启后这条连接会断，要重新连。")
        }
        if(DeviceControlGuard.canRetry(modern,s.devicePhase,s.notice?.contains("校准失败")==true))
            KeyCap("重试校准","n",live,Modifier.fillMaxWidth()){model.retryCal()}
        Copy(if(modern)"主菜单 1/2/3 进入连接/心电/运动；连接页 1/2/3 选择 SPP/WiFi/BLE，y 应用，5 返回。BLEACK/HTTP 响应不等于页面切换完成，命令不会自动重发。"
            else "1/2/3 只在板上菜单有效；5 在菜单里是「进入当前项」、在别的页面是返回。命令不自动重发，固件没有可靠执行回执。")
    }
}

@Composable fun DeviceScreen(s:DeviceState,model:DeviceModel,load:()->Unit,settings:()->Unit){
    var host by rememberSaveable(s.host){mutableStateOf(s.host)}
    val context=LocalContext.current
    Page{
        Eyebrow("HARDWARE CONSOLE · 独立于训练流程");Title("设备遥控")
        Note("${s.message}\n当前通道：${s.transport.ifEmpty{"未连接"}} · ${if(s.simulated)"设备发出合成数据标记" else "连接状态不等于模式或算法已验证"}")
        Note("板上「连接」页选的是哪条，App 就只能走哪条：选 WiFi 时固件不启动蓝牙，选蓝牙时不开热点。换连接方式用下面「板上遥控器」：先用当前这条连上 → 点「连接页」→「选蓝牙/选 WiFi」→「确认并重启板子」。两条都连不上时，插 USB 到电脑，串口 115200 发 1（蓝牙）或 2（WiFi）再发 y。")
        WavePanel(s)
        RemotePad(s,model)
        Panel{
            Heading("蓝牙 SPP（板子名 DuoSport）")
            Copy("手机要和板子配对过（ESP32 默认配对码 1234）。已配对的直接连；扫到没配对的，点「配对并连接」会让系统弹配对框。")
            Action(if(s.discovering)"正在搜索附近设备…" else "读取已配对 + 搜索附近", !s.discovering,onClick=load)
            Link("打开系统蓝牙设置",settings)
            if(s.paired.isEmpty())Copy("还没读到设备。点上面按钮；仍然没有，就到系统蓝牙设置里先把 DuoSport 配对。")
            s.paired.forEach{d->OutlinedButton(onClick={model.connect(d.address)},enabled=!s.connected,modifier=Modifier.fillMaxWidth()){Text(if(d.bonded)"连接 ${d.name}" else "配对并连接 ${d.name}")}}
            Action("断开 / 取消连接",onClick=model::disconnect)
        }
        Panel{
            Heading("WiFi 热点直连（板子自己开的）")
            Copy("板上「连接」页选 WiFi 并重启后，板子会开热点「DuoSport」（密码 duosport1），地址 192.168.4.1。手机先在系统 WiFi 里连上这个热点，再点下面按钮。")
            Field("板子地址",host,{host=it})
            Action("连接 WiFi 热点",onClick={model.connectWifi(host)})
            Link("打开系统 WiFi 设置"){runCatching{context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))}}
        }
        Panel{Heading("设备原始数值");Copy("数据：${if(s.fresh)"新鲜" else "等待/过期"}；CAL：${if(s.calibrated)"已收到" else "未确认"}。F帧不能证明DEMO/SPORT模式，更不提供康复对称性/共同收缩映射。")
            if(s.fresh)s.frame?.let{f->Copy("F帧：${f.status} / ${f.quality}\n设备target字段 ${f.target?:"—"} · watch字段 ${f.watch?:"—"}\n原始活动比值 ${f.ratio?:"—"}（不是力量或康复评分）")}
            if(s.fresh)s.ecg?.let{e->Copy("E帧：${if(e.leads)"导联接触"else "导联脱落"} · 心率字段${if(e.leads)e.bpm?:"—"else "—"}\n仅设备原始显示，非诊断用途。")}
        }
        Note("电极接触身体时仅用电池，不连接电脑USB或市电。后台会断开；遥控器不会自动创建训练报告。")
    }
}
