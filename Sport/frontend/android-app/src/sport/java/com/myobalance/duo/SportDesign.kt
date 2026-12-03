package com.myobalance.duo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val SportMuted=Color(0xFF52665B)
val SportLine=Color(0xFFE5EBE5)

@Composable fun SportMetric(label:String,value:String){Column(verticalArrangement=Arrangement.spacedBy(4.dp)){Text(label,style=MaterialTheme.typography.bodySmall,color=SportMuted);Text(value,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}}
@Composable fun SportTimer(seconds:Int,label:String){
    Surface(color=SportColors.dark,contentColor=Color.White,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth()){
        Row(Modifier.padding(20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){Text(label,style=MaterialTheme.typography.labelLarge,color=Color(0xFFBDCEC4));Text(timeText(seconds),style=MaterialTheme.typography.displayMedium)}
            SportIcon("training",Modifier.size(44.dp),SportColors.bright)
        }
    }
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
@Composable fun sportTypography():Typography {
    val family=remember{FontFamily(
        Font(R.font.source_han,FontWeight.Normal,variationSettings=FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.source_han,FontWeight.Medium,variationSettings=FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.source_han,FontWeight.SemiBold,variationSettings=FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.source_han,FontWeight.Bold,variationSettings=FontVariation.Settings(FontVariation.weight(700)))
    )}
    fun style(size:Int,line:Int,weight:FontWeight=FontWeight.Medium)=TextStyle(
        fontFamily=family,fontSize=size.sp,lineHeight=line.sp,fontWeight=weight,
        letterSpacing=0.sp,fontFeatureSettings="tnum",platformStyle=androidx.compose.ui.text.PlatformTextStyle(includeFontPadding=false))
    return Typography(
        displayLarge=style(46,54,FontWeight.Bold),displayMedium=style(38,46,FontWeight.Bold),displaySmall=style(32,40,FontWeight.Bold),
        headlineLarge=style(28,36,FontWeight.Bold),headlineMedium=style(24,32,FontWeight.Bold),headlineSmall=style(22,30,FontWeight.Bold),
        titleLarge=style(20,28,FontWeight.SemiBold),titleMedium=style(16,24,FontWeight.SemiBold),titleSmall=style(14,22,FontWeight.SemiBold),
        bodyLarge=style(16,25),bodyMedium=style(14,22),bodySmall=style(12,19),
        labelLarge=style(14,20,FontWeight.SemiBold),labelMedium=style(12,18,FontWeight.SemiBold),labelSmall=style(11,16,FontWeight.SemiBold))
}

/** Code-native line icons; no glyph dependency or downloaded icon font. */
@Composable fun SportIcon(kind:String,modifier:Modifier=Modifier.size(24.dp),color:Color=LocalContentColor.current,description:String?=null){
    Canvas(if(description==null)modifier else modifier.semantics{contentDescription=description}){
        val factor=minOf(size.width,size.height)/24f
        scale(factor,factor,pivot=Offset.Zero){
            val stroke=Stroke(2.1f,cap=StrokeCap.Round)
            fun line(x:Float,y:Float,a:Float,b:Float)=drawLine(color,Offset(x,y),Offset(a,b),2.1f,StrokeCap.Round)
            fun path(vararg points:Float){val p=Path();p.moveTo(points[0],points[1]);var i=2;while(i<points.size){p.lineTo(points[i],points[i+1]);i+=2};drawPath(p,color,style=stroke)}
            fun box(x:Float,y:Float,w:Float,h:Float,r:Float=2f)=drawRoundRect(color,Offset(x,y),Size(w,h),CornerRadius(r),style=stroke)
            when(kind){
                "back"->path(14f,5f,7f,12f,14f,19f)
                "arrow"->{line(4f,12f,20f,12f);path(14f,6f,20f,12f,14f,18f)}
                "chevron"->path(9f,6f,15f,12f,9f,18f)
                "plus"->{line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
                "minus"->line(5f,12f,19f,12f)
                "check"->path(5f,12f,10f,17f,19f,7f)
                "play"->path(8f,5f,19f,12f,8f,19f,8f,5f)
                "pause"->{line(8f,5f,8f,19f);line(16f,5f,16f,19f)}
                "home","discover"->{path(3f,10f,12f,3f,21f,10f);path(5f,9f,5f,21f,19f,21f,19f,9f);path(9f,21f,9f,14f,15f,14f,15f,21f)}
                "catalog","training","today"->{line(7f,12f,17f,12f);box(4f,6f,3f,12f,1f);box(17f,6f,3f,12f,1f);line(2f,9f,2f,15f);line(22f,9f,22f,15f)}
                "nutrition"->{val p=Path();p.moveTo(5f,19f);p.cubicTo(1f,7f,12f,3f,21f,3f);p.cubicTo(21f,16f,14f,23f,5f,19f);drawPath(p,color,style=stroke);path(4f,21f,14f,10f);line(9f,15f,9f,10f)}
                "growth","ops/audit"->{path(4f,4f,4f,21f,21f,21f);path(7f,16f,11f,12f,15f,14f,21f,6f)}
                "mine","profile"->{drawCircle(color,4f,Offset(12f,7f),style=stroke);val p=Path();p.moveTo(4f,21f);p.cubicTo(4f,11f,20f,11f,20f,21f);drawPath(p,color,style=stroke)}
                "coach","coach/tasks","plan","ops"->{box(5f,4f,14f,18f);box(9f,2f,6f,4f,1f);line(8f,11f,16f,11f);line(8f,16f,14f,16f)}
                "gym","gym/config"->{box(4f,3f,16f,19f);line(8f,7f,9f,7f);line(15f,7f,16f,7f);line(8f,11f,9f,11f);line(15f,11f,16f,11f);path(10f,22f,10f,17f,14f,17f,14f,22f)}
                "gym/members","community"->{drawCircle(color,3f,Offset(9f,7f),style=stroke);drawCircle(color,2.5f,Offset(18f,9f),style=stroke);val p=Path();p.moveTo(2f,21f);p.cubicTo(2f,11f,16f,11f,16f,21f);drawPath(p,color,style=stroke);path(18f,14f,21f,17f,21f,21f)}
                "ops/moderation"->{path(12f,2f,21f,6f,20f,15f,12f,22f,4f,15f,3f,6f,12f,2f);path(8f,12f,11f,15f,16f,9f)}
                "coach/reports"->{box(4f,3f,16f,19f);line(8f,16f,8f,13f);line(12f,16f,12f,9f);line(16f,16f,16f,6f)}
                "bookmark","bookmark-filled"->{val p=Path();p.moveTo(6f,3f);p.lineTo(18f,3f);p.lineTo(18f,22f);p.lineTo(12f,17f);p.lineTo(6f,22f);p.close();drawPath(p,color,style=if(kind=="bookmark")stroke else androidx.compose.ui.graphics.drawscope.Fill)}
                "search"->{drawCircle(color,6f,Offset(10f,10f),style=stroke);line(15f,15f,21f,21f)}
                "messages"->{box(3f,4f,18f,14f,4f);path(6f,18f,6f,22f,11f,18f);line(7f,9f,17f,9f);line(7f,13f,14f,13f)}
                "assistant"->{box(3f,5f,18f,14f,5f);drawCircle(color,1f,Offset(8f,11f));drawCircle(color,1f,Offset(16f,11f));line(9f,15f,15f,15f);line(12f,2f,12f,5f)}
                else->{drawCircle(color,8f,Offset(12f,12f),style=stroke);line(12f,8f,12f,13f);drawCircle(color,1f,Offset(12f,17f))}
            }
        }
    }
}

@Composable fun SourceBadge(text:String,demo:Boolean=false){
    Surface(color=if(demo)Color(0xFFFFF0E2)else Color(0xFFE9F1EC),shape=RoundedCornerShape(8.dp)){
        Text(text,style=MaterialTheme.typography.labelSmall,color=if(demo)Color(0xFF885128)else SportColors.dark,modifier=Modifier.padding(horizontal=9.dp,vertical=5.dp))
    }
}

/** Footer stays visible while details scroll, and moves above the IME. */
@Composable fun SportFocusPage(footer:@Composable ()->Unit,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().imePadding()){
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=10.dp,bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
        Surface(color=SportColors.background,shadowElevation=4.dp){
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp)){footer()}
        }
    }
}

@Composable fun AdaptivePair(first:@Composable ()->Unit,second:@Composable ()->Unit){
    val scale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()){
        if(maxWidth>=320.dp&&scale<=1.25f)Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){Box(Modifier.weight(1f)){first()};Box(Modifier.weight(1f)){second()}}
        else Column(verticalArrangement=Arrangement.spacedBy(10.dp)){first();second()}
    }
}

@Composable fun SportAreaIcon(area:String){
    val ink=Color(0xFFB4C4BA);val accent=SportColors.accent
    Canvas(Modifier.size(35.dp)){
        val k=size.width/40f
        scale(k,k,pivot=Offset.Zero){
            drawCircle(ink,3.3f,Offset(20f,5f))
            fun l(c:Color,x:Float,y:Float,a:Float,b:Float,w:Float=2.6f)=drawLine(c,Offset(x,y),Offset(a,b),w,StrokeCap.Round)
            l(ink,13f,12f,27f,12f);l(ink,13f,12f,11f,25f);l(ink,27f,12f,29f,25f)
            l(ink,16f,13f,16f,25f);l(ink,24f,13f,24f,25f);l(ink,16f,25f,24f,25f)
            l(ink,17f,26f,16f,37f);l(ink,23f,26f,24f,37f)
            when(area){
                "肩部"->{drawCircle(accent,3f,Offset(13f,13f));drawCircle(accent,3f,Offset(27f,13f))}
                "胸部"->l(accent,16f,16f,24f,16f,5f)
                "背部"->{l(accent,16f,16f,19f,22f,3.5f);l(accent,24f,16f,21f,22f,3.5f)}
                "手臂"->{l(accent,12.5f,16f,11.7f,22f,4f);l(accent,27.5f,16f,28.3f,22f,4f)}
                "核心"->l(accent,20f,20f,20f,24f,6f)
                "臀部"->{drawCircle(accent,2.5f,Offset(17.5f,26f));drawCircle(accent,2.5f,Offset(22.5f,26f))}
                "腿部"->{l(accent,17f,28f,16.5f,32f,4f);l(accent,23f,28f,23.5f,32f,4f)}
                "小腿"->{l(accent,16.3f,34f,16f,37f,3.5f);l(accent,23.7f,34f,24f,37f,3.5f)}
            }
        }
    }
}

@Composable fun SportDashboard(s:SportState,model:SportModel,go:(String)->Unit,assignment:(SportAssignment)->Unit){
    Page{
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            Eyebrow("TRAIN / 训练工作台");SourceBadge("普通训练可独立使用")
        }
        STitle("把今天的训练安排好")
        if(s.profile==null){Copy("先认识你的目标，再安排适合自己的训练。");Action("完成个人建档"){go("profile")}}
        else Copy("${s.profile!!.scene} · ${s.profile!!.level} · ${s.profile!!.goal}")
        Surface(color=SportColors.dark,shape=RoundedCornerShape(22.dp),contentColor=Color.White){
            Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    SportIcon("training",color=SportColors.bright);Text("今日训练单",style=MaterialTheme.typography.titleSmall)
                }
                Text(if(s.draft.isEmpty())"从一个动作开始"else s.draft.first().movement.name,style=MaterialTheme.typography.headlineMedium)
                Text(if(s.draft.isEmpty())"选择部位 · 添加动作 · 按自己的节奏训练"else "${s.draft.size} 个动作    /    ${s.draft.sumOf{it.sets}} 组    /    约 ${SportRules.estimatedMinutes(s.draft)} 分钟",
                    style=MaterialTheme.typography.bodySmall,color=Color(0xFFBDCEC4))
                Button(onClick={go("basket/personal")},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(12.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=SportColors.bright,contentColor=SportColors.dark)){
                    Text("进入今日训练单",modifier=Modifier.weight(1f));SportIcon("arrow",Modifier.size(20.dp))
                }
                if(s.flow!=null)TextButton(onClick={go("workout")},colors=ButtonDefaults.textButtonColors(contentColor=SportColors.bright),contentPadding=PaddingValues(0.dp)){
                    SportIcon("play",Modifier.size(16.dp));Spacer(Modifier.width(8.dp));Text(if(s.flow!!.phase==SportPhase.SUMMARY)"继续未保存复盘"else"继续未结束训练")
                }
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Heading("今天练哪里");Text("8 个部位",style=MaterialTheme.typography.bodySmall,color=SportMuted)}
        val areas=model.catalog.map{it.area}.distinct()
        areas.chunked(4).forEach{row->
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                row.forEach{area->Surface(onClick={go("catalog/personal?area=$area")},modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp),color=Color.White){
                    Column(Modifier.padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
                        SportAreaIcon(area);Text(area,style=MaterialTheme.typography.labelMedium)
                    }
                }}
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(20.dp)){Link("浏览全部动作库"){go("catalog/personal")};Link("我的常用训练单"){go("templates/personal")}}
        val pending=s.assignments.filter{it.profileId==s.profile?.id&&it.status=="待领取"}
        if(pending.isNotEmpty())Panel{Heading("教练安排");pending.forEach{a->Copy("V${a.version} · ${a.plan.size}个动作\n${a.note.ifBlank{"无额外指导备注"}}");Action("预览并领取V${a.version}"){assignment(a)}}}
        Heading("记录与恢复")
        Panel{
            SportMenuRow("nutrition","燃料计划","餐盘参考与实际饮食记录"){go("nutrition")}
            HorizontalDivider(color=SportLine)
            SportMenuRow("growth","训练记录与复盘","回看实际组次与主观感受"){go("records")}
            HorizontalDivider(color=SportLine)
            SportMenuRow("assistant","Duo训练助手","本机规则说明与动作提示"){go("assistant")}
        }
        Copy("普通训练无需设备。约计时长是模板估算，不是训练效果评分。")
    }
}

@Composable fun SportMenuRow(icon:String,title:String,subtitle:String,click:()->Unit){
    Row(Modifier.fillMaxWidth().clickable(onClick=click).heightIn(min=56.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Surface(shape=RoundedCornerShape(10.dp),color=Color(0xFFF0F4EF)){SportIcon(icon,Modifier.padding(9.dp).size(22.dp),SportColors.accent)}
        Column(Modifier.weight(1f)){Text(title,style=MaterialTheme.typography.titleSmall);Text(subtitle,style=MaterialTheme.typography.bodySmall,color=SportMuted)}
        SportIcon("chevron",Modifier.size(16.dp),SportMuted)
    }
}
