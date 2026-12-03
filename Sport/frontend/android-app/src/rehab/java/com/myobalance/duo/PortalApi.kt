package com.myobalance.duo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class PortalHttpError(val status:Int,val code:String):Exception(code)
class PortalApi(private val endpoint:String,private val token:String?=null){
    fun request(path:String,method:String="GET",body:JSONObject?=null):JSONObject {
        require(path.startsWith("/v1/"));val connection=URL(endpoint+path).openConnection() as HttpURLConnection
        try{
            connection.connectTimeout=10000;connection.readTimeout=15000;connection.instanceFollowRedirects=false
            connection.requestMethod=method;connection.setRequestProperty("Accept","application/json")
            token?.let{connection.setRequestProperty("Authorization","Bearer $it")}
            if(method!="GET"){connection.doOutput=true;connection.setRequestProperty("Content-Type","application/json");connection.outputStream.use{it.write((body?:JSONObject()).toString().toByteArray(Charsets.UTF_8))}}
            val status=connection.responseCode;val stream=if(status in 200..299)connection.inputStream else connection.errorStream
            val bytes=stream?.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);while(true){val count=input.read(buffer);if(count<0)break;require(out.size()+count<=2_000_000){"response_too_large"};out.write(buffer,0,count)};out.toByteArray()}?:ByteArray(0)
            val json=runCatching{JSONObject(String(bytes,Charsets.UTF_8))}.getOrElse{throw PortalHttpError(status,"invalid_service_response")}
            if(status !in 200..299)throw PortalHttpError(status,json.optString("error","request_failed"));return json
        }finally{connection.disconnect()}
    }
    /** Consume the complete bounded keyset result, rejecting cursor loops and malformed pages. */
    fun paged(path:String,field:String,maxPages:Int=100,maxItems:Int=20_000):List<JSONObject>{
        require(maxPages in 1..100&&maxItems in 1..20_000)
        val rows=LinkedHashMap<String,JSONObject>();val cursors=HashSet<String>();var cursor:String?=null
        repeat(maxPages){
            val query=cursor?.let{"${if(path.contains('?'))'&' else '?'}cursor=${URLEncoder.encode(it,Charsets.UTF_8.name())}"}.orEmpty()
            val response=request(path+query);val pageRows=response.optJSONArray(field)?.rows()
                ?:throw PortalHttpError(502,"invalid_service_response")
            pageRows.forEach{row->
                val id=row.optString("id");if(id.isBlank())throw PortalHttpError(502,"invalid_service_response")
                rows[id]=row;if(rows.size>maxItems)throw PortalHttpError(502,"pagination_limit_exceeded")
            }
            val page=response.optJSONObject("page")?:throw PortalHttpError(502,"invalid_service_response")
            if(!page.optBoolean("has_more",false))return rows.values.toList()
            val next=if(page.isNull("next_cursor"))"" else page.optString("next_cursor")
            if(next.isBlank()||!cursors.add(next))throw PortalHttpError(502,"invalid_pagination_cursor")
            cursor=next
        }
        throw PortalHttpError(502,"pagination_limit_exceeded")
    }
}
/** Only encrypted bearer tokens, never passwords. Keys remain inside Android Keystore. */
class PortalVault(context:Context){
    private val prefs=context.getSharedPreferences("rehab_portal_v4",0)
    private val alias="${context.packageName}.mobile.v4"
    private fun key():SecretKey {val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun endpoint()=prefs.getString("endpoint","")?:""
    fun endpoint(value:String){check(prefs.edit().putString("endpoint",value).remove("token").remove("iv").commit())}
    fun token():String?=runCatching{val text=prefs.getString("token",null)?:return null;val iv=prefs.getString("iv",null)?:return null
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));String(cipher.doFinal(Base64.decode(text,Base64.NO_WRAP)),Charsets.UTF_8)
    }.getOrNull()
    fun save(token:String){val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());val encrypted=cipher.doFinal(token.toByteArray(Charsets.UTF_8));check(prefs.edit().putString("token",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).commit())}
    fun clear(){check(prefs.edit().remove("token").remove("iv").commit())}
}
