package com.myobalance.duo

data class SportMovement(val id:String,val name:String,val area:String,val group:String,val target:String,val watch:String,
    val equipment:String,val scenes:List<String>,val difficulty:String,val cue:String,val sets:Int,val reps:Int,val rest:Int,
    val version:String,val signalReviewed:Boolean=false,val emgSupport:String="unavailable")
data class SportDose(val movement:SportMovement,val sets:Int=movement.sets,val reps:Int=movement.reps,val rest:Int=movement.rest) {
    fun valid()=sets in 1..10&&reps in 1..100&&rest in 0..600
    val placement get()="${movement.target}|${movement.watch}"
}
data class SportProfile(val id:String,val name:String,val level:String,val goal:String,val scene:String,val minutes:Int=30,val age:Int?=null,val height:Double?=null,val weight:Double?=null,val sex:String?=null,val equipment:List<String>?=null)
data class SportOrigin(val kind:String="self",val assignmentId:String?=null,val version:Int=1,val label:String="自主编排",val note:String="")
enum class SportMode(val label:String){ORDINARY("普通训练 · 无肌电数据"),DEMO("Duo模拟流程 · 非设备测量"),LIVE("真实肌电训练")}
enum class SportPhase(val label:String){SOURCE("选择信号"),PLACEMENT("贴片检查"),REST_CAL("静息准备"),REFERENCE_WAIT("参考准备"),REFERENCE("参考准备"),WARMUP("热身"),ACTIVE("正式训练"),REST("组间休息"),TRANSITION("动作完成"),SUMMARY("训练结束")}
data class SportSetLog(val movementId:String,val name:String,val set:Int,val reps:Int,val kg:Double,val assistance:Boolean=false,val mode:SportMode=SportMode.DEMO)
data class SportSkipped(val movementId:String,val set:Int,val reason:String)
data class SportFlow(val id:String,val plan:List<SportDose>,val origin:SportOrigin,val index:Int=0,val set:Int=1,
    val phase:SportPhase=SportPhase.WARMUP,val checked:Boolean=false,val paused:Boolean=false,val seconds:Int=0,
    val remaining:Int=60,val prepared:String="",val logs:List<SportSetLog> = emptyList(),val skipped:List<SportSkipped> = emptyList(),val ownerId:String="sport-local",
    val mode:SportMode=SportMode.ORDINARY,val inputReps:String="",val inputLoad:String="",val emg:SportEmgReport?=null) {
    val current get()=plan[index]
    val currentMode get()=SportRules.modeFor(current.movement,mode)
}
data class SportReport(val id:String,val plan:List<SportDose>,val origin:SportOrigin,val at:Long,val seconds:Int,
    val logs:List<SportSetLog>,val skipped:List<SportSkipped>,val feeling:String,val source:String="demo",val coachReview:String?=null,val ownerId:String="sport-local",
    val movementModes:Map<String,SportMode> = emptyMap(),val emg:SportEmgReport?=null) {
    val completed get()=plan.isNotEmpty()&&plan.all{d->(1..d.sets).all{s->logs.any{it.movementId==d.movement.id&&it.set==s&&it.reps>=d.reps}}}
    fun modeFor(id:String)=movementModes[id]?:if(source=="ordinary")SportMode.ORDINARY else SportMode.DEMO
    val modeLabel get()=if(source=="ordinary"&&(emg?.observedFrames?:0)>0)"普通训练 · 手工记录 / 附带设备信号观察" else when(source){"ordinary"->SportMode.ORDINARY.label;"mixed"->"混合训练 · 按动作标明数据来源";else->"Duo模拟流程 / 历史手工记录"}
}
object SportRules {
    fun modeFor(m:SportMovement,requested:SportMode):SportMode=when{
        requested==SportMode.DEMO&&m.emgSupport in listOf("preview","ready")->SportMode.DEMO
        // Native real-data acceptance has not been completed. A flag alone must never enable it.
        else->SportMode.ORDINARY
    }
    fun begin(id:String,plan:List<SportDose>,origin:SportOrigin=SportOrigin(),ownerId:String="sport-local",mode:SportMode=SportMode.ORDINARY):SportFlow{
        require(plan.isNotEmpty()&&plan.all{it.valid()}&&plan.map{it.movement.id}.distinct().size==plan.size)
        val snapshot=plan.map{it.copy(movement=it.movement.copy(scenes=it.movement.scenes.toList()))}
        val selected=if(snapshot.any{modeFor(it.movement,mode)==SportMode.DEMO})SportMode.DEMO else SportMode.ORDINARY
        val ordinary=modeFor(snapshot.first().movement,selected)==SportMode.ORDINARY
        return SportFlow(id,snapshot,origin.copy(),phase=if(ordinary)SportPhase.WARMUP else SportPhase.SOURCE,remaining=if(ordinary)60 else 0,ownerId=ownerId,mode=selected)
    }
    fun advance(f:SportFlow):SportFlow {
        if(f.paused)return f
        return when(f.phase){
            SportPhase.SOURCE->if(f.currentMode==SportMode.ORDINARY)ordinary(f)else f.copy(phase=SportPhase.PLACEMENT)
            SportPhase.PLACEMENT->if(f.currentMode==SportMode.ORDINARY)ordinary(f)else if(f.checked)f.copy(phase=SportPhase.REST_CAL,remaining=5)else f
            SportPhase.REFERENCE_WAIT->if(f.currentMode==SportMode.ORDINARY)ordinary(f)else f.copy(phase=SportPhase.REFERENCE,remaining=4)
            SportPhase.WARMUP->f.copy(phase=SportPhase.ACTIVE,remaining=0)
            SportPhase.REST->f.copy(phase=SportPhase.ACTIVE,set=f.set+1,remaining=0,inputReps="",inputLoad="")
            SportPhase.TRANSITION->{
                if(f.index==f.plan.lastIndex)f.copy(phase=SportPhase.SUMMARY)
                else {
                    val next=f.copy(index=f.index+1,set=1,remaining=0,inputReps="",inputLoad="")
                    if(next.currentMode==SportMode.ORDINARY)ordinary(next)
                    else {val same=f.prepared==next.current.placement;next.copy(phase=if(same)SportPhase.REFERENCE_WAIT else SportPhase.PLACEMENT,checked=same,prepared=if(same)f.prepared else "")}
                }
            }
            else->f
        }
    }
    private fun ordinary(f:SportFlow)=f.copy(phase=SportPhase.WARMUP,checked=false,prepared="",remaining=60)
    fun check(f:SportFlow,value:Boolean)=if(f.phase==SportPhase.PLACEMENT&&f.currentMode==SportMode.DEMO)f.copy(checked=value)else f
    fun tick(f:SportFlow):SportFlow {
        if(f.paused)return f
        if(f.currentMode==SportMode.ORDINARY&&f.phase in preparation)return ordinary(f)
        return when(f.phase){
            SportPhase.REST_CAL->if(f.remaining>1)f.copy(remaining=f.remaining-1)else f.copy(phase=SportPhase.REFERENCE_WAIT,remaining=0,prepared=f.current.placement)
            SportPhase.REFERENCE->if(f.remaining>1)f.copy(remaining=f.remaining-1)else f.copy(phase=SportPhase.WARMUP,remaining=60)
            SportPhase.WARMUP->if(f.remaining>1)f.copy(remaining=f.remaining-1,seconds=f.seconds+1)else f.copy(phase=SportPhase.ACTIVE,remaining=0,seconds=f.seconds+1)
            SportPhase.REST->if(f.remaining>1)f.copy(remaining=f.remaining-1,seconds=f.seconds+1)else f.copy(phase=SportPhase.ACTIVE,set=f.set+1,remaining=0,seconds=f.seconds+1,inputReps="",inputLoad="")
            SportPhase.ACTIVE->f.copy(seconds=f.seconds+1)
            else->f
        }
    }
    fun input(f:SportFlow,reps:String,load:String)=if(f.phase==SportPhase.ACTIVE)f.copy(inputReps=reps.take(5),inputLoad=load.take(10))else f
    fun log(f:SportFlow,reps:Int,kg:Double):SportFlow {
        if(f.phase!=SportPhase.ACTIVE||f.paused||reps !in 1..100||!kg.isFinite()||kg !in 0.0..1000.0||f.logs.any{it.movementId==f.current.movement.id&&it.set==f.set})return f
        val m=f.current.movement
        // Match web: even zero-second rest remains a separate phase until the next tick/advance.
        val next=if(f.set<f.current.sets)SportPhase.REST else SportPhase.TRANSITION
        return f.copy(logs=f.logs+SportSetLog(m.id,m.name,f.set,reps,kg,m.name=="辅助引体向上",f.currentMode),phase=next,remaining=f.current.rest,inputReps="",inputLoad="")
    }
    fun skip(f:SportFlow,reason:String):SportFlow {
        if(f.phase in listOf(SportPhase.SOURCE,SportPhase.SUMMARY,SportPhase.TRANSITION)||reason.isBlank())return f
        val missing=(1..f.current.sets).filter{s->f.logs.none{it.movementId==f.current.movement.id&&it.set==s}&&f.skipped.none{it.movementId==f.current.movement.id&&it.set==s}}
        return f.copy(phase=SportPhase.TRANSITION,paused=false,skipped=f.skipped+missing.map{SportSkipped(f.current.movement.id,it,reason.trim())},inputReps="",inputLoad="")
    }
    private val preparation=listOf(SportPhase.SOURCE,SportPhase.PLACEMENT,SportPhase.REST_CAL,SportPhase.REFERENCE_WAIT,SportPhase.REFERENCE)
    fun pause(f:SportFlow)=f.copy(paused=true)
    fun resume(f:SportFlow)=f.copy(paused=false)
    fun background(f:SportFlow):SportFlow=when{
        f.currentMode==SportMode.ORDINARY&&f.phase in preparation->ordinary(f).copy(paused=true)
        f.phase in listOf(SportPhase.REST_CAL,SportPhase.REFERENCE)->f.copy(phase=SportPhase.PLACEMENT,checked=false,prepared="",remaining=0,paused=true)
        else->f.copy(paused=true)
    }
    fun end(f:SportFlow)=f.copy(phase=SportPhase.SUMMARY,paused=false)
    fun report(f:SportFlow,at:Long,feeling:String):SportReport? {
        if(f.phase!=SportPhase.SUMMARY||f.logs.isEmpty()&&f.skipped.isEmpty())return null
        val modes=f.plan.associate{it.movement.id to modeFor(it.movement,f.mode)}
        val source=if(modes.values.all{it==SportMode.ORDINARY})"ordinary"else if(modes.values.all{it==SportMode.DEMO})"demo"else "mixed"
        return SportReport(f.id,f.plan,f.origin,at,f.seconds,f.logs,f.skipped,feeling,source,ownerId=f.ownerId,movementModes=modes,emg=f.emg)
    }
    fun starter(catalog:List<SportMovement>,profile:SportProfile,area:String):List<SportDose>{
        val rows=catalog.filter{it.area==area&&profile.scene in it.scenes&&(profile.equipment==null||it.equipment in profile.equipment)&&(profile.level !in listOf("入门","新手")||it.difficulty!="进阶控制")}
        val limit=when{profile.minutes<=15->2;profile.minutes<=30->3;else->4}
        val selected=rows.distinctBy{it.group}.take(limit).toMutableList()
        rows.forEach{if(selected.size<limit&&it !in selected)selected+=it}
        return selected.map{SportDose(it,sets=if(profile.level in listOf("入门","新手"))2 else it.sets)}
    }
    fun estimatedMinutes(plan:List<SportDose>)=kotlin.math.ceil(plan.sumOf{it.sets*it.reps*4+maxOf(0,it.sets-1)*it.rest+60}/60.0).toInt()
}
data class SportMembership(val profileId:String,val gymId:String="demo-gym",val coachId:String="demo-coach",val plans:Boolean=true,val reports:Boolean=false,val active:Boolean=true)
data class SportAssignment(val id:String,val profileId:String,val gymId:String,val coachId:String,val version:Int,val plan:List<SportDose>,val status:String="待领取",val reportId:String?=null,val note:String="")
data class SportTemplate(val id:String,val name:String,val plan:List<SportDose>,val coach:Boolean=false)
object SportServiceRules {
    fun canPlan(m:SportMembership?,profileId:String)=m!=null&&m.active&&m.profileId==profileId&&m.plans&&m.gymId=="demo-gym"&&m.coachId=="demo-coach"
    fun canReview(m:SportMembership?,profileId:String)=m!=null&&m.active&&m.profileId==profileId&&m.reports&&m.gymId=="demo-gym"&&m.coachId=="demo-coach"
    fun receive(a:SportAssignment,m:SportMembership?):SportAssignment=if(m!=null&&a.status=="待领取"&&canPlan(m,a.profileId)&&a.gymId==m.gymId&&a.coachId==m.coachId)a.copy(status="已领取")else a
}
