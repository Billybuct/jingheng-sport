package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class DeviceControlGuardTest {
    @Test fun pageChangeRejectsLateCalibrationUntilANewerSportSession(){
        val boundary=CalibrationBoundary()
        assertTrue(boundary.accepts(4))
        boundary.changingPage(4)
        assertFalse(boundary.accepts(4))
        boundary.page("menu",4)
        assertFalse(boundary.accepts(4))
        boundary.changingPage(4,startsSport=true)
        assertTrue(boundary.accepts(5))
        assertFalse(boundary.accepts(4))
    }
    @Test fun unknownEpochLateCalibrationIsRememberedWithoutBlockingTheNextAttempt(){
        val boundary=CalibrationBoundary()
        boundary.changingPage(null)
        assertFalse(boundary.accepts(7))
        boundary.page("menu",null)
        assertFalse(boundary.accepts(7))
        boundary.changingPage(null,startsSport=true)
        assertTrue(boundary.accepts(8))
        boundary.clear()
        assertTrue(boundary.accepts(1))
    }
    @Test fun physicalMenuAndCalibrationFailureRevokeTheOldEpoch(){
        val boundary=CalibrationBoundary()
        boundary.page("menu",9)
        assertFalse(boundary.accepts(9))
        assertTrue(boundary.accepts(10))
        boundary.revoke(10)
        assertFalse(boundary.accepts(10))
        assertFalse(boundary.accepts(-1))
        assertFalse(boundary.accepts(4294967296))
        boundary.page("sport",11)
        assertTrue(boundary.accepts(11))
    }
    @Test fun pendingNavigationCannotCrossADeviceBootChange(){
        assertTrue(DeviceControlGuard.sameControlIdentity("0011223344556677","0011223344556677"))
        assertTrue(DeviceControlGuard.sameControlIdentity(null,null))
        assertFalse(DeviceControlGuard.sameControlIdentity("0011223344556677","8899aabbccddeeff"))
        assertFalse(DeviceControlGuard.sameControlIdentity(null,"0011223344556677"))
    }
    @Test fun leavingSportInvalidatesItsSamplesButEcgPollingPreservesEcg(){
        assertTrue(DeviceControlGuard.invalidatesSamples("menu","F"))
        assertTrue(DeviceControlGuard.invalidatesSamples("conn","E"))
        assertTrue(DeviceControlGuard.invalidatesSamples("ecg","F"))
        assertFalse(DeviceControlGuard.invalidatesSamples("ecg","E"))
        assertFalse(DeviceControlGuard.invalidatesSamples("sport","F"))
    }
    @Test fun rawKeysCannotInterleaveWithAnOutstandingNavigation(){
        assertFalse(DeviceControlGuard.userCommandAllowed(true))
        assertTrue(DeviceControlGuard.userCommandAllowed(false))
    }
    @Test fun modernCalibrationRetryRequiresTheActualFailurePhase(){
        assertTrue(DeviceControlGuard.canRetry(true,5,false))
        assertFalse(DeviceControlGuard.canRetry(true,0,true))
        assertFalse(DeviceControlGuard.canRetry(true,6,true))
        assertTrue(DeviceControlGuard.canRetry(false,null,true))
    }
    @Test fun commandRejectionInvalidatesOutstandingConfirmation(){
        assertTrue(DeviceControlGuard.commandUnchanged(4,4))
        assertFalse(DeviceControlGuard.commandUnchanged(4,5))
    }
    @Test fun sameLiveConnectionMayContinue(){assertTrue(DeviceControlGuard.sameLink(7,7,true))}
    @Test fun disconnectedOrReplacedConnectionMustStop(){
        assertFalse(DeviceControlGuard.sameLink(7,8,true))
        assertFalse(DeviceControlGuard.sameLink(7,7,false))
    }
    @Test fun onlyANewerBoardRevisionCanConfirmACommand(){
        assertTrue(DeviceControlGuard.freshBoard(7,7,true,12,13))
        assertFalse(DeviceControlGuard.freshBoard(7,7,true,12,12))
        assertFalse(DeviceControlGuard.freshBoard(7,8,true,12,13))
        assertFalse(DeviceControlGuard.freshBoard(7,7,false,12,13))
    }
    @Test fun calibrationCannotCrossBootsOrRegressEpoch(){
        assertTrue(DeviceControlGuard.sameDeviceSession("0011223344556677",4,"0011223344556677",4))
        assertTrue(DeviceControlGuard.sameDeviceSession("0011223344556677",4,"0011223344556677",5))
        assertFalse(DeviceControlGuard.sameDeviceSession("0011223344556677",4,"0011223344556677",3))
        assertFalse(DeviceControlGuard.sameDeviceSession("0011223344556677",4,"8899aabbccddeeff",4))
    }
    @Test fun identityIsRequiredBeforeAcceptingTheFirstCalibration(){
        assertTrue(DeviceControlGuard.sameDeviceSession("0011223344556677",null,"0011223344556677",1))
        assertFalse(DeviceControlGuard.sameDeviceSession(null,null,"0011223344556677",1))
    }
}
