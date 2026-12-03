package com.myobalance.duo

enum class RehabMode(val label:String,val ch1:String,val ch2:String,val metric:String) {
    BILATERAL_BICEPS("左右肱二头肌","左侧肱二头肌","右侧肱二头肌","左右对称性"),
    BILATERAL_TRICEPS("左右肱三头肌","左侧肱三头肌","右侧肱三头肌","左右对称性"),
    LEFT_PAIR("左侧上肢","左侧肱二头肌","左侧肱三头肌","共同收缩趋势"),
    RIGHT_PAIR("右侧上肢","右侧肱二头肌","右侧肱三头肌","共同收缩趋势")
}
data class RehabPatient(val id:String,val name:String,val side:String)
val demoPatients=listOf(RehabPatient("REHAB-DEMO-A","体验患者A","左侧"),RehabPatient("REHAB-DEMO-B","体验患者B","右侧"))
data class RehabStage(val title:String,val minutes:Int,val target:String,val instruction:String)
val rehabTemplate=listOf(
    RehabStage("训练准备",1,"确认检查","确认方案、电极和训练前感受。"),
    RehabStage("轻柔激活熟悉",2,"按方案熟悉动作","真实训练的活动范围和强度由专业人员确认。"),
    RehabStage("第一组目标训练",3,"按医生方案执行","保持动作稳定，出现不适及时停止。"),
    RehabStage("组间休息",1,"放松休息","放松目标位置，避免牵拉导线。"),
    RehabStage("第二组目标训练",3,"继续方案内容","根据医生审核的目标继续练习。"),
    RehabStage("功能动作衔接",1,"按方案进行","仅在专业人员允许的范围内完成。"),
    RehabStage("放松与结束",1,"记录训练后感受","结束观察，补充训练后疼痛记录。")
)
data class RehabPlan(val patientId:String,val version:Int=1,val duration:Int=12,val frequency:Int=3,val totalSessions:Int=12,
    val stages:List<RehabStage> = rehabTemplate,val approved:Boolean=true,val note:String="本机演示模板，非个人医疗处方") {
    fun valid()=patientId in demoPatients.map{it.id}&&duration in 1..120&&frequency in 1..7&&totalSessions in 1..365&&
        stages.isNotEmpty()&&stages.all{it.minutes in 1..60&&it.title.isNotBlank()&&it.target.isNotBlank()&&it.instruction.isNotBlank()}&&stages.sumOf{it.minutes}==duration
}
enum class RehabCalibration { NONE,REST,REFERENCE_WAIT,REFERENCE,READY }
data class RehabEvent(val name:String,val seconds:Int)
data class RehabFlow(val id:String,val patientId:String,val plan:RehabPlan,val mode:RehabMode,val painBefore:Int?,
    val step:Int=0,val checked:Boolean=false,val calibration:RehabCalibration=RehabCalibration.NONE,val remaining:Int=0,
    val active:Boolean=false,val seconds:Int=0,val stageIndex:Int=0,val stageSeconds:Int=0,
    val skippedStages:List<Int> = emptyList(),val events:List<RehabEvent> = emptyList())
data class RehabReport(val id:String,val patientId:String,val mode:RehabMode,val plan:RehabPlan,val at:Long,
    val seconds:Int,val painBefore:Int?,val painAfter:Int?,val events:List<RehabEvent>,val skippedStages:List<Int>,
    val source:String="demo",val review:String?=null,val symmetry:Double?=null,val coContraction:Double?=null,
    val valid:Boolean=false,val needsReview:Boolean=true) {
    // No real acquisition/algorithm pipeline in phase one. Never infer validity from duration.
    fun eligibleForTrend()=false
}
object RehabRules {
    fun begin(id:String,plan:RehabPlan,mode:RehabMode,pain:Int?):RehabFlow {
        require(plan.valid()&&plan.approved);require(pain==null||pain in 0..10)
        return RehabFlow(id,plan.patientId,plan.copy(stages=plan.stages.map{it.copy()}),mode,pain)
    }
    fun confirm(f:RehabFlow)=if(f.step==0)f.copy(step=1)else f
    fun check(f:RehabFlow,value:Boolean)=if(f.step==1)f.copy(checked=value)else f
    fun rest(f:RehabFlow)=if(f.step==1&&f.checked)f.copy(step=2,calibration=RehabCalibration.REST,remaining=5)else f
    fun reference(f:RehabFlow)=if(f.step==2&&f.calibration==RehabCalibration.REFERENCE_WAIT)f.copy(calibration=RehabCalibration.REFERENCE,remaining=4)else f
    fun start(f:RehabFlow)=if(f.step==2&&f.calibration==RehabCalibration.READY)f.copy(step=3,active=true,events=f.events+RehabEvent("开始演示训练",f.seconds))else f
    fun pause(f:RehabFlow)=if(f.step==3&&f.active)f.copy(active=false,events=f.events+RehabEvent("暂停",f.seconds))else f
    fun resume(f:RehabFlow)=if(f.step==3&&!f.active)f.copy(active=true,events=f.events+RehabEvent("恢复",f.seconds))else f
    fun tick(f:RehabFlow):RehabFlow {
        if(f.step==2&&f.calibration in listOf(RehabCalibration.REST,RehabCalibration.REFERENCE)) {
            val left=(f.remaining-1).coerceAtLeast(0)
            return f.copy(remaining=left,calibration=if(left>0)f.calibration else if(f.calibration==RehabCalibration.REST)RehabCalibration.REFERENCE_WAIT else RehabCalibration.READY)
        }
        if(f.step!=3||!f.active)return f
        val seconds=f.seconds+1;val stage=f.stageSeconds+1
        return if(stage>=f.plan.stages[f.stageIndex].minutes*60) {
            if(f.stageIndex==f.plan.stages.lastIndex)f.copy(active=false,seconds=seconds,stageSeconds=stage,step=4,events=f.events+RehabEvent("方案阶段完成",seconds))
            else f.copy(seconds=seconds,stageSeconds=0,stageIndex=f.stageIndex+1,events=f.events+RehabEvent("阶段完成：${f.plan.stages[f.stageIndex].title}",seconds))
        } else f.copy(seconds=seconds,stageSeconds=stage)
    }
    fun skipStage(f:RehabFlow):RehabFlow {
        if(f.step!=3)return f
        val end=f.stageIndex==f.plan.stages.lastIndex
        return f.copy(step=if(end)4 else 3,active=if(end)false else f.active,stageIndex=if(end)f.stageIndex else f.stageIndex+1,
            stageSeconds=0,skippedStages=(f.skippedStages+f.stageIndex).distinct(),events=f.events+RehabEvent("演示跳过阶段（不补计时长）",f.seconds))
    }
    fun end(f:RehabFlow)=if(f.step in 0..3)f.copy(step=4,active=false,events=f.events+RehabEvent(if(f.step==3)"提前结束"else "取消准备",f.seconds))else f
    fun report(f:RehabFlow,painAfter:Int?,at:Long):RehabReport? {
        if(f.step!=4||f.seconds<1||painAfter!=null&&painAfter !in 0..10)return null
        return RehabReport(f.id,f.patientId,f.mode,f.plan,at,f.seconds,f.painBefore,painAfter,f.events,f.skippedStages)
    }
    fun canReview(patientId:String,report:RehabReport)=patientId==report.patientId&&patientId in demoPatients.map{it.id}
}
