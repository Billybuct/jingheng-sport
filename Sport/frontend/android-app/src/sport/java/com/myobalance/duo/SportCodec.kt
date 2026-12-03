package com.myobalance.duo

import org.json.JSONArray
import org.json.JSONObject

/** Backward compatible V0.2 reader: missing new fields never clear historical records. */
internal object SportCodec {
    private fun array(values:Iterable<Any>)=JSONArray().apply{values.forEach{put(it)}}
    private fun rows(j:JSONObject,key:String)=j.optJSONArray(key)?.objects()?:emptyList()
    private fun strings(j:JSONObject,key:String)=j.optJSONArray(key)?.strings()?:emptyList()
    private fun mode(value:String)=SportMode.entries.firstOrNull{it.name==value}?:SportMode.ORDINARY
    private fun movement(m:SportMovement)=JSONObject().put("id",m.id).put("name",m.name).put("area",m.area).put("group",m.group).put("target",m.target).put("watch",m.watch).put("equipment",m.equipment).put("scenes",JSONArray(m.scenes)).put("difficulty",m.difficulty).put("cue",m.cue).put("sets",m.sets).put("reps",m.reps).put("rest",m.rest).put("version",m.version).put("reviewed",m.signalReviewed).put("emgSupport",m.emgSupport)
    private fun readMovement(m:JSONObject)=SportMovement(m.getString("id"),m.getString("name"),m.getString("area"),m.getString("group"),m.getString("target"),m.getString("watch"),m.getString("equipment"),m.getJSONArray("scenes").strings(),m.getString("difficulty"),m.getString("cue"),m.getInt("sets"),m.getInt("reps"),m.getInt("rest"),m.getString("version"),m.getBoolean("reviewed"),m.optString("emgSupport","preview"))
    private fun doses(plan:List<SportDose>)=array(plan.map{JSONObject().put("movement",movement(it.movement)).put("sets",it.sets).put("reps",it.reps).put("rest",it.rest)})
    private fun readDoses(a:JSONArray)=a.objects().map{SportDose(readMovement(it.getJSONObject("movement")),it.getInt("sets"),it.getInt("reps"),it.getInt("rest"))}
    private fun origin(o:SportOrigin)=JSONObject().put("kind",o.kind).put("id",o.assignmentId?:JSONObject.NULL).put("version",o.version).put("label",o.label).put("note",o.note)
    private fun readOrigin(o:JSONObject)=SportOrigin(o.getString("kind"),o.nullString("id"),o.getInt("version"),o.getString("label"),o.optString("note",""))
    fun report(r:SportReport)=JSONObject().put("id",r.id).put("owner",r.ownerId).put("plan",doses(r.plan)).put("origin",origin(r.origin)).put("at",r.at).put("seconds",r.seconds).put("feeling",r.feeling).put("source",r.source).put("review",r.coachReview?:JSONObject.NULL)
        .put("movementModes",JSONObject().apply{r.movementModes.forEach{(id,m)->put(id,m.name)}})
        .put("logs",array(r.logs.map{JSONObject().put("movement",it.movementId).put("name",it.name).put("set",it.set).put("reps",it.reps).put("kg",it.kg).put("assistance",it.assistance).put("mode",it.mode.name)}))
        .put("skipped",array(r.skipped.map{JSONObject().put("movement",it.movementId).put("set",it.set).put("reason",it.reason)}))
        .apply{r.emg?.let{put("emg",SportEmgCodec.encode(it,r.plan))}}
    fun readReport(j:JSONObject):SportReport{
        val source=j.optString("source","demo")
        val plan=readDoses(j.getJSONArray("plan"))
        val modes=j.optJSONObject("movementModes")?.let{o->o.keys().asSequence().associate{it to mode(o.getString(it))}}?:emptyMap()
        return SportReport(j.getString("id"),plan,readOrigin(j.getJSONObject("origin")),j.getLong("at"),j.getInt("seconds"),rows(j,"logs").map{SportSetLog(it.getString("movement"),it.getString("name"),it.getInt("set"),it.getInt("reps"),it.getDouble("kg"),it.getBoolean("assistance"),mode(it.optString("mode",if(source=="ordinary")"ORDINARY"else"DEMO")))},rows(j,"skipped").map{SportSkipped(it.getString("movement"),it.getInt("set"),it.getString("reason"))},j.getString("feeling"),source,j.nullString("review"),j.getString("owner"),modes,emg=if(!j.has("emg")||j.isNull("emg"))null else SportEmgCodec.decode(j.getJSONObject("emg"),plan))
    }
    fun flow(f:SportFlow)=report(SportReport(f.id,f.plan,f.origin,0,f.seconds,f.logs,f.skipped,"",ownerId=f.ownerId,emg=f.emg))
        .put("index",f.index).put("set",f.set).put("phase",f.phase.name).put("checked",f.checked).put("remaining",f.remaining).put("prepared",f.prepared)
        .put("requestedMode",f.mode.name).put("inputReps",f.inputReps).put("inputLoad",f.inputLoad)
    fun readFlow(j:JSONObject):SportFlow{
        val r=readReport(j);require(r.plan.isNotEmpty()&&r.plan.all{it.valid()})
        val index=j.getInt("index");require(index in r.plan.indices)
        val set=j.getInt("set");require(set in 1..r.plan[index].sets)
        return SportFlow(r.id,r.plan,r.origin,index,set,SportPhase.valueOf(j.getString("phase")),j.getBoolean("checked"),false,r.seconds,j.getInt("remaining"),j.getString("prepared"),r.logs,r.skipped,r.ownerId,mode(j.optString("requestedMode","DEMO")),j.optString("inputReps",""),j.optString("inputLoad",""),emg=r.emg)
    }
    private fun food(f:Food)=JSONObject().put("name",f.name).put("protein",f.protein).put("carbs",f.carbs).put("fat",f.fat)
    private fun readFood(j:JSONObject)=Food(j.getString("name"),j.getDouble("protein"),j.getDouble("carbs"),j.getDouble("fat"))
    private fun entry(e:FoodEntry)=JSONObject().put("id",e.id).put("food",food(e.food)).put("grams",e.grams).put("meal",e.meal).put("date",e.date)
    private fun readEntry(j:JSONObject)=FoodEntry(j.getString("id"),readFood(j.getJSONObject("food")),j.getDouble("grams"),j.getString("meal"),j.getString("date"))
    private fun fuel(f:FuelState):JSONObject{
        val s=f.settings
        return JSONObject().put("settings",JSONObject().put("age",s.age).put("sex",s.sex).put("height",s.height).put("weight",s.weight).put("activity",s.activity).put("goal",s.goal).put("manual",s.manual).put("confirmed",s.confirmed).put("special",s.special))
            .put("entries",array(f.entries.map(::entry))).put("custom",array(f.customFoods.map(::food))).put("favorites",array(f.favorites.map{JSONObject().put("id",it.id).put("name",it.name).put("entries",array(it.entries.map(::entry)))}))
            .put("scenario",f.scenario).put("distribution",f.distribution).put("targets",JSONObject(f.targets)).put("replacements",JSONObject().apply{f.replacements.forEach{(key,e)->put(key,entry(e))}})
    }
    private fun readFuel(j:JSONObject?):FuelState{
        if(j==null)return FuelState()
        val s=j.getJSONObject("settings")
        val settings=FuelSettings(s.getInt("age"),s.getString("sex"),s.getDouble("height"),s.getDouble("weight"),s.getDouble("activity"),s.getString("goal"),s.getInt("manual"),s.getBoolean("confirmed"),s.optBoolean("special",false))
        return FuelState(settings,rows(j,"entries").map(::readEntry),rows(j,"custom").map(::readFood),rows(j,"favorites").map{CommonMeal(it.getString("id"),it.getString("name"),rows(it,"entries").map(::readEntry))},j.getString("scenario"),j.getString("distribution"),j.getJSONObject("targets").let{o->o.keys().asSequence().associate{it to o.getInt(it)}},j.getJSONObject("replacements").let{o->o.keys().asSequence().associate{it to readEntry(o.getJSONObject(it))}})
    }
    private fun media(m:CircleMedia?)=m?.let{JSONObject().put("uri",it.uri).put("type",it.type)}?:JSONObject.NULL
    private fun readMedia(j:JSONObject?)=j?.let{CircleMedia(it.getString("uri"),it.getString("type"))}?.takeIf(SportSocialRules::validMedia)
    private fun post(p:CirclePost)=JSONObject().put("id",p.id).put("owner",p.owner).put("title",p.title).put("body",p.body).put("topic",p.topic).put("plan",doses(p.plan)).put("record",p.record).put("status",p.status).put("reason",p.reason).put("liked",p.liked).put("subscribed",p.subscribed).put("flag",p.flag).put("space",p.space).put("media",media(p.media))
        .put("comments",array(p.comments.map{JSONObject().put("id",it.id).put("body",it.body).put("status",it.status).put("reason",it.reason)}))
    private fun readPost(j:JSONObject)=CirclePost(j.getString("id"),j.getString("owner"),j.getString("title"),j.getString("body"),j.getString("topic"),readDoses(j.getJSONArray("plan")),j.getString("record"),j.getString("status"),j.getString("reason"),j.getBoolean("liked"),j.getBoolean("subscribed"),rows(j,"comments").map{CircleComment(it.getString("id"),it.getString("body"),it.getString("status"),it.getString("reason"))},j.optString("flag",""),j.optString("space","训练交流"),readMedia(j.optJSONObject("media")))
    fun encode(s:SportState)=JSONObject().put("schema",4)
        .put("profile",s.profile?.let{JSONObject().put("id",it.id).put("name",it.name).put("level",it.level).put("goal",it.goal).put("scene",it.scene).put("minutes",it.minutes).put("age",it.age?:JSONObject.NULL).put("height",it.height?:JSONObject.NULL).put("weight",it.weight?:JSONObject.NULL).put("sex",it.sex?:JSONObject.NULL).put("availableEquipment",it.equipment?.let(::JSONArray)?:JSONObject.NULL)}?:JSONObject.NULL)
        .put("draft",doses(s.draft)).put("coachDraft",doses(s.coachDraft)).put("reports",array(s.reports.map(::report)))
        .put("membership",s.membership?.let{JSONObject().put("profile",it.profileId).put("active",it.active).put("plans",it.plans).put("reports",it.reports)}?:JSONObject.NULL)
        .put("assignments",array(s.assignments.map{JSONObject().put("id",it.id).put("owner",it.profileId).put("gym",it.gymId).put("coach",it.coachId).put("version",it.version).put("plan",doses(it.plan)).put("status",it.status).put("report",it.reportId?:JSONObject.NULL).put("note",it.note)}))
        .put("equipment",JSONArray(s.equipment.toList())).put("meals",array(s.meals.map{JSONObject().put("id",it.id).put("name",it.name).put("kcal",it.kcal).put("at",it.at)})).put("notes",JSONArray(s.notes))
        .put("mode",s.mode.name).put("templates",array(s.templates.map{JSONObject().put("id",it.id).put("name",it.name).put("plan",doses(it.plan)).put("coach",it.coach)}))
        .put("draftOrigin",origin(s.draftOrigin)).put("coachNote",s.coachNote).put("fuel",fuel(s.fuel)).put("posts",array(s.posts.map(::post))).put("gymName",s.gymName).put("audit",JSONArray(s.audit)).put("voice",s.voice).put("sharedReports",JSONArray(s.sharedReports.toList()))
        .put("savedMoves",JSONArray(s.savedMoves.toList())).put("joinedSpaces",JSONArray(s.joinedSpaces.toList())).put("readMessages",JSONArray(s.readMessages.toList()))
        .put("circleDraft",s.circleDraft?.let{JSONObject().put("title",it.title).put("body",it.body).put("topic",it.topic).put("space",it.space).put("attach",it.attach).put("includeReport",it.includeReport).put("reportId",it.reportId?:JSONObject.NULL).put("editingId",it.editingId?:JSONObject.NULL).put("media",media(it.media))}?:JSONObject.NULL)
    fun decode(j:JSONObject):SportState{
        require(j.optInt("schema",2) in 2..4)
        return SportState(profile=if(j.isNull("profile"))null else j.getJSONObject("profile").let{SportProfile(it.getString("id"),it.getString("name"),it.getString("level"),it.getString("goal"),it.getString("scene"),it.optInt("minutes",30),if(it.isNull("age"))null else it.getInt("age"),if(it.isNull("height"))null else it.getDouble("height"),if(it.isNull("weight"))null else it.getDouble("weight"),it.nullString("sex"),if(it.isNull("availableEquipment"))null else it.getJSONArray("availableEquipment").strings())},
            draft=readDoses(j.getJSONArray("draft")),coachDraft=readDoses(j.getJSONArray("coachDraft")),reports=rows(j,"reports").map(::readReport),
            membership=if(j.isNull("membership"))null else j.getJSONObject("membership").let{SportMembership(it.getString("profile"),plans=it.getBoolean("plans"),reports=it.getBoolean("reports"),active=it.getBoolean("active"))},
            assignments=rows(j,"assignments").map{SportAssignment(it.getString("id"),it.getString("owner"),it.getString("gym"),it.getString("coach"),it.getInt("version"),readDoses(it.getJSONArray("plan")),it.getString("status"),it.nullString("report"),it.optString("note",""))},
            equipment=strings(j,"equipment").toSet(),meals=rows(j,"meals").map{MealEntry(it.getString("id"),it.getString("name"),it.getInt("kcal"),it.getLong("at"))},notes=strings(j,"notes"),
            mode=mode(j.optString("mode","ORDINARY")),templates=rows(j,"templates").map{SportTemplate(it.getString("id"),it.getString("name"),readDoses(it.getJSONArray("plan")),it.getBoolean("coach"))},
            draftOrigin=j.optJSONObject("draftOrigin")?.let(::readOrigin)?:SportOrigin(),coachNote=j.optString("coachNote",""),fuel=readFuel(j.optJSONObject("fuel")),posts=rows(j,"posts").map(::readPost),gymName=j.optString("gymName","演示场馆"),audit=strings(j,"audit"),voice=j.optBoolean("voice",false),sharedReports=strings(j,"sharedReports").toSet(),savedMoves=strings(j,"savedMoves").toSet(),joinedSpaces=strings(j,"joinedSpaces").filter{it in SportSocialRules.spaces}.toSet(),readMessages=strings(j,"readMessages").toSet(),circleDraft=j.optJSONObject("circleDraft")?.let{CircleDraft(it.optString("title",""),it.optString("body",""),it.optString("topic","训练分享"),it.optString("space","训练交流"),it.optBoolean("attach",false),it.optBoolean("includeReport",true),it.nullString("reportId"),it.nullString("editingId"),readMedia(it.optJSONObject("media")))})
    }
}
