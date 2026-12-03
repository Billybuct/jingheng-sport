package com.myobalance.duo

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SportCloudUser(val id:String,val name:String,val role:String)
data class SportAgentConversation(val id:String,val title:String,val updatedAt:String)
data class SportAgentMessage(val id:String,val role:String,val content:String,val createdAt:String)
data class SportPendingAgent(val clientMessageId:String,val message:String,val conversationId:String?)
data class SportCloudState(
    val endpoint:String,
    val restoring:Boolean=true,
    val offlineMode:Boolean=false,
    val busy:Boolean=false,
    val syncing:Boolean=false,
    val user:SportCloudUser?=null,
    val profileVersion:Int=0,
    val stateVersion:Int=0,
    val lastSyncedAt:String?=null,
    val error:String?=null,
    val conversations:List<SportAgentConversation> = emptyList(),
    val activeConversationId:String?=null,
    val messages:List<SportAgentMessage> = emptyList(),
    val pendingAgent:SportPendingAgent?=null,
)

class SportHttpError(val status:Int,val code:String):Exception(code)

/** Endpoint policy is pure so local JVM tests can cover the security boundary. */
internal object SportEndpointPolicy {
    fun normalize(raw:String,debug:Boolean):String {
        val value=raw.trim().removeSuffix("/")
        val uri=runCatching{URI(value)}.getOrElse{throw IllegalArgumentException("invalid_endpoint")}
        val scheme=uri.scheme?.lowercase()?:throw IllegalArgumentException("invalid_endpoint")
        val host=uri.host?.lowercase()?:throw IllegalArgumentException("invalid_endpoint")
        require(uri.userInfo==null&&uri.query==null&&uri.fragment==null){"invalid_endpoint"}
        require(scheme=="https"||scheme=="http"&&debug&&localHost(host)){"secure_endpoint_required"}
        require(uri.path.isNullOrEmpty()||uri.path=="/"||uri.path=="/v1"){"invalid_endpoint_path"}
        return value
    }
    private fun localHost(host:String):Boolean {
        if(host=="localhost"||host=="10.0.2.2"||host.endsWith(".local"))return true
        val parts=host.split('.').mapNotNull{it.toIntOrNull()}
        if(parts.size!=4||parts.any{it !in 0..255})return false
        return parts[0]==10||parts[0]==127||parts[0]==192&&parts[1]==168||parts[0]==172&&parts[1] in 16..31
    }
}

/** Verify the public endpoint before any password is sent to it. */
internal object SportApiContract {
    fun isReady(status:String?,service:String?,database:String?):Boolean=
        status=="ok"&&service=="sport-api"&&database=="ready"
}

/** Move upgrades away from a previously bundled endpoint that is no longer reachable. */
internal object SportEndpointMigration {
    private val retired=setOf("https://api.yangzihao-treehole.cn")
    fun choose(saved:String?,bundled:String):String=if(saved==null||saved.removeSuffix("/") in retired)bundled else saved
}

internal object SportOwnerMigration {
    fun migrate(source:SportState,userId:String):SportState? {
        if(!userId.matches(Regex("^[\\p{L}\\p{N}][\\p{L}\\p{N}._:@-]{0,99}$")))return null
        val old=source.profile?.id
        if(old!=null&&old!="sport-local"&&old!=userId)return null
        fun owned(value:String)=value==userId||value=="sport-local"||old!=null&&value==old
        if(source.flow?.ownerId?.let{!owned(it)}==true||source.reports.any{!owned(it.ownerId)}||source.assignments.any{!owned(it.profileId)}||source.membership?.profileId?.let{!owned(it)}==true)return null
        return source.copy(
            profile=source.profile?.copy(id=userId),
            flow=source.flow?.copy(ownerId=userId),
            reports=source.reports.map{it.copy(ownerId=userId)},
            membership=source.membership?.copy(profileId=userId),
            assignments=source.assignments.map{it.copy(profileId=userId)},
            posts=source.posts.map{if(owned(it.owner))it.copy(owner=userId)else it},
        )
    }
}

private class SportVault(context:Context) {
    private val prefs=context.getSharedPreferences("sport_cloud_v1",Context.MODE_PRIVATE)
    private val alias="myobalance.sport.session.v1"
    fun endpoint():String=SportEndpointMigration.choose(prefs.getString("endpoint",null),BuildConfig.CLOUD_URL)
    fun saveEndpoint(value:String)=prefs.edit().putString("endpoint",value).commit()
    fun token():String? {
        val encoded=prefs.getString("token",null)?:return null
        return runCatching{
            val packed=Base64.decode(encoded,Base64.NO_WRAP)
            require(packed.size>12)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,packed.copyOfRange(0,12)))
            String(cipher.doFinal(packed.copyOfRange(12,packed.size)),Charsets.UTF_8)
        }.getOrElse{clear();null}
    }
    fun saveToken(value:String):Boolean=runCatching{
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val packed=cipher.iv+cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("token",Base64.encodeToString(packed,Base64.NO_WRAP)).commit()
    }.getOrDefault(false)
    fun clear(){prefs.edit().remove("token").commit()}
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }
}

private class SportApi(private val endpoint:String,private val token:String?) {
    fun request(path:String,method:String="GET",body:JSONObject?=null):JSONObject {
        val base=endpoint.removeSuffix("/")
        val target=if(base.endsWith("/v1")&&path.startsWith("/v1/"))base+path.removePrefix("/v1") else base+path
        val connection=(URL(target).openConnection() as HttpURLConnection).apply{
            requestMethod=method;connectTimeout=12_000;readTimeout=45_000;instanceFollowRedirects=false
            setRequestProperty("Accept","application/json")
            setRequestProperty("X-Request-ID",UUID.randomUUID().toString())
            token?.let{setRequestProperty("Authorization","Bearer $it")}
            if(method!="GET"){
                doOutput=true;setRequestProperty("Content-Type","application/json; charset=utf-8")
                outputStream.use{it.write((body?:JSONObject()).toString().toByteArray(Charsets.UTF_8))}
            }
        }
        try {
            val status=connection.responseCode
            val type=connection.contentType.orEmpty().lowercase()
            if(!type.startsWith("application/json"))throw SportHttpError(502,"invalid_response")
            val stream=if(status in 200..299)connection.inputStream else connection.errorStream
            val output=ByteArrayOutputStream();val buffer=ByteArray(8192);var total=0
            stream?.use{input->while(true){val read=input.read(buffer);if(read<0)break;total+=read;if(total>512*1024)throw SportHttpError(502,"response_too_large");output.write(buffer,0,read)}}
            val json=runCatching{JSONObject(output.toString(Charsets.UTF_8.name()).ifBlank{"{}"})}.getOrElse{throw SportHttpError(502,"invalid_response")}
            if(status !in 200..299)throw SportHttpError(status,json.optString("error","request_failed"))
            return json
        } finally { connection.disconnect() }
    }
}

class SportCloudModel(app:Application):AndroidViewModel(app) {
    private val vault=SportVault(app)
    private val mutable=MutableStateFlow(SportCloudState(endpoint=safeDefaultEndpoint()))
    val state=mutable.asStateFlow()
    private var token:String?=null
    private var local:SportModel?=null
    private var observer:Job?=null
    private var scheduled:Job?=null
    private var applyingRemote=false
    private var lastStateFingerprint:String?=null
    private var lastProfileFingerprint:String?=null
    private val syncMutex=Mutex()

    private fun safeDefaultEndpoint()=runCatching{SportEndpointPolicy.normalize(vault.endpoint(),BuildConfig.DEBUG)}
        .getOrElse{SportEndpointPolicy.normalize(BuildConfig.CLOUD_URL,BuildConfig.DEBUG)}

    fun bind(model:SportModel) {
        if(local===model)return
        local=model
        observer?.cancel()
        observer=viewModelScope.launch{
            launch{
                model.state.collect{
                    if(!applyingRemote&&mutable.value.user!=null){
                        scheduled?.cancel();scheduled=launch{delay(1_500);sync(false)}
                    }
                }
            }
            val saved=vault.token()
            if(saved==null){mutable.value=mutable.value.copy(restoring=false);return@launch}
            token=saved
            runCatching{
                val json=withContext(Dispatchers.IO){client().request("/v1/me")}
                val user=parseUser(json.getJSONObject("user"));requireOwner(user,model)
                mutable.value=mutable.value.copy(user=user,restoring=false,error=null)
                initialSync(model)
            }.onFailure{
                if(it is SportHttpError&&it.status==401)endSession("登录已失效，请重新登录。")
                else {token=null;mutable.value=mutable.value.copy(restoring=false,error="暂时无法恢复云端会话；安全令牌仍保留，可稍后重新打开应用重试。")}
            }
        }
    }

    fun login(endpoint:String,username:String,password:String) {
        val model=local?:return
        if(mutable.value.busy)return
        viewModelScope.launch{
            val normalized=runCatching{SportEndpointPolicy.normalize(endpoint,BuildConfig.DEBUG)}.getOrElse{
                mutable.value=mutable.value.copy(restoring=false,error="服务地址无效；正式地址必须使用 HTTPS。");return@launch
            }
            if(username.trim().isEmpty()||password.isEmpty()){mutable.value=mutable.value.copy(error="请输入账号和密码。");return@launch}
            mutable.value=mutable.value.copy(endpoint=normalized,busy=true,error=null,restoring=false)
            try {
                val json=withContext(Dispatchers.IO){
                    val api=SportApi(normalized,null)
                    val ready=api.request("/v1/health/ready")
                    if(!SportApiContract.isReady(ready.optString("status"),ready.optString("service"),ready.optString("database")))throw SportHttpError(502,"not_sport_api")
                    api.request("/v1/login","POST",JSONObject().put("username",username.trim()).put("password",password))
                }
                val nextToken=json.getString("token");val user=parseUser(json.getJSONObject("user"))
                require(user.role in listOf("athlete","patient"))
                requireOwner(user,model)
                token=nextToken;vault.saveEndpoint(normalized)
                val persisted=vault.saveToken(nextToken)
                mutable.value=mutable.value.copy(user=user,busy=false,error=if(persisted)null else "已登录，但系统安全存储不可用；关闭应用后需重新登录。")
                initialSync(model)
            } catch(error:Throwable) {
                token=null;vault.clear()
                mutable.value=mutable.value.copy(busy=false,user=null,error=message(error))
            }
        }
    }

    fun loginLocalDemo() {
        if(!BuildConfig.LOCAL_DEMO||mutable.value.busy)return
        val model=local?:return
        viewModelScope.launch{
            val normalized=runCatching{SportEndpointPolicy.normalize(BuildConfig.CLOUD_URL,true)}.getOrElse{
                mutable.value=mutable.value.copy(error="本地演示地址无效，请重新安装演示版 APK。");return@launch
            }
            mutable.value=mutable.value.copy(endpoint=normalized,busy=true,error=null,restoring=false)
            try {
                val json=withContext(Dispatchers.IO){
                    val api=SportApi(normalized,null)
                    val ready=api.request("/v1/health/ready")
                    if(!SportApiContract.isReady(ready.optString("status"),ready.optString("service"),ready.optString("database")))throw SportHttpError(502,"not_sport_api")
                    api.request("/v1/local-demo/session","POST",JSONObject())
                }
                val nextToken=json.getString("token");val user=parseUser(json.getJSONObject("user"))
                require(user.role in listOf("athlete","patient"));requireOwner(user,model)
                token=nextToken;vault.saveEndpoint(normalized)
                val persisted=vault.saveToken(nextToken)
                mutable.value=mutable.value.copy(user=user,busy=false,error=if(persisted)null else "已进入演示，但系统安全存储不可用；关闭应用后需重新连接。")
                initialSync(model)
            }catch(error:Throwable){
                token=null;vault.clear();mutable.value=mutable.value.copy(busy=false,user=null,error=message(error))
            }
        }
    }

    fun logout() {
        val old=token;val endpoint=mutable.value.endpoint
        token=null;vault.clear();scheduled?.cancel()
        mutable.value=SportCloudState(endpoint=endpoint,restoring=false)
        if(old!=null)viewModelScope.launch(Dispatchers.IO){runCatching{SportApi(endpoint,old).request("/v1/logout","POST",JSONObject())}}
    }

    fun continueOffline(){token=null;mutable.value=SportCloudState(endpoint=mutable.value.endpoint,restoring=false,offlineMode=true)}
    fun returnToLogin(){mutable.value=SportCloudState(endpoint=mutable.value.endpoint,restoring=false)}

    fun syncNow(){viewModelScope.launch{sync(true)}}
    fun reloadFromCloud(){val model=local?:return;viewModelScope.launch{initialSync(model)}}
    fun clearError(){mutable.value=mutable.value.copy(error=null)}

    private suspend fun initialSync(model:SportModel){
        var needsPush=false
        syncMutex.withLock{
            if(token==null||mutable.value.user==null)return
            mutable.value=mutable.value.copy(syncing=true,error=null)
            try {
                val (profileJson,stateJson)=coroutineScope{
                    val profile=async(Dispatchers.IO){client().request("/v1/sport/profile")}
                    val snapshot=async(Dispatchers.IO){client().request("/v1/sport/state")}
                    profile.await() to snapshot.await()
                }
                val owner=mutable.value.user!!.id
                val snapshot=stateJson.optJSONObject("snapshot")
                applyingRemote=true
                if(snapshot!=null&&!snapshot.isNull("state")){
                    if(!model.applyCloudSnapshot(snapshot.getJSONObject("state"),owner))throw IllegalStateException("invalid_cloud_state")
                }
                val profile=profileJson.optJSONObject("profile")
                if(profile!=null&&!model.applyCloudProfile(profile,owner))throw IllegalStateException("invalid_cloud_profile")
                applyingRemote=false
                val profileVersion=profile?.optInt("version",0)?:0
                val stateVersion=snapshot?.optInt("version",0)?:0
                mutable.value=mutable.value.copy(profileVersion=profileVersion,stateVersion=stateVersion,syncing=false,lastSyncedAt=Instant.now().toString())
                val localStateHash=SportCodec.encode(model.state.value).toString()
                val localProfileHash=model.state.value.profile?.let(::profileFingerprint)
                lastStateFingerprint=snapshot?.optJSONObject("state")?.toString()
                lastProfileFingerprint=if(profile==null)null else localProfileHash
                needsPush=profile==null||snapshot==null||localStateHash!=lastStateFingerprint
                loadConversationsInternal(false)
            } catch(error:Throwable) {
                applyingRemote=false
                handle(error,"云端读取失败；本地训练数据保持不变。")
            }
        }
        if(needsPush)sync(true)
    }

    private suspend fun sync(showBusy:Boolean)=syncMutex.withLock{
        val model=local?:return
        val user=mutable.value.user?:return
        if(token==null)return
        val current=model.state.value
        val profile=current.profile?:return
        if(profile.id!=user.id)return
        val stateJson=SportCodec.encode(current)
        val stateFingerprint=stateJson.toString()
        val profileHash=profileFingerprint(profile)
        if(!showBusy&&stateFingerprint==lastStateFingerprint&&profileHash==lastProfileFingerprint)return
        mutable.value=mutable.value.copy(syncing=true,error=null)
        try {
            var profileVersion=mutable.value.profileVersion
            if(profileHash!=lastProfileFingerprint){
                val response=withContext(Dispatchers.IO){client().request("/v1/sport/profile","PUT",profileBody(profile,profileVersion))}
                profileVersion=response.getJSONObject("profile").getInt("version")
                lastProfileFingerprint=profileHash
                mutable.value=mutable.value.copy(profileVersion=profileVersion)
            }
            var stateVersion=mutable.value.stateVersion
            if(stateFingerprint!=lastStateFingerprint){
                val body=JSONObject().put("expected_version",stateVersion).put("state",stateJson)
                val response=withContext(Dispatchers.IO){client().request("/v1/sport/state","PUT",body)}
                stateVersion=response.getJSONObject("snapshot").getInt("version")
                lastStateFingerprint=stateFingerprint
                mutable.value=mutable.value.copy(stateVersion=stateVersion)
            }
            mutable.value=mutable.value.copy(profileVersion=profileVersion,stateVersion=stateVersion,syncing=false,lastSyncedAt=Instant.now().toString())
        } catch(error:Throwable) { handle(error,"同步失败；本地记录已保留，可稍后重试。") }
    }

    fun loadConversations(){viewModelScope.launch{loadConversationsInternal(true)}}
    private suspend fun loadConversationsInternal(select:Boolean){
        if(token==null)return
        try {
            val rows=withContext(Dispatchers.IO){
                val result=mutableListOf<SportAgentConversation>();var cursor:String?=null;val seen=mutableSetOf<String>()
                do{
                    val suffix=cursor?.let{"&cursor=$it"}.orEmpty();val json=client().request("/v1/agent/conversations?limit=50$suffix")
                    result+=json.getJSONArray("conversations").objects().map{SportAgentConversation(it.getString("id"),it.getString("title"),it.getString("updated_at"))}
                    cursor=json.getJSONObject("page").nullString("next_cursor")
                    if(cursor!=null&&!seen.add(cursor))throw SportHttpError(502,"invalid_pagination")
                }while(cursor!=null)
                result
            }
            mutable.value=mutable.value.copy(conversations=rows)
            if(select&&mutable.value.activeConversationId==null&&rows.isNotEmpty())openConversation(rows.first().id)
        } catch(error:Throwable) { handle(error,"无法读取助手会话。") }
    }

    fun newConversation(){mutable.value=mutable.value.copy(activeConversationId=null,messages=emptyList(),error=null)}
    fun openConversation(id:String){
        if(mutable.value.busy||token==null)return
        viewModelScope.launch{
            mutable.value=mutable.value.copy(busy=true,error=null)
            try {
                val messages=withContext(Dispatchers.IO){
                    val result=mutableListOf<SportAgentMessage>();var cursor:String?=null;val seen=mutableSetOf<String>()
                    do{
                        val suffix=cursor?.let{"&cursor=$it"}.orEmpty();val json=client().request("/v1/agent/conversations/$id?limit=100$suffix")
                        result+=json.getJSONArray("messages").objects().map(::parseMessage)
                        cursor=json.getJSONObject("page").nullString("next_cursor")
                        if(cursor!=null&&!seen.add(cursor))throw SportHttpError(502,"invalid_pagination")
                    }while(cursor!=null)
                    result
                }
                mutable.value=mutable.value.copy(activeConversationId=id,messages=messages,busy=false)
            } catch(error:Throwable) { handle(error,"无法读取会话。",busy=false) }
        }
    }

    fun sendAgent(message:String) {
        val clean=message.trim();if(clean.isEmpty()||clean.length>4_000||mutable.value.busy||token==null)return
        if(mutable.value.pendingAgent!=null){mutable.value=mutable.value.copy(error="上一条消息尚待确认；请重试或放弃后再发送。");return}
        val pending=SportPendingAgent(UUID.randomUUID().toString(),clean,mutable.value.activeConversationId)
        mutable.value=mutable.value.copy(pendingAgent=pending)
        submitAgent(pending)
    }

    fun retryAgent(){mutable.value.pendingAgent?.let(::submitAgent)}
    fun discardPendingAgent(){mutable.value=mutable.value.copy(pendingAgent=null,error=null)}

    private fun submitAgent(pending:SportPendingAgent) {
        if(mutable.value.busy||token==null)return
        val before=mutable.value.messages
        val localMessage=SportAgentMessage("local-${pending.clientMessageId}","user",pending.message,Instant.now().toString())
        viewModelScope.launch{
            mutable.value=mutable.value.copy(busy=true,error=null,messages=before+localMessage)
            try {
                val body=JSONObject().put("client_message_id",pending.clientMessageId).put("message",pending.message)
                pending.conversationId?.let{body.put("conversation_id",it)}
                val json=withContext(Dispatchers.IO){client().request("/v1/agent/chat","POST",body)}
                val conversation=json.getJSONObject("conversation");val assistant=parseMessage(json.getJSONObject("message"))
                val id=conversation.getString("id")
                mutable.value=mutable.value.copy(activeConversationId=id,messages=before+localMessage+assistant,busy=false,pendingAgent=null)
                loadConversationsInternal(false)
            } catch(error:Throwable) {
                mutable.value=mutable.value.copy(messages=before)
                handle(error,"助手响应未确认；可用同一消息 ID 安全重试。",busy=false)
            }
        }
    }

    private fun client()=SportApi(mutable.value.endpoint,token)
    private fun parseUser(j:JSONObject)=SportCloudUser(j.getString("id"),j.getString("name"),j.getString("role"))
    private fun parseMessage(j:JSONObject)=SportAgentMessage(j.getString("id"),j.getString("role"),j.getString("content"),j.getString("created_at"))
    private fun profileBody(p:SportProfile,version:Int)=JSONObject().put("name",p.name).put("level",p.level).put("goal",p.goal).put("scene",p.scene).put("minutes",p.minutes)
        .put("age",p.age?:JSONObject.NULL).put("height",p.height?:JSONObject.NULL).put("weight",p.weight?:JSONObject.NULL).put("sex",p.sex?:JSONObject.NULL)
        .put("available_equipment",p.equipment?.let(::JSONArray)?:JSONObject.NULL).put("expected_version",version)
    private fun profileFingerprint(p:SportProfile)=profileBody(p,0).apply{remove("expected_version")}.toString()
    private fun requireOwner(user:SportCloudUser,model:SportModel){if(!model.bindCloudOwner(user.id))throw IllegalStateException("local_owner_conflict")}
    private fun endSession(reason:String){token=null;vault.clear();mutable.value=SportCloudState(endpoint=mutable.value.endpoint,restoring=false,error=reason)}
    private fun handle(error:Throwable,fallback:String,busy:Boolean=mutable.value.busy){
        if(error is SportHttpError&&error.status==401){endSession("登录已失效，请重新登录。");return}
        mutable.value=mutable.value.copy(syncing=false,busy=busy,error=message(error).takeIf{it!=error.javaClass.simpleName}?:fallback)
    }
    private fun message(error:Throwable)=when(error){
        is SportHttpError->when(error.code){
            "invalid_credentials"->"账号或密码不正确。";"login_rate_limited"->"尝试次数过多，请稍后再试。"
            "invalid_response","not_sport_api"->"服务地址不是可用的竞衡 API，请联系管理员更新公网服务地址。"
            "sport_profile_changed","sport_state_changed"->"云端版本已变化；请重新加载后再同步。"
            "ai_busy"->"助手正在处理较多请求，请稍后再试。";"ai_timeout"->"助手响应超时，请稍后再试。"
            "ai_unavailable"->"本地 DeepSeek 服务未启动或不可达。";else->"请求失败：${error.code}"
        }
        is IllegalStateException->if(error.message=="local_owner_conflict")"本机资料属于另一账号；为防止串号，未上传或覆盖数据。" else "云端数据校验失败，本机数据未覆盖。"
        else->"网络连接失败，请检查服务地址与网络。"
    }
}
