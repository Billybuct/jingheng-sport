package com.myobalance.duo

internal class CalibrationBoundary {
    private var rejectedThrough:Long?=null
    private var awaitingPage=false
    fun clear(){rejectedThrough=null;awaitingPage=false}
    fun changingPage(epoch:Long?,startsSport:Boolean=false){revoke(epoch);awaitingPage=!startsSport}
    fun page(page:String,epoch:Long?){if(page!="sport")revoke(epoch);awaitingPage=false}
    fun revoke(epoch:Long?){
        if(epoch!=null&&epoch in 0..0xffff_ffffL)rejectedThrough=maxOf(rejectedThrough?:epoch,epoch)
    }
    fun accepts(epoch:Long):Boolean {
        if(epoch !in 0..0xffff_ffffL)return false
        if(awaitingPage){revoke(epoch);return false}
        return rejectedThrough?.let{epoch>it}?:true
    }
}

internal object DeviceControlGuard {
    fun sameControlIdentity(expectedBoot:String?,currentBoot:String?):Boolean=expectedBoot==currentBoot
    fun invalidatesSamples(page:String,family:String):Boolean=
        page=="menu"||page=="conn"||(page=="ecg"&&family!="E")
    fun userCommandAllowed(controlBusy:Boolean):Boolean=!controlBusy
    fun canRetry(modern:Boolean,phase:Int?,legacyNotice:Boolean):Boolean=if(modern)phase==5 else legacyNotice
    fun commandUnchanged(expected:Long,current:Long):Boolean=expected==current
    fun sameLink(expected:Long,current:Long,connected:Boolean):Boolean=
        connected&&expected>0&&expected==current
    fun freshBoard(expected:Long,current:Long,connected:Boolean,after:Long,revision:Long):Boolean=
        sameLink(expected,current,connected)&&revision>after
    fun sameDeviceSession(currentBoot:String?,currentEpoch:Long?,boot:String,epoch:Long):Boolean=
        currentBoot!=null&&boot.isNotEmpty()&&currentBoot==boot&&epoch in 0..0xffff_ffffL&&
            (currentEpoch==null||epoch>=currentEpoch)
}
