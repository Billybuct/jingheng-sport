package com.myobalance.duo

enum class PortalRole { PATIENT, DOCTOR, ADMIN }
data class PortalUser(val id:String,val name:String,val role:PortalRole)
data class PortalSession(val user:PortalUser,val demo:Boolean)
object PortalRules {
    fun home(role:PortalRole)=when(role){PortalRole.PATIENT->"patient";PortalRole.DOCTOR->"doctor";PortalRole.ADMIN->"admin"}
    fun mayReadPatient(session:PortalSession,patientId:String,assigned:Set<String>)=
        when(session.user.role){PortalRole.PATIENT->session.user.id==patientId;PortalRole.DOCTOR->patientId in assigned;PortalRole.ADMIN->false}
    fun safeEndpoint(value:String,debug:Boolean):String {
        val uri=java.net.URI(value.trim());require(uri.userInfo==null&&uri.query==null&&uri.fragment==null&&uri.host!=null)
        require(uri.scheme=="https"||(debug&&uri.scheme=="http"&&debugPrivateHost(uri.host)))
        return value.trim().trimEnd('/')
    }
    private fun debugPrivateHost(host:String):Boolean {
        if(host.equals("localhost",true))return true
        val parts=host.split('.');if(parts.size!=4)return false
        val octets=parts.map{part->if(!part.matches(Regex("0|[1-9][0-9]{0,2}")))return false;part.toInt().takeIf{it in 0..255}?:return false}
        return octets[0]==10||octets[0]==127||(octets[0]==172&&octets[1] in 16..31)||(octets[0]==192&&octets[1]==168)
    }
    fun trendEligible(source:String,valid:Boolean,needsReview:Boolean)=source=="bridge"&&valid&&!needsReview
    fun validPercentage(value:Double)=value.isFinite()&&value in 0.0..100.0
}
object ExportRules {
    // Quoting alone does not stop spreadsheet formula execution in patient-authored text.
    fun csvCell(value:String):String {val safe=if(value.trimStart().firstOrNull() in listOf('=','+','-','@'))"'$value"else value;return "\"${safe.replace("\"","\"\"")}\""}
}
