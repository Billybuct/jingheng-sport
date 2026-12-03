package com.myobalance.duo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PortalState(val session:PortalSession?=null,val busy:Boolean=false,val error:String?=null,val endpoint:String="",
    val selectedPatient:String?=null,val patients:List<JSONObject> = emptyList(),val profile:JSONObject?=null,
    val prescription:JSONObject?=null,val reports:List<JSONObject> = emptyList(),val advice:List<JSONObject> = emptyList(),val adminItems:List<JSONObject> = emptyList(),val report:JSONObject?=null)
fun JSONArray.rows()=(0 until length()).map{getJSONObject(it)}
private data class PortalPatientData(val profile:JSONObject,val prescription:JSONObject?,val reports:List<JSONObject>,val advice:List<JSONObject>)
class PortalModel(app:Application):AndroidViewModel(app){
    private val vault=PortalVault(app);private val local=app.getSharedPreferences("rehab_directory_v4",0)
    private val mutable=MutableStateFlow(PortalState(endpoint=vault.endpoint()));val state=mutable.asStateFlow()
    private var token:String?=null;private var generation=0;private var reportRequest=0;private var adminRequest=0
    init{val saved=vault.token();if(saved!=null&&vault.endpoint().isNotBlank()){token=saved;val fence=generation;work{client->val j=withContext(Dispatchers.IO){client.request("/v1/me")};if(fence==generation)mutable.update{it.copy(session=PortalSession(user(j.getJSONObject("user")),false))}}}}
    private fun user(j:JSONObject)=PortalUser(j.getString("id"),j.getString("name"),PortalRole.valueOf(j.getString("role").uppercase()))
    private fun api()=PortalApi(mutable.value.endpoint,token)
    fun notice(value:String?){mutable.update{it.copy(error=value)}}
    private fun work(block:suspend(PortalApi)->Unit){val fence=generation;val client=api();mutable.update{it.copy(busy=true,error=null)};viewModelScope.launch{
        try{block(client)}catch(e:Exception){if(fence==generation){if(e is PortalHttpError&&e.status==401){token=null;vault.clear();mutable.value=PortalState(endpoint=mutable.value.endpoint)};mutable.update{it.copy(error=if(e is PortalHttpError)e.code else "connection_failed")}}}finally{if(fence==generation)mutable.update{it.copy(busy=false)}}
    }}
    fun configure(value:String){runCatching{PortalRules.safeEndpoint(value,BuildConfig.DEBUG)}.onSuccess{endpoint->generation++;token=null;vault.endpoint(endpoint);mutable.value=PortalState(endpoint=endpoint)}.onFailure{notice("invalid_endpoint")}}
    fun login(username:String,password:String){if(mutable.value.busy)return;if(mutable.value.endpoint.isBlank()){notice("service_not_configured");return};val fence=generation;work{client->
        val j=withContext(Dispatchers.IO){client.request("/v1/login","POST",JSONObject().put("username",username.trim()).put("password",password))}
        if(fence!=generation)return@work;val next=j.getString("token");val u=user(j.getJSONObject("user"));vault.save(next);token=next;mutable.update{it.copy(session=PortalSession(u,false))}
    }}
    fun demo(role:PortalRole,patientId:String=demoPatients.first().id){generation++;token=null;val id=when(role){PortalRole.PATIENT->patientId;PortalRole.DOCTOR->"LOCAL-DEMO-DOCTOR";PortalRole.ADMIN->"LOCAL-DEMO-ADMIN"};require(role!=PortalRole.PATIENT||demoPatients.any{it.id==patientId});mutable.value=PortalState(session=PortalSession(PortalUser(id,id,role),true),endpoint=vault.endpoint())}
    fun logout(){val session=mutable.value.session;val old=token;val endpoint=mutable.value.endpoint;generation++;token=null;vault.clear();mutable.value=PortalState(endpoint=endpoint);if(session?.demo==false&&old!=null)viewModelScope.launch(Dispatchers.IO){runCatching{PortalApi(endpoint,old).request("/v1/logout","POST")}}}
    fun patients(){if(mutable.value.session?.demo==true){mutable.update{it.copy(patients=demoPatients.map{p->JSONObject().put("id",p.id).put("name",p.name).put("affected_side",if(p.side=="左侧")"left"else "right")})};return};val fence=generation;work{client->val rows=withContext(Dispatchers.IO){client.paged("/v1/patients","patients")};if(fence==generation)mutable.update{it.copy(patients=rows)}}}
    fun selectPatient(id:String){
        val s=mutable.value.session?:return;val assigned=if(s.demo)demoPatients.map{it.id}.toSet()else mutable.value.patients.map{it.getString("id")}.toSet()
        if(!PortalRules.mayReadPatient(s,id,assigned)){notice("forbidden_patient");return}
        generation++;mutable.update{it.copy(selectedPatient=id,profile=null,prescription=null,reports=emptyList(),advice=emptyList(),report=null,busy=false,error=null)}
        if(s.demo){val profile=local.getString("profile:$id",null)?.let{JSONObject(it)}?:JSONObject().put("id",id).put("name",demoPatients.first{it.id==id}.name).put("affected_side",if(demoPatients.first{it.id==id}.side=="左侧")"left"else "right")
            val advice=local.getString("advice:$id",null)?.let{JSONArray(it).rows()}?:emptyList();mutable.update{it.copy(profile=profile,advice=advice.filter{a->s.user.role!=PortalRole.PATIENT||a.optString("status")=="approved"})};return}
        val fence=generation;work{a->val result=withContext(Dispatchers.IO){coroutineScope{
            val profile=async{a.request("/v1/patients/$id/profile").getJSONObject("profile")};val prescription=async{a.request("/v1/patients/$id/prescription").optJSONObject("prescription")}
            val reports=async{a.paged("/v1/patients/$id/sessions","sessions")};val advice=async{a.paged("/v1/patients/$id/advice","advice")}
            PortalPatientData(profile.await(),prescription.await(),reports.await(),advice.await())
        }};if(fence==generation)mutable.update{it.copy(profile=result.profile,prescription=result.prescription,reports=result.reports,advice=result.advice)}}
    }
    fun saveProfile(value:JSONObject){val s=mutable.value.session?:return;val id=mutable.value.selectedPatient?:return;if(s.user.role!=PortalRole.DOCTOR){notice("forbidden_role");return}
        if(s.demo){check(local.edit().putString("profile:$id",value.toString()).commit());mutable.update{it.copy(profile=JSONObject(value.toString()))};return}
        val body=JSONObject(value.toString()).put("expected_version",mutable.value.profile?.optInt("version",0)?:0)
        val fence=generation;work{client->withContext(Dispatchers.IO){client.request("/v1/patients/$id/profile","PUT",body)};if(fence==generation)selectPatient(id)}
    }
    fun savePrescription(value:JSONObject){val id=mutable.value.selectedPatient?:return;if(mutable.value.session?.user?.role!=PortalRole.DOCTOR){notice("forbidden_role");return};val body=JSONObject(value.toString()).put("expected_version",mutable.value.prescription?.optInt("version",0)?:0);val fence=generation;work{client->withContext(Dispatchers.IO){client.request("/v1/patients/$id/prescription","PUT",body)};if(fence==generation)selectPatient(id)}}
    fun saveAdvice(content:String,approved:Boolean){val s=mutable.value.session?:return;val id=mutable.value.selectedPatient?:return;if(s.user.role!=PortalRole.DOCTOR||content.isBlank()){notice("forbidden_role");return};val body=JSONObject().put("content",content.trim()).put("status",if(approved)"approved"else "draft")
        if(s.demo){val rows=local.getString("advice:$id",null)?.let{JSONArray(it)}?:JSONArray();val next=JSONArray().put(body.put("created_at",java.time.Instant.now().toString()).put("doctor_id",s.user.id));rows.rows().forEach{next.put(it)};check(local.edit().putString("advice:$id",next.toString()).commit());mutable.update{it.copy(advice=next.rows())};return}
        val fence=generation;work{client->withContext(Dispatchers.IO){client.request("/v1/patients/$id/advice","POST",body)};if(fence==generation)selectPatient(id)}
    }
    fun aiDraft(){val id=mutable.value.selectedPatient?:return;if(mutable.value.session?.demo==true){notice("ai_not_configured");return};val fence=generation;work{client->val rows=withContext(Dispatchers.IO){client.request("/v1/patients/$id/advice-draft","POST");client.paged("/v1/patients/$id/advice","advice")};if(fence==generation&&mutable.value.selectedPatient==id)mutable.update{it.copy(advice=rows)}}}
    fun report(id:String){val fence=generation;val request=++reportRequest;mutable.update{it.copy(report=null)};work{client->val j=withContext(Dispatchers.IO){client.request("/v1/sessions/$id")};if(fence==generation&&request==reportRequest)mutable.update{it.copy(report=j)}}}
    fun review(id:String,content:String){if(mutable.value.session?.user?.role!=PortalRole.DOCTOR||mutable.value.session?.demo!=false){notice("forbidden_role");return};val loaded=mutable.value.report;val session=loaded?.optJSONObject("session");if(session?.optString("id")!=id){notice("report_changed");return};val version=loaded?.optJSONObject("review")?.optInt("version",0)?:0;val fence=generation;work{client->withContext(Dispatchers.IO){client.request("/v1/sessions/$id/review","PUT",JSONObject().put("content",content).put("status","reviewed").put("expected_version",version))};if(fence==generation)report(id)}}
    fun admin(kind:String){if(mutable.value.session?.user?.role!=PortalRole.ADMIN){notice("forbidden_role");return};val request=++adminRequest;mutable.update{it.copy(adminItems=emptyList())};if(mutable.value.session?.demo==true)return;val fence=generation;work{client->val rows=withContext(Dispatchers.IO){client.paged("/v1/admin/$kind","items")};if(fence==generation&&request==adminRequest)mutable.update{it.copy(adminItems=rows)}}}
    fun adminChange(kind:String,id:String,status:String){if(mutable.value.session?.user?.role!=PortalRole.ADMIN){notice("forbidden_role");return};if(mutable.value.session?.demo==true){notice("demo_read_only");return};val item=mutable.value.adminItems.firstOrNull{it.optString("id")==id};if(item==null){notice("stale_admin_item");return};val body=JSONObject().put("id",id).put("status",status).put("expected_version",item.optInt("version",0));val fence=generation;work{client->withContext(Dispatchers.IO){client.request("/v1/admin/$kind","PATCH",body)};if(fence==generation)admin(kind)}}
}
