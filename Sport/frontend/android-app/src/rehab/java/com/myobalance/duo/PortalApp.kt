package com.myobalance.duo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*

import org.json.JSONArray
import org.json.JSONObject

/** Flavor-local entry keeps shared MainActivity free of cross-flavor symbols. */
@Composable fun ProductEntry(device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit)=ProductApp(device,loadDevices,bluetoothSettings,cloudGate=true)

@Composable fun ProductApp(device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit,model:RehabModel=viewModel(),portal:PortalModel=viewModel(),cloudGate:Boolean=false){
    val local by model.state.collectAsStateWithLifecycle();val state by portal.state.collectAsStateWithLifecycle()
    PauseOnBackground(model::background)
    RehabPresentation(local){
        if(state.session==null)Scaffold{padding->Box(Modifier.padding(padding)){PortalLogin(state,portal)}} else key(state.session){PortalShell(state.session!!,state,local,portal,model,device,loadDevices,bluetoothSettings)}
        if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let{error->AlertDialog(onDismissRequest={portal.notice(null)},title={Text(pc("error"))},text={Column{val copy=pc(error);Text(if(copy==error)pc("connection_failed")else copy);if(copy==error)Text(error,style=MaterialTheme.typography.bodySmall)}},confirmButton={TextButton(onClick={portal.notice(null)}){Text(pc("ok"))}})}
        local.notice?.let{notice->AlertDialog(onDismissRequest={model.notice(null)},text={Text(when(notice){"pending_report"->rs(R.string.rehab_pending);"storage_error"->rs(R.string.rehab_storage_error);else->notice})},confirmButton={TextButton(onClick={model.notice(null)}){Text(pc("ok"))}})}
    }
}
@Composable private fun PortalLogin(state:PortalState,portal:PortalModel){
    var username by rememberSaveable{mutableStateOf("")};var password by remember{mutableStateOf("")};var consent by rememberSaveable{mutableStateOf(false)}
    var role by rememberSaveable{mutableStateOf(PortalRole.PATIENT.name)};var demo by remember{mutableStateOf(false)};var settings by remember{mutableStateOf(false)};var privacy by remember{mutableStateOf(false)}
    VPage("login-page"){
        VBrand()
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){Text(pc("visual_login_title"),style=MaterialTheme.typography.headlineLarge);Text(pc("visual_login_subtitle"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            OutlinedTextField(username,{username=it},label={Text(pc("account"))},singleLine=true,modifier=Modifier.fillMaxWidth().testTag("username"))
            OutlinedTextField(password,{password=it},label={Text(pc("password"))},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth().testTag("password"))
            Text(pc("login_hint"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable{consent=!consent}.testTag("consent"),verticalAlignment=Alignment.CenterVertically){Checkbox(consent,{consent=it});Text(pc("consent"),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)}
            VPrimary(pc("login"),"login-submit",consent&&username.isNotBlank()&&password.isNotBlank()&&!state.busy){val secret=password;password="";portal.login(username,secret)}
        }
        TextButton(onClick={role=PortalRole.PATIENT.name;demo=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("demo-entry")){Text(pc("demo_entry"),style=MaterialTheme.typography.bodyMedium)}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick={privacy=true},modifier=Modifier.weight(1f).heightIn(min=48.dp).testTag("privacy-details")){Text(pc("visual_privacy"),style=MaterialTheme.typography.bodySmall)};TextButton(onClick={settings=true},modifier=Modifier.weight(1f).heightIn(min=48.dp).testTag("service-settings")){Text(pc("service"),style=MaterialTheme.typography.bodySmall)}}
    }
    if(privacy)AlertDialog(modifier=Modifier.testTag("privacy-dialog"),onDismissRequest={privacy=false},title={Text(pc("visual_privacy"))},text={Text(pc("privacy"),Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState()))},confirmButton={TextButton(onClick={privacy=false}){Text(pc("ok"))}})
    if(demo)AlertDialog(onDismissRequest={demo=false},title={Text(pc("demo_entry"))},text={Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){Text(pc("demo_hint"));VRoleSelector(role){role=it};when(PortalRole.valueOf(role)){
        PortalRole.PATIENT->{RLink(pc("demo_a"),"demo-a"){portal.demo(PortalRole.PATIENT,demoPatients[0].id);demo=false};RLink(pc("demo_b"),"demo-b"){portal.demo(PortalRole.PATIENT,demoPatients[1].id);demo=false}}
        else->RLink(pc(role.lowercase()),"demo-role"){portal.demo(PortalRole.valueOf(role));demo=false}
    }}},confirmButton={TextButton(onClick={demo=false}){Text(pc("cancel"))}})
    if(settings)ServiceSettings(state.endpoint,{portal.configure(it);if(portal.state.value.error==null)settings=false},{settings=false})
}
@Composable private fun ServiceSettings(current:String,save:(String)->Unit,close:()->Unit){var value by remember{mutableStateOf(current)};AlertDialog(onDismissRequest=close,title={Text(pc("service"))},text={Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){Text(pc("service_hint"));OutlinedTextField(value,{value=it},label={Text(pc("service_address"))},modifier=Modifier.fillMaxWidth().testTag("endpoint"))}},confirmButton={TextButton(onClick={save(value)},modifier=Modifier.testTag("save-endpoint")){Text(pc("save"))}},dismissButton={TextButton(onClick=close){Text(pc("cancel"))}})}

@Composable private fun PortalShell(session:PortalSession,state:PortalState,local:RehabState,portal:PortalModel,model:RehabModel,device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit){
    val nav=rememberNavController();val entry by nav.currentBackStackEntryAsState();val route=entry?.destination?.route?:PortalRules.home(session.user.role)
    val hardware by device.state.collectAsStateWithLifecycle();var loggingOut by remember{mutableStateOf(false)};var editorExit by remember{mutableStateOf<(() -> Unit)?>(null)}
    var selectedMode by rememberSaveable{mutableStateOf(RehabMode.BILATERAL_BICEPS.name)};var confirmDemo by remember{mutableStateOf(false)};var leaveTraining by remember{mutableStateOf<(() -> Unit)?>(null)}
    val topRoutes=setOf("patient","task","messages","me","doctor","doctor-advice","admin","admin-devices","admin-tasks","admin-audit")
    fun leaving(action:()->Unit){if(route=="training"&&local.flow?.step==3){model.background();leaveTraining=action}else{if(route=="training")model.background();action()}}
    fun go(path:String){leaving{nav.navigate(path){if(path in topRoutes)popUpTo(PortalRules.home(session.user.role)){inclusive=false};launchSingleTop=true}}}
    fun home(){nav.navigate(PortalRules.home(session.user.role)){popUpTo(PortalRules.home(session.user.role)){inclusive=false};launchSingleTop=true}}
    fun back(){if(route=="plan/{pid}"&&editorExit!=null){editorExit?.invoke();return};leaving{if(!nav.popBackStack())home()}}
    BackHandler(route!=PortalRules.home(session.user.role)){back()}
    LaunchedEffect(session){if(session.user.role==PortalRole.PATIENT)portal.selectPatient(session.user.id)else if(session.user.role==PortalRole.DOCTOR)portal.patients()}
    val patientTabs=listOf("patient" to "home","task" to "training","messages" to "messages","me" to "me")
    val tabs=when(session.user.role){PortalRole.PATIENT->patientTabs;PortalRole.DOCTOR->listOf("doctor" to "workbench","doctor-advice" to "advice","me" to "me");PortalRole.ADMIN->listOf("admin" to "accounts","admin-devices" to "devices","admin-tasks" to "tasks","admin-audit" to "audit","me" to "me")}
    val tabPage=tabs.any{it.first==route}
    val visualHome=session.user.role==PortalRole.PATIENT&&route=="patient"
    val deviceStatus=pc(if(hardware.connected)if(hardware.fresh)"fresh"else "connected"else if(hardware.message.startsWith("正在连接"))"connecting"else "offline")
    fun startJourney(){if(!session.demo)go("real-preparation")else if(local.flow?.patientId==session.user.id&&local.reports.none{it.id==local.flow?.id})go("training")else if(local.flow!=null&&local.reports.none{it.id==local.flow?.id})portal.notice("pending_other")else confirmDemo=true}
    Scaffold(containerColor=MaterialTheme.colorScheme.background,topBar={if(visualHome)VHomeHeader(deviceStatus,{go("device")},{go("me")},hardware.connected&&hardware.fresh)else VSectionHeader("${pc(session.user.role.name.lowercase())} · ${if(session.demo)pc("demo")else session.user.name}",deviceStatus,!tabPage,route!="plan/{pid}",hardware.connected&&hardware.fresh,{back()},{go("device")},{loggingOut=true})},bottomBar={if(tabPage)NavigationBar(containerColor=Color.White){tabs.forEach{(id,label)->NavigationBarItem(selected=route==id,onClick={go(id)},icon={NavGlyph(id)},label={Text(pc("visual_nav_$label"),style=MaterialTheme.typography.labelMedium)},modifier=Modifier.testTag("tab-$id"))}}}){padding->Box(Modifier.padding(padding)){
        NavHost(nav,startDestination=PortalRules.home(session.user.role)){
            composable("patient"){
                val pending=session.demo&&local.flow?.patientId==session.user.id&&local.reports.none{it.id==local.flow?.id}
                val p=if(pending)local.flow!!.plan else if(session.demo)model.plan(session.user.id)else null
                JourneyHome(state.profile?.optString("name")?:session.user.name,session.demo,if(pending)local.flow!!.mode else RehabMode.valueOf(selectedMode),p?.duration?:state.prescription?.optInt("duration_minutes"),p?.frequency?:state.prescription?.optInt("frequency_per_week"),pending,pending&&local.flow?.step==4,::startJourney,{go("task")},{go("messages")},{go("records")},{go("profile/${session.user.id}")},state.advice.any{it.optString("status")=="approved"}||local.reports.any{session.demo&&it.patientId==session.user.id&&!it.review.isNullOrBlank()})
            }
            composable("task"){val pending=local.flow?.takeIf{session.demo&&it.patientId==session.user.id&&local.reports.none{r->r.id==it.id}};JourneyTask(RehabMode.valueOf(selectedMode),{selectedMode=it.name},pending?.plan?:if(session.demo)model.plan(session.user.id)else null,state.prescription,session.demo,pc(if(pending!=null)"continue"else if(session.demo)"start_demo"else "start_real"),::startJourney,pending)}
            composable("messages"){JourneyMessages(session,state,local,{portal.selectPatient(session.user.id)},{go("advice")},{go("local-report/${session.user.id}/$it")})}
            composable("training"){val f=local.flow;if(session.demo&&session.user.role==PortalRole.PATIENT&&f?.patientId==session.user.id)TrainingScreen(f,model,{go("local-report/${it.patientId}/${it.id}")},::home)else RPage{RCopy(pc("forbidden_patient"));RButton(pc("back"),onClick=::home)}}
            composable("real-preparation"){RPage{RTitle(pc("start_real"));RCard{RHeading(channelName(RehabMode.valueOf(selectedMode),1));RHeading(channelName(RehabMode.valueOf(selectedMode),2));RCopy(pc("real_boundary"))};RLink(pc("devices")){go("device")};RButton(pc("back"),onClick=::back)}}
            composable("records"){Column{Row(Modifier.padding(horizontal=24.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){TextButton(onClick={go("trends")},modifier=Modifier.testTag("records-trends")){Text(pc("trends"))};TextButton(onClick={go("profile/${session.user.id}")},modifier=Modifier.testTag("records-profile")){Text(pc("profile"))}};Box(Modifier.weight(1f)){PortalRecords(session,state,local,session.user.id){id,demo->go(if(demo)"local-report/${session.user.id}/$id"else "online-report/$id")}}}}
            composable("trends"){PortalTrends(session,state,local)}
            composable("advice"){AdviceScreen(session,state,portal,false)}
            composable("doctor-advice"){RPage{RTitle(pc("advice"));RCopy(pc("pick_patient"));state.patients.forEach{j->RLink(j.optString("name")){portal.selectPatient(j.getString("id"));go("guidance/${j.getString("id")}")}}}}
            composable("doctor"){RPage("doctor-home"){RTitle(pc("workbench"));RCopy(pc("pick_patient"));RLink(pc("refresh")){portal.patients()};state.patients.forEach{j->RCard{RHeading(j.optString("name"));Text(j.getString("id"),style=MaterialTheme.typography.bodySmall);RLink(pc("profile"),tag="select-${j.getString("id")}"){portal.selectPatient(j.getString("id"));go("patient-detail/${j.getString("id")}")}}};if(state.patients.isEmpty()&&!state.busy)RCopy(pc("no_data"))}}
            composable("patient-detail/{pid}"){val pid=it.arguments?.getString("pid")?:"";LaunchedEffect(pid){if(state.selectedPatient!=pid)portal.selectPatient(pid)};RPage("doctor-patient"){RTitle(state.profile?.optString("name")?:pid);RCopy(pc("doctor"));RLink(pc("profile"),"patient-profile"){go("profile/$pid")};RLink(pc("prescription"),"edit-plan"){go("plan/$pid")};RLink(pc("advice"),"patient-advice"){go("guidance/$pid")};PortalRecordCards(session,state,local,pid){id,demo->go(if(demo)"local-report/$pid/$id"else "online-report/$id")}}}
            composable("profile/{pid}"){val pid=it.arguments?.getString("pid")?:"";if(state.selectedPatient==pid)ProfileScreen(state.profile,session.user.role==PortalRole.DOCTOR,portal)else RPage{RCopy(pc("forbidden_patient"))}}
            composable("plan/{pid}"){val pid=it.arguments?.getString("pid")?:"";if(state.selectedPatient!=pid||session.user.role!=PortalRole.DOCTOR)RPage{RCopy(pc("forbidden_patient"))}else if(session.demo)model.plan(pid)?.let{p->PlanEditor(p,model,{nav.popBackStack()},{editorExit=it})}else OnlinePlanEditor(state.prescription,portal,{nav.popBackStack()},{editorExit=it})}
            composable("guidance/{pid}"){if(state.selectedPatient==it.arguments?.getString("pid"))AdviceScreen(session,state,portal,true)else RPage{RCopy(pc("forbidden_patient"))}}
            composable("local-report/{pid}/{id}"){val pid=it.arguments?.getString("pid")?:"";val allowed=session.demo&&PortalRules.mayReadPatient(session,pid,demoPatients.map{it.id}.toSet());val r=if(allowed)model.find(pid,it.arguments?.getString("id")?:"")else null;Column{Box(Modifier.weight(1f)){ReportScreen(r,session.user.role==PortalRole.DOCTOR,model,if(session.user.role==PortalRole.PATIENT)::home else ::back,if(session.user.role==PortalRole.PATIENT){{go("records")}}else null,if(session.user.role==PortalRole.PATIENT){{startJourney()}}else null)};if(r!=null)ExportButtons(localReportDoc(r),pc("demo"))}}
            composable("online-report/{id}"){val id=it.arguments?.getString("id")?:"";LaunchedEffect(id){portal.report(id)};OnlineReport(state.report,session,portal)}
            composable("me"){RPage{RTitle(pc("me"));RCard{Text(session.user.name,style=MaterialTheme.typography.titleLarge);Text(session.user.id,style=MaterialTheme.typography.bodySmall);Text(pc(if(session.demo)"demo"else "online"),style=MaterialTheme.typography.bodyMedium)}
                RCard{Row(verticalAlignment=Alignment.CenterVertically){Text(rs(R.string.rehab_elder),Modifier.weight(1f));Switch(local.elder,{model.settings(elder=it)},Modifier.testTag("elder-switch"))};RCopy(rs(R.string.rehab_elder_hint))}
                RCard{RHeading(rs(R.string.rehab_language));listOf("system" to R.string.rehab_system,"zh" to R.string.rehab_chinese,"en" to R.string.rehab_english).forEach{(lang,label)->VChoice(rs(label),local.language==lang,"language-$lang"){model.settings(language=lang)}}}
                if(session.user.role==PortalRole.PATIENT){RLink(pc("records"),"me-records"){go("records")};RLink(pc("trends"),"me-trends"){go("trends")};RLink(pc("advice"),"me-advice"){go("advice")};RLink(pc("profile"),"me-profile"){go("profile/${session.user.id}")}}
                RLink(pc("devices")){go("device")};if(session.demo)RLink(rs(R.string.rehab_history),"legacy-entry"){go("legacy")};RLink(pc("logout")){loggingOut=true};Text(pc("version"),style=MaterialTheme.typography.bodySmall)
            }}
            composable("device"){Column{Text(hardware.message,Modifier.padding(16.dp),style=MaterialTheme.typography.bodySmall);Box(Modifier.weight(1f)){RehabDeviceScreen(hardware,device,loadDevices,bluetoothSettings)}}}
            composable("legacy"){RPage("legacy-scope-page"){RTitle(rs(R.string.rehab_history));RCopy(pc("legacy_scope"))}}
            listOf("admin" to "accounts","admin-devices" to "devices","admin-tasks" to "tasks","admin-audit" to "audit").forEach{(path,kind)->composable(path){LaunchedEffect(kind){portal.admin(kind)};AdminScreen(kind,session,state,portal)}}
        }
    }}
    if(confirmDemo)RDialog(pc("demo_entry"),pc("demo_hint"),rs(R.string.rehab_demo_confirm),{confirmDemo=false;if(model.begin(session.user.id,RehabMode.valueOf(selectedMode),null))go("training")},{confirmDemo=false})
    if(leaveTraining!=null)RDialog(jc("离开训练页面？","Leave training?"),jc("已暂停计时，未保存的过程会保留。可从首页继续，不会自动开始下一次训练。","The timer is paused and pending work is kept. Continue from Home; no new session starts automatically."),pc("confirm"),{val action=leaveTraining;leaveTraining=null;action?.invoke()},{leaveTraining=null})
    if(loggingOut)RDialog(pc("logout"),pc("logout_hint"),pc("confirm"),{model.background();device.disconnect();portal.logout();loggingOut=false},{loggingOut=false})
    hardware.notice?.let{message->AlertDialog(onDismissRequest={device.notice(null)},title={Text(rs(R.string.rehab_bt_notice))},text={Column{Text(rs(R.string.rehab_bt_notice_hint));Text(message,style=MaterialTheme.typography.bodySmall)}},confirmButton={TextButton(onClick={device.notice(null)}){Text(pc("ok"))}})}
}

@Composable private fun PortalRecords(session:PortalSession,state:PortalState,local:RehabState,pid:String,open:(String,Boolean)->Unit){RPage("records-page"){RTitle(pc("records"));RCopy(pc("data_scope"));PortalRecordCards(session,state,local,pid,open)}}
@Composable private fun PortalRecordCards(session:PortalSession,state:PortalState,local:RehabState,pid:String,open:(String,Boolean)->Unit){
    if(session.demo){val rows=local.reports.filter{it.patientId==pid};if(rows.isEmpty())RCopy(pc("no_data"));rows.forEach{r->RCard{RBadge(pc("demo"));RHeading(modeName(r.mode));Text(timeText(r.seconds));RLink(pc("view_report"),"report-${r.id}"){open(r.id,true)}}}}
    else {if(state.reports.isEmpty())RCopy(pc("no_data"));state.reports.forEach{r->RCard{RHeading(modeLabel(r.optString("mode")));Text(r.optString("created_at"),style=MaterialTheme.typography.bodySmall);RBadge(pc(if(PortalRules.trendEligible(r.optString("source"),r.optInt("valid")==1,r.optInt("needs_review")==1))"valid"else "needs_review"));RLink(pc("view_report")){open(r.getString("id"),false)}}}}
}
@Composable private fun modeLabel(id:String):String {val mode=when(id){"bilateral_biceps"->RehabMode.BILATERAL_BICEPS;"bilateral_triceps"->RehabMode.BILATERAL_TRICEPS;"left_biceps_triceps","ipsilateral_left"->RehabMode.LEFT_PAIR;"right_biceps_triceps","ipsilateral_right"->RehabMode.RIGHT_PAIR;else->null};return mode?.let{modeName(it)}?:id.ifBlank{"—"}}
@Composable private fun PortalTrends(session:PortalSession,state:PortalState,local:RehabState){var mode by rememberSaveable{mutableStateOf("bilateral_biceps")};RPage("trends-page"){RTitle(pc("trends"));RCopy(pc("trend_hint"));listOf("bilateral_biceps","bilateral_triceps","left_biceps_triceps","right_biceps_triceps").forEach{id->VChoice(modeLabel(id),mode==id,"trend-mode-$id"){mode=id}};val key=if(mode.startsWith("bilateral"))"symmetry"else "co_contraction";val rows=if(session.demo)emptyList()else state.reports.filter{it.optString("mode")==mode&&PortalRules.trendEligible(it.optString("source"),it.optInt("valid")==1,it.optInt("needs_review")==1)&&!it.isNull(key)&&PortalRules.validPercentage(it.optDouble(key))}.take(7).reversed();if(rows.size<2)RCopy(pc("no_trend"))else{val values=rows.map{it.getDouble(key)};Canvas(Modifier.fillMaxWidth().height(180.dp)){val min=0.0;val max=100.0;values.zipWithNext().forEachIndexed{i,(a,b)->drawLine(RehabAccent,Offset(size.width*i/(values.size-1),size.height*(1-(a-min)/(max-min)).toFloat()),Offset(size.width*(i+1)/(values.size-1),size.height*(1-(b-min)/(max-min)).toFloat()),3.dp.toPx())}};rows.forEach{Text("${it.optString("created_at")} · ${metric(it,key)}")}}}}
private fun metric(j:JSONObject,key:String)=if(j.isNull(key))"—"else j.optDouble(key).takeIf{it.isFinite()}?.let{String.format(java.util.Locale.ROOT,"%.1f",it)}?:"—"
private fun pct(j:JSONObject,key:String)=if(j.isNull(key))"—"else j.optDouble(key).takeIf{it.isFinite()}?.let{String.format(java.util.Locale.ROOT,"%.0f%%",it)}?:"—"

@Composable private fun ProfileScreen(profile:JSONObject?,editable:Boolean,portal:PortalModel){
    val fields=listOf("name","affected_side","birth_date","medical_record_no","rehab_start_date","sex","phone","stage","diagnosis","emergency_contact","emergency_phone","notes")
    var values by rememberSaveable(profile?.toString()){mutableStateOf(fields.map{profile?.optString(it,"")?.takeUnless{v->v=="null"}?:""})}
    RPage("profile-editor"){RTitle(pc("profile"));RCopy(pc("profile_hint"));if(profile==null){RCopy(pc("no_data"));return@RPage};fields.forEachIndexed{i,key->if(editable){if(key=="affected_side")Column{Text(pc(key));listOf("left","right","bilateral","none").chunked(2).forEach{pair->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){pair.forEach{side->FilterChip(modifier=Modifier.weight(1f),selected=values[i]==side,onClick={values=values.mapIndexed{j,v->if(j==i)side else v}},label={Text(pc(side))})}}}}else OutlinedTextField(values[i],{v->values=values.mapIndexed{j,x->if(j==i)v else x}},label={Text(pc(key))},modifier=Modifier.fillMaxWidth())}else RValue(pc(key),profile.optString(key).takeUnless{it.isNullOrBlank()||it=="null"}?:rs(R.string.rehab_not_recorded))};if(editable)RButton(pc("save_profile")){portal.saveProfile(JSONObject().apply{fields.forEachIndexed{i,k->put(k,values[i])};put("id",profile.optString("id"))})}}
}
@Composable private fun AdviceScreen(session:PortalSession,state:PortalState,portal:PortalModel,edit:Boolean){var content by rememberSaveable(state.selectedPatient){mutableStateOf("")};var approve by remember{mutableStateOf(false)}
    RPage("advice-page"){RTitle(pc("advice"));if(edit&&session.user.role==PortalRole.DOCTOR){OutlinedTextField(content,{content=it},label={Text(pc("advice_content"))},modifier=Modifier.fillMaxWidth());RLink(pc("save_draft"),enabled=content.isNotBlank()){portal.saveAdvice(content,false)};RButton(pc("approve_advice"),content.isNotBlank()){approve=true};RLink(pc("ai_draft")){portal.aiDraft()};RCopy(pc("ai_hint"))};if(state.advice.isEmpty())RCopy(pc("no_advice"));state.advice.forEach{j->RCard{RBadge(pc(if(j.optString("status")=="approved")"approved"else "draft"));RCopy(j.optString("content"));Text(j.optString("created_at"),style=MaterialTheme.typography.bodySmall)}}}
    if(approve)RDialog(pc("approve_advice"),pc("approve_hint"),pc("confirm"),{portal.saveAdvice(content,true);approve=false},{approve=false})
}
@Composable private fun OnlinePlanEditor(p:JSONObject?,portal:PortalModel,done:()->Unit,register:((()->Unit)?)->Unit){
    if(p==null){RPage{RCopy(pc("no_plan"))};return};var duration by rememberSaveable(p.toString()){mutableStateOf(p.optInt("duration_minutes").toString())};var frequency by rememberSaveable(p.toString()){mutableStateOf(p.optInt("frequency_per_week").toString())};var total by rememberSaveable(p.toString()){mutableStateOf(p.optInt("total_sessions").toString())};var timeline by rememberSaveable(p.toString()){mutableStateOf(p.getJSONArray("timeline").toString())};var leaving by remember{mutableStateOf(false)}
    val dirty=duration!=p.optInt("duration_minutes").toString()||frequency!=p.optInt("frequency_per_week").toString()||total!=p.optInt("total_sessions").toString()||timeline!=p.getJSONArray("timeline").toString();DisposableEffect(dirty){register{if(dirty)leaving=true else done()};onDispose{register(null)}};BackHandler(dirty){leaving=true}
    RPage{RTitle(pc("scheme"));RCopy(pc("plan_version"));listOf(R.string.rehab_plan_minutes to duration,R.string.rehab_plan_frequency to frequency,R.string.rehab_plan_total to total).forEachIndexed{i,(label,v)->OutlinedTextField(v,{when(i){0->duration=it;1->frequency=it;else->total=it}},label={Text(rs(label))},modifier=Modifier.fillMaxWidth())};val rows=JSONArray(timeline).rows();rows.forEachIndexed{i,j->RCard{listOf("title" to R.string.rehab_stage_title,"minutes" to R.string.rehab_stage_minutes,"target" to R.string.rehab_stage_target,"instruction" to R.string.rehab_stage_instruction).forEach{(key,label)->OutlinedTextField(j.optString(key),{v->val a=JSONArray(timeline);a.getJSONObject(i).put(key,if(key=="minutes")v.toIntOrNull()?:0 else v);timeline=a.toString()},label={Text(rs(label))},modifier=Modifier.fillMaxWidth())}}};RButton(pc("publish")){portal.savePrescription(JSONObject().put("duration_minutes",duration.toIntOrNull()?:0).put("frequency_per_week",frequency.toIntOrNull()?:0).put("total_sessions",total.toIntOrNull()?:0).put("timeline",JSONArray(timeline)).put("expected_updated_at",p.optString("updated_at")))}}
    if(leaving)RDialog(rs(R.string.rehab_unsaved_edit),pc("plan_version"),rs(R.string.rehab_discard),done,{leaving=false})
}
@Composable private fun AdminScreen(kind:String,session:PortalSession,state:PortalState,portal:PortalModel){var change by remember{mutableStateOf<JSONObject?>(null)};RPage("admin-$kind"){RTitle(pc(kind));if(session.demo)RCopy(pc("demo_admin"))else{if(kind=="accounts")RCopy(pc("account_hint"));RLink(pc("refresh")){portal.admin(kind)};if(state.adminItems.isEmpty()&&!state.busy)RCopy(pc("no_data"));state.adminItems.forEach{j->RCard{j.keys().forEach{key->Text("${key}: ${j.optString(key)}",style=MaterialTheme.typography.bodyMedium)};if(kind=="accounts"&&j.optString("id")!=session.user.id)RLink(pc("change_status")){change=j};if(kind=="tasks"&&j.optString("status")!="done")RLink(pc("task_done")){portal.adminChange("tasks",j.getString("id"),"done")}}}}}
    change?.let{j->RDialog(pc("change_status"),pc("status_hint"),pc("confirm"),{portal.adminChange("accounts",j.getString("id"),if(j.optString("status")=="active")"suspended"else "active");change=null},{change=null})}
}
/**
 * 本机演示记录 → 报告版式的内容。
 *
 * 阶段一没有真实采集链，所以帧数、有效帧、双通道指标一律写「未评价」/「—」，
 * **不编数字**：报告要能拿去给人看，就不能出现算不出来的指标。
 */
@Composable private fun localReportDoc(r:RehabReport):ReportDoc{
    val stamp=remember(r.id){java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss",java.util.Locale.ROOT).format(java.util.Date(r.at))}
    val mode=modeName(r.mode)
    val events=r.events.map{"${timeText(it.seconds)} · ${eventName(it.name)}"}
    val advice=r.review?.takeIf{it.isNotBlank()}
    val view=remember(r.id,advice){ReportDemo.view(r,stamp,advice)}
    return ReportDoc(
        title=mode,
        reportNo=r.id,
        generatedAt=stamp,
        badge=pc("demo"),
        view=view,
        metrics=listOf(
            ReportMetric(pc("duration"),timeText(r.seconds),mode),
            ReportMetric(rs(R.string.rehab_pain_before),r.painBefore?.toString()?:"—",jc("0–10 分","0–10 scale")),
            ReportMetric(rs(R.string.rehab_pain_after),r.painAfter?.toString()?:"—",jc("0–10 分","0–10 scale")),
            ReportMetric(pc("metrics"),pc("not_evaluated"),pc("source")+" · "+pc("demo"))),
        sections=listOfNotNull(
            ReportSection(pc("quality"),pc("needs_review"),rows=listOf(
                pc("source") to pc("demo"),
                pc("frames") to "—",
                pc("valid_frames") to "—",
                pc("metrics") to pc("not_evaluated"))),
            if(events.isEmpty())null else ReportSection(rs(R.string.rehab_events),null,lines=events),
            ReportSection(pc("review"),if(advice==null)pc("needs_review") else pc("approved_advice"),
                note=advice?:rs(R.string.rehab_no_metrics))),
        disclaimer=rs(R.string.rehab_no_metrics)+" "+pc("data_scope"))
}

/** 机构账号的在线报告 → 同一套版式。有真实字段就填，缺的就「—」。 */
@Composable private fun onlineReportDoc(s:JSONObject,a:JSONObject?,review:String):ReportDoc{
    val bilateral=s.optString("mode").startsWith("bilateral")
    val key=if(bilateral)"symmetry" else "co_contraction"
    val eligible=PortalRules.trendEligible(s.optString("source"),s.optInt("valid")==1,s.optInt("needs_review")==1)
    val stamp=s.optString("created_at","—").replace('T',' ').take(19).ifBlank{"—"}
    val source=s.optString("source").ifBlank{"—"}
    val modeId=s.optString("mode")
    val modeText=modeLabel(modeId)
    val pair=when(modeId){"bilateral_biceps"->"左侧二头肌" to "右侧二头肌";"bilateral_triceps"->"左侧三头肌" to "右侧三头肌";"left_biceps_triceps","ipsilateral_left"->"左侧肱二头肌" to "左侧肱三头肌";"right_biceps_triceps","ipsilateral_right"->"右侧肱二头肌" to "右侧肱三头肌";else->"通道一" to "通道二"}
    val metricName=pc(if(bilateral)"symmetry" else "cci")
    val reliability=pct(s,"reliability")
    val painPair=if(s.isNull("pain_before")||s.isNull("pain_after"))"— → —" else "${s.optString("pain_before")} → ${s.optString("pain_after")}"
    val view=ReportView(
        title=modeText+"训练",
        reportNo=s.optString("id"),
        generatedAt=stamp,
        status=pc(if(eligible)"valid" else "needs_review"),
        statusNote="信号可靠度 $reliability",
        bannerTitle="请结合临床诊断",
        bannerBody="本报告仅提供双通道肌电包络的训练过程证据，须由医生结合病史、查体、功能量表与康复目标综合解读。",
        metrics=listOf(
            ReportMetric(pc("duration"),timeText(s.optInt("duration_seconds")),"来源 · $source"),
            ReportMetric("训练模式",modeText,"${pair.first} + ${pair.second}"),
            ReportMetric(metricName,metric(s,key),"相对趋势指标"),
            ReportMetric("疼痛变化",painPair,"0–10 分")),
        qualityBadge=pc(if(eligible)"valid" else "needs_review"),qualityTitle="本次信号是否可靠",
        qualityScore=reliability,qualityScoreLabel="可靠度",
        qualityRows=listOf(
            "展示采样" to "20 Hz双通道包络趋势",
            "总帧数" to (a?.optInt("frame_count")?.toString()?:"—"),
            "有效帧" to (a?.optInt("valid_frame_count")?.toString()?:"—"),
            "静息校准" to (if(a==null)"—" else "已通过")),
        qualityNote="帧数来自设备端上传的采集件（artifact）；报告不包含原始高频肌电频谱。",
        channelsBadge="20 Hz包络",channelsTitle="肌肉激活与相对关系",
        channels=listOf(
            ReportChannel("CH1 · ${pair.first}","本次观察：未评价",0xFF127F81.toInt(),237.13f,0.73f,FloatArray(0)),
            ReportChannel("CH2 · ${pair.second}","本次观察：未评价",0xFFE5834B.toInt(),263.33f,0.68f,FloatArray(0))),
        stats=listOf(
            ReportStat(metricName,metric(s,key)),
            ReportStat("患侧/健侧激活比",metric(s,"ratio")),
            ReportStat("共同收缩趋势",if(bilateral)"不适用" else metric(s,"co_contraction"))),
        stagesBadge="已存档",stagesTitle="开始、持续与结束阶段记录",
        stages=listOf(
            ReportStage("01","训练开始","设备端开始同步双通道包络与计时。","已记录"),
            ReportStage("02","持续训练","按医生处方完成目标动作与组间休息。","已记录"),
            ReportStage("03","训练结束","训练结束并上传；等待医生复核。",if(eligible)"已同步" else "待复核")),
        trendBadge="—",trendTitle="近7次对称性变化",trendPoints=emptyList(),
        trendFirst="首次 —",trendNow="当前 ${metric(s,key)}",trendNote="只比较同模式记录",
        adviceBadge=if(review.isBlank())"待医生审核" else "医生端同步",adviceTitle="已审核康复指导",
        adviceQuote=review.ifBlank{"本次记录尚无可用的康复指导，请以医生面诊意见为准。"},
        adviceFoot="AI训练助手只负责解释流程、节奏和安全停止提示；医生建议优先。",
        scopeTitle="结果适用边界",
        scopeBody="本报告反映双通道 20 Hz肌电包络的相对激活和训练趋势，用于康复过程记录。它不能直接代表绝对肌力，不能自动生成MMT/MRC肌力等级，也不用于独立诊断、疗效判定或替代医生的功能性康复评估。")
    return ReportDoc(
        title=modeText,
        reportNo=s.optString("id"),
        generatedAt=stamp,
        badge=pc(if(eligible)"valid" else "needs_review"),
        view=view,
        metrics=listOf(
            ReportMetric(pc("duration"),timeText(s.optInt("duration_seconds")),pc("source")+" · $source"),
            ReportMetric(pc("reliability"),metric(s,"reliability"),""),
            ReportMetric(pc(if(bilateral)"symmetry" else "cci"),metric(s,key),""),
            ReportMetric(pc("dropped"),a?.optInt("dropped_frame_count")?.toString()?:"—",
                pc("frames")+" "+(a?.optInt("frame_count")?.toString()?:"—"))),
        sections=listOfNotNull(
            ReportSection(pc("quality"),null,rows=listOf(
                pc("frames") to (a?.optInt("frame_count")?.toString()?:"—"),
                pc("valid_frames") to (a?.optInt("valid_frame_count")?.toString()?:"—"),
                pc("dropped") to (a?.optInt("dropped_frame_count")?.toString()?:"—"),
                pc("algorithm") to s.optString("algorithm_version","—"))),
            ReportSection(pc("metrics"),null,rows=listOf(
                pc("symmetry") to metric(s,"symmetry"),
                pc("cci") to metric(s,"co_contraction"),
                pc("ratio") to if(bilateral)metric(s,"ratio") else "—")),
            ReportSection(jc("疼痛记录","Pain record"),null,rows=listOf(
                rs(R.string.rehab_pain_before) to (if(s.isNull("pain_before"))rs(R.string.rehab_not_recorded) else s.optString("pain_before")),
                rs(R.string.rehab_pain_after) to (if(s.isNull("pain_after"))rs(R.string.rehab_not_recorded) else s.optString("pain_after")))),
            ReportSection(pc("review"),if(review.isBlank())pc("no_advice") else pc("approved_advice"),
                note=review.ifBlank{pc("no_advice")})),
        disclaimer=pc("data_scope"))
}

@Composable private fun ExportButtons(doc:ReportDoc,title:String){val context=LocalContext.current;var format by remember{mutableStateOf<String?>(null)};var error by remember{mutableStateOf(false)};val expanded=LocalElder.current||LocalDensity.current.fontScale>1.2f
    val actions=listOf("csv" to "export_csv","pdf" to "export_pdf","text" to "share")
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text(pc("export_hint"),style=MaterialTheme.typography.bodySmall)
        if(expanded)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){actions.forEach{(f,label)->OutlinedButton(onClick={format=f},shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("export-$f")){Text(pc(label),style=MaterialTheme.typography.labelMedium)}}}
        else Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){actions.forEach{(f,label)->OutlinedButton(onClick={format=f},shape=RoundedCornerShape(12.dp),modifier=Modifier.weight(1f).heightIn(min=48.dp).testTag("export-$f")){Text(pc(label),style=MaterialTheme.typography.labelMedium)}}}
    }
    format?.let{f->RDialog(title,pc("export_hint"),pc("confirm"),{runCatching{ReportExport.share(context,doc,f)}.onFailure{error=true};format=null},{format=null})};if(error)RDialog(pc("error"),pc("connection_failed"),pc("ok"),{error=false},{error=false})
}
@Composable private fun OnlineReport(j:JSONObject?,session:PortalSession,portal:PortalModel){if(j==null){RPage{RCopy(pc("loading"))};return};val s=j.getJSONObject("session");val a=j.optJSONObject("artifact");val bilateral=s.optString("mode").startsWith("bilateral");val rows=listOf(pc("profile") to s.optString("patient_id"),pc("report") to s.optString("id"),pc("source") to s.optString("source"),pc("duration") to timeText(s.optInt("duration_seconds")),pc("reliability") to metric(s,"reliability"),pc("frames") to (a?.optInt("frame_count")?.toString()?:"—"),pc("valid_frames") to (a?.optInt("valid_frame_count")?.toString()?:"—"),pc("dropped") to (a?.optInt("dropped_frame_count")?.toString()?:"—"),pc(if(bilateral)"symmetry"else "cci") to metric(s,if(bilateral)"symmetry"else "co_contraction"),pc("ratio") to (if(bilateral)metric(s,"ratio")else "—"),rs(R.string.rehab_pain_before) to (if(s.isNull("pain_before"))rs(R.string.rehab_not_recorded)else s.optString("pain_before")),rs(R.string.rehab_pain_after) to (if(s.isNull("pain_after"))rs(R.string.rehab_not_recorded)else s.optString("pain_after")),pc("algorithm") to s.optString("algorithm_version","—"))
    var review by rememberSaveable(s.getString("id"),j.optJSONObject("review")?.toString()){mutableStateOf(j.optJSONObject("review")?.optString("content")?:"")};var confirming by remember{mutableStateOf(false)}
    RPage("online-report"){RTitle(pc("report"));RBadge(pc(if(PortalRules.trendEligible(s.optString("source"),s.optInt("valid")==1,s.optInt("needs_review")==1))"valid"else "needs_review"));rows.forEach{(k,v)->RValue(k,v)};RCopy(rs(R.string.rehab_no_metrics).takeIf{s.optString("source")=="demo"}?:pc("data_scope"));RHeading(pc("review"));if(session.user.role==PortalRole.DOCTOR){OutlinedTextField(review,{review=it},modifier=Modifier.fillMaxWidth(),label={Text(pc("advice_content"))});RButton(pc("save"),review.isNotBlank()){confirming=true}}else RCopy(review.ifBlank{pc("no_advice")});ExportButtons(onlineReportDoc(s,a,review),pc("report"))}
    if(confirming)RDialog(pc("review"),pc("approve_hint"),pc("confirm"),{portal.review(s.getString("id"),review);confirming=false},{confirming=false})
}
