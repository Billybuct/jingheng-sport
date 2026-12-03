package com.myobalance.duo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class MealEntry(val id:String,val name:String,val kcal:Int,val at:Long)
data class CircleMedia(val uri:String,val type:String)
data class CircleDraft(val title:String="",val body:String="",val topic:String="训练分享",val space:String="训练交流",val attach:Boolean=false,val includeReport:Boolean=true,val reportId:String?=null,val editingId:String?=null,val media:CircleMedia?=null)
data class CircleComment(val id:String,val body:String,val status:String="审核中",val reason:String="")
data class CirclePost(val id:String,val owner:String,val title:String,val body:String,val topic:String,val plan:List<SportDose> = emptyList(),
    val record:String="",val status:String="审核中",val reason:String="",val liked:Boolean=false,val subscribed:Boolean=false,val comments:List<CircleComment> = emptyList(),val flag:String="",val space:String="训练交流",val media:CircleMedia?=null)
data class SportState(val profile:SportProfile?=null,val draft:List<SportDose> = emptyList(),val coachDraft:List<SportDose> = emptyList(),
    val reports:List<SportReport> = emptyList(),val flow:SportFlow?=null,val membership:SportMembership?=null,
    val assignments:List<SportAssignment> = emptyList(),val equipment:Set<String> = emptySet(),val meals:List<MealEntry> = emptyList(),
    val notes:List<String> = emptyList(),val notice:String?=null,val mode:SportMode=SportMode.ORDINARY,val templates:List<SportTemplate> = emptyList(),
    val draftOrigin:SportOrigin=SportOrigin(),val coachNote:String="",val fuel:FuelState=FuelState(),val posts:List<CirclePost> = emptyList(),
    val gymName:String="演示场馆",val audit:List<String> = emptyList(),val voice:Boolean=false,val sharedReports:Set<String> = emptySet(),val savedMoves:Set<String> = emptySet(),val joinedSpaces:Set<String> = emptySet(),val readMessages:Set<String> = emptySet(),val circleDraft:CircleDraft?=null)
class SportModel @JvmOverloads constructor(app:Application,storageName:String="sport_domain_v2"):AndroidViewModel(app){
    val content=SportContent(app)
    val catalog=content.movements
    private val prefs=app.getSharedPreferences(storageName,0)
    private var storageHealthy=true
    private var lastSavedId:String?=null
    private val mutable=MutableStateFlow(load())
    val state=mutable.asStateFlow()
    private var boundDevice:DeviceModel?=null
    private var deviceSamples:AutoCloseable?=null
    private var captureFlowId:String?=null
    private var emgCollector:SportEmgCollector?=null
    /** One direct subscription, owned by this model rather than by a recomposing page. */
    fun bindDevice(device:DeviceModel){
        if(boundDevice===device)return
        deviceSamples?.close()
        interruptEmg()
        boundDevice=device
        deviceSamples=device.observeSamples(::captureEmg,::interruptEmg)
    }
    private fun resetEmg(){emgCollector=null;captureFlowId=null}
    internal fun captureEmg(sample:DeviceSample){
        val s=mutable.value
        val f=s.flow?:return
        if(!storageHealthy||f.paused||f.phase!=SportPhase.ACTIVE||f.currentMode==SportMode.DEMO)return
        if(captureFlowId!=f.id){captureFlowId=f.id;emgCollector=SportEmgCollector(f.emg)}
        val collector=emgCollector?:return
        collector.record(sample,f.current.movement.id,f.set)
        // No commit/cloud sync for each packet. Existing checkpoints and user actions persist it.
        mutable.value=s.copy(flow=f.copy(emg=collector.snapshot()))
    }
    private fun interruptEmg(){
        val collector=emgCollector?:return
        collector.interrupt()
        val f=mutable.value.flow?:return
        val snapshot=collector.snapshot()
        if(captureFlowId==f.id&&snapshot!=f.emg&&storageHealthy)update{it.copy(flow=it.flow?.copy(emg=snapshot))}
    }
    private fun captureBoundary(before:SportFlow,after:SportFlow):SportFlow{
        val changed=before.phase!=after.phase||before.paused!=after.paused||before.index!=after.index||before.set!=after.set
        if(!changed||captureFlowId!=before.id)return after
        val collector=emgCollector?:return after
        collector.interrupt()
        return after.copy(emg=collector.snapshot())
    }
    init{viewModelScope.launch{while(true){delay(1000);val s=mutable.value;val next=s.flow?.let(SportRules::tick);mutable.value=s.copy(flow=next);if(next!=null&&!next.paused&&next.phase in listOf(SportPhase.ACTIVE,SportPhase.REST,SportPhase.WARMUP)&&next.seconds%5==0)checkpoint()}}}
    fun notice(text:String?){mutable.value=mutable.value.copy(notice=text)}
    fun bindCloudOwner(userId:String):Boolean{
        val migrated=SportOwnerMigration.migrate(mutable.value,userId)?:run{notice("本机资料属于另一账号，已阻止串号覆盖。");return false}
        return if(migrated==mutable.value)true else update{migrated}
    }
    fun applyCloudSnapshot(json:JSONObject,userId:String):Boolean{
        val decoded=runCatching{SportCodec.decode(json)}.getOrElse{notice("云端状态无法通过本机校验，未覆盖本地数据。");return false}
        val migrated=SportOwnerMigration.migrate(decoded,userId)?:run{notice("云端状态归属不匹配，未覆盖本地数据。");return false}
        if(!prefs.edit().putString("cloud_backup:$userId",SportCodec.encode(mutable.value).toString()).commit()){
            notice("无法建立本地备份，已取消云端覆盖。");return false
        }
        return update{migrated.copy(flow=it.flow)}
    }
    fun applyCloudProfile(json:JSONObject,userId:String):Boolean{
        val profile=runCatching{SportProfile(userId,json.getString("name"),json.getString("level"),json.getString("goal"),json.getString("scene"),json.getInt("minutes"),if(json.isNull("age"))null else json.getInt("age"),if(json.isNull("height"))null else json.getDouble("height"),if(json.isNull("weight"))null else json.getDouble("weight"),if(json.isNull("sex"))null else json.getString("sex"),if(json.isNull("available_equipment"))null else json.getJSONArray("available_equipment").strings())}.getOrElse{notice("云端档案格式无效，未覆盖本地数据。");return false}
        return update{it.copy(profile=profile)}
    }
    private fun update(block:(SportState)->SportState):Boolean{
        if(!storageHealthy){notice("本机档案读取或写入异常，已禁止覆盖，请保留应用数据核查。");return false}
        val next=block(mutable.value)
        return if(persist(next)){mutable.value=next;true}else{storageHealthy=false;mutable.value=mutable.value.copy(flow=mutable.value.flow?.let(SportRules::pause),notice="保存失败，已暂停并停止写入；请不要卸载或清除数据。");false}
    }
    private fun audit(s:SportState,event:String)=s.copy(audit=(listOf("${dateText(System.currentTimeMillis())} · $event")+s.audit).take(200))
    fun profile(name:String,level:String,goal:String,scene:String,minutes:Int=30,age:Int?=mutable.value.profile?.age,height:Double?=mutable.value.profile?.height,weight:Double?=mutable.value.profile?.weight,sex:String?=mutable.value.profile?.sex,equipment:List<String>?=mutable.value.profile?.equipment):Boolean{
        if(name.isBlank()||name.length>30||level !in listOf("入门","新手","规律训练","进阶")||scene !in listOf("居家","健身房")||goal.isBlank()||minutes !in listOf(15,30,45,60))return false
        if(age!=null&&age !in 1..120||height!=null&&(!height.isFinite()||height !in 50.0..250.0)||weight!=null&&(!weight.isFinite()||weight !in 10.0..350.0)){notice("请核对年龄（1–120）、身高（50–250 cm）和体重（10–350 kg）。");return false}
        if(sex!=null&&sex !in listOf("male","female")){notice("请重新选择性别资料。");return false}
        return update{it.copy(profile=SportProfile(it.profile?.id?:"sport-local",name.trim(),level,goal,scene,minutes,age,height,weight,sex,equipment))}
    }
    private fun canonical(plan:List<SportDose>):List<SportDose>?{
        val result=plan.map{d->val m=catalog.firstOrNull{it.id==d.movement.id}?:return null;d.copy(movement=m.copy(scenes=m.scenes.toList()))}
        return result.takeIf{it.isNotEmpty()&&it.all{d->d.valid()}&&it.map{d->d.movement.id}.distinct().size==it.size}
    }
    fun put(d:SportDose,coach:Boolean=false):Boolean{
        val accepted=canonical(listOf(d))?.single()?:run{notice("请填写有效的组数1—10、次数1—100、休息0—600秒。");return false}
        return update{val list=if(coach)it.coachDraft else it.draft;val next=if(list.any{x->x.movement.id==d.movement.id})list.map{x->if(x.movement.id==d.movement.id)accepted else x}else list+accepted
            if(coach)it.copy(coachDraft=next)else it.copy(draft=next,draftOrigin=edited(it.draftOrigin))}
    }
    private fun edited(o:SportOrigin)=if(o.kind=="self")o else o.copy(label=o.label.substringBefore("（已调整）")+"（已调整）")
    fun remove(id:String,coach:Boolean=false)=update{if(coach)it.copy(coachDraft=it.coachDraft.filterNot{x->x.movement.id==id})else it.copy(draft=it.draft.filterNot{x->x.movement.id==id},draftOrigin=edited(it.draftOrigin))}
    fun move(id:String,offset:Int,coach:Boolean=false)=update{val list=(if(coach)it.coachDraft else it.draft).toMutableList();val index=list.indexOfFirst{x->x.movement.id==id};val to=index+offset;if(index>=0&&to in list.indices){val d=list.removeAt(index);list.add(to,d)}
        if(coach)it.copy(coachDraft=list.toList())else it.copy(draft=list.toList(),draftOrigin=edited(it.draftOrigin))}
    fun importPlan(plan:List<SportDose>,merge:Boolean=false,coach:Boolean=false,label:String="导入训练单"):Boolean{
        val accepted=canonical(plan)?:run{notice("模板含不可用动作或剂量无效，当前草稿保持不变。");return false}
        return update{s->val old=if(coach)s.coachDraft else s.draft;val next=if(merge)old+accepted.filter{a->old.none{it.movement.id==a.movement.id}}else accepted
            if(coach)s.copy(coachDraft=next)else s.copy(draft=next,draftOrigin=SportOrigin("template",label=label))}
    }
    fun saveTemplate(name:String,coach:Boolean=false):Boolean{
        val plan=if(coach)mutable.value.coachDraft else mutable.value.draft
        if(name.isBlank()||name.length>40||plan.isEmpty())return false
        return update{it.copy(templates=(listOf(SportTemplate(UUID.randomUUID().toString(),name.trim(),plan.map{d->d.copy()},coach))+it.templates).take(60))}
    }
    fun removeTemplate(id:String)=update{it.copy(templates=it.templates.filterNot{x->x.id==id})}
    fun mode(mode:SportMode)=update{it.copy(mode=if(mode==SportMode.DEMO)mode else SportMode.ORDINARY)}
    fun voice(value:Boolean)=update{it.copy(voice=value)}
    fun begin():Boolean{
        val s=mutable.value;val p=s.profile?:run{notice("请先完成个人建档。");return false}
        if(s.flow!=null){notice("请先继续、保存或明确放弃未完成会话，不能覆盖记录。");return false}
        val plan=canonical(s.draft)?:run{notice("请先添加动作并确认组次。");return false}
        val success=update{it.copy(flow=SportRules.begin(UUID.randomUUID().toString(),plan,s.draftOrigin,p.id,s.mode))}
        if(success){lastSavedId=null;resetEmg()}
        return success
    }
    private fun flow(block:(SportFlow)->SportFlow)=update{it.copy(flow=it.flow?.let{f->captureBoundary(f,block(f))})}
    fun advance()=flow(SportRules::advance)
    fun check(v:Boolean)=flow{SportRules.check(it,v)}
    fun pause()=flow(SportRules::pause)
    fun resume()=flow(SportRules::resume)
    fun background()=flow(SportRules::background)
    fun end()=flow(SportRules::end)
    fun skip(reason:String)=flow{SportRules.skip(it,reason)}
    fun input(reps:String,load:String)=flow{SportRules.input(it,reps,load)}
    fun discard():Boolean{val success=update{it.copy(flow=null)};if(success)resetEmg();return success}
    fun log(reps:String,kg:String):Boolean{
        val r=reps.toIntOrNull();val k=kg.toDoubleOrNull()
        if(r==null||r !in 1..100||k==null||!k.isFinite()||k !in 0.0..1000.0){notice("填写实际次数1—100及负荷0—1000kg；自重额外负荷填0。");return false}
        val before=mutable.value.flow?:return false;val after=SportRules.log(before,r,k);if(after==before)return false
        return update{it.copy(flow=captureBoundary(before,after))}
    }
    fun save(feeling:String):SportReport?{
        if(!storageHealthy)return null
        val s=mutable.value;val f=s.flow?:return s.reports.firstOrNull{it.id==lastSavedId}
        val report=SportRules.report(f,System.currentTimeMillis(),feeling.take(1500))?:run{notice("没有实际组次或跳过记录，不生成空报告。");return null}
        val success=update{audit(it.copy(reports=listOf(report)+it.reports.filterNot{r->r.id==report.id},flow=null,
            draft=if(it.draft==f.plan)emptyList()else it.draft,sharedReports=if(SportServiceRules.canReview(it.membership,f.ownerId))it.sharedReports+report.id else it.sharedReports,assignments=it.assignments.map{a->if(a.id==f.origin.assignmentId&&a.profileId==f.ownerId&&a.version==f.origin.version)a.copy(status=if(report.completed&&!f.origin.label.contains("已调整"))"已完成"else "部分执行",reportId=report.id)else a}),"保存训练报告 · ${report.logs.size}组 · ${report.source}")}
        if(!success)return null
        lastSavedId=report.id;resetEmg();return report
    }
    fun reflection(id:String,text:String)=update{it.copy(reports=it.reports.map{r->if(r.id==id&&r.ownerId==it.profile?.id)r.copy(feeling=text.take(1500))else r})}
    fun report(id:String,coach:Boolean=false):SportReport?{
        val s=mutable.value;val p=s.profile?:return null
        if(coach&&(!SportServiceRules.canReview(s.membership,p.id)||id !in s.sharedReports))return null
        return s.reports.firstOrNull{it.id==id&&it.ownerId==p.id}
    }
    fun shareReport(id:String):Boolean{val s=mutable.value;val p=s.profile?:return false;if(!SportServiceRules.canReview(s.membership,p.id)||report(id)==null)return false;return update{audit(it.copy(sharedReports=it.sharedReports+id),"个人主动分享历史报告")}}
    fun membership(active:Boolean,plans:Boolean,reports:Boolean){val p=mutable.value.profile?:return
        update{s->audit(s.copy(membership=SportMembership(p.id,plans=plans,reports=reports,active=active),sharedReports=if(active&&reports)s.sharedReports else emptySet(),assignments=s.assignments.map{if((!active||!plans)&&it.status=="待领取")it.copy(status="已撤回")else it}),"个人更新协作授权")}}
    fun coachNote(text:String)=update{it.copy(coachNote=text.take(500))}
    fun assign():Boolean{
        val s=mutable.value;val p=s.profile?:run{notice("请先在个人端建档，由本人主动加入和授权。");return false}
        if(!SportServiceRules.canPlan(s.membership,p.id)){notice("成员尚未授权教练计划，不能下发。");return false}
        val plan=canonical(s.coachDraft)
        if(plan==null||plan.any{it.movement.equipment !in s.equipment}){notice("训练单为空、剂量无效或包含场馆不可用器械。");return false}
        val version=(s.assignments.filter{it.profileId==p.id}.maxOfOrNull{it.version}?:0)+1
        val a=SportAssignment(UUID.randomUUID().toString(),p.id,"demo-gym","demo-coach",version,plan,note=s.coachNote)
        return update{audit(it.copy(assignments=it.assignments.map{x->if(x.profileId==p.id&&x.status=="待领取")x.copy(status="已撤回")else x}+a),"教练下发训练单 V$version")}
    }
    fun withdraw(id:String)=update{audit(it.copy(assignments=it.assignments.map{a->if(a.id==id&&a.status=="待领取")a.copy(status="已撤回")else a}),"教练撤回待领取版本")}
    // Receiving is a draft preview, not an automatic start, matching Sport web.
    fun receive(id:String):Boolean{
        val s=mutable.value;val a=s.assignments.firstOrNull{it.id==id}?:return false
        val accepted=SportServiceRules.receive(a,s.membership)
        if(accepted==a||canonical(a.plan)==null){notice("授权、内容或任务状态已变化，不能领取。");return false}
        return update{audit(it.copy(draft=canonical(a.plan)!!,draftOrigin=SportOrigin("coach",a.id,a.version,"教练训练单 V${a.version}",a.note),assignments=it.assignments.map{x->if(x.id==id)accepted else x}),"个人领取训练单 V${a.version}，待确认开始")}
    }
    fun review(id:String,text:String):Boolean{
        val r=report(id,true)?:return false;if(text.isBlank()||text.length>1500)return false
        return update{audit(it.copy(reports=it.reports.map{x->if(x.id==r.id&&x.ownerId==r.ownerId)x.copy(coachReview=text.trim())else x}),"教练保存获授权报告复盘")}
    }
    fun equipment(name:String,available:Boolean)=update{if(name !in catalog.map{m->m.equipment})it else audit(it.copy(equipment=if(available)it.equipment+name else it.equipment-name),"场馆更新器械配置")}
    fun gymName(name:String)=if(name.isNotBlank()&&name.length<=60)update{audit(it.copy(gymName=name.trim()),"场馆更新名称")}else false
    fun meal(name:String,kcal:String):Boolean{val n=kcal.toIntOrNull();if(name.isBlank()||n==null||n !in 1..10000)return false;return update{it.copy(meals=it.meals+MealEntry(UUID.randomUUID().toString(),name.trim(),n,System.currentTimeMillis()))}}
    fun removeMeal(id:String)=update{it.copy(meals=it.meals.filterNot{x->x.id==id})}
    fun note(text:String):Boolean=if(text.isBlank()||text.length>1000)false else update{it.copy(notes=listOf(text.trim())+it.notes)}
    fun fuelSettings(settings:FuelSettings):Boolean{
        if(settings.special)return update{it.copy(fuel=it.fuel.copy(settings=settings.copy(confirmed=false),targets=it.fuel.targets-FuelRules.today()))}
        val confirmed=settings.copy(confirmed=true)
        if(FuelRules.target(confirmed)==0){notice("资料或目标不符合当前成人原型范围；特殊情况不自动生成目标，可继续手动记餐。");return false}
        return update{it.copy(fuel=it.fuel.copy(settings=confirmed,targets=it.fuel.targets+(FuelRules.today() to FuelRules.target(confirmed))))}
    }
    fun fuelOptions(scenario:String,distribution:String)=if(scenario in FuelRules.scenarios&&distribution in FuelRules.distributions)update{it.copy(fuel=it.fuel.copy(scenario=scenario,distribution=distribution))}else false
    fun food(entry:FoodEntry):Boolean{
        if(!entry.valid()){notice("请填写有效日期、餐次及1—2000g可食份量。");return false}
        return update{it.copy(fuel=it.fuel.copy(entries=it.fuel.entries.filterNot{x->x.id==entry.id}+entry))}
    }
    fun removeFood(id:String)=update{it.copy(fuel=it.fuel.copy(entries=it.fuel.entries.filterNot{x->x.id==id}))}
    fun replaceFood(key:String,entry:FoodEntry)=if(entry.valid())update{it.copy(fuel=it.fuel.copy(replacements=it.fuel.replacements+(key to entry)))}else false
    fun customFood(food:Food):Boolean{
        if(!food.valid()||(content.foods+mutable.value.fuel.customFoods).any{it.name==food.name})return false
        return update{it.copy(fuel=it.fuel.copy(customFoods=it.fuel.customFoods+food))}
    }
    fun favoriteMeal(date:String,meal:String)=update{s->val rows=s.fuel.entries.filter{it.date==date&&it.meal==meal};if(rows.isEmpty())s else s.copy(fuel=s.fuel.copy(favorites=(listOf(CommonMeal(UUID.randomUUID().toString(),"$meal · $date",rows))+s.fuel.favorites).take(20)))}
    fun removeFavorite(id:String)=update{it.copy(fuel=it.fuel.copy(favorites=it.fuel.favorites.filterNot{x->x.id==id}))}
    fun reuseMeal(id:String,date:String):Boolean{
        if(!FuelRules.validDate(date))return false
        val meal=mutable.value.fuel.favorites.firstOrNull{it.id==id}?:return false
        return update{it.copy(fuel=it.fuel.copy(entries=it.fuel.entries+meal.entries.map{e->e.copy(id=UUID.randomUUID().toString(),date=date)}))}
    }
    fun post(title:String,body:String,topic:String,attach:Boolean,reportId:String?=null,editingId:String?=null,space:String?=null,media:CircleMedia?=null,removeAttachments:Boolean=false,includeReport:Boolean=true):Boolean{
        val s=mutable.value;val owner=s.profile?.id?:return false
        if(title.isBlank()||title.length>80||body.isBlank()||body.length>3000||topic !in listOf("训练分享","动作交流","饮食恢复"))return false
        val old=s.posts.firstOrNull{it.id==editingId}
        if(editingId!=null&&(old==null||old.owner!=owner))return false
        val report=reportId?.let{report(it)};if(reportId!=null&&report==null)return false
        if(space!=null&&space !in SportSocialRules.spaces||media!=null&&!SportSocialRules.validMedia(media))return false
        val record=if(!includeReport)""else report?.let{"${it.modeLabel} · ${it.logs.size}组 · 不包含肌电结论\n"+it.logs.joinToString("\n"){l->"${l.name} · 第${l.set}组 · ${l.reps}次 · ${if(l.assistance)"辅助"else"外加"}${l.kg}kg"}}?:old?.record?:""
        val plan=if(attach)(report?.plan?:old?.plan?.takeIf{it.isNotEmpty()}?:s.draft).map{it.copy()}else if(removeAttachments)emptyList()else old?.plan?:emptyList()
        if(attach&&plan.isEmpty()){notice("没有可附带的训练单，请先编排或选择训练报告。");return false}
        val post=CirclePost(old?.id?:UUID.randomUUID().toString(),owner,title.trim(),body.trim(),topic,plan,record,comments=old?.comments?:emptyList(),space=space?:old?.space?:"训练交流",media=media?:if(removeAttachments)null else old?.media)
        return update{it.copy(posts=listOf(post)+it.posts.filterNot{x->x.id==post.id},circleDraft=null)}
    }
    fun comment(id:String,body:String):Boolean{
        if(body.isBlank()||body.length>1000||mutable.value.posts.none{it.id==id&&it.status=="已发布"})return false
        return update{it.copy(posts=it.posts.map{p->if(p.id==id)p.copy(comments=p.comments+CircleComment(UUID.randomUUID().toString(),body.trim()))else p})}
    }
    fun social(id:String,like:Boolean=false,subscribe:Boolean=false)=update{it.copy(posts=it.posts.map{p->if(p.id==id&&p.status=="已发布")p.copy(liked=if(like)!p.liked else p.liked,subscribed=if(subscribe)!p.subscribed else p.subscribed)else p})}
    fun flag(id:String,reason:String)=if(reason.isNotBlank())update{it.copy(posts=it.posts.map{p->if(p.id==id&&p.status=="已发布")p.copy(flag=reason.take(500))else p})}else false
    fun moderate(id:String,publish:Boolean,reason:String,commentId:String?=null):Boolean{
        if(!publish&&reason.isBlank())return false
        return update{audit(it.copy(posts=it.posts.map{p->if(p.id!=id)p else if(commentId==null)p.copy(status=if(publish)"已发布"else"已退回",reason=reason.take(500),flag="")else p.copy(comments=p.comments.map{c->if(c.id==commentId)c.copy(status=if(publish)"已发布"else"已退回",reason=reason.take(500))else c})}),"平台本机内容审核")}
    }
    fun bookmark(id:String):Boolean{
        if(catalog.none{it.id==id})return false
        return update{it.copy(savedMoves=if(id in it.savedMoves)it.savedMoves-id else it.savedMoves+id)}
    }
    fun joinSpace(space:String):Boolean{
        if(space !in SportSocialRules.spaces)return false
        return update{it.copy(joinedSpaces=if(space in it.joinedSpaces)it.joinedSpaces-space else it.joinedSpaces+space)}
    }
    fun readMessage(id:String):Boolean{
        if(SportSocialRules.messages(mutable.value).none{it.id==id})return false
        return update{it.copy(readMessages=(it.readMessages+id).intersect(SportSocialRules.messages(it).map{m->m.id}.toSet()))}
    }
    fun readAllMessages()=update{it.copy(readMessages=SportSocialRules.messages(it).map{m->m.id}.toSet())}
    fun circleDraft(draft:CircleDraft?):Boolean{
        if(draft!=null&&(draft.title.length>80||draft.body.length>3000||draft.space !in SportSocialRules.spaces||draft.media?.let{!SportSocialRules.validMedia(it)}==true))return false
        return update{it.copy(circleDraft=draft)}
    }
    private fun persist(s:SportState):Boolean=runCatching{
        val edit=prefs.edit().putString("domain",SportCodec.encode(s).toString())
        if(s.flow==null)edit.remove("pending")else edit.putString("pending",SportCodec.flow(s.flow).toString())
        edit.commit()
    }.getOrDefault(false)
    private fun load():SportState=runCatching{
        val raw=prefs.getString("domain",null)?:return@runCatching SportState(equipment=catalog.map{it.equipment}.toSet())
        val s=SportCodec.decode(JSONObject(raw))
        val pending=prefs.getString("pending",null)?.let{SportCodec.readFlow(JSONObject(it))}
        require(pending==null||pending.ownerId==s.profile?.id)
        s.copy(flow=pending?.let(SportRules::background))
    }.getOrElse{storageHealthy=false;SportState(notice="运动档案读取失败，原数据未删除并已禁止覆盖；请保留应用核查。")}
    private fun checkpoint(){if(storageHealthy&&!persist(mutable.value)){storageHealthy=false;notice("训练检查点保存失败，请保留应用核查。")}}
    override fun onCleared(){deviceSamples?.close();deviceSamples=null;boundDevice=null;super.onCleared()}
}
