package com.myobalance.duo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*

/** Sport production entry keeps the original replicated Android presentation. */
@Composable fun ProductEntry(device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit)=ModernPreviewApp(device,loadDevices,bluetoothSettings)

/** Production entry: authenticated personal cloud mode plus an explicit offline workspace. */
@Composable fun ProductApp(device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit,model:SportModel=viewModel(),cloudModel:SportCloudModel=viewModel(),cloudGate:Boolean=false){
    val cloud by cloudModel.state.collectAsStateWithLifecycle()
    if(cloudGate)LaunchedEffect(model){cloudModel.bind(model)}
    if(cloudGate&&cloud.restoring){ProductTheme(SportColors){Page{STitle("正在恢复安全会话");Copy("本机训练数据不会在校验完成前被覆盖。");CircularProgressIndicator()}};return}
    if(cloudGate&&cloud.user==null&&!cloud.offlineMode){SportCloudLogin(cloud,cloudModel);return}
    val s by model.state.collectAsStateWithLifecycle();val hardware by device.state.collectAsStateWithLifecycle()
    val online=cloudGate&&cloud.user!=null
    var role by rememberSaveable(online){mutableStateOf(if(online)"personal" else "entry")}
    var assignmentPreview by remember{mutableStateOf<SportAssignment?>(null)}
    val nav=rememberNavController();val entry by nav.currentBackStackEntryAsState();val route=entry?.destination?.route?:"entry"
    val training=route=="workout"
    PauseOnBackground(model::background)
    fun go(path:String){
        val editor=if(path.substringBefore("/") in listOf("catalog","movement","basket","templates"))path.split("/").getOrNull(1)else null
        if(!SportNavigation.allowed(role,path,editor)){model.notice("请先通过产品入口选择对应工作台；当前身份不跨端跳转。");return}
        if(training)model.background()
        nav.navigate(path){launchSingleTop=true}
    }
    // Tab restoration must not restore a completed workflow (e.g. profile) over its destination.
    fun tab(path:String){
        if(role!="personal"||path !in listOf("discover","today","community","messages","mine")){go(path);return}
        nav.navigate(path){popUpTo("discover"){saveState=true};restoreState=true;launchSingleTop=true}
    }
    fun switch(){model.background();if(online)cloudModel.logout() else {role="entry";nav.navigate("entry"){popUpTo(nav.graph.id){inclusive=true};launchSingleTop=true}}}
    fun back(){if(training)model.background();if(!nav.popBackStack()&&!online)switch()}
    fun choose(value:String){role=value;nav.navigate(SportNavigation.roots.getValue(value)){popUpTo("entry");launchSingleTop=true}}
    BackHandler(role!="entry"&&!(online&&route=="discover")){back()}
    ProductTheme(SportColors){
        SportFrame(role,route,if(route=="entry"||role=="personal"&&route in listOf("discover","today","messages","mine","community?report={report}&post={post}"))null else ::back,::switch,::tab,unread=remember(s.assignments,s.reports,s.posts,s.profile,s.readMessages){SportSocialRules.messages(s).count{it.id !in s.readMessages}},switchLabel=if(online)"退出" else "切换"){
            if(!SportNavigation.allowed(role,route,entry?.arguments?.getString("editor"))){SportMissing()}else NavHost(nav,startDestination=if(online)"discover" else "entry"){
                composable("entry"){Page{
                    Hero("把每一次发力\n用在目标上","竞衡 · 个人训练与健身场馆服务")
                    Note("离线工作区不连接机构账号；个人训练数据只保存在本机。教练、场馆和平台入口用于离线流程演练，不代表真实多租户授权。")
                    EntryCard("个人训练","普通动作训练、燃料计划、圈子、成长与个人档案"){choose("personal")}
                    EntryCard("教练工作台","安排训练、版本下发、模板和获授权报告复盘"){choose("coach")}
                    EntryCard("场馆工作台","场馆配置、可用器械与主动加入的成员协作"){choose("gym")}
                    EntryCard("平台管理","内容版本、社区审核和本机操作日志"){choose("ops")}
                    Disclosure("正式账号、云端和设备状态"){Copy("正式登录与跨设备同步尚未接通，不用固定密码模拟登录成功。已有网页、腾讯云档案和 Rehab App 不受本版本影响。普通训练不需要电脑桥、同一局域网或设备。")}
                }}
                composable("discover"){SportDiscover(s,model,::go)}
                composable("messages"){SportMessages(s,model,::go)}
                composable("collection"){SportCollections(s,model,::go)}
                composable("today"){SportDashboard(s,model,::go){assignmentPreview=it}}
                composable("profile"){SportProfileEditor(s.profile,model){go("today")}}
                composable("catalog/{editor}?area={area}"){SportCatalog(model,s,it.arguments?.getString("editor")=="coach",it.arguments?.getString("area"),{id,editor->go("movement/$editor/$id")},{plan,coach->model.importPlan(plan,coach=coach,label="按目标整理的起始模板");go("basket/${if(coach)"coach"else"personal"}")})}
                composable("movement/{editor}/{id}"){val editor=it.arguments?.getString("editor")?:"personal";val m=model.catalog.firstOrNull{x->x.id==it.arguments?.getString("id")};if(m==null)SportMissing()else SportMovementEditor(m,if(editor=="coach")s.coachDraft else s.draft,model,editor=="coach",{go("basket/$editor")},{go("assistant?action=${m.id}")})}
                composable("basket/{editor}"){val coach=it.arguments?.getString("editor")=="coach";SportBasket(s,model,coach,{go("catalog/${if(coach)"coach"else"personal"}")},{id->go("movement/${if(coach)"coach"else"personal"}/$id")},{go("templates/${if(coach)"coach"else"personal"}")}){if(coach){if(model.assign())go("coach/tasks")}else if(model.begin())go("workout")}}
                composable("templates/{editor}"){SportTemplates(s,model,it.arguments?.getString("editor")=="coach"){coach->go("basket/${if(coach)"coach"else"personal"}")}}
                composable("workout"){s.flow?.let{SportWorkout(it,model,s.voice,{go("basket/personal")}){r->go("report/${r.id}")}}?:SportMissing()}
                composable("report/{id}"){SportReportScreen(model.report(it.arguments?.getString("id")?:""),false,model,{go("basket/personal")},{go("community?report=$it")})}
                composable("records"){Page{STitle("训练记录");Copy("按实际执行量统计；普通训练与模拟来源分开。");val rows=s.reports.filter{it.ownerId==s.profile?.id}
                    if(rows.isEmpty())Note("暂无本机记录，网页记录尚未同步。")else rows.forEach{r->Panel{Heading(if(r.completed)"按组次目标执行"else"部分执行 / 跳过");Copy("${dateText(r.at)} · ${r.logs.size}组 · ${r.origin.label}\n${r.modeLabel}");Action("查看训练报告"){go("report/${r.id}")}}}
                }}
                composable("growth"){Page{STitle("成长与徽章");val records=s.reports.filter{it.ownerId==s.profile?.id};val logs=records.flatMap{it.logs}
                    Panel{Heading("训练积累");Copy("${records.size}次训练记录 · ${logs.size}组\n${logs.sumOf{it.reps}}次手工记录重复\n不使用虚构肌电分数或进步率。")}
                    Panel{Heading("成长徽章");Copy("${if(logs.isNotEmpty())"✓"else"○"} 初次记录：至少1组实际记录\n${if(records.count{it.logs.isNotEmpty()}>=3)"✓"else"○"} 稳定积累：3次含组次的记录\n${if(records.any{it.completed})"✓"else"○"} 完整执行：至少1次达到全部计划组次")}
                    Action("查看全部训练记录"){go("records")};Link("安排下一次训练"){go("catalog/personal")}
                }}
                composable("mine"){Page{
                    STitle("我的");s.profile?.let{Panel{Heading(it.name);Copy("${it.level} · ${it.goal} · ${it.scene}");Link("编辑个人资料"){go("profile")}}}?:Action("建立个人档案"){go("profile")}
                    Panel{Heading("训练与内容");Link("我的收藏"){go("collection")};Link("常用训练单"){go("templates/personal")};Link("训练记录"){go("records")};Link("成长与徽章"){go("growth")};Link("Duo训练助手"){go("assistant")}}
                    if(!online)SportConsent(s,model)
                    Tick("训练语音提示（系统语音）",s.voice){model.voice(it)}
                    Copy("系统语音包可能受手机设置影响；不向云端发送训练文字。")
                    Link("独立设备遥控"){go("device")};Link("云端与账号状态"){go("status")};Link("V0.1历史观察记录"){go("legacy")};if(!online)Link("返回离线产品工作台"){switch()}
                }}
                composable("coach"){Page{
                    Eyebrow("COACH WORKSPACE");STitle("连接计划与每一次训练")
                    Note("本机教练视角，不是正式账号。与个人草稿独立，按成员主动授权安排与复盘。")
                    val p=s.profile
                    if(p==null)Note("暂无已建档成员，请先由个人端建档并主动加入。")else Panel{Heading(p.name);Copy("计划：${if(SportServiceRules.canPlan(s.membership,p.id))"已授权"else"未授权"} · 报告：${if(SportServiceRules.canReview(s.membership,p.id))"已授权"else"未授权"}")}
                    Action("编排教练训练单"){go("catalog/coach")};Link("查看教练草稿"){go("basket/coach")};Link("教练常用模板"){go("templates/coach")}
                    Panel{Heading("本次指导备注");Field("目标、可调整内容与反馈事项",s.coachNote,{model.coachNote(it)});Copy("备注随下发版本固化，不会改写已领取训练。")}
                }}
                composable("coach/tasks"){Page{STitle("学员与下发记录");if(s.assignments.isEmpty())Note("暂无下发任务。先在安排页编排并下发。")
                    s.assignments.reversed().forEach{a->Panel{Heading("训练单 V${a.version} · ${a.status}");PlanPreview(a.plan);Copy(a.note.ifBlank{"无额外备注"});if(a.status=="待领取")Link("撤回待领取版本"){model.withdraw(a.id)};a.reportId?.let{id->if(model.report(id,true)!=null)Action("查看成员报告"){go("coach/report/$id")}else Copy("报告未获授权或已撤回。")}}}
                }}
                composable("coach/reports"){Page{STitle("获授权的报告复盘");Copy("普通训练、模拟来源逐项呈现；不切换为个人端。")
                    val rows=s.reports.filter{model.report(it.id,true)!=null}
                    if(rows.isEmpty())Note("暂无获授权报告。由成员在个人端主动开启报告访问；撤回后立即停止访问。")
                    rows.forEach{r->Panel{Heading(dateText(r.at));Copy("${r.modeLabel} · ${r.logs.size}组");Action("查看并复盘"){go("coach/report/${r.id}")}}}
                }}
                composable("coach/report/{id}"){SportReportScreen(model.report(it.arguments?.getString("id")?:"",true),true,model,{},{})}
                composable("gym"){Page{Eyebrow("GYM WORKSPACE");STitle(s.gymName);Note("场馆运营不读取成员的饮食、健康数据或训练报告明细。")
                    Panel{Heading("协作概览");Copy("主动加入成员：${if(s.membership?.active==true)1 else 0}\n当前教练：1位本机演示教练\n待领取计划：${s.assignments.count{it.status=="待领取"}}")}
                    Action("配置场馆与器械"){go("gym/config")};Link("查看服务关系"){go("gym/members")}
                }}
                composable("gym/config"){Page{STitle("场馆配置");var name by rememberSaveable{mutableStateOf(s.gymName)}
                    Field("场馆名称",name,{name=it});Action("保存场馆名称",name.isNotBlank()&&name.length<=60){model.gymName(name)}
                    Panel{Heading("场馆可用器械");Copy("影响教练目录和下发审核；不改写已领取训练快照。");model.catalog.map{it.equipment}.distinct().forEach{e->Tick(e,e in s.equipment){model.equipment(e,it)}}}
                    Note("本轮仅有一个本机演示教练，未接通云端团队账号和跨机构分配。入口保留，不能把本机视角切换当作正式多租户服务。")
                }}
                composable("gym/members"){Page{STitle("成员服务关系");if(s.membership?.active==true)Panel{Heading(s.profile?.name?:"成员");Copy("服务教练：本机演示教练\n计划授权：${s.membership?.plans==true}\n报告授权：${s.membership?.reports==true}\n仅展示服务状态，不提供报告内容。")}else Note("暂无主动加入成员。场馆不能替成员开通授权。")}}
                composable("ops"){Page{STitle("内容与产品状态")
                    Panel{Heading("网页内容对齐");Copy("${model.content.source} · 72个稳定动作ID\n8个训练部位 · 72份动作指南与路径示意\n37个对应公开视频映射；其余待补充。");Copy("专业复核：${model.catalog.count{it.signalReviewed}}/72。教学草案不代表电极定位、算法或个体处方已验证。")}
                    Panel{Heading("能力边界");Copy("普通训练不校准、不采集或生成肌电评分。原生真实肌电训练尚未开放。正式账号、跨设备同步、联网AI和团队管理未接入。")}
                    Copy("卓璞智康科技（北京）有限责任公司")
                }}
                composable("ops/moderation"){SportModeration(s,model)}
                composable("ops/audit"){Page{STitle("本机操作日志");Note("仅记录原型流程，不是不可篡改的服务器审计。");if(s.audit.isEmpty())Copy("暂无记录。");s.audit.forEach{Copy(it)}}}
                composable("nutrition"){SportNutrition(s,model){go("assistant")}}
                composable("community?report={report}&post={post}"){SportCommunity(s,model,it.arguments?.getString("report"),it.arguments?.getString("post"),::go){go("basket/personal")}}
                composable("assistant?action={action}"){SportAssistant(s,model,it.arguments?.getString("action"),::go,cloud,cloudModel)}
                composable("device"){DeviceScreen(hardware,device,loadDevices,bluetoothSettings)}
                composable("status"){SportCloudStatus(cloud,cloudModel)}
                composable("legacy"){Page{STitle("旧版观察记录");LegacyRecords()}}
            }
        }
        assignmentPreview?.let{a->AlertDialog(onDismissRequest={assignmentPreview=null},title={Text("教练训练单 V${a.version}")},text={Column{Copy("领取将替换个人草稿，不自动开始，也不改写进行中训练。");PlanPreview(a.plan);Copy(a.note)}},confirmButton={TextButton(onClick={if(model.receive(a.id)){assignmentPreview=null;go("basket/personal")}}){Text("确认领取并编辑")}},dismissButton={TextButton(onClick={assignmentPreview=null}){Text("取消")}})}
        MessageDialog(s.notice){model.notice(null)};MessageDialog(hardware.notice){device.notice(null)}
    }
}

@Composable private fun SportCloudLogin(state:SportCloudState,cloud:SportCloudModel){
    var endpoint by rememberSaveable(state.endpoint){mutableStateOf(state.endpoint)}
    var username by rememberSaveable{mutableStateOf("")};var password by rememberSaveable{mutableStateOf("")}
    ProductTheme(SportColors){Page{
        Eyebrow("SPORT ACCOUNT");STitle("登录竞衡")
        Copy("登录后同步本人档案、训练状态与 Duo Agent。账号密码只发送到下方服务地址，令牌使用 Android Keystore 加密保存。")
        Field("账号",username,{username=it})
        OutlinedTextField(password,{password=it},label={Text("密码")},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        Disclosure("服务地址",initial=state.error!=null){Field("HTTPS 地址；调试版可用私网 HTTP",endpoint,{endpoint=it});Copy("默认云地址不可达时，可填写已启动 Sport 后端的 HTTPS 地址；调试包允许 10.x、172.16–31.x、192.168.x、127.x、localhost 或 10.0.2.2。")}
        Action(if(state.busy)"正在登录…" else "安全登录",!state.busy&&username.isNotBlank()&&password.isNotEmpty()){cloud.login(endpoint,username,password)}
        Link("离线使用本机训练"){cloud.continueOffline()}
        state.error?.let{Note(it)}
        Copy("离线模式不会伪造云账号、Agent 或跨设备同步；稍后可从“我的 → 云端与账号状态”返回登录。")
    }}
}

@Composable private fun SportCloudStatus(state:SportCloudState,cloud:SportCloudModel){
    Page{STitle("账号与云端状态")
        if(state.user==null){Note("当前为离线模式：本机训练、模板、记录与设备遥控可用；云同步和联网 Agent 已停用。");Action("返回云端登录"){cloud.returnToLogin()}}
        else{
            Panel{Heading(state.user.name);Copy("${state.user.id} · ${state.user.role}\n${state.endpoint}")}
            Panel{Heading(if(state.syncing)"正在同步" else "云端同步已启用");Copy("档案版本 ${state.profileVersion} · 状态版本 ${state.stateVersion}\n最近同步：${state.lastSyncedAt?:"尚未完成"}");Action("立即同步",!state.syncing){cloud.syncNow()};Link("重新读取云端版本"){cloud.reloadFromCloud()}}
            state.error?.let{Note(it);Link("清除提示"){cloud.clearError()}}
            Link("退出云端账号"){cloud.logout()}
        }
        Copy("训练进行中快照始终先保存在本机；网络失败不会清空本机记录。蓝牙遥控沿用 HC-05 经典蓝牙 SPP，不是 BLE。")
    }
}
@Composable private fun SportMissing(){Page{STitle("内容不可访问");Note("内容不存在、归属不匹配或授权已撤回，不跳转到另一身份。")}}
@Composable private fun SportConsent(s:SportState,model:SportModel){
    var active by remember(s.membership){mutableStateOf(s.membership?.active==true)}
    var plans by remember(s.membership){mutableStateOf(s.membership?.plans?:true)}
    var reports by remember(s.membership){mutableStateOf(s.membership?.reports?:false)}
    Disclosure("我的教练与场馆",true){
        Note("仅在这台手机验证协作；不是正式身份认证。计划和报告授权分开，默认不开放报告。")
        Tick("加入演示场馆",active,{active=it});Tick("允许教练下发计划",plans,{plans=it});Tick("允许教练查看本人报告",reports,{reports=it})
        Action("保存协作授权",s.profile!=null){model.membership(active,plans,reports)}
        Copy("撤回计划授权会撤回待领取版本；已领取的个人草稿与进行中快照保留。撤回报告授权后教练不能继续读取。")
        val reviews=s.reports.filter{it.ownerId==s.profile?.id&&!it.coachReview.isNullOrBlank()}
        if(reviews.isNotEmpty()){Heading("教练复盘");reviews.forEach{Copy("${dateText(it.at)}\n${it.coachReview}")}}
    }
}
@Composable private fun SportProfileEditor(p:SportProfile?,model:SportModel,done:()->Unit){
    var name by rememberSaveable{mutableStateOf(p?.name?:"")};var level by rememberSaveable{mutableStateOf(p?.level?:"新手")};var goal by rememberSaveable{mutableStateOf(p?.goal?:"建立训练习惯")};var scene by rememberSaveable{mutableStateOf(p?.scene?:"居家")};var minutes by rememberSaveable{mutableStateOf(p?.minutes?:30)}
    var age by rememberSaveable{mutableStateOf(p?.age?.toString()?:"")};var height by rememberSaveable{mutableStateOf(p?.height?.toString()?:"")};var weight by rememberSaveable{mutableStateOf(p?.weight?.toString()?:"")};var sex by rememberSaveable{mutableStateOf(p?.sex?:"")};var equipment by remember{mutableStateOf(p?.equipment?:model.catalog.map{it.equipment}.distinct())}
    Page{STitle("认识你的训练需求");Copy("经验影响起始模板，不通过BMI或一次肌电幅值推断力量水平。")
        Field("昵称（不超过30字）",name,{name=it});Heading("训练经验");Choices(listOf("新手","规律训练","进阶"),if(level=="入门")"新手"else level,{level=it})
        Heading("主要目标");Choices(listOf("建立训练习惯","力量训练","肌肉控制","塑形"),goal,{goal=it});Heading("训练场景");Choices(listOf("居家","健身房"),scene,{scene=it})
        Heading("计划时间");Choices(listOf("15","30","45","60"),minutes.toString()){minutes=it.toInt()}
        Disclosure("可用器械与可选身体资料"){
            model.catalog.map{it.equipment}.distinct().forEach{e->Tick(e,e in equipment){selected->equipment=if(selected)equipment+e else equipment-e}}
            Field("年龄（可选）",age,{age=it},true);Field("身高cm（可选）",height,{height=it},true);Field("体重kg（可选）",weight,{weight=it},true)
            SportSelect("用于饮食公式的性别（可选）",listOf("未填写","男","女"),when(sex){"male"->"男";"female"->"女";else->"未填写"}){sex=when(it){"男"->"male";"女"->"female";else->""}}
            Copy("身体资料不用于判断力量或自动升级难度；饮食目标需要另外确认。")
        }
        Action("保存建档并进入今日",name.isNotBlank()&&name.length<=30){if((age.isNotBlank()&&age.toIntOrNull()==null)||(height.isNotBlank()&&height.toDoubleOrNull()==null)||(weight.isNotBlank()&&weight.toDoubleOrNull()==null))model.notice("请填写有效数值或留空。")else if(model.profile(name,level,goal,scene,minutes,age.toIntOrNull(),height.toDoubleOrNull(),weight.toDoubleOrNull(),sex.ifBlank{null},equipment))done()}
    }
}
@Composable private fun SportCatalog(model:SportModel,s:SportState,coach:Boolean,initialArea:String?,open:(String,String)->Unit,starter:(List<SportDose>,Boolean)->Unit){
    var area by rememberSaveable(initialArea){mutableStateOf(initialArea?.takeIf{a->model.catalog.any{it.area==a}}?:"肩部")}
    var group by rememberSaveable{mutableStateOf("全部肌群")};var equipment by rememberSaveable{mutableStateOf("全部器械")};var scene by rememberSaveable{mutableStateOf(if(coach)"健身房"else s.profile?.scene?:"居家")};var difficulty by rememberSaveable{mutableStateOf("全部难度")};var query by rememberSaveable{mutableStateOf("")}
    val rows=model.catalog.filter{it.area==area&&(group=="全部肌群"||it.group==group)&&(equipment=="全部器械"||it.equipment==equipment)&&(scene=="全部场景"||scene in it.scenes)&&(difficulty=="全部难度"||it.difficulty==difficulty)&&(!coach||it.equipment in s.equipment)&&(query.isBlank()||it.name.contains(query))}
    var preview by remember{mutableStateOf<List<SportDose>?>(null)}
    Page{Eyebrow(if(coach)"COACH CATALOG"else"MOVEMENT LIBRARY");STitle("选择训练部位")
        Choices(model.catalog.map{it.area}.distinct(),area){area=it;group="全部肌群"}
        Disclosure("筛选动作：$scene · $equipment"){
            Choices(listOf("全部肌群")+model.catalog.filter{it.area==area}.map{it.group}.distinct(),group,{group=it})
            Choices(listOf("全部场景","居家","健身房"),scene,{scene=it})
            Choices(listOf("全部器械")+model.catalog.map{it.equipment}.distinct(),equipment,{equipment=it})
            Choices(listOf("全部难度")+model.catalog.map{it.difficulty}.distinct(),difficulty,{difficulty=it})
        }
        Field("搜索动作名称",query,{query=it})
        if(!coach&&s.profile!=null)Link("按我的目标整理起始模板"){preview=SportRules.starter(model.catalog,s.profile,area).takeIf{it.isNotEmpty()};if(preview==null)model.notice("当前场景没有可用起始模板，请调整筛选。")}
        Copy("${rows.size}项匹配 · 训练模板可自行调整，不是自动个体处方。")
        if(rows.isEmpty())Note("没有匹配动作，请调整场景、器械、难度或搜索条件。")
        rows.forEach{m->Panel{Eyebrow("${m.area} · ${m.group} · ${m.equipment}");Heading(m.name);Copy("${m.difficulty} · ${m.sets}组 × ${m.reps}次\n${if(m.emgSupport=="unavailable")"普通训练 · 肌电暂未开放"else"可普通训练 · 可选模拟流程"}");Action("查看 ${m.name}"){open(m.id,if(coach)"coach"else"personal")}}}
    }
    ImportPlanDialog(preview,false,{starter(preview!!,coach);preview=null},{preview=null})
}
@Composable private fun SportMovementEditor(m:SportMovement,basket:List<SportDose>,model:SportModel,coach:Boolean,done:()->Unit,ask:()->Unit){
    val state by model.state.collectAsStateWithLifecycle();val prior=basket.firstOrNull{it.movement.id==m.id};val p=state.profile
    var sets by rememberSaveable(m.id){mutableStateOf((prior?.sets?:if(p?.level in listOf("入门","新手"))2 else m.sets).toString())}
    var reps by rememberSaveable(m.id){mutableStateOf((prior?.reps?:m.reps).toString())};var rest by rememberSaveable(m.id){mutableStateOf((prior?.rest?:m.rest).toString())}
    SportFocusPage(footer={
        Action(if(prior==null)"添加此动作"else"更新此动作"){
            if(model.put(SportDose(m,sets.toIntOrNull()?:0,reps.toIntOrNull()?:0,rest.toIntOrNull()?:-1),coach))done()
        }
    }){
        Eyebrow("${m.area} / ${m.equipment}");STitle(m.name)
        Copy("主要训练部位：${m.target} · ${m.scenes.joinToString(" / ")}")
        if(!coach)TextButton(onClick={model.bookmark(m.id)}){SportIcon(if(m.id in state.savedMoves)"bookmark-filled"else"bookmark",Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text(if(m.id in state.savedMoves)"已收藏动作"else"收藏动作（不加入计划）")}
        SportMovementMedia(m,model.content)
        Panel{
            Heading("这次准备做多少？")
            AdaptivePair({Field("组数1—10",sets,{sets=it},true)},{Field("每组目标次数1—100",reps,{reps=it},true)})
            Field("组间休息0—600秒",rest,{rest=it},true)
        }
        Heading("动作要领");Copy(m.cue)
        SportMovementGuide(m,model.content)
        SourceBadge("普通训练 · 无需肌电校准")
        Disclosure("训练方式与内容版本"){Copy("普通训练不采集肌电，不进行校准或生成发力评分。内容版本：${m.version}")}
        if(!coach)Link("问Duo助手这个动作",ask)
    }
}
@Composable private fun SportBasket(s:SportState,model:SportModel,coach:Boolean,add:()->Unit,edit:(String)->Unit,templates:()->Unit,start:()->Unit){
    val plan=if(coach)s.coachDraft else s.draft
    var name by rememberSaveable{mutableStateOf("")}
    Page{STitle(if(coach)"教练训练单草稿"else"今日训练单");Copy("${plan.size}个动作 · ${plan.sumOf{it.sets}}组 · 预计${SportRules.estimatedMinutes(plan)}分钟\n开始后固化快照，后续改草稿不改变当前训练。")
        if(plan.isEmpty())Note("训练单为空，请添加动作。")
        plan.forEachIndexed{i,d->Panel{Eyebrow("动作${i+1}");Heading(d.movement.name);Copy("${d.sets}组 × ${d.reps}次 · 组间${d.rest}秒");if(!coach)Copy(SportRules.modeFor(d.movement,s.mode).label)
            Link("编辑组次与休息"){edit(d.movement.id)};Row{if(i>0)Link("上移"){model.move(d.movement.id,-1,coach)};if(i<plan.lastIndex)Link("下移"){model.move(d.movement.id,1,coach)}};Link("移除此动作"){model.remove(d.movement.id,coach)}}}
        if(!coach)Panel{Heading("训练方式");Choices(listOf("普通动作训练","Duo模拟流程"),if(s.mode==SportMode.DEMO)"Duo模拟流程"else"普通动作训练"){model.mode(if(it=="Duo模拟流程")SportMode.DEMO else SportMode.ORDINARY)}
            Copy("普通训练无需设备或校准。模拟只对支持动作启用；核心、臀部、腿部、小腿自动按普通训练执行。真实肌电训练尚未开放。")
            if(s.draftOrigin.note.isNotBlank())Copy("教练指导：${s.draftOrigin.note}")
        }
        Action("继续添加动作",onClick=add)
        Action(if(coach)"审核并下发新版本（本机）"else"确认训练单，开始",plan.isNotEmpty()&&(coach||s.profile!=null),start)
        if(!coach&&s.profile==null)Note("请先在我的页面完成建档。")
        Disclosure("保存与复用常用训练单"){Field("模板名称",name,{name=it});Action("收藏当前训练单",name.isNotBlank()&&name.length<=40&&plan.isNotEmpty()){if(model.saveTemplate(name,coach)){name="";model.notice("已收藏；不会自动开始训练。")}};Link("查看我的常用训练单",templates)}
    }
}
@Composable private fun SportTemplates(s:SportState,model:SportModel,coach:Boolean,done:(Boolean)->Unit){
    var selected by remember{mutableStateOf<List<SportDose>?>(null)}
    Page{STitle(if(coach)"教练训练模板"else"我的常用训练单");Copy("复用时先预览，不自动开练或导入完成记录。")
        val rows=s.templates.filter{it.coach==coach}
        if(rows.isEmpty())Note("还没有收藏，可从训练单草稿保存。")
        rows.forEach{t->Disclosure(t.name,true){PlanPreview(t.plan);Action("预览并复用"){selected=t.plan};Link("移除收藏"){model.removeTemplate(t.id)}}}
    }
    ImportPlanDialog(selected,(if(coach)s.coachDraft else s.draft).isNotEmpty(),{merge->if(model.importPlan(selected!!,merge,coach)){selected=null;done(coach)}},{selected=null})
}
@Composable private fun SportWorkout(f:SportFlow,model:SportModel,voice:Boolean,discarded:()->Unit,saved:(SportReport)->Unit){
    var feeling by rememberSaveable(f.id){mutableStateOf("")};var skip by remember{mutableStateOf(false)};var reason by remember{mutableStateOf("")};var end by remember{mutableStateOf(false)};var discard by remember{mutableStateOf(false)}
    var media by rememberSaveable(f.id,f.index){mutableStateOf(false)}
    val d=f.current;val m=d.movement;val ordinary=f.currentMode==SportMode.ORDINARY
    SportVoice(m.cue,voice&&!f.paused&&f.phase==SportPhase.ACTIVE)
    fun advance(){model.advance()}
    val primary=when{
        f.paused->"恢复当前训练"
        else->when(f.phase){
            SportPhase.SOURCE->"使用演示流程";SportPhase.PLACEMENT->"进入5秒静息演示"
            SportPhase.REFERENCE_WAIT->"开始4秒参考演示";SportPhase.WARMUP->"进入正式组"
            SportPhase.ACTIVE->"记录本组并继续";SportPhase.REST->"提前结束休息"
            SportPhase.TRANSITION->if(f.index==f.plan.lastIndex)"进入训练复盘"else"切换到下一动作"
            SportPhase.SUMMARY->"保存本机训练报告"
            else->null
        }
    }
    val canAct=when{
        f.paused->true
        f.phase==SportPhase.PLACEMENT->f.checked
        f.phase==SportPhase.ACTIVE->f.inputReps.isNotBlank()&&f.inputLoad.isNotBlank()
        f.phase==SportPhase.SUMMARY->f.logs.isNotEmpty()||f.skipped.isNotEmpty()
        else->true
    }
    key(f.phase,f.index){
        SportFocusPage(footer={
            if(primary!=null)Action(primary,canAct){
                when{
                    f.paused->model.resume()
                    f.phase==SportPhase.ACTIVE->model.log(f.inputReps,f.inputLoad)
                    f.phase==SportPhase.SUMMARY->model.save(feeling)?.let(saved)
                    else->advance()
                }
            }else Text("准备中 · 可暂停或提前结束",style=MaterialTheme.typography.labelMedium)
        }){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                Eyebrow("动作 ${f.index+1} / ${f.plan.size} · ${f.phase.label}")
                if(f.phase!=SportPhase.SUMMARY&&!f.paused)TextButton(onClick={model.pause()},contentPadding=PaddingValues(0.dp)){
                    SportIcon("pause",Modifier.size(16.dp));Spacer(Modifier.width(5.dp));Text("暂停当前训练",style=MaterialTheme.typography.labelMedium)
                }
            }
            STitle(m.name)
            SourceBadge(f.currentMode.label,!ordinary)
            if(f.paused)Note(if(ordinary)"已暂停。离开页面或后台不补计时长，恢复后继续当前步骤。"else"已暂停。校准中断后重新检查位置，不把中断当作完成。")
            if(f.origin.note.isNotBlank())Note("本次教练指导：${f.origin.note}")
            when(f.phase){
                SportPhase.SOURCE->Panel{Heading("选择训练信号");Copy("仅提供明确标记的Duo模拟流程。真实设备训练尚未验收，设备遥控在独立页面。")}
                SportPhase.PLACEMENT->Panel{Heading("模拟通道标签检查");Copy("CH1 目标：${m.target}\nCH2 观察：${m.watch}");Note("配对待专业复核，不作为实际贴片定位指导。");Tick("确认模拟标签",f.checked){model.check(it)}}
                SportPhase.REST_CAL,SportPhase.REFERENCE->{SportTimer(f.remaining,if(f.phase==SportPhase.REST_CAL)"静息准备演示"else"参考准备演示");Copy("不会改变真实固件校准或计算参考值。")}
                SportPhase.REFERENCE_WAIT->Panel{Heading("分别建立活动参考");Copy("此步骤仅为模拟；同一位置换动作也需重新参考。")}
                SportPhase.WARMUP->{
                    SportTimer(f.remaining,"热身准备")
                    SportMotion(model.content.poses[m.id],m.name,f.paused,130.dp,false)
                    Copy(m.cue);Copy("按自身情况准备；提前进入正式组不计为完成全部热身。")
                }
                SportPhase.ACTIVE->{
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        SportMetric("当前组","${f.set} / ${d.sets}")
                        SportMetric("本组目标","${d.reps} 次")
                        SportMetric("累计计时",timeText(f.seconds))
                    }
                    SportMotion(model.content.poses[m.id],m.name,f.paused,140.dp,false)
                    Text(m.cue,style=MaterialTheme.typography.titleSmall)
                    Panel{
                        Heading("完成后，记录这一组")
                        AdaptivePair({Field("本组实际次数",f.inputReps,{model.input(it,f.inputLoad)},true)},
                            {Field(if(m.name=="辅助引体向上")"辅助重量 kg"else"外加负荷 kg",f.inputLoad,{model.input(f.inputReps,it)},true)})
                        Text(if(m.name=="辅助引体向上")"辅助重量单列，越大不代表实际负荷越高。"else"哑铃记录口径保持一致；自重训练填 0。",style=MaterialTheme.typography.bodySmall,color=SportMuted)
                    }
                }
                SportPhase.REST->{SportTimer(f.remaining,"组间休息");Copy("下一组：第${f.set+1}组 · 目标${d.reps}次")}
                SportPhase.TRANSITION->{
                    Hero("该动作已结束","已记录${f.logs.count{it.movementId==m.id}}/${d.sets}组 · 跳过${f.skipped.count{it.movementId==m.id}}组")
                    if(f.index<f.plan.lastIndex){val next=f.plan[f.index+1];Heading("接下来");Copy("${next.movement.name}\n"+if(SportRules.modeFor(next.movement,f.mode)==SportMode.ORDINARY)"普通训练，跳过肌电准备。"else"模拟流程，重新核对位置与参考。")}
                }
                SportPhase.SUMMARY->{
                    Hero("本次训练复盘","${f.logs.size}组记录 · ${f.skipped.size}组跳过；未执行项不计完成。")
                    Field("主观训练感受（可选）",feeling,{feeling=it})
                    if(f.logs.isEmpty()&&f.skipped.isEmpty())Link("放弃空会话"){discard=true}
                }
            }
            Link(if(media)"收起动作教学"else"查看本动作示意与教学"){media=!media}
            if(media)SportMovementResources(m,model.content,f.paused)
            if(f.phase!=SportPhase.SUMMARY){
                HorizontalDivider(color=SportLine)
                if(f.phase !in listOf(SportPhase.SOURCE,SportPhase.TRANSITION))Link("跳过本动作剩余组"){reason="";skip=true}
                Link("提前结束本次训练"){end=true}
            }
            Disclosure("数据来源与记录说明"){
                Copy(f.currentMode.label+if(ordinary)"\n直接训练动作和记录实际组次，不进入任何肌电校准。"else"\n仅演示流程，不采集设备数据，不表示真实肌肉发力。")
                Copy("${f.origin.label} · 累计计时包括训练和休息，不是肌肉激活时间。负荷不跨器械汇总吨位。")
                Link("明确放弃未保存会话"){discard=true}
            }
        }
    }
    if(skip)AlertDialog(onDismissRequest={skip=false},title={Text("记录跳过原因")},text={Field("原因",reason,{reason=it})},confirmButton={TextButton(enabled=reason.isNotBlank(),onClick={model.skip(reason);skip=false}){Text("跳过并记录")}},dismissButton={TextButton(onClick={skip=false}){Text("取消")}})
    if(end)AlertDialog(onDismissRequest={end=false},title={Text("提前结束？")},text={Text("仅保存实际组次和跳过原因；其余记为未执行。")},confirmButton={TextButton(onClick={model.end();end=false}){Text("结束并复盘")}},dismissButton={TextButton(onClick={end=false}){Text("继续训练")}})
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("放弃未保存会话？")},text={Text("仅移除本次检查点，不删除已保存报告或训练单；此操作不可恢复。")},confirmButton={TextButton(onClick={model.discard();discard=false;discarded()}){Text("确认放弃")}},dismissButton={TextButton(onClick={discard=false}){Text("保留会话")}})
}
@Composable private fun SportReportScreen(r:SportReport?,coach:Boolean,model:SportModel,reused:()->Unit,share:(String)->Unit){
    if(r==null){SportMissing();return}
    val state by model.state.collectAsStateWithLifecycle()
    var review by rememberSaveable(r.id){mutableStateOf(r.coachReview?:"")};var reflection by rememberSaveable(r.id){mutableStateOf(r.feeling)};var preview by remember{mutableStateOf<List<SportDose>?>(null)}
    Page{Eyebrow(if(coach)"教练端 · 获授权报告"else"个人端 · 本人报告");STitle("训练执行摘要");Note("${r.modeLabel}\n${dateText(r.at)} · ${r.origin.label}\n会话 ${r.id}")
        Hero(if(r.completed)"按组次目标执行"else"部分执行 / 跳过","${r.logs.size}组记录 · 累计${timeText(r.seconds)}\n这不是肌电质量或训练效果评分。")
        r.plan.forEach{d->Panel{Heading(d.movement.name);Copy("${r.modeFor(d.movement.id).label}\n计划${d.sets}组 × ${d.reps}次 · 内容版本${d.movement.version}")
            (1..d.sets).forEach{set->val l=r.logs.firstOrNull{it.movementId==d.movement.id&&it.set==set};val skipped=r.skipped.firstOrNull{it.movementId==d.movement.id&&it.set==set};Copy(when{l!=null->"第${set}组：${l.reps}次 · ${if(l.assistance)"辅助"else"外加"}${l.kg}kg${if(l.reps<d.reps)"（未达目标次数）"else""}";skipped!=null->"第${set}组：已跳过 · ${skipped.reason}";else->"第${set}组：未执行"})}
        }}
        Panel{Heading("主观训练感受");if(coach)Copy(r.feeling.ifBlank{"未记录"})else{Field("更新本次感受",reflection,{reflection=it});Action("保存感受"){model.reflection(r.id,reflection)}};Heading("教练复盘");Copy(r.coachReview?:"暂无复盘");if(coach){Field("复盘建议",review,{review=it});Action("保存成员复盘",review.isNotBlank()){model.review(r.id,review)}}}
        if(!coach){Action("复用本次训练单"){preview=r.plan};Link("主动分享此报告给教练"){if(model.shareReport(r.id))model.notice("已按当前授权分享给本机教练。")else model.notice("请先在我的页面开启场馆与报告授权。")};Action("生成圈子分享草稿"){share(r.id)}}
        ShareSummary("竞衡训练摘要\n${r.modeLabel}\n${r.logs.size}组手工记录，${if(r.completed)"达到计划组次"else"部分执行"}\n不包含肌电结论。")
    }
    ImportPlanDialog(preview,state.draft.isNotEmpty(),{merge->if(model.importPlan(preview!!,merge,label="报告复用模板")){preview=null;reused()}},{preview=null})
}
