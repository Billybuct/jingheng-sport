package com.myobalance.duo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp

@Composable fun SportCommunity(s:SportState,model:SportModel,reportId:String?,initialPost:String?,go:(String)->Unit,imported:()->Unit){
    val start=remember(reportId){if(reportId!=null)CircleDraft(title="我的训练记录",reportId=reportId)else s.circleDraft?:CircleDraft()}
    var title by rememberSaveable(reportId){mutableStateOf(start.title)}
    var body by rememberSaveable(reportId){mutableStateOf(start.body)}
    var topic by rememberSaveable(reportId){mutableStateOf(start.topic)}
    var space by rememberSaveable(reportId){mutableStateOf(start.space)}
    var attach by rememberSaveable(reportId){mutableStateOf(start.attach)}
    var includeReport by rememberSaveable(reportId){mutableStateOf(start.includeReport)}
    var attachedReport by rememberSaveable(reportId){mutableStateOf(start.reportId)}
    var editing by rememberSaveable(reportId){mutableStateOf(start.editingId)}
    var mediaUri by rememberSaveable(reportId){mutableStateOf(start.media?.uri)}
    var mediaType by rememberSaveable(reportId){mutableStateOf(start.media?.type)}
    var compose by rememberSaveable(reportId){mutableStateOf(reportId!=null)}
    var selected by rememberSaveable(initialPost){mutableStateOf(initialPost)}
    var filter by rememberSaveable{mutableStateOf("发现")}
    var spaceFilter by rememberSaveable{mutableStateOf("全部圈子")}
    var query by rememberSaveable{mutableStateOf("")}
    var searchOpen by rememberSaveable{mutableStateOf(false)}
    var spacesOpen by remember{mutableStateOf(false)}
    var reply by rememberSaveable{mutableStateOf("")}
    var flag by remember{mutableStateOf<String?>(null)}
    var pending by remember{mutableStateOf<List<SportDose>?>(null)}
    var leave by remember{mutableStateOf(false)}
    var replaceDraft by remember{mutableStateOf(false)}
    val media=mediaUri?.let{CircleMedia(it,mediaType?:"image")}
    fun draft()=CircleDraft(title,body,topic,space,attach,includeReport,attachedReport,editing,media)
    fun restore(d:CircleDraft){title=d.title;body=d.body;topic=d.topic;space=d.space;attach=d.attach;includeReport=d.includeReport;attachedReport=d.reportId;editing=d.editingId;mediaUri=d.media?.uri;mediaType=d.media?.type}
    fun saveDraft(){if(s.circleDraft!=null&&s.circleDraft!=draft())replaceDraft=true else if(model.circleDraft(draft())){compose=false;model.notice("草稿已保存到本机，可稍后继续编辑。")}}
    val current=s.posts.firstOrNull{it.id==selected&&(it.status=="已发布"||it.owner==s.profile?.id)}
    BackHandler(compose||selected!=null){if(compose)leave=true else selected=null}
    val page:@Composable ColumnScope.()->Unit={
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            Column(Modifier.weight(1f)){Text("一起练，也一起成长",style=MaterialTheme.typography.headlineSmall);Text("Duo圈子 · 本机社区预览",style=MaterialTheme.typography.bodySmall,color=SportMuted)}
            if(!compose)FilledTonalIconButton(onClick={compose=true;selected=null}){SportIcon("plus",description="发布训练分享")}
        }
        if(compose){
            Link("返回圈子"){leave=true}
            Heading(if(editing==null)"记录一次真实训练"else"编辑分享")
            if(s.profile==null){Note("请先建立个人档案，再保存或提交分享。");Link("建立个人档案"){go("profile")}}
            if(reportId!=null&&s.circleDraft!=null)Note("原本机草稿仍保留。保存本次内容前会确认是否替换，不自动覆盖。")
            Field("分享标题（80字以内）",title,{title=it.take(80)})
            OutlinedTextField(value=body,onValueChange={body=it.take(3000)},label={Text("训练体会（3000字以内）")},modifier=Modifier.fillMaxWidth().heightIn(min=144.dp),shape=RoundedCornerShape(14.dp),minLines=5)
            Text("${body.length} / 3000",style=MaterialTheme.typography.bodySmall,color=SportMuted)
            CircleMediaPicker(media,{mediaUri=it?.uri;mediaType=it?.type},model::notice)
            Heading("选择话题");Choices(listOf("训练分享","动作交流","饮食恢复"),topic){topic=it}
            SportSelect("发布到圈子",SportSocialRules.spaces,space){space=it}
            Tick(if(attachedReport!=null)"附带本次报告的训练单模板"else"附带当前训练单模板",attach){attach=it}
            if(attachedReport!=null||current?.record?.isNotBlank()==true)Tick("附带本人训练摘要",includeReport){includeReport=it}
            Copy("提交只进入本机审核。报告默认私密；只有本次勾选的摘要与模板进入分享，不含肌电结论。")
            Link("保存草稿",saver@{if(s.profile==null){model.notice("请先建立个人档案。");return@saver};saveDraft()})
        }else if(current!=null){
            Link("返回圈子列表"){selected=null;reply=""}
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Surface(color=Color(0xFFE3EDDF),shape=RoundedCornerShape(30.dp)){Text((s.profile?.name?:"我").take(1),modifier=Modifier.padding(12.dp))}
                Column{Text(if(current.owner==s.profile?.id)s.profile?.name?:"我"else"本机历史作者",style=MaterialTheme.typography.titleSmall);Text("${current.space} · ${current.topic}",style=MaterialTheme.typography.bodySmall,color=SportMuted)}
            }
            current.media?.let{CircleMediaView(it,true)}
            Text(current.title,style=MaterialTheme.typography.headlineSmall);Copy(current.body)
            SourceBadge(current.status,current.status!="已发布")
            if(current.reason.isNotBlank())Note("审核反馈：${current.reason}")
            if(current.record.isNotBlank())Disclosure("本人主动附带的训练摘要",true){Copy(current.record)}
            if(current.plan.isNotEmpty())Panel{Heading("这份训练单，可以先看看");PlanPreview(current.plan);Action("预览并加入训练单"){pending=current.plan}}
            if(current.owner==s.profile?.id)Link("编辑并重新审核"){
                restore(CircleDraft(current.title,current.body,current.topic,current.space,current.plan.isNotEmpty(),current.record.isNotBlank(),null,current.id,current.media));compose=true
            }
            if(current.status=="已发布"){
                Row(horizontalArrangement=Arrangement.spacedBy(20.dp)){
                    Link(if(current.liked)"已觉得有帮助"else"有帮助"){model.social(current.id,like=true)}
                    Link(if(current.subscribed)"取消订阅讨论"else"订阅本讨论"){model.social(current.id,subscribe=true)}
                }
                Link("举报内容"){flag=""}
            }
            HorizontalDivider(color=SportLine);Heading("讨论")
            if(current.comments.isEmpty())Copy("还没有回复，先分享你的训练体会。")
            current.comments.forEach{c->Panel{Copy(c.body);Text(c.status+if(c.reason.isBlank())""else" · ${c.reason}",style=MaterialTheme.typography.bodySmall,color=SportMuted)}}
            if(current.status=="已发布"){
                OutlinedTextField(value=reply,onValueChange={reply=it.take(1000)},label={Text("回复内容（1000字以内）")},modifier=Modifier.fillMaxWidth(),minLines=2,shape=RoundedCornerShape(12.dp))
                Action("提交回复审核",reply.isNotBlank()){if(model.comment(current.id,reply))reply=""}
            }
        }else{
            if(selected!=null){Note("该分享不存在或不可访问，不展示其他身份的未公开内容。");Link("返回列表"){selected=null}}
            Choices(listOf("发现","已订阅","我的圈子","我的分享"),filter){filter=it}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                Box{
                    TextButton(onClick={spacesOpen=true},contentPadding=PaddingValues(0.dp)){
                        Text(spaceFilter);Spacer(Modifier.width(6.dp));SportIcon("chevron",Modifier.size(15.dp).rotate(90f))
                    }
                    DropdownMenu(expanded=spacesOpen,onDismissRequest={spacesOpen=false},modifier=Modifier.heightIn(max=320.dp)){
                        (listOf("全部圈子")+SportSocialRules.spaces).forEach{value->DropdownMenuItem(text={Text(value)},onClick={spaceFilter=value;spacesOpen=false})}
                    }
                }
                if(spaceFilter!="全部圈子")TextButton(onClick={model.joinSpace(spaceFilter)}){Text(if(spaceFilter in s.joinedSpaces)"已加入 · 退出"else"加入圈子",style=MaterialTheme.typography.labelSmall)}
                IconButton(onClick={searchOpen=!searchOpen}){SportIcon("search",Modifier.size(20.dp),description="搜索圈子内容")}
            }
            if(searchOpen)Field("搜索分享内容",query,{query=it})
            if(s.circleDraft!=null)Panel{Text("还有一份未发布草稿",style=MaterialTheme.typography.titleSmall);Link("继续编辑草稿"){restore(s.circleDraft);compose=true}}
            val rows=SportSocialRules.visiblePosts(s,filter,spaceFilter,query)
            if(rows.isEmpty())EmptyFeed(if(filter=="我的分享")"记录你的第一份训练体会"else"这里还没有匹配的分享","没有填充虚构用户或互动。可先发布自己的笔记，或去发现页学习动作。","去发现教学"){go("discover")}
            EditorialGrid(rows){p->
                Surface(color=Color.White,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().clickable{selected=p.id}){
                    Column{
                        if(p.media!=null)CircleMediaView(p.media,false)
                        else Surface(color=when(p.topic){"动作交流"->Color(0xFFE6EEDD);"饮食恢复"->Color(0xFFF1E7D6);else->Color(0xFFE2EDE7)}){
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                SportIcon(if(p.topic=="饮食恢复")"nutrition"else"training",Modifier.size(26.dp),SportColors.accent)
                                Text(p.topic,style=MaterialTheme.typography.labelSmall,color=SportMuted);Text(p.body.take(50),style=MaterialTheme.typography.titleSmall)
                            }
                        }
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Text(p.title,style=MaterialTheme.typography.titleMedium)
                            Text("${p.space} · ${p.status}",style=MaterialTheme.typography.labelSmall,color=SportMuted)
                            Text(if(p.owner==s.profile?.id)s.profile?.name?:"我"else"本机历史作者",style=MaterialTheme.typography.bodySmall,color=SportMuted)
                            Text("${p.comments.count{it.status=="已发布"}} 条已审核回复",style=MaterialTheme.typography.labelSmall,color=SportMuted)
                        }
                    }
                }
            }
            Disclosure("本机社区与隐私说明"){Copy("尚未接通互联网账号、用户关注、推荐、云端媒体、跨用户私信或审核后台。当前的圈子加入、讨论订阅、消息和附件只保存在这台手机。其他人的动态需正式服务端支持，不用假账号演示。")}
            if(s.notes.isNotEmpty())Disclosure("保留的V0.2本机手记"){s.notes.forEach{Copy(it);ShareSummary("竞衡本机手记\n$it")}}
        }
    }
    if(compose)SportFocusPage(footer={
        Action("提交本机审核",s.profile!=null&&title.isNotBlank()&&body.isNotBlank()){
            if(model.post(title,body,topic,attach,attachedReport,editing,space,media,true,includeReport)){
                compose=false;selected=null;filter="我的分享";restore(CircleDraft());model.notice("已进入本机审核队列，尚未向互联网发布。")
            }
        }
    },content=page)else Page(content=page)
    ImportPlanDialog(pending,s.draft.isNotEmpty(),{merge->if(model.importPlan(pending!!,merge,label="圈子模板")){pending=null;imported()}},{pending=null})
    if(leave)AlertDialog(onDismissRequest={leave=false},title={Text("暂时离开编辑？")},text={Text("可以先保存到本机。直接离开不会替换原来已保存的草稿。")},confirmButton={TextButton(onClick={leave=false;saveDraft()}){Text("保存后返回")}},dismissButton={TextButton(onClick={leave=false;compose=false}){Text("直接返回")}})
    if(replaceDraft)AlertDialog(onDismissRequest={replaceDraft=false},title={Text("替换原草稿？")},text={Text("仅替换本机未发布草稿，不删除已提交分享和训练报告。")},confirmButton={TextButton(onClick={if(model.circleDraft(draft())){replaceDraft=false;compose=false}}){Text("确认替换草稿")}},dismissButton={TextButton(onClick={replaceDraft=false}){Text("保留原草稿")}})
    if(flag!=null&&current!=null)AlertDialog(onDismissRequest={flag=null},title={Text("举报原因")},text={Field("请说明问题",flag?:"",{flag=it})},confirmButton={TextButton(enabled=!flag.isNullOrBlank(),onClick={model.flag(current.id,flag!!);flag=null;model.notice("举报已进入本机审核队列。")}){Text("提交举报")}},dismissButton={TextButton(onClick={flag=null}){Text("取消")}})
}
@Composable fun SportModeration(s:SportState,model:SportModel){
    var reason by rememberSaveable{mutableStateOf("")}
    Page{STitle("本机社区审核");Note("这里是运营流程演示，不是正式平台审核账号。")
        Field("退回 / 举报处理说明",reason,{reason=it})
        val rows=s.posts.filter{it.status=="审核中"||it.flag.isNotBlank()||it.comments.any{c->c.status=="审核中"}}
        if(rows.isEmpty())Copy("暂无待处理内容。")
        rows.forEach{p->Panel{Heading(p.title);Copy(p.body);p.media?.let{CircleMediaView(it,true)};if(p.flag.isNotBlank())Copy("举报：${p.flag}")
            if(p.status=="审核中"||p.flag.isNotBlank()){Action("通过此分享"){model.moderate(p.id,true,reason)};Link("退回此分享"){if(!model.moderate(p.id,false,reason))model.notice("退回时请填写原因。")}}
            p.comments.filter{it.status=="审核中"}.forEach{c->Copy("待审回复：${c.body}");Link("通过此回复"){model.moderate(p.id,true,reason,c.id)};Link("退回此回复"){if(!model.moderate(p.id,false,reason,c.id))model.notice("退回时请填写原因。")}}
        }}
    }
}
@Composable fun SportAssistant(s:SportState,model:SportModel,actionId:String?,go:(String)->Unit,cloudState:SportCloudState,cloud:SportCloudModel){
    val action=model.catalog.firstOrNull{it.id==actionId}
    var question by rememberSaveable{mutableStateOf("")};var answer by rememberSaveable{mutableStateOf("")}
    LaunchedEffect(cloudState.user?.id){if(cloudState.user!=null)cloud.loadConversations()}
    Page{Eyebrow("DUO ASSISTANT");STitle("围绕当前训练给提示")
        Panel{Heading("当前上下文");Copy(if(action!=null)"${action.name} · ${action.target}\n${action.cue}"else"训练单 ${s.draft.size}个动作 · 已保存 ${s.reports.size}份本机报告\n普通训练与模拟流程按动作区分。")}
        if(cloudState.user!=null){
            Note("回答来自已配置的本地 DeepSeek 服务。助手不诊断疾病，不虚构肌电、代偿或疲劳结论；疼痛或明显异常时应停止训练并寻求现场专业评估。")
            Disclosure("历史会话（${cloudState.conversations.size}）"){
                Link("开始新会话"){cloud.newConversation()}
                cloudState.conversations.forEach{conversation->Link(conversation.title.take(40)){cloud.openConversation(conversation.id)}}
            }
            if(cloudState.messages.isEmpty())Copy("尚无消息。请描述目标、动作或训练中的具体问题。")
            cloudState.messages.forEach{message->Panel{Eyebrow(if(message.role=="assistant")"DUO AGENT" else "我");Copy(message.content)}}
            Field("你的问题（最多 4000 字）",question,{question=it.take(4000)})
            Action(if(cloudState.busy)"正在生成…" else "发送给 Duo Agent",question.isNotBlank()&&!cloudState.busy){cloud.sendAgent(question);question=""}
            cloudState.pendingAgent?.let{pending->Panel{Heading("有一条消息尚未确认");Copy(pending.message);Action("使用同一消息 ID 重试",!cloudState.busy){cloud.retryAgent()};Link("放弃这次发送"){cloud.discardPendingAgent()}}}
            cloudState.error?.let{Note(it);Link("清除提示"){cloud.clearError()}}
        }else{
            Note("当前是明确的离线模式：只提供固定安全规则，不会伪装成 AI 回答。联网 Agent 需要先在云端状态页登录。")
            Field("你的问题",question,{question=it})
            Action("查看离线安全提示",question.isNotBlank()){answer=when{
                question.contains("疼")||question.contains("痛")->"出现疼痛或明显异常不适时停止训练，寻求现场专业评估；App没有诊断能力，不能凭手工记录判断原因。"
                question.contains("校准")||question.contains("肌电")->"普通训练不需要任何肌电校准。模拟不能判断实际发力或代偿；没有真实采集数据时不生成肌电结论。"
                question.contains("吃")||question.contains("饮食")||question.contains("热量")->"先确认燃料计划资料与参考目标，再记录实际吃下的食物。示例分配不是个体营养处方。"
                action!=null->"本动作要点：${action.cue}\n准备：${model.content.guides[action.id]?.start?:"请查看动作详情"}\n没有采集信号时，不判断目标肌与观察肌的活动比值，也不推断代偿。"
                else->"先按场景、器械和经验选择动作，预览训练单与组次，再以普通训练开始。实际次数、负荷与感受用于复盘；不以一次幅值或手工完成率判断训练效果。"
            }}
            if(answer.isNotBlank())Panel{Heading("离线安全提示");Copy(answer)}
            Link("前往云端登录"){go("status")}
        }
        Action("安排训练"){go("catalog/personal")};Link("复盘训练记录"){go("records")};Link("打开燃料计划"){go("nutrition")}
    }
}
