package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class PortalRulesTest {
    @Test fun roleHomesAreDistinct(){assertEquals(3,PortalRole.entries.map{PortalRules.home(it)}.toSet().size)}
    @Test fun patientCanOnlyReadSelf(){val s=PortalSession(PortalUser("A","A",PortalRole.PATIENT),false);assertTrue(PortalRules.mayReadPatient(s,"A",emptySet()));assertFalse(PortalRules.mayReadPatient(s,"B",setOf("B")))}
    @Test fun doctorNeedsExplicitAssignment(){val s=PortalSession(PortalUser("D","D",PortalRole.DOCTOR),false);assertTrue(PortalRules.mayReadPatient(s,"A",setOf("A")));assertFalse(PortalRules.mayReadPatient(s,"B",setOf("A")))}
    @Test fun administratorDoesNotGainClinicalScope(){assertFalse(PortalRules.mayReadPatient(PortalSession(PortalUser("M","M",PortalRole.ADMIN),false),"A",setOf("A")))}
    @Test fun productionRequiresHttps(){assertEquals("https://example.org/api",PortalRules.safeEndpoint(" https://example.org/api/ ",false));listOf("http://example.org","http://127.0.0.1","https://user:secret@example.org","https://example.org/?token=x","https://example.org/#x","file:///x").forEach{assertTrue(runCatching{PortalRules.safeEndpoint(it,false)}.isFailure)}}
    @Test fun debugCleartextIsPrivateAndCanonical(){listOf("localhost","127.0.0.1","10.0.2.2","10.8.0.4","172.16.0.5","172.31.255.254","192.168.1.2").forEach{assertEquals("http://$it:18765",PortalRules.safeEndpoint("http://$it:18765",true))};listOf("8.8.8.8","172.32.0.1","192.169.1.2","192.168.001.2").forEach{assertTrue(runCatching{PortalRules.safeEndpoint("http://$it",true)}.isFailure)};assertTrue(runCatching{PortalRules.safeEndpoint("http://10.0.2.2",false)}.isFailure)}
    @Test fun demoAndReviewCannotEnterTrends(){assertTrue(PortalRules.trendEligible("bridge",true,false));assertFalse(PortalRules.trendEligible("demo",true,false));assertFalse(PortalRules.trendEligible("bridge",false,false));assertFalse(PortalRules.trendEligible("bridge",true,true))}
    @Test fun invalidPercentagesNeverPlot(){listOf(Double.NaN,Double.POSITIVE_INFINITY,-1.0,101.0).forEach{assertFalse(PortalRules.validPercentage(it))};assertTrue(PortalRules.validPercentage(0.0));assertTrue(PortalRules.validPercentage(100.0))}
    @Test fun csvQuotesAndNeutralisesFormulas(){assertEquals("\"a,\"\"b\"\"\"",ExportRules.csvCell("a,\"b\""));assertEquals("\"'=1+1\"",ExportRules.csvCell("=1+1"));assertEquals("\"'  @SUM(A1)\"",ExportRules.csvCell("  @SUM(A1)"))}
}
