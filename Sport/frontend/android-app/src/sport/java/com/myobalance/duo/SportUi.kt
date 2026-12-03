package com.myobalance.duo

import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

object SportNavigation{
    val roots=mapOf("personal" to "discover","coach" to "coach","gym" to "gym","ops" to "ops")
    fun allowed(role:String,route:String,editor:String?=null):Boolean=when{
        route=="entry"->true
        route in listOf("status","device","legacy")->role in roots.keys
        route.startsWith("coach")->role=="coach"
        route.startsWith("gym")->role=="gym"
        route.startsWith("ops")->role=="ops"
        route.startsWith("catalog")||route.startsWith("movement")||route.startsWith("basket")||route.startsWith("templates")->role==(if(editor=="coach")"coach"else"personal")
        else->role=="personal"
    }
}
@Composable fun STitle(text:String){Text(text,style=MaterialTheme.typography.headlineMedium)}
@Composable fun SportFrame(role:String,route:String,back:(()->Unit)?,switch:()->Unit,navigate:(String)->Unit,unread:Int=0,switchLabel:String="切换",content:@Composable ()->Unit){
    val tabs=when(role){
        "personal"->listOf("discover" to "发现","today" to "训练","community" to "Duo圈子","messages" to "消息","mine" to "我的")
        "coach"->listOf("coach" to "安排","coach/tasks" to "下发","coach/reports" to "复盘")
        "gym"->listOf("gym" to "概览","gym/config" to "配置","gym/members" to "协作")
        "ops"->listOf("ops" to "内容","ops/moderation" to "审核","ops/audit" to "日志")
        else->emptyList()
    }
    val selected=when{
        route.startsWith("catalog")||route.startsWith("movement")||route.startsWith("basket")||route.startsWith("templates")->if(role=="coach")"coach"else"today"
        route=="records"||route.startsWith("report/")||route in listOf("nutrition")->"today"
        route=="growth"||route=="collection"->"mine"
        route.startsWith("community")->"community"
        route.startsWith("assistant")||route=="profile"||route in listOf("device","status","legacy")->"mine"
        route.startsWith("coach/report/")->"coach/reports"
        else->route
    }
    Scaffold(containerColor=SportColors.background,topBar={
        Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min=54.dp).padding(start=if(back==null)20.dp else 4.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically){
            if(back!=null)IconButton(onClick=back){SportIcon("back",description="返回")}
            Column(Modifier.weight(1f)){
                Text("竞衡",style=MaterialTheme.typography.titleSmall)
                Text(when(role){"personal"->"个人训练";"coach"->"教练工作台";"gym"->"场馆工作台";"ops"->"平台管理";else->"把每一次发力用在目标上"},style=MaterialTheme.typography.labelSmall,color=SportMuted)
            }
            if(role!="entry")TextButton(onClick=switch){Text(switchLabel,style=MaterialTheme.typography.labelMedium)}else Text("V1.0.0",style=MaterialTheme.typography.labelSmall,color=SportMuted)
        }
    },bottomBar={
        if(role!="entry"&&route!="workout")Surface(color=Color.White,shadowElevation=2.dp){
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=8.dp,vertical=4.dp)){
                tabs.forEach{(id,label)->
                    val active=id==selected
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).testTag("nav-"+id).selectable(active,onClick={navigate(id)},role=androidx.compose.ui.semantics.Role.Tab).heightIn(min=60.dp).padding(vertical=7.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                        BadgedBox(badge={if(id=="messages"&&unread>0)Badge{Text(if(unread>99)"99+"else unread.toString())}}){SportIcon(id.substringBefore("?").let{if(it.startsWith("catalog"))"catalog"else it},color=if(active)SportColors.accent else SportMuted)}
                        Text(label,style=MaterialTheme.typography.labelSmall,fontWeight=if(active)FontWeight.Bold else FontWeight.SemiBold,color=if(active)SportColors.dark else SportMuted)
                        Box(Modifier.width(14.dp).height(2.dp).background(if(active)SportColors.accent else Color.Transparent,RoundedCornerShape(1.dp)))
                    }
                }
            }
        }
    }){padding->Box(Modifier.padding(padding)){content()}}
}
@Composable fun Disclosure(title:String,initial:Boolean=false,content:@Composable ()->Unit){
    var open by rememberSaveable(title){mutableStateOf(initial)}
    Surface(shape=RoundedCornerShape(14.dp),color=Color.White,modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(horizontal=16.dp)){
            Row(Modifier.fillMaxWidth().clickable{open=!open}.semantics{stateDescription=if(open)"已展开"else"已收起"}.heightIn(min=52.dp).padding(vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Text(title,style=MaterialTheme.typography.titleSmall,modifier=Modifier.weight(1f))
                SportIcon(if(open)"minus"else"plus",Modifier.size(16.dp),SportMuted)
            }
            if(open)Column(Modifier.padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){content()}
        }
    }
}
@Composable fun PlanPreview(plan:List<SportDose>){plan.forEachIndexed{i,d->Copy("${i+1}. ${d.movement.name} · ${d.sets}组 × ${d.reps}次 · 休息${d.rest}秒")}}
@Composable fun ImportPlanDialog(plan:List<SportDose>?,hasDraft:Boolean,confirm:(Boolean)->Unit,dismiss:()->Unit){
    if(plan==null)return
    AlertDialog(onDismissRequest=dismiss,title={Text("预览训练单")},text={Column{Copy("只导入动作、顺序和组次，不导入完成记录；进行中训练不变。");PlanPreview(plan)}},
        confirmButton={TextButton(onClick={confirm(false)}){Text("替换草稿并编辑")}},dismissButton={Row{if(hasDraft)TextButton(onClick={confirm(true)}){Text("合并草稿")};TextButton(onClick=dismiss){Text("取消")}}})
}
@Composable fun SportMotion(p:SportPose?,name:String,paused:Boolean=false,height:Dp=190.dp,controls:Boolean=true,caption:Boolean=true){
    if(p==null){Note("本动作示意待复核，不使用其他动作替代。");return}
    var moving by rememberSaveable(name){mutableStateOf(true)}
    val progress=if(paused||!moving)1f else{
        val transition=rememberInfiniteTransition(label="movement")
        val animated by transition.animateFloat(0f,1f,infiniteRepeatable(tween(2000,easing=LinearEasing),RepeatMode.Reverse),label="path")
        animated
    }
    val ink=Color(0xFF214B40);val mint=Color(0xFF39BCAA)
    fun segments(s:String)=s.split(Regex("\\s*M")).filter{it.isNotBlank()}.map{part->Regex("-?\\d+(?:\\.\\d+)?").findAll(part).map{it.value.toFloat()}.toList().chunked(2).filter{it.size==2}.map{Offset(it[0],it[1])}}
    fun blend(a:String,b:String?,t:Float):List<List<Offset>>{
        val start=segments(a);val end=segments(b?:a)
        return start.mapIndexed{i,points->points.mapIndexed{j,v->val q=end.getOrNull(i)?.getOrNull(j)?:v;Offset(v.x+(q.x-v.x)*t,v.y+(q.y-v.y)*t)}}
    }
    Surface(color=Color(0xFFECF2E9),shape=RoundedCornerShape(18.dp)){
        Canvas(Modifier.fillMaxWidth().height(height)){
            val fit=minOf(size.width/360f,size.height/310f)
            translate((size.width-360f*fit)/2f,(size.height-310f*fit)/2f){scale(fit,fit,pivot=Offset.Zero){
                fun line(points:List<List<Offset>>,color:Color,width:Float){points.forEach{segment->segment.zipWithNext().forEach{(a,b)->drawLine(color,a,b,width,StrokeCap.Round)}}}
                drawLine(Color(0xFFCFDDD7),Offset(35f,283f),Offset(325f,283f),2f)
                p.bench?.let{line(segments(it),Color(0xFFADBFBA),12f)}
                p.cable?.let{line(segments(it),Color(0xFF889F96),2f)}
                val hx=p.head[0].toFloat()+((p.headEnd?.get(0)?:p.head[0]).toFloat()-p.head[0].toFloat())*progress
                val hy=p.head[1].toFloat()+((p.headEnd?.get(1)?:p.head[1]).toFloat()-p.head[1].toFloat())*progress
                drawCircle(ink,16f,Offset(hx,hy));line(blend(p.body,p.bodyEnd,progress),ink,23f);line(blend(p.legs,p.legsEnd,progress),ink,10f)
                line(segments(p.b),Color(0xFFCCDBCE),5f);line(blend(p.a,p.b,progress),mint,8f)
            }}
        }
    }
    if(caption)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Text("${p.view} · 路径示意，非电极定位图",style=MaterialTheme.typography.bodySmall,color=SportMuted,modifier=Modifier.weight(1f))
        if(controls)IconButton(onClick={moving=!moving}){SportIcon(if(moving)"pause"else"play",Modifier.size(18.dp),description=if(moving)"暂停动作示意"else"播放动作示意")}
    }
}
@Composable fun SportVideo(v:SportTeaching?,name:String,paused:Boolean=false){
    var loaded by rememberSaveable(name){mutableStateOf(false)};var failed by remember(name){mutableStateOf(false)}
    val context=LocalContext.current
    if(v==null){Note("$name 的教学视频待补充；不使用其他动作的视频替代。");return}
    val valid=Regex("BV[A-Za-z0-9]{10}").matches(v.id)
    if(!valid){Note("视频标识无效，已停止加载。");return}
    Copy("哔哩哔哩公开教学参考 · ${v.author}\n与网页使用同一条动作映射；不代表项目自有或已取得商业使用授权。")
    if(!loaded)Action("加载本动作教学视频"){loaded=true}
    if(loaded&&!paused&&!failed){
        var instance by remember(name){mutableStateOf<WebView?>(null)}
        AndroidView(modifier=Modifier.fillMaxWidth().height(230.dp),factory={ctx->WebView(ctx).apply{
            instance=this;settings.javaScriptEnabled=true;settings.allowFileAccess=false;settings.allowContentAccess=false
            settings.mixedContentMode=android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.mediaPlaybackRequiresUserGesture=true
            webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean= request.url.scheme!="https"||request.url.host !in listOf("player.bilibili.com","www.bilibili.com")
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame)failed=true}
            }
            loadUrl("https://player.bilibili.com/player.html?bvid=${v.id}&autoplay=0&danmaku=0")
        }})
        DisposableEffect(name){onDispose{instance?.stopLoading();instance?.destroy();instance=null}}
    }
    if(paused)Note("已暂停视频。")else if(failed)Note("视频未能加载，可打开对应原页；动作文字与示意仍可使用。")
    Link("在浏览器打开本动作教学"){runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.bilibili.com/video/${v.id}/")))}}
}
@Composable fun SportMovementMedia(m:SportMovement,content:SportContent,paused:Boolean=false){
    var tab by rememberSaveable(m.id){mutableStateOf("动作示意")}
    Choices(listOf("动作示意","教学视频"),tab){tab=it}
    if(tab=="动作示意")SportMotion(content.poses[m.id],m.name,paused)else SportVideo(content.videos[m.id],m.name,paused)
}
@Composable fun SportMovementResources(m:SportMovement,content:SportContent,paused:Boolean=false){
    SportMovementMedia(m,content,paused)
    SportMovementGuide(m,content)
}
@Composable fun SportMovementGuide(m:SportMovement,content:SportContent){
    content.guides[m.id]?.let{g->
        Disclosure("动作步骤与准备"){Copy("器械 / 环境准备\n${g.setup}\n\n起始姿势\n${g.start}");g.steps.forEachIndexed{i,text->Copy("${i+1}. $text")}}
        Disclosure("常见错误与难度调整"){g.errors.forEach{Copy("• $it")};Copy("更容易：${g.easier}\n进阶调整：${g.harder}\n呼吸：${g.breathing}")}
        Note("${g.safety}\n${g.status}")
    }?:Note("该历史动作缺少当前教学内容，请重新从目录选择，不套用其他动作。")
}
/** Only Android system TTS, never uploads training text. */
@Composable fun SportVoice(text:String,enabled:Boolean){
    val context=LocalContext.current
    var ready by remember{mutableStateOf(false)}
    var tts by remember{mutableStateOf<TextToSpeech?>(null)}
    DisposableEffect(context){
        val instance=TextToSpeech(context){status->ready=status==TextToSpeech.SUCCESS}
        tts=instance
        onDispose{instance.stop();instance.shutdown();tts=null}
    }
    LaunchedEffect(text,enabled,ready){if(enabled&&ready){tts?.language=Locale.SIMPLIFIED_CHINESE;tts?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"sport-cue")}else tts?.stop()}
}
