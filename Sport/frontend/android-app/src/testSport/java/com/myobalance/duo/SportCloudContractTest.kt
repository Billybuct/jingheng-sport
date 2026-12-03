package com.myobalance.duo

import org.junit.Assert.*
import org.junit.Test

class SportCloudContractTest {
    private val movement=SportMovement("m1","测试动作","肩部","前束","目标肌","观察肌","哑铃",listOf("居家"),"基础","稳定完成",2,10,30,"1")
    private val dose=SportDose(movement)

    @Test fun ownerMigrationChangesEveryOwnedReferenceAndKeepsForeignPost() {
        val local="sport-local";val user="ATH-100"
        val flow=SportRules.begin("flow",listOf(dose),ownerId=local)
        val report=SportReport("report",listOf(dose),SportOrigin(),1,1,emptyList(),listOf(SportSkipped("m1",1,"测试")),"",ownerId=local)
        val source=SportState(
            profile=SportProfile(local,"训练者","新手","建立训练习惯","居家"),flow=flow,reports=listOf(report),
            membership=SportMembership(local),assignments=listOf(SportAssignment("a",local,"gym","coach",1,listOf(dose))),
            posts=listOf(CirclePost("mine",local,"标题","正文","训练分享"),CirclePost("other","OTHER","标题","正文","训练分享")),
        )
        val migrated=SportOwnerMigration.migrate(source,user)!!
        assertEquals(user,migrated.profile!!.id);assertEquals(user,migrated.flow!!.ownerId)
        assertEquals(user,migrated.reports.single().ownerId);assertEquals(user,migrated.membership!!.profileId)
        assertEquals(user,migrated.assignments.single().profileId);assertEquals(user,migrated.posts.first().owner)
        assertEquals("OTHER",migrated.posts.last().owner)
    }

    @Test fun ownerMigrationRejectsCrossAccountClinicalState() {
        val profile=SportProfile("OLD","训练者","新手","目标","居家")
        assertNull(SportOwnerMigration.migrate(SportState(profile=profile),"NEW"))
        assertNull(SportOwnerMigration.migrate(SportState(profile=profile.copy(id="sport-local"),reports=listOf(SportReport("r",listOf(dose),SportOrigin(),1,1,emptyList(),emptyList(),"",ownerId="OTHER"))),"NEW"))
        assertNull(SportOwnerMigration.migrate(SportState(profile=profile.copy(id="sport-local"),membership=SportMembership("OTHER")),"NEW"))
    }

    @Test fun endpointPolicyRequiresHttpsExceptPrivateDebugHosts() {
        assertEquals("https://sport.example.test",SportEndpointPolicy.normalize("https://sport.example.test/",false))
        assertEquals("http://192.168.1.20:18765",SportEndpointPolicy.normalize("http://192.168.1.20:18765",true))
        assertEquals("http://10.0.2.2:18765",SportEndpointPolicy.normalize("http://10.0.2.2:18765",true))
        assertThrows(IllegalArgumentException::class.java){SportEndpointPolicy.normalize("http://example.com",true)}
        assertThrows(IllegalArgumentException::class.java){SportEndpointPolicy.normalize("http://192.168.1.20:18765",false)}
        assertThrows(IllegalArgumentException::class.java){SportEndpointPolicy.normalize("https://user:secret@example.com",false)}
        assertThrows(IllegalArgumentException::class.java){SportEndpointPolicy.normalize("https://example.com/v1?token=secret",false)}
    }

    @Test fun retiredBundledEndpointMigratesOnAppUpgrade() {
        val bundled="https://new.example.test"
        assertEquals(bundled,SportEndpointMigration.choose(null,bundled))
        assertEquals(bundled,SportEndpointMigration.choose("https://api.yangzihao-treehole.cn",bundled))
        assertEquals(bundled,SportEndpointMigration.choose("https://api.yangzihao-treehole.cn/",bundled))
        assertEquals("https://custom.example.test",SportEndpointMigration.choose("https://custom.example.test",bundled))
    }

    @Test fun endpointMustIdentifyReadySportApiBeforeLogin() {
        assertTrue(SportApiContract.isReady("ok","sport-api","ready"))
        assertFalse(SportApiContract.isReady("ok","website","ready"))
        assertFalse(SportApiContract.isReady("ok","sport-api","unavailable"))
        assertFalse(SportApiContract.isReady(null,null,null))
    }
}
