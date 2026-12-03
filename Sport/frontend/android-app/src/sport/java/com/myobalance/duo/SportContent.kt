package com.myobalance.duo

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject

data class SportGuide(val setup:String,val start:String,val steps:List<String>,val errors:List<String>,val easier:String,val harder:String,val breathing:String,val safety:String,val status:String)
data class SportPose(val body:String,val head:List<Double>,val legs:String,val a:String,val b:String,val bodyEnd:String?,val headEnd:List<Double>?,val legsEnd:String?,val bench:String?,val cable:String?,val view:String)
data class SportTeaching(val id:String,val author:String)
class SportContent(app:Application){
    private val json=JSONObject(app.assets.open("web-catalog.json").bufferedReader().use{it.readText()})
    val source=json.getString("sourceVersion")
    val rows=json.getJSONArray("movements").objects()
    val movements=rows.map{j->val region=j.getString("region").split(" · ");val dose=Regex("(\\d+)\\s*组\\s*×\\s*(\\d+)\\s*次").find(j.getString("sets"))?:error("Invalid dose")
        SportMovement(j.getString("id"),j.getString("name"),region.first(),region.drop(1).joinToString(" · "),j.getString("target"),j.getString("watch"),j.getString("equipment"),j.getJSONArray("scenes").strings(),j.getString("difficulty"),j.getString("cue"),dose.groupValues[1].toInt(),dose.groupValues[2].toInt(),Regex("\\d+").find(j.getString("rest"))!!.value.toInt(),j.getString("contentVersion"),j.getBoolean("signalReviewed"),j.optString("emgSupport","unavailable"))}
        .also{require(it.size==72&&it.map{m->m.id}.distinct().size==72)}
    val guides=rows.associate{row->val j=row.getJSONObject("guidance");row.getString("id") to SportGuide(j.getString("setup"),j.getString("start"),j.getJSONArray("steps").strings(),j.getJSONArray("errors").strings(),j.getString("easier"),j.getString("harder"),j.getString("breathing"),j.getString("safety"),j.getString("status"))}
    val poses=rows.filter{!it.isNull("pose")}.associate{row->val j=row.getJSONObject("pose");row.getString("id") to SportPose(j.getString("body"),j.getJSONArray("head").numbers(),j.getString("legs"),j.getString("a"),j.getString("b"),j.nullString("bodyEnd"),if(j.has("headEnd"))j.getJSONArray("headEnd").numbers()else null,j.nullString("legsEnd"),j.nullString("bench"),j.nullString("cable"),j.getString("view"))}
    val videos=rows.filter{!it.isNull("teaching")}.associate{row->val j=row.getJSONObject("teaching");row.getString("id") to SportTeaching(j.getString("id"),j.getString("author"))}
    val foods=json.getJSONArray("foods").objects().map{Food(it.getString("name"),it.getDouble("protein"),it.getDouble("carbs"),it.getDouble("fat"))}
    val mealTemplates=json.getJSONObject("mealTemplates").let{j->j.keys().asSequence().associate{name->name to j.getJSONArray(name).let{a->(0 until a.length()).map{val r=a.getJSONArray(it);MealPart(r.getString(0),r.getInt(1),r.getDouble(2))}}}}
}
internal fun JSONArray.objects()=(0 until length()).map{getJSONObject(it)}
internal fun JSONArray.strings()=(0 until length()).map{getString(it)}
private fun JSONArray.numbers()=(0 until length()).map{getDouble(it)}
internal fun JSONObject.nullString(key:String)=if(!has(key)||isNull(key))null else getString(key)
fun readCatalog(app:Application)=SportContent(app).movements
