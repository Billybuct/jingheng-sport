package com.myobalance.duo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class RehabState(val plans:List<RehabPlan> = demoPatients.map{RehabPlan(it.id)},val reports:List<RehabReport> = emptyList(),
    val flow:RehabFlow?=null,val notice:String?=null,val elder:Boolean=false,val language:String="system")
class RehabModel(app:Application):AndroidViewModel(app){
    private val prefs=app.getSharedPreferences("rehab_domain_v2",0)
    private val uiPrefs=app.getSharedPreferences("rehab_ui_v3",0)
    private var storageHealthy=true
    private val mutable=MutableStateFlow(load().copy(elder=uiPrefs.getBoolean("elder",false),language=uiPrefs.getString("language","system")?:"system"))
    val state=mutable.asStateFlow()
    init{viewModelScope.launch{while(true){delay(1000);mutable.update{it.copy(flow=it.flow?.let(RehabRules::tick))};val f=mutable.value.flow;if(f?.step==3&&f.active&&f.seconds%5==0)checkpoint()}}}
    fun notice(text:String?){mutable.update{it.copy(notice=text)}}
    fun settings(elder:Boolean=mutable.value.elder,language:String=mutable.value.language){
        require(language in setOf("system","zh","en"))
        uiPrefs.edit().putBoolean("elder",elder).putString("language",language).apply()
        mutable.update{it.copy(elder=elder,language=language)}
    }
    fun plan(patientId:String)=mutable.value.plans.firstOrNull{it.patientId==patientId}
    fun publish(plan:RehabPlan):Boolean{
        if(!plan.valid()){notice("阶段分钟合计必须等于总时长；频率、周期次数和阶段内容必须完整。");return false}
        if(!storageHealthy){notice("档案读取异常，已禁止覆盖，请先备份核查。");return false}
        val previous=this.plan(plan.patientId)?:return false
        val next=plan.copy(version=previous.version+1,approved=true)
        val updated=mutable.value.copy(plans=mutable.value.plans.map{p->if(p.patientId==plan.patientId)next else p})
        if(!persist(updated))return false;mutable.value=updated;return true
    }
    fun begin(patientId:String,mode:RehabMode,pain:Int?):Boolean{
        if(!storageHealthy){notice("storage_error");return false}
        val p=plan(patientId)?:return false;val current=mutable.value.flow
        if(current!=null&&(current.step in 0..3||mutable.value.reports.none{it.id==current.id})){notice("pending_report");return false}
        if(!p.valid()||!p.approved||pain!=null&&pain !in 0..10)return false
        mutable.update{it.copy(flow=RehabRules.begin(UUID.randomUUID().toString(),p,mode,pain))};checkpoint();return true
    }
    private fun change(block:(RehabFlow)->RehabFlow){mutable.update{it.copy(flow=it.flow?.let(block))};checkpoint()}
    fun confirm()=change(RehabRules::confirm)
    fun painBefore(value:Int?){require(value==null||value in 0..10);change{if(it.step==0)it.copy(painBefore=value)else it}}
    fun check(value:Boolean)=change{RehabRules.check(it,value)}
    fun rest()=change(RehabRules::rest)
    fun reference()=change(RehabRules::reference)
    fun start()=change(RehabRules::start)
    fun pause()=change(RehabRules::pause)
    fun resume()=change(RehabRules::resume)
    fun skip()=change(RehabRules::skipStage)
    fun end()=change(RehabRules::end)
    fun discard():Boolean {
        if(!storageHealthy){notice("storage_error");return false}
        if(!prefs.edit().remove("pending").commit()){notice("storage_error");return false}
        mutable.update{it.copy(flow=null)};return true
    }
    fun background(){change{f->if(f.step==2)f.copy(step=1,checked=false,calibration=RehabCalibration.NONE,remaining=0)else RehabRules.pause(f)}}
    fun save(pain:Int?):RehabReport?{
        if(!storageHealthy){notice("档案读取异常，已禁止覆盖，请先备份核查。");return null}
        val f=mutable.value.flow?:return null
        mutable.value.reports.firstOrNull{it.id==f.id}?.let{return it}
        val r=RehabRules.report(f,pain,System.currentTimeMillis())?:run{notice("没有实际演示过程，不生成空档案。");return null}
        val updated=mutable.value.copy(reports=listOf(r)+mutable.value.reports)
        if(!persist(updated))return null;mutable.value=updated;return r
    }
    fun find(patientId:String,id:String)=mutable.value.reports.firstOrNull{it.id==id&&it.patientId==patientId}
    fun review(patientId:String,id:String,text:String):Boolean{
        if(!storageHealthy)return false
        val r=find(patientId,id)?:return false
        if(!RehabRules.canReview(patientId,r)||text.isBlank())return false
        val updated=mutable.value.copy(reports=mutable.value.reports.map{x->if(x.id==id&&x.patientId==patientId)x.copy(review=text.trim())else x})
        if(!persist(updated))return false;mutable.value=updated;return true
    }
    private fun persist(value:RehabState=mutable.value):Boolean{if(!storageHealthy)return false
        val edit=prefs.edit();val old=prefs.getString("domain",null)
        if(old!=null&&!prefs.contains("domain_pre_v3"))edit.putString("domain_pre_v3",old)
        val ok=edit.putString("domain",JSONObject().put("schemaVersion",3).put("plans",JSONArray().apply{value.plans.forEach{put(it.json())}}).put("reports",JSONArray().apply{value.reports.forEach{put(it.json())}}).toString()).commit()
        if(!ok){storageHealthy=false;notice("storage_error")};return ok
    }
    private fun load():RehabState=runCatching{
        val raw=prefs.getString("domain",null)?:return@runCatching RehabState()
        val j=JSONObject(raw)
        require(j.optInt("schemaVersion",2) in 2..3)
        RehabState(j.getJSONArray("plans").objects().map(::readPlan),j.getJSONArray("reports").objects().map{r->
            require(r.optString("source","demo")=="demo")
            require(!r.optBoolean("valid",false)&&r.optBoolean("needsReview",true))
            RehabReport(r.getString("id"),r.getString("patient"),RehabMode.valueOf(r.getString("mode")),readPlan(r.getJSONObject("plan")),r.getLong("at"),r.getInt("seconds"),r.optionalInt("before"),r.optionalInt("after"),r.getJSONArray("events").objects().map{RehabEvent(it.getString("name"),it.getInt("seconds"))},r.getJSONArray("skipped").let{a->(0 until a.length()).map{a.getInt(it)}},review=if(r.isNull("review"))null else r.getString("review"),source=r.optString("source","demo"))
        },flow=loadPending())
    }.getOrElse{storageHealthy=false;RehabState(notice="本机康复档案读取失败，原数据未删除并已禁止覆盖；请保留应用并联系开发者核查。")}
    private fun checkpoint(){if(!storageHealthy)return;val f=mutable.value.flow?:return
        // Also keep the domain's initial plans before the first report is saved.
        if(!prefs.contains("domain")&&!persist())return
        prefs.edit().putString("pending",JSONObject().put("id",f.id).put("plan",f.plan.json()).put("mode",f.mode.name).put("before",f.painBefore?:JSONObject.NULL).put("step",f.step).put("checked",f.checked).put("calibration",f.calibration.name).put("remaining",f.remaining).put("seconds",f.seconds).put("stage",f.stageIndex).put("stageSeconds",f.stageSeconds).put("skipped",JSONArray(f.skippedStages)).put("events",JSONArray().apply{f.events.forEach{put(JSONObject().put("name",it.name).put("seconds",it.seconds))}}).toString()).apply()
    }
    private fun loadPending():RehabFlow?{val raw=prefs.getString("pending",null)?:return null;val j=JSONObject(raw);val plan=readPlan(j.getJSONObject("plan"));require(plan.valid());val step=j.getInt("step");val stage=j.getInt("stage");require(step in 0..4&&stage in plan.stages.indices)
        val f=RehabFlow(j.getString("id"),plan.patientId,plan,RehabMode.valueOf(j.getString("mode")),j.optionalInt("before"),step,j.getBoolean("checked"),RehabCalibration.valueOf(j.getString("calibration")),j.getInt("remaining"),false,j.getInt("seconds"),stage,j.getInt("stageSeconds"),j.getJSONArray("skipped").let{a->(0 until a.length()).map{a.getInt(it)}},j.getJSONArray("events").objects().map{RehabEvent(it.getString("name"),it.getInt("seconds"))})
        return if(f.step==2)f.copy(step=1,checked=false,calibration=RehabCalibration.NONE,remaining=0)else f
    }
}
private fun JSONArray.objects()=(0 until length()).map{getJSONObject(it)}
private fun JSONObject.optionalInt(key:String)=if(isNull(key))null else getInt(key)
private fun RehabPlan.json()=JSONObject().put("patient",patientId).put("version",version).put("duration",duration).put("frequency",frequency).put("total",totalSessions).put("note",note).put("stages",JSONArray().apply{stages.forEach{put(JSONObject().put("title",it.title).put("minutes",it.minutes).put("target",it.target).put("instruction",it.instruction))}})
private fun readPlan(j:JSONObject)=RehabPlan(j.getString("patient"),j.getInt("version"),j.getInt("duration"),j.getInt("frequency"),j.getInt("total"),j.getJSONArray("stages").objects().map{RehabStage(it.getString("title"),it.getInt("minutes"),it.getString("target"),it.getString("instruction"))},note=j.getString("note"))
private fun RehabReport.json()=JSONObject().put("id",id).put("patient",patientId).put("mode",mode.name).put("plan",plan.json()).put("at",at).put("seconds",seconds).put("before",painBefore?:JSONObject.NULL).put("after",painAfter?:JSONObject.NULL).put("review",review?:JSONObject.NULL).put("source",source).put("valid",valid).put("needsReview",needsReview).put("symmetry",symmetry?:JSONObject.NULL).put("coContraction",coContraction?:JSONObject.NULL).put("skipped",JSONArray(skippedStages)).put("events",JSONArray().apply{events.forEach{put(JSONObject().put("name",it.name).put("seconds",it.seconds))}})
