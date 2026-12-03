@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.myobalance.duo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

private val UiInk=Color(0xFF193A33)
private val UiMuted=Color(0xFF6C817B)
private val UiGreen=Color(0xFF2F725F)
private val UiMint=Color(0xFFB9DDCF)
private val UiSky=Color(0xFF98CCE4)
private val UiCream=Color(0xFFFBF8F1)
private val UiPeach=Color(0xFFF2AA90)
private val UiLine=Color(0x212B5B4C)
private val UiGlass=Color.White.copy(alpha=.70f)
private val RootPages=setOf("home","community","agent","designer","profile")

internal fun profileSexLabel(value:String?)=when(value){"male"->"男";"female"->"女";else->"其他"}
internal fun profileSexValue(label:String)=when(label){"男"->"male";"女"->"female";else->null}
internal fun validProfileMetrics(age:String,height:String,weight:String):Boolean{
    val parsedAge=age.toIntOrNull();val parsedHeight=height.toDoubleOrNull();val parsedWeight=weight.toDoubleOrNull()
    return parsedAge in 1..120&&parsedHeight!=null&&parsedHeight.isFinite()&&parsedHeight in 50.0..250.0&&parsedWeight!=null&&parsedWeight.isFinite()&&parsedWeight in 10.0..350.0
}

private object UiBitmapLoader {
    private val maxKb=(Runtime.getRuntime().maxMemory()/1024L/8L).toInt().coerceIn(12*1024,32*1024)
    private val cache=object:LruCache<String,Bitmap>(maxKb){
        override fun sizeOf(key:String,value:Bitmap)= (value.allocationByteCount/1024).coerceAtLeast(1)
    }

    suspend fun load(context:android.content.Context,name:String,target:IntSize):Bitmap?=withContext(Dispatchers.IO){
        try {
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            context.assets.open(name).use{BitmapFactory.decodeStream(it,null,bounds)}
            if(bounds.outWidth<=0||bounds.outHeight<=0)return@withContext null
            var sample=1
            val sourceMax=maxOf(bounds.outWidth,bounds.outHeight)
            val targetMax=maxOf(target.width,target.height)
            while(sourceMax/(sample*2)>=targetMax)sample*=2
            val key="$name@$sample"
            synchronized(cache){cache.get(key)}?:context.assets.open(name).use{
                BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample;inScaled=false;inPreferredConfig=Bitmap.Config.ARGB_8888})
            }?.also{synchronized(cache){cache.put(key,it)}}
        }catch(error:Exception){
            Log.e("UiBitmapLoader","Cannot load $name",error)
            null
        }
    }
}

@Composable
fun ModernPreviewApp(device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit,model:SportModel=viewModel(),cloudModel:SportCloudModel=viewModel()){
    val state by model.state.collectAsStateWithLifecycle()
    val hardware by device.state.collectAsStateWithLifecycle()
    val cloud by cloudModel.state.collectAsStateWithLifecycle()
    var page by rememberSaveable{mutableStateOf("splash")}
    SportTrainingLifecycle(model,page=="training")
    var previous by rememberSaveable{mutableStateOf("home")}
    var completedReportId by rememberSaveable{mutableStateOf<String?>(null)}
    var nickname by rememberSaveable{mutableStateOf(state.profile?.name.orEmpty())}
    var height by rememberSaveable{mutableStateOf(state.profile?.height?.toString().orEmpty())}
    var weight by rememberSaveable{mutableStateOf(state.profile?.weight?.toString().orEmpty())}
    var age by rememberSaveable{mutableStateOf(state.profile?.age?.toString().orEmpty())}
    var gender by rememberSaveable{mutableStateOf(if(state.profile==null)"男" else profileSexLabel(state.profile?.sex))}
    var goal by rememberSaveable{mutableStateOf(state.profile?.goal?:"塑形")}
    var experience by rememberSaveable{mutableStateOf(when(state.profile?.level){"规律训练"->"有基础";"进阶"->"进阶";else->"新手"})}
    fun go(target:String){if(target !in setOf("splash","login","profile-basic","profile-goals"))previous=page;page=target}
    fun openTraining(){
        if(model.state.value.flow!=null)go("training")
        else startModernTraining(model,state){go("training")}
    }
    LaunchedEffect(model){cloudModel.bind(model)}
    LaunchedEffect(model,device){model.bindDevice(device)}
    LaunchedEffect(Unit){
        delay(5_000)
        while(cloud.restoring)delay(100)
        page=if(cloud.user==null)"login" else if(state.profile==null)"profile-basic" else "home"
    }
    LaunchedEffect(cloud.user){
        if(cloud.user!=null&&page=="login")page=if(state.profile==null)"profile-basic" else "home"
        if(cloud.user==null&&page !in setOf("splash","login"))page="login"
    }
    BackHandler(page !in setOf("splash","login","home")){page=when{page=="profile-goals"->"profile-basic";page=="profile-basic"&&state.profile==null->"login";page=="profile-basic"->previous;page in RootPages->"home";else->previous}}
    MaterialTheme(colorScheme=lightColorScheme(primary=UiGreen,onPrimary=Color.White,background=UiCream,surface=Color.White,onSurface=UiInk),typography=sportTypography()){
        AnimatedContent(targetState=page,transitionSpec={(fadeIn(tween(380))+slideInVertically(tween(380)){8}).togetherWith(fadeOut(tween(if(initialState=="splash")550 else 220)))},label="screen") { activePage -> when(activePage){
            "splash"->LaunchPage()
            "login"->LoginPage(cloud,{endpoint,account,password->cloudModel.login(endpoint,account,password)},cloudModel::loginLocalDemo,cloudModel::clearError)
            "profile-basic"->BasicProfilePage(nickname,{nickname=it},height,{height=it},weight,{weight=it},age,{age=it},gender,{gender=it}){page="profile-goals"}
            "profile-goals"->GoalProfilePage(goal,{goal=it},experience,{experience=it},{page="profile-basic"}){
                val level=when(experience){"新手"->"入门";"有基础"->"规律训练";else->"进阶"}
                if(model.profile(nickname.ifBlank{"A"},level,goal,"居家",30,age.toIntOrNull(),height.toDoubleOrNull(),weight.toDoubleOrNull(),profileSexValue(gender)))page=if(previous=="profile")"profile" else "home" else page="profile-basic"
            }
            "home"->RootFrame("home",::go){HomePage(state,::openTraining,{go("designer")},{go("messages")})}
            "community"->RootFrame("community",::go){CommunityPage(::go)}
            "nutrition"->NutritionPage(state,model){page="community"}
            "agent"->RootFrame("agent",::go){AgentPage(cloud,cloudModel){page="login"}}
            "designer"->RootFrame("designer",::go){DesignerPage(model,state)}
            "training"->TrainingPage(state,model){id->completedReportId=id;page="complete"}
            "complete"->CompletePage(state.reports.firstOrNull{it.id==completedReportId&&it.ownerId==state.profile?.id}){page="home"}
            "messages"->MessagesPage(state,model){page="home"}
            "profile"->RootFrame("profile",::go){ProfilePage(state,hardware,{go("device")},{go("profile-basic")},{go("messages")},{go("medals")})}
            "device"->SportDevicePage(hardware,device,loadDevices,bluetoothSettings){page="profile"}
            "medals"->MedalsPage(state){page="profile"}
            "legacy"->ProductApp(device,loadDevices,bluetoothSettings,model,cloudGate=false)
            else->RootFrame("home",::go){HomePage(state,::openTraining,{go("designer")},{go("messages")})}
        }}
        UiNotice(state.notice){model.notice(null)}
        UiNotice(hardware.notice){device.notice(null)}
    }
}

@Composable private fun LocalImage(name:String,description:String?,modifier:Modifier=Modifier,scale:ContentScale=ContentScale.Fit,alpha:Float=1f,colorFilter:ColorFilter?=null){
    val context=LocalContext.current.applicationContext
    var target by remember(name){mutableStateOf(IntSize.Zero)}
    val bitmap by produceState<Bitmap?>(null,name,target){if(target.width>0&&target.height>0)value=UiBitmapLoader.load(context,name,target)}
    val image=remember(bitmap){bitmap?.asImageBitmap()}
    Box(modifier.onSizeChanged{if(it.width>0&&it.height>0)target=it}){
        image?.let{Image(it,description,Modifier.fillMaxSize(),contentScale=scale,alpha=alpha,colorFilter=colorFilter)}
    }
}

private fun uiBackground()=Brush.linearGradient(listOf(Color(0xFFF9FBF8),Color(0xFFEDF4F0),Color(0xFFEEF5F7)))

@Composable private fun GlassCard(modifier:Modifier=Modifier,padding:Int=18,radius:Int=27,color:Color=UiGlass,contentPadding:PaddingValues?=null,content:@Composable ColumnScope.()->Unit){
    val shape=RoundedCornerShape(radius.dp)
    Box(modifier.fillMaxWidth()){
        Box(Modifier.matchParentSize().offset(y=6.dp).clip(shape).background(Color(0x1032554A)))
        Column(Modifier.fillMaxWidth().clip(shape).background(color).border(1.dp,Color.White.copy(.82f),shape).padding(contentPadding?:PaddingValues(padding.dp)),content=content)
    }
}

@Composable private fun PlainSurface(modifier:Modifier=Modifier,shape:Shape=RectangleShape,color:Color=Color.Transparent,border:BorderStroke?=null,alignment:Alignment=Alignment.TopStart,content:@Composable BoxScope.()->Unit){
    Box(modifier.clip(shape).background(color).then(if(border==null)Modifier else Modifier.border(border,shape)),contentAlignment=alignment,content=content)
}

@Composable private fun PrimaryButton(text:String,modifier:Modifier=Modifier,enabled:Boolean=true,height:Int=57,onClick:()->Unit){
    Button(onClick,modifier.fillMaxWidth().height(height.dp),enabled=enabled,shape=RoundedCornerShape(20.dp),colors=ButtonDefaults.buttonColors(containerColor=UiGreen)){Text(text,fontWeight=FontWeight.Bold)}
}

@Composable private fun UiField(value:String,onValue:(String)->Unit,hint:String,number:Boolean=false,integer:Boolean=false,icon:String?=null,password:Boolean=false){
    PlainSurface(Modifier.fillMaxWidth().height(55.dp),RoundedCornerShape(20.dp),Color.White.copy(.52f),BorderStroke(1.dp,Color.White.copy(.72f))){
        Row(Modifier.fillMaxSize().padding(horizontal=17.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
            if(icon!=null)Text(icon,Modifier.width(19.dp),fontSize=17.sp,color=Color(0xFF53776E),textAlign=TextAlign.Center)
            BasicTextField(value,onValue,Modifier.weight(1f),singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=if(password)KeyboardType.Password else if(integer)KeyboardType.Number else if(number)KeyboardType.Decimal else KeyboardType.Text),
                visualTransformation=if(password)PasswordVisualTransformation() else VisualTransformation.None,
                textStyle=LocalTextStyle.current.copy(color=UiInk,fontSize=15.sp),
                decorationBox={input->Box{if(value.isEmpty())Text(hint,fontSize=15.sp,color=Color(0xFF80918C));input()}})
        }
    }
}

@Composable private fun ScrollPage(content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(start=20.dp,end=20.dp,top=44.dp,bottom=112.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}

@Composable private fun ChoiceChip(text:String,selected:Boolean,strong:Boolean=false,large:Boolean=false,onClick:()->Unit){
    val selectedBackground=if(strong)Color(0xFF214F43) else Color(0xFFDFF0E9)
    val selectedInk=if(strong)Color.White else Color(0xFF1D604F)
    val selectedBorder=if(strong)Color(0xFF214F43) else Color(0xFF5FA78F)
    PlainSurface(Modifier.clickable(onClick=onClick),RoundedCornerShape(17.dp),if(selected)selectedBackground else Color.White.copy(.62f),BorderStroke(1.dp,if(selected)selectedBorder else Color(0xFFD9E4DE))){
        Text(text,Modifier.padding(horizontal=if(large)18.dp else 15.dp,vertical=if(large)12.dp else 10.dp),fontSize=13.sp,color=if(selected)selectedInk else Color(0xFF506B64),fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable private fun ChoiceRow(values:List<String>,selected:String,onSelect:(String)->Unit,wrap:Boolean=false,strong:Boolean=false,large:Boolean=false){
    if(wrap)FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){values.forEach{ChoiceChip(it,it==selected,strong,large){onSelect(it)}}}
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){values.forEach{ChoiceChip(it,it==selected,strong,large){onSelect(it)}}}
}

@Composable private fun LaunchPage(){
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.White)){
        Column(Modifier.align(Alignment.TopCenter).padding(top=maxHeight*.31f),horizontalAlignment=Alignment.CenterHorizontally){
            Box(Modifier.fillMaxWidth(.44f).widthIn(max=240.dp).aspectRatio(1697f/1280f),contentAlignment=Alignment.Center){
                Text("竞衡",fontSize=24.sp,fontWeight=FontWeight.Bold,color=UiGreen)
                LocalImage("公司图标.jpg","卓璞智康",Modifier.fillMaxSize(),ContentScale.Fit)
            }
        }
    }
}

@Composable private fun LoginPage(state:SportCloudState,signIn:(String,String,String)->Unit,localDemo:()->Unit,dismissError:()->Unit){
    var account by rememberSaveable{mutableStateOf("")};var password by rememberSaveable{mutableStateOf("")}
    var endpoint by rememberSaveable(state.endpoint){mutableStateOf(state.endpoint)}
    var configure by rememberSaveable{mutableStateOf(false)}
    val canSubmit=account.isNotBlank()&&password.isNotEmpty()&&!state.busy
    Box(Modifier.fillMaxSize().background(UiCream)){
        LocalImage("fig1.jpg",null,Modifier.fillMaxSize(),ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(.10f),Color(0xC2E5F0EA)))))
        GlassCard(Modifier.align(Alignment.BottomCenter).padding(horizontal=18.dp).navigationBarsPadding().padding(bottom=22.dp),radius=42,color=Color(0xB0F5F7F3),contentPadding=PaddingValues(start=25.dp,end=25.dp,top=34.dp,bottom=27.dp)){
                Text("Welcome",fontSize=42.sp,lineHeight=48.sp,fontWeight=FontWeight.Bold);Text("Sign in",fontSize=24.sp,fontWeight=FontWeight.Normal,modifier=Modifier.padding(top=4.dp,bottom=26.dp))
                UiField(account,{account=it},"account",icon="◎");Spacer(Modifier.height(12.dp));UiField(password,{password=it},"password",icon="⌑",password=true)
                Row(Modifier.fillMaxWidth().height(59.dp).offset(y=19.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xE81C302A)).clickable(enabled=canSubmit){signIn(endpoint,account,password)}.padding(start=24.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(if(state.busy)"Signing in…" else "Sign in",Modifier.weight(1f),fontSize=16.sp,color=Color.White,textAlign=TextAlign.Start);Surface(Modifier.size(43.dp),CircleShape,Color(0xFF77B99F)){Box(contentAlignment=Alignment.Center){Text("→",fontSize=23.sp,color=Color.White)}}
                }
                Spacer(Modifier.height(19.dp))
                if(BuildConfig.LOCAL_DEMO){
                    Text(if(state.busy)"正在连接电脑…" else "USB 本地演示 · 直接进入",Modifier.fillMaxWidth().padding(top=13.dp,bottom=2.dp).clickable(enabled=!state.busy){localDemo()},fontSize=14.sp,fontWeight=FontWeight.Bold,color=UiGreen,textAlign=TextAlign.Center)
                    Text("训练与 Agent 数据仅写入当前电脑",Modifier.fillMaxWidth(),fontSize=11.sp,color=UiMuted,textAlign=TextAlign.Center)
                }
                Text("竞衡 · 智能运动康复",Modifier.fillMaxWidth().padding(top=if(BuildConfig.LOCAL_DEMO)9.dp else 16.dp).clickable{configure=true},fontSize=12.sp,color=UiMuted,textAlign=TextAlign.Center)
        }
        if(configure)AlertDialog(onDismissRequest={configure=false},confirmButton={TextButton(onClick={configure=false}){Text("完成")}},title={Text("服务地址")},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){UiField(endpoint,{endpoint=it},"HTTPS 地址；本地调试可用私网 HTTP");Text("模拟器本地服务使用 http://10.0.2.2:18765。正式版本仅接受 HTTPS。",fontSize=12.sp,color=UiMuted)}})
        UiNotice(state.error,dismissError)
    }
}

@Composable private fun FormScaffold(step:Int,title:String,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().background(uiBackground()).statusBarsPadding().verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,top=44.dp,bottom=28.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){Box(Modifier.width(52.dp).height(5.dp).clip(CircleShape).background(Color(0xFF55A388)));Box(Modifier.width(if(step==2)52.dp else 28.dp).height(5.dp).clip(CircleShape).background(if(step==2)Color(0xFF55A388) else Color(0xFFD7E2DD)))}
        Spacer(Modifier.height(19.dp));Text(title,fontSize=31.sp,lineHeight=38.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(27.dp));content()
    }
}

@Composable private fun FormField(label:String,content:@Composable ()->Unit){Column(verticalArrangement=Arrangement.spacedBy(7.dp)){Text(label,fontSize=13.sp,fontWeight=FontWeight.Bold,color=Color(0xFF516F67));content()}}

@Composable private fun BasicProfilePage(name:String,setName:(String)->Unit,height:String,setHeight:(String)->Unit,weight:String,setWeight:(String)->Unit,age:String,setAge:(String)->Unit,gender:String,setGender:(String)->Unit,next:()->Unit)=FormScaffold(1,"完善档案"){
    Column(verticalArrangement=Arrangement.spacedBy(13.dp)){
        FormField("昵称"){UiField(name,setName,"如何称呼你")};FormField("身高（cm）"){UiField(height,setHeight,"170",number=true)};FormField("体重（kg）"){UiField(weight,setWeight,"60",number=true)};FormField("年龄"){UiField(age,setAge,"25",integer=true)}
        FormField("性别"){ChoiceRow(listOf("男","女","其他"),gender,setGender,large=true)}
    }
    val valid=name.isNotBlank()&&validProfileMetrics(age,height,weight)
    AnimatedVisibility(!valid&&(age.isNotBlank()||height.isNotBlank()||weight.isNotBlank())){Text("年龄需为 1–120，身高 50–250 cm，体重 10–350 kg。",Modifier.padding(top=12.dp),fontSize=12.sp,lineHeight=18.sp,color=Color(0xFF9A5D50))}
    PrimaryButton("继续",Modifier.padding(top=24.dp),enabled=valid,onClick=next)
}

@Composable private fun SelectCard(label:String,value:String,options:List<String>,onValue:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    GlassCard(Modifier.padding(bottom=2.dp),padding=18){
        Text(label,fontSize=13.sp,fontWeight=FontWeight.Bold,color=Color(0xFF668078));Spacer(Modifier.height(9.dp))
        Box{
            PlainSurface(Modifier.fillMaxWidth().height(52.dp).clickable{open=true},RoundedCornerShape(17.dp),Color.White.copy(.66f),BorderStroke(1.dp,Color(0xFFCFE0D9))){Row(Modifier.fillMaxSize().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){Text(value,Modifier.weight(1f),fontSize=17.sp);Text("⌄",color=UiMuted)}}
            DropdownMenu(open,{open=false}){options.forEach{DropdownMenuItem({Text(it)},{onValue(it);open=false})}}
        }
    }
}

@Composable private fun GoalProfilePage(goal:String,setGoal:(String)->Unit,experience:String,setExperience:(String)->Unit,back:()->Unit,done:()->Unit)=FormScaffold(2,"训练偏好"){
    SelectCard("训练目标",goal,listOf("塑形","增肌","力量","体态"),setGoal);Spacer(Modifier.height(12.dp));SelectCard("训练经验",experience,listOf("新手","有基础","进阶"),setExperience);TextButton(back,Modifier.fillMaxWidth().padding(top=12.dp)){Text("返回修改资料",color=UiGreen,fontWeight=FontWeight.Bold)};PrimaryButton("开始使用",Modifier.padding(top=4.dp),onClick=done)
}

@Composable private fun RootFrame(selected:String,navigate:(String)->Unit,content:@Composable ()->Unit){
    Box(Modifier.fillMaxSize().background(uiBackground())){content();BottomNav(selected,navigate,Modifier.align(Alignment.BottomCenter))}
}

@Composable private fun BottomNav(selected:String,navigate:(String)->Unit,modifier:Modifier=Modifier){
    val shape=RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start=13.dp,end=13.dp,bottom=12.dp).height(82.dp)){
        Box(Modifier.matchParentSize().offset(y=6.dp).clip(shape).background(Color(0x1232554A)))
        Box(Modifier.matchParentSize().clip(shape).background(Color(0xC2FBFDFB)).border(1.dp,Color.White.copy(.85f),shape))
        Row(Modifier.fillMaxSize().padding(horizontal=8.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceAround){
            NavItem("home","ui/nav_home.png","首页",selected,navigate);NavItem("community","ui/community_icon.png","社区",selected,navigate)
            Column(Modifier.width(72.dp).offset(y=(-11).dp).clickable{navigate("agent")},horizontalAlignment=Alignment.CenterHorizontally){PlainSurface(Modifier.size(57.dp),CircleShape,UiMint,BorderStroke(4.dp,Color.White.copy(.88f))){LocalImage("ui/agent.png","竞衡助手",Modifier.fillMaxSize().padding(3.dp),ContentScale.Fit)}}
            NavItem("designer","ui/designer_icon.png","设计",selected,navigate);NavItem("profile","ui/nav_profile.png","我的",selected,navigate)
        }
    }
}

@Composable private fun NavItem(id:String,image:String,label:String,selected:String,navigate:(String)->Unit){Column(Modifier.width(58.dp).clickable{navigate(id)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){LocalImage(image,label,Modifier.size(35.dp).clip(CircleShape));Text(label,fontSize=11.sp,color=if(id==selected)Color(0xFF225F50) else Color(0xFF71827D),fontWeight=if(id==selected)FontWeight.Bold else FontWeight.Normal)}}

private fun startModernTraining(model:SportModel,state:SportState,open:()->Unit){
    val profile=state.profile?:run{model.notice("请先完成个人档案。");return}
    state.flow?.let{if(it.paused)model.resume();open();return}
    if(state.draft.isEmpty()){
        val plan=SportRules.starter(model.catalog,profile,"肩部").take(3).ifEmpty{model.catalog.take(3).map{SportDose(it)}}
        if(!model.importPlan(plan,label="竞衡今日训练"))return
    }
    if(model.begin()){
        model.advance()
        open()
    }
}

@Composable private fun HomePage(state:SportState,train:()->Unit,designer:()->Unit,messages:()->Unit){
    val name=state.profile?.name?:"A"
    val hour=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);val greeting=when{hour<11->"早上好";hour<18->"下午好";else->"晚上好"}
    val reports=state.reports.filter{it.ownerId==state.profile?.id};val completed=reports.count{it.completed};val minutes=reports.sumOf{it.seconds}/60
    ScrollPage{
        Row(Modifier.padding(bottom=7.dp),verticalAlignment=Alignment.Top){Text("$greeting，$name",Modifier.weight(1f),fontSize=28.sp,fontWeight=FontWeight.Bold);Surface(Modifier.size(47.dp),CircleShape,Color(0xFFD2E8DF)){Box(contentAlignment=Alignment.Center){Text(name.take(1).uppercase(),fontWeight=FontWeight.Bold)}}}
        PlainSurface(Modifier.fillMaxWidth().height(285.dp),RoundedCornerShape(27.dp),Color.Transparent,BorderStroke(1.dp,Color.White.copy(.82f))){
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xD1CDEBE1),Color(0xB8D1E8F2))))){
                LocalImage("ui/hero.png","肩部训练人物",Modifier.align(Alignment.BottomEnd).offset(x=18.dp,y=5.dp).size(255.dp,250.dp),ContentScale.Fit)
                Column(Modifier.padding(27.dp)){Text("今日训练",fontSize=13.sp,color=Color(0xFF4F796E),fontWeight=FontWeight.Bold,letterSpacing=1.sp);Text("肩部舒展",fontSize=29.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=6.dp));Text("约 20 分钟",color=Color(0xFF617B74))}
                Box(Modifier.align(Alignment.BottomStart).padding(start=24.dp,bottom=24.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(.8f)).clickable(onClick=train).padding(horizontal=20.dp,vertical=14.dp)){Text("开始训练",color=Color(0xFF25483F),fontWeight=FontWeight.Bold)}
            }
        }
        Row(Modifier.padding(vertical=0.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)){MetricCard(completed.toString(),"已完成",Modifier.weight(1f));MetricCard(if(reports.isEmpty())"0%" else "${completed*100/reports.size}%","完成率",Modifier.weight(1f));MetricCard(if(reports.isEmpty())"0m" else "${minutes/reports.size}m","平均时长",Modifier.weight(1f))}
        val unread=SportSocialRules.messages(state).count{it.id !in state.readMessages}
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){QuickCard("＋","训练设计","生成计划",Modifier.weight(1f),designer);QuickCard("◌","消息","${unread} 条更新",Modifier.weight(1f),messages)}
    }
}

@Composable private fun MetricCard(value:String,label:String,modifier:Modifier)=GlassCard(modifier,padding=17){
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
        var valueFontSize by remember(value,maxWidth,fontScale){mutableStateOf(25.sp)}
        Text(value,fontSize=valueFontSize,lineHeight=32.sp,fontWeight=FontWeight.Bold,
            maxLines=1,softWrap=false,textAlign=TextAlign.Center,
            onTextLayout={result->
                if(result.didOverflowWidth&&valueFontSize.value>8f){
                    valueFontSize=(valueFontSize.value-1f).coerceAtLeast(8f).sp
                }
            })
    }
    Text(label,fontSize=13.sp,color=Color(0xFF617871),modifier=Modifier.align(Alignment.CenterHorizontally).padding(top=7.dp))
}
@Composable private fun QuickCard(icon:String,title:String,copy:String,modifier:Modifier,onClick:()->Unit)=GlassCard(modifier.clickable(onClick=onClick),padding=16){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Surface(Modifier.size(38.dp),CircleShape,Color(0xFFD8ECE4)){Box(contentAlignment=Alignment.Center){Text(icon)}};Column{Text(title,fontSize=14.sp,fontWeight=FontWeight.Bold);Text(copy,fontSize=11.sp,color=Color(0xFF7A8B86))}}}

@Composable private fun CommunityPage(navigate:(String)->Unit){
    var filter by rememberSaveable{mutableStateOf("发现")}
    ScrollPage{
        Text("DUO社区",fontSize=31.sp,fontWeight=FontWeight.Bold);Row(Modifier.padding(vertical=6.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("发现","训练分享","动作交流","饮食恢复").forEach{ChoiceChip(it,filter==it,strong=true){if(it=="饮食恢复")navigate("nutrition") else filter=it}}}
        Row(horizontalArrangement=Arrangement.spacedBy(11.dp),verticalAlignment=Alignment.Top){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(11.dp)){PostCard("ui/action_0.png","肩颈放松，今天练得刚刚好","一木","26",207);PostCard("ui/action_2.png","居家也能完成的训练","澄子","43",150)};Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(11.dp)){PostCard("ui/action_1.png","10 分钟伸展打卡","阿宁","18",150);PostCard("ui/hero.png","我的第一份康复训练单","Miya","31",207)}}
    }
}

@Composable private fun PostCard(image:String,title:String,user:String,likes:String,height:Int){val shape=RoundedCornerShape(22.dp);Box(Modifier.fillMaxWidth()){Box(Modifier.matchParentSize().offset(y=5.dp).clip(shape).background(Color(0x1032554A)));Column(Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(.75f)).border(1.dp,Color.White.copy(.82f),shape)){LocalImage(image,null,Modifier.fillMaxWidth().height(height.dp),ContentScale.Crop);Column(Modifier.padding(12.dp)){Text(title,fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(9.dp));Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(20.dp).clip(CircleShape).background(Color(0xFFC8E0D7)));Text(user,Modifier.padding(start=5.dp).weight(1f),fontSize=11.sp,color=Color(0xFF7A8B86));Text("♡ $likes",fontSize=11.sp,color=Color(0xFF7A8B86))}}}}}

@Composable private fun Header(title:String,back:()->Unit){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){PlainSurface(Modifier.size(42.dp).clickable(onClick=back),RoundedCornerShape(15.dp),Color.White.copy(.65f),BorderStroke(1.dp,Color.White.copy(.9f)),Alignment.Center){Text("‹",fontSize=25.sp)};Text(title,Modifier.weight(1f),fontSize=28.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center);Spacer(Modifier.size(42.dp))}}

@Composable private fun NutritionPage(state:SportState,model:SportModel,back:()->Unit){
    val start=remember{Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}.timeInMillis};val today=state.meals.filter{it.at>=start};val actual=today.sumOf{it.kcal};var goal by rememberSaveable{mutableStateOf("日常均衡")}
    Column(Modifier.fillMaxSize().background(uiBackground()).verticalScroll(rememberScrollState()).statusBarsPadding().padding(start=20.dp,end=20.dp,top=44.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Header("饮食计划",back);GlassCard(padding=17){Text("我的目标",fontSize=14.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(12.dp));ChoiceRow(listOf("日常均衡","减脂","增肌"),goal,onSelect={goal=it},strong=true)}
        GlassCard(padding=19){Row(verticalAlignment=Alignment.CenterVertically){Text("今日营养",Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold);Text("目标 1940 kcal",fontSize=12.sp,color=UiMuted)};Spacer(Modifier.height(16.dp));Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)){CalorieRing(if(actual==0)1326 else actual,1940);Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(11.dp)){MacroRow("蛋白质","87g",.72f,Color(0xFF66A98F));MacroRow("碳水","146g",.63f,Color(0xFF84BDD8));MacroRow("脂肪","40g",.58f,UiPeach)}}}
        SectionHead("今日餐单","11 月 16 日");MealCard("☀","早餐 · 486 kcal","燕麦、低脂牛奶、鸡蛋",today.any{it.name.startsWith("早餐")}){model.meal("早餐 · 燕麦、低脂牛奶、鸡蛋","486")};MealCard("◐","午餐 · 641 kcal","米饭、鸡胸肉、西兰花",today.any{it.name.startsWith("午餐")}){model.meal("午餐 · 米饭、鸡胸肉、西兰花","641")};MealCard("☾","晚餐 · 583 kcal","米饭、北豆腐、时蔬",today.any{it.name.startsWith("晚餐")}){model.meal("晚餐 · 米饭、北豆腐、时蔬","583")}
        GlassCard(padding=16){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){Surface(Modifier.size(45.dp),RoundedCornerShape(16.dp),Color(0xFFDCEEF4)){Box(contentAlignment=Alignment.Center){Text("◇",fontSize=21.sp)}};Column(Modifier.weight(1f)){Text("今日饮水",fontSize=14.sp,fontWeight=FontWeight.Bold);Text("5 / 8 杯",fontSize=11.sp,color=UiMuted)};Surface(Modifier.size(38.dp),CircleShape,UiGreen){Box(contentAlignment=Alignment.Center){Text("＋",fontSize=20.sp,color=Color.White)}}}}
    }
}

@Composable private fun SectionHead(title:String,action:String,onAction:(()->Unit)?=null){Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=1.dp),verticalAlignment=Alignment.Bottom){Text(title,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold);Text(action,Modifier.clickable(enabled=onAction!=null){onAction?.invoke()}.padding(start=8.dp,top=4.dp,bottom=4.dp),fontSize=12.sp,color=Color(0xFF4C7D6F))}}
@Composable private fun CalorieRing(value:Int,target:Int){val p=(value.toFloat()/target).coerceIn(0f,1f);Box(Modifier.size(105.dp),contentAlignment=Alignment.Center){Canvas(Modifier.fillMaxSize()){drawArc(Color(0xFFDCE9E4),-90f,360f,false,style=Stroke(12.dp.toPx()));drawArc(Color(0xFF5AA78C),-90f,p*360f,false,style=Stroke(12.dp.toPx()))};Column(horizontalAlignment=Alignment.CenterHorizontally){Text(value.toString(),fontSize=24.sp,fontWeight=FontWeight.Bold);Text("已摄入 kcal",fontSize=10.sp,color=UiMuted)}}}
@Composable private fun MacroRow(label:String,value:String,progress:Float,color:Color){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Text(label,Modifier.width(48.dp),fontSize=11.sp);Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(Color(0xFFE1EBE7))){Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(color))};Text(value,Modifier.width(38.dp),fontSize=11.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.End)}}
@Composable private fun MealCard(icon:String,title:String,copy:String,logged:Boolean,onLog:()->Unit)=GlassCard(padding=15){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Surface(Modifier.size(48.dp),RoundedCornerShape(17.dp),Color(0xFFE3F0EB)){Box(contentAlignment=Alignment.Center){Text(icon,fontSize=23.sp)}};Column(Modifier.weight(1f)){Text(title,fontSize=14.sp,fontWeight=FontWeight.Bold);Text(copy,fontSize=11.sp,color=Color(0xFF74867F))};Box(Modifier.defaultMinSize(minWidth=48.dp,minHeight=38.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(.28f)).border(1.dp,if(logged)Color(0xFF61A88F) else Color(0xFFD4E2DC),RoundedCornerShape(14.dp)).clickable(enabled=!logged,onClick=onLog).padding(horizontal=10.dp,vertical=8.dp),contentAlignment=Alignment.Center){Text(if(logged)"已记录" else "记录",fontSize=11.sp,color=UiGreen)}}}

@Composable private fun AgentPage(state:SportCloudState,cloud:SportCloudModel,onLogin:()->Unit){
    LaunchedEffect(state.user?.id){if(state.user!=null)cloud.loadConversations()}
    AgentConversationScreen(state,cloud::sendAgent,cloud::retryAgent,cloud::discardPendingAgent,cloud::clearError,onLogin)
}

internal fun agentShowsWelcome(state:SportCloudState):Boolean=
    state.messages.isEmpty()&&state.pendingAgent==null&&state.activeConversationId==null

internal fun agentCanSend(state:SportCloudState,input:String):Boolean=
    input.isNotBlank()&&input.length<=4_000&&!state.busy&&!state.restoring&&state.pendingAgent==null

internal fun agentTimeLabel(createdAt:String?,now:java.time.Instant=java.time.Instant.now(),zone:java.time.ZoneId=java.time.ZoneId.systemDefault()):String{
    val instant=createdAt?.let{runCatching{java.time.Instant.parse(it)}.getOrNull()}?:now
    val moment=instant.atZone(zone)
    val today=now.atZone(zone).toLocalDate()
    val date=moment.toLocalDate()
    val prefix=when(date){today->"今天";today.minusDays(1)->"昨天";else->moment.format(java.time.format.DateTimeFormatter.ofPattern("MM月dd日"))}
    return "$prefix ${moment.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}"
}

@Composable internal fun AgentConversationScreen(
    state:SportCloudState,onSend:(String)->Unit,onRetry:()->Unit,onDiscard:()->Unit,onClearError:()->Unit,onLogin:()->Unit
){
    var input by rememberSaveable{mutableStateOf("")}
    val listState=androidx.compose.foundation.lazy.rememberLazyListState()
    val canSend=agentCanSend(state,input)
    val welcome=agentShowsWelcome(state)
    val pending=state.pendingAgent
    val showPending=pending!=null&&state.messages.none{it.id==pending.clientMessageId||it.id=="local-${pending.clientMessageId}"}
    fun submit(){
        if(!agentCanSend(state,input))return
        if(state.user==null){onLogin();return}
        onSend(input.trim())
        input=""
    }
    LaunchedEffect(state.messages.size,state.messages.lastOrNull()?.id,state.busy,pending?.clientMessageId,state.error){
        delay(100)
        val last=listState.layoutInfo.totalItemsCount-1
        if(last>=0)listState.animateScrollToItem(last)
    }
    Column(Modifier.fillMaxSize().testTag("agent_chat_root").statusBarsPadding().navigationBarsPadding().imePadding()
        .padding(start=20.dp,end=20.dp,top=32.dp,bottom=106.dp)){
        Text("Agent",fontSize=32.sp,fontWeight=FontWeight.Bold,letterSpacing=.5.sp)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.testTag(if(welcome)"agent_welcome_card" else "agent_conversation_card"),padding=if(welcome)18 else 14,radius=28,color=Color.White.copy(.78f)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
                Box(Modifier.size(if(welcome)72.dp else 50.dp).clip(if(welcome)RoundedCornerShape(22.dp) else CircleShape).background(UiMint.copy(.45f))){
                    LocalImage("ui/agent.png","竞衡助手头像",Modifier.fillMaxSize().padding(2.dp),ContentScale.Fit)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text("竞衡助手",fontSize=if(welcome)20.sp else 18.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    val status=when{
                        state.user==null->"未登录 · 登录后开始对话"
                        state.busy&&pending!=null->"正在思考…"
                        state.busy->"正在加载对话…"
                        state.error!=null->"对话暂未就绪 · 请查看提示"
                        else->"已登录 · 随时陪你训练"
                    }
                    Text(status,fontSize=12.sp,color=UiMuted,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if(!welcome)Box(Modifier.size(8.dp).clip(CircleShape).background(when{
                    state.user==null->Color(0xFF9AA9A4)
                    state.error!=null->Color(0xFFB08059)
                    state.busy->Color(0xFFC5A567)
                    else->Color(0xFF53A366)
                }))
            }
        }
        androidx.compose.foundation.lazy.LazyColumn(state=listState,modifier=Modifier.weight(1f).fillMaxWidth().testTag("agent_messages"),
            contentPadding=PaddingValues(top=20.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            if(!welcome)item(key="time"){
                Text(agentTimeLabel(state.messages.firstOrNull()?.createdAt),Modifier.fillMaxWidth(),fontSize=12.sp,color=UiMuted,textAlign=TextAlign.Center)
            }
            if(welcome){
                item(key="greeting"){
                    val shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp,bottomEnd=24.dp,bottomStart=6.dp)
                    Box(Modifier.fillMaxWidth(.86f).testTag("agent_welcome_greeting").shadow(7.dp,shape)
                        .clip(shape).background(Color.White.copy(.91f)).padding(horizontal=15.dp,vertical=15.dp)){
                        Text("你好，今天想从哪里开始？",fontSize=15.sp,lineHeight=23.sp,color=UiInk)
                    }
                }
                item(key="welcome-suggestions"){
                    Column(Modifier.fillMaxWidth().testTag("agent_welcome_suggestions"),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf("今天适合练什么？","肩颈紧张怎么放松？","帮我调整本周计划").forEach{question->
                            Box(Modifier.fillMaxWidth().defaultMinSize(minHeight=48.dp).clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(.55f)).border(1.dp,Color(0xFFD8E6E1),RoundedCornerShape(18.dp))
                                .clickable(enabled=!state.busy&&!state.restoring){input=question}.padding(horizontal=15.dp,vertical=13.dp)){
                                Text(question,fontSize=14.sp,lineHeight=21.sp,color=UiInk)
                            }
                        }
                    }
                }
            }else state.messages.forEachIndexed{index,message->
                item(key="message-${message.id}-$index"){AgentChatMessage(message.id,message.content,message.role=="user")}
            }
            if(showPending){
                item(key="pending"){
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                        AgentChatMessage("pending-${pending.clientMessageId}",pending.message,true)
                        Text("待确认",Modifier.fillMaxWidth(),fontSize=10.sp,color=UiMuted,textAlign=TextAlign.End)
                    }
                }
            }
            if(state.busy&&pending!=null){item(key="thinking"){AgentChatMessage("thinking","正在思考…",false)}}
            if(state.error!=null){
                item(key="error"){
                    GlassCard(padding=13,radius=20,color=Color.White.copy(.82f)){
                        Text(state.error,fontSize=12.sp,lineHeight=18.sp,color=Color(0xFF925646))
                        if(pending!=null){
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                TextButton(onClick=onRetry,enabled=!state.busy){Text("重试")}
                                TextButton(onClick=onDiscard,enabled=!state.busy){Text("放弃")}
                            }
                        }else TextButton(onClick=onClearError){Text("关闭提示")}
                    }
                }
            }
            if(!welcome&&!state.busy&&pending==null){
                item(key="suggestions"){
                    FlowRow(Modifier.padding(start=42.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf("看看动作示范","先聊聊训练计划").forEach{question->
                            Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(.45f))
                                .border(1.dp,Color(0xFF91B8AE),RoundedCornerShape(24.dp)).clickable{input=question}.padding(horizontal=14.dp,vertical=9.dp)){
                                Text(question,fontSize=12.sp,color=UiInk)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().testTag("agent_composer").shadow(9.dp,RoundedCornerShape(29.dp))
            .clip(RoundedCornerShape(29.dp)).background(Color.White.copy(.94f)).border(1.dp,Color.White,RoundedCornerShape(29.dp))
            .padding(start=18.dp,end=7.dp,top=7.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)){
            BasicTextField(input,{input=it.take(4_000)},Modifier.weight(1f).padding(vertical=8.dp).testTag("agent_input"),
                maxLines=4,textStyle=LocalTextStyle.current.copy(fontSize=15.sp,lineHeight=22.sp,color=UiInk),
                keyboardOptions=KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Send),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSend={submit()}),
                decorationBox={inner->Box{if(input.isBlank())Text(if(welcome)"今天适合练什么？" else "问问竞衡 Agent…",fontSize=15.sp,color=Color(0xFF89928F));inner()}})
            Box(Modifier.size(44.dp).testTag("agent_send").clip(CircleShape)
                .background(if(canSend)UiGreen else UiGreen.copy(.35f)).clickable(enabled=canSend){submit()},contentAlignment=Alignment.Center){
                Text("↑",fontSize=25.sp,color=Color.White)
            }
        }
    }
}

@Composable private fun AgentChatMessage(id:String,content:String,mine:Boolean){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=if(mine)Arrangement.End else Arrangement.Start,
        verticalAlignment=Alignment.Top){
        if(!mine){
            Box(Modifier.size(34.dp).clip(CircleShape).background(UiMint.copy(.5f))){
                LocalImage("ui/agent.png","助手头像",Modifier.fillMaxSize(),ContentScale.Fit)
            }
            Spacer(Modifier.width(8.dp))
        }
        val shape=if(mine)RoundedCornerShape(22.dp) else RoundedCornerShape(topStart=22.dp,topEnd=22.dp,bottomEnd=22.dp,bottomStart=7.dp)
        val background=if(mine)Brush.linearGradient(listOf(Color(0xFF2C755F),Color(0xFF235E50)))
            else Brush.linearGradient(listOf(Color.White.copy(.95f),Color(0xFFF9FCFB).copy(.92f)))
        Box(Modifier.widthIn(max=330.dp).testTag("agent_bubble_$id").shadow(if(mine)2.dp else 6.dp,shape)
            .clip(shape).background(background).border(1.dp,if(mine)Color.White.copy(.08f) else Color.White,shape)
            .padding(horizontal=15.dp,vertical=12.dp)){
            Text(content,fontSize=15.sp,lineHeight=23.sp,color=if(mine)Color.White else UiInk)
        }
    }
}

@Composable private fun DesignerPage(model:SportModel,state:SportState){var group by rememberSaveable{mutableStateOf("前束")};var scene by rememberSaveable{mutableStateOf(state.profile?.scene?:"健身房")};var equipment by rememberSaveable{mutableStateOf("全部器械")};var duration by rememberSaveable{mutableStateOf("20 分钟")};var generated by rememberSaveable{mutableStateOf(false)}
    fun generate(){
        val limit=when(duration){"15 分钟"->2;"30 分钟"->4;else->3}
        val rows=model.catalog.filter{it.area=="肩部"&&scene in it.scenes&&(equipment=="全部器械"||it.equipment==equipment)&&(it.group.contains(group)||it.target.contains(group))}
            .ifEmpty{model.catalog.filter{it.area=="肩部"&&scene in it.scenes&&(equipment=="全部器械"||it.equipment==equipment)}}
            .take(limit).map{SportDose(it,sets=if(duration=="15 分钟")2 else it.sets.coerceIn(2,4),reps=it.reps.coerceIn(6,20),rest=it.rest.coerceIn(0,180))}
        generated=rows.isNotEmpty()&&model.importPlan(rows,label="竞衡训练设计 · $duration")
        if(rows.isEmpty())model.notice("当前筛选没有可用动作，请调整场景或器械。")
    }
    ScrollPage{Text("训练设计",fontSize=31.sp,fontWeight=FontWeight.Bold);GlassCard(Modifier.padding(top=6.dp),padding=19){OptionBlock("训练部位",listOf("前束","中束","后束"),group){group=it};OptionBlock("训练场景",listOf("健身房","居家"),scene){scene=it};OptionBlock("可用器械",listOf("全部器械","哑铃","杠铃","绳索","弹力带","自重"),equipment){equipment=it};OptionBlock("训练时长",listOf("15 分钟","20 分钟","30 分钟"),duration){duration=it};PrimaryButton("生成训练计划",onClick=::generate)};AnimatedVisibility(generated&&state.draft.isNotEmpty()){GlassCard{Text("今日训练计划",fontWeight=FontWeight.Bold);state.draft.forEach{PlanLine(it.movement.name,"${it.sets} × ${it.reps}")};Text("计划已保存，回到首页即可开始训练。",Modifier.padding(top=10.dp),fontSize=12.sp,color=UiMuted)}}}
}
@Composable private fun OptionBlock(label:String,options:List<String>,selected:String,onSelect:(String)->Unit){Text(label,fontSize=14.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(11.dp));ChoiceRow(options,selected,onSelect,wrap=true);Spacer(Modifier.height(20.dp))}
@Composable private fun PlanLine(name:String,dose:String){Column{HorizontalDivider(color=Color(0xFFE2EBE7),thickness=1.dp);Row(Modifier.fillMaxWidth().padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically){Text(name,Modifier.weight(1f),fontSize=13.sp,fontWeight=FontWeight.Bold);Text(dose,fontSize=13.sp,color=UiMuted)}}}

private fun completeModernSet(model:SportModel,done:(String)->Unit){
    var flow=model.state.value.flow?:return
    if(flow.paused){model.resume();flow=model.state.value.flow?:return}
    if(flow.phase==SportPhase.WARMUP){model.advance();flow=model.state.value.flow?:return}
    if(flow.phase==SportPhase.ACTIVE){
        if(!model.log(flow.current.reps.toString(),"0"))return
        flow=model.state.value.flow?:return
    }
    if(flow.phase==SportPhase.REST){model.advance();return}
    if(flow.phase==SportPhase.TRANSITION){
        model.advance();flow=model.state.value.flow?:return
        if(flow.phase==SportPhase.WARMUP){model.advance();return}
    }
    if(flow.phase==SportPhase.SUMMARY)model.save("按复刻训练界面的完成按钮确认")?.let{done(it.id)}
}

@Composable private fun TrainingPage(state:SportState,model:SportModel,done:(String)->Unit){
    val flow=state.flow
    if(flow==null){Box(Modifier.fillMaxSize().background(uiBackground()),contentAlignment=Alignment.Center){Text("训练记录已保存",color=UiMuted)};return}
    val images=listOf("ui/hero.png","ui/action_1.png","ui/action_2.png")
    val selected=flow.index.coerceIn(0,flow.plan.lastIndex)
    val image=images[selected%images.size]
    val elapsed=flow.seconds
    val totalSets=flow.plan.sumOf{it.sets}.coerceAtLeast(1);val completedSets=flow.logs.size;val progress=(completedSets.toFloat()/totalSets).coerceIn(0f,1f)
    Column(Modifier.fillMaxSize().background(uiBackground()).verticalScroll(rememberScrollState()).statusBarsPadding().padding(start=20.dp,end=20.dp,top=44.dp,bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally){Text("选择动作",fontSize=13.sp,color=Color(0xFF47796C),fontWeight=FontWeight.Bold,letterSpacing=1.sp);Spacer(Modifier.height(7.dp));Text("训练中",fontSize=31.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(18.dp));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){flow.plan.take(3).forEachIndexed{index,_->val path=images[index%images.size];PlainSurface(Modifier.weight(1f).height(118.dp),RoundedCornerShape(24.dp),if(selected==index)Color(0xFFDCEEE7) else Color.White.copy(.6f),BorderStroke(1.dp,if(selected==index)Color(0xFF6DAF99) else Color.White.copy(.92f))){LocalImage(path,null,Modifier.fillMaxSize(),ContentScale.Fit)}}};Spacer(Modifier.height(20.dp));PlainSurface(Modifier.fillMaxWidth().height(505.dp),RoundedCornerShape(27.dp),UiGlass,BorderStroke(1.dp,Color.White.copy(.82f))){Column(Modifier.padding(24.dp)){Text("${flow.current.movement.area} · 第 ${flow.set}/${flow.current.sets} 组",fontSize=13.sp,color=Color(0xFF47796C),fontWeight=FontWeight.Bold);Spacer(Modifier.height(4.dp));Text(flow.current.movement.name,fontSize=27.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.height(10.dp));Text("%02d:%02d".format(elapsed/60,elapsed%60),fontSize=59.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-3).sp)};LocalImage(image,null,Modifier.align(Alignment.TopEnd).offset(x=37.dp,y=115.dp).size(310.dp,260.dp),ContentScale.Fit);Box(Modifier.align(Alignment.BottomCenter).padding(start=22.dp,end=22.dp,bottom=93.dp).fillMaxWidth().height(9.dp).clip(CircleShape).background(Color(0xFFDCE7E2))){Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Brush.horizontalGradient(listOf(Color(0xFF69A98F),Color(0xFF8AC7E4)))))};Row(Modifier.align(Alignment.BottomCenter).padding(start=20.dp,end=20.dp,bottom=20.dp).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){Box(Modifier.weight(1f).height(57.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.75f)).clickable{if(flow.paused)model.resume() else model.pause()},contentAlignment=Alignment.Center){Text(if(flow.paused)"继续" else "暂停",color=UiInk,fontWeight=FontWeight.Bold)};Button({completeModernSet(model,done)},Modifier.weight(2f).height(57.dp),shape=RoundedCornerShape(20.dp),colors=ButtonDefaults.buttonColors(containerColor=UiGreen)){Text(when(flow.phase){SportPhase.REST->"下一组";SportPhase.SUMMARY->"保存训练";else->"完成本组"},fontWeight=FontWeight.Bold)}}}}
}

@Composable private fun CompletePage(report:SportReport?,home:()->Unit)=SportCompletionPage(report,home){LocalImage("fig2.jpg",null,Modifier.fillMaxSize(),ContentScale.Crop)}

@Composable private fun MessagesPage(state:SportState,model:SportModel,back:()->Unit){val rows=remember(state.assignments,state.reports,state.posts,state.profile){SportSocialRules.messages(state)};LaunchedEffect(rows.map{it.id}){if(rows.isNotEmpty())model.readAllMessages()};Column(Modifier.fillMaxSize().background(uiBackground()).statusBarsPadding().padding(start=20.dp,end=20.dp,top=44.dp)){Text("消息",Modifier.fillMaxWidth(),fontSize=31.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center);Spacer(Modifier.height(20.dp));Column(verticalArrangement=Arrangement.spacedBy(11.dp)){if(rows.isEmpty())MessageCard("✓","暂无新消息","训练安排、复盘反馈与社区通知会显示在这里。") else rows.forEach{row->MessageCard(when(row.category){"教练安排"->"◌";"复盘反馈"->"✓";else->"♡"},row.title,row.body)}}}}
@Composable private fun MessageCard(icon:String,title:String,copy:String)=GlassCard(padding=15){Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){Surface(Modifier.size(42.dp),CircleShape,Color(0xFFDBECE5)){Box(contentAlignment=Alignment.Center){Text(icon)}};Column{Text(title,fontSize=14.sp,fontWeight=FontWeight.Bold);Text(copy,fontSize=12.sp,lineHeight=18.sp,color=Color(0xFF74847F),modifier=Modifier.padding(top=5.dp))}}}

@Composable internal fun ProfilePage(state:SportState,hardware:DeviceState,openDevice:()->Unit,edit:()->Unit,messages:()->Unit,medals:()->Unit){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=112.dp)){Box(Modifier.fillMaxWidth().height(176.dp).background(Brush.linearGradient(listOf(Color(0xFFB9DDCF),Color(0xFFC8E2EC)))));Box(Modifier.fillMaxWidth().height(88.dp)){PlainSurface(Modifier.fillMaxWidth().padding(horizontal=20.dp).offset(y=(-61).dp).height(128.dp),RoundedCornerShape(27.dp),UiGlass,BorderStroke(1.dp,Color.White.copy(.82f))){Column(Modifier.fillMaxSize().padding(top=50.dp),horizontalAlignment=Alignment.CenterHorizontally){Text("个人中心",fontSize=24.sp,fontWeight=FontWeight.Bold);Text("训练第 28 天 · 保持自己的节奏",fontSize=12.sp,color=Color(0xFF74857F),modifier=Modifier.padding(top=6.dp))}};Surface(Modifier.size(82.dp).align(Alignment.TopCenter).offset(y=(-102).dp),CircleShape,Color(0xFFD4E9E0),border=BorderStroke(5.dp,Color.White.copy(.85f))){Box(contentAlignment=Alignment.Center){Text((state.profile?.name?:"A").take(1),fontSize=25.sp,fontWeight=FontWeight.Bold)}}};Column(Modifier.padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){SectionHead("成长勋章","查看全部",medals);GlassCard(padding=17){GrowthMedalRow(state)};GlassCard(padding=17){Text("训练成长",fontWeight=FontWeight.Bold);GrowthChart()};GlassCard(Modifier.testTag("profile_device_entry").clickable(onClick=openDevice),padding=16){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){Surface(Modifier.size(45.dp),RoundedCornerShape(16.dp),Color(0xFFDCEEE7)){Box(contentAlignment=Alignment.Center){Text("⌁",fontSize=20.sp)}};Column(Modifier.weight(1f)){Text("设备连接",fontSize=14.sp,fontWeight=FontWeight.Bold);Text(hardware.message,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=11.sp,color=UiMuted)};Text(if(hardware.connected)"已连接" else "检查连接",fontSize=11.sp,color=if(hardware.connected)UiGreen else UiMuted,fontWeight=FontWeight.Bold)}};ProfileLink("⌁","编辑档案",edit);ProfileLink("◌","消息设置",messages)}}}

@Composable private fun MedalsPage(state:SportState,back:()->Unit){
    Box(Modifier.fillMaxSize().background(Color(0xFFF0F6F2))){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(start=20.dp,end=20.dp,top=51.dp,bottom=24.dp)){
            Text("成长勋章",fontSize=31.sp,lineHeight=38.sp,fontWeight=FontWeight.Bold)
            GlassCard(Modifier.padding(top=20.dp),padding=21){Text("累计训练 28 天",fontSize=22.sp,fontWeight=FontWeight.Bold);Text("你已经完成 20 次训练，总计 386 分钟。",Modifier.padding(top=9.dp),fontSize=13.sp,lineHeight=20.sp,color=UiMuted)}
            GlassCard(Modifier.padding(top=14.dp),padding=18){GrowthMedalRow(state)}
        }
        PlainSurface(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top=32.dp,end=20.dp).size(42.dp).clickable(onClick=back),CircleShape,Color.White,alignment=Alignment.Center){Text("×",fontSize=25.sp)}
    }
}
@Composable private fun GrowthMedalRow(state:SportState){
    val zone=java.time.ZoneId.systemDefault()
    val progress=remember(state.profile?.id,state.reports,zone){
        SportMedalRules.calculate(state.profile?.id,state.reports,zone=zone)
    }
    var condition by remember{mutableStateOf<String?>(null)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround){
        Medal("✓","首次完成","ui/medals/first_complete.png",unlocked=progress.firstCompleted){
            condition="完成并保存一次普通训练后解锁；模拟训练和未完成记录不计入。"
        }
        Medal("3","3 天","ui/medals/three_days.png",unlocked=progress.threeDays){
            condition="连续 3 个自然日完成并保存普通训练后解锁；同一天多次只计一天。"
        }
        Medal("7","7 天","ui/medals/week.png",unlocked=progress.sevenDays){
            condition="连续 7 个自然日完成并保存普通训练后解锁；同一天多次只计一天。"
        }
        Medal("♡","社区勋章","ui/medals/community_star.png")
    }
    condition?.let{text->AlertDialog(onDismissRequest={condition=null},
        confirmButton={TextButton(onClick={condition=null}){Text("知道了")}},
        title={Text("解锁条件")},text={Text(text)})}
}
@Composable private fun Medal(value:String,label:String,image:String?=null,unlocked:Boolean?=null,onLockedClick:(()->Unit)?=null){
    val locked=unlocked==false
    val description=when(unlocked){true->"$label，已解锁";false->"$label，未解锁";null->label}
    val tint=if(locked)ColorFilter.colorMatrix(ColorMatrix().apply{setToSaturation(0f)}) else null
    Column(Modifier.width(68.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Box(Modifier.size(54.dp).clickable(enabled=locked&&onLockedClick!=null){onLockedClick?.invoke()}){
            if(image!=null)LocalImage(image,description,Modifier.fillMaxSize(),ContentScale.Fit,
                alpha=if(locked).4f else 1f,colorFilter=tint)
            else Surface(Modifier.fillMaxSize(),CircleShape,Color(0xFFF1BD7D),border=BorderStroke(5.dp,Color.White.copy(.35f))){
                Box(contentAlignment=Alignment.Center){Text(value,fontSize=23.sp)}
            }
            if(locked)Text("🔒",Modifier.align(Alignment.BottomEnd).background(Color.White.copy(.85f),CircleShape).padding(2.dp),fontSize=12.sp)
        }
        Text(label,fontSize=10.sp,color=Color(0xFF61766F),modifier=Modifier.padding(top=7.dp))
    }
}
@Composable private fun GrowthChart(){Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top=13.dp)){for(i in 1..3)drawLine(Color(0x144B7165),Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4),1f);val path=Path().apply{moveTo(0f,size.height*.82f);cubicTo(size.width*.12f,size.height*.76f,size.width*.15f,size.height*.62f,size.width*.24f,size.height*.66f);cubicTo(size.width*.38f,size.height*.72f,size.width*.38f,size.height*.50f,size.width*.48f,size.height*.56f);cubicTo(size.width*.62f,size.height*.66f,size.width*.63f,size.height*.30f,size.width*.72f,size.height*.41f);cubicTo(size.width*.88f,size.height*.50f,size.width*.88f,size.height*.14f,size.width,size.height*.22f)};val area=Path().apply{addPath(path);lineTo(size.width,size.height);lineTo(0f,size.height);close()};drawPath(area,Brush.verticalGradient(listOf(Color(0x7373B397),Color.Transparent)));drawPath(path,Color(0xFF397E69),style=Stroke(4.dp.toPx(),cap=StrokeCap.Round))};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){listOf("第1周","第2周","第3周","本周").forEach{Text(it,fontSize=9.sp,color=Color(0xFF82918D))}}}
@Composable private fun ProfileLink(icon:String,title:String,onClick:()->Unit)=GlassCard(Modifier.clickable(onClick=onClick),padding=15){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Surface(Modifier.size(39.dp),CircleShape,Color(0xFFDCECE6)){Box(contentAlignment=Alignment.Center){Text(icon)}};Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold);Text("›",fontSize=21.sp)}}

@Composable private fun UiNotice(text:String?,dismiss:()->Unit){if(text!=null)AlertDialog(onDismissRequest=dismiss,confirmButton={TextButton(dismiss){Text("知道了")}},text={Text(text)})}
