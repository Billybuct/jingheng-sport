package com.myobalance.duo
import org.junit.Test
import org.junit.Assert.*
class SportSocialTest{
    private val profile=SportProfile("owner","A","新手","习惯","居家")
    private fun post(id:String="one",status:String="已发布",owner:String="owner",space:String="居家训练")=CirclePost(id,owner,"训练体会","认真记录","训练分享",status=status,space=space)
    @Test fun defaultsNeverInventCommunityOrMessages(){val s=SportState();assertTrue(SportSocialRules.visiblePosts(s,"发现","全部圈子","").isEmpty());assertTrue(SportSocialRules.messages(s).isEmpty());assertTrue(SportSocialRules.editorialMovements(emptyList()).isEmpty())
        val m=SportMovement("a","动作","肩部","中束","目标","观察","哑铃",listOf("居家"),"基础","控制",2,10,30,"v")
        val input=listOf(m,m.copy(id="b"),m.copy(id="c",area="核心"),m.copy(id="d",area="腿部"))
        val curated=SportSocialRules.editorialMovements(input)
        assertEquals(listOf("a","c","d","b"),curated.map{it.id});assertEquals(input.map{it.id}.toSet(),curated.map{it.id}.toSet())
    }
    @Test fun privatePostsOnlyVisibleToOwner(){val s=SportState(profile=profile,posts=listOf(post(status="审核中"),post("other","审核中","stranger")));assertEquals(listOf("one"),SportSocialRules.visiblePosts(s,"我的分享","全部圈子","").map{it.id});assertTrue(SportSocialRules.visiblePosts(s,"发现","全部圈子","").isEmpty())}
    @Test fun circlesOnlyFilterPublishedJoinedContent(){val s=SportState(profile=profile,posts=listOf(post(),post("two",space="力量训练")),joinedSpaces=setOf("居家训练"));assertEquals(listOf("one"),SportSocialRules.visiblePosts(s,"我的圈子","全部圈子","").map{it.id})}
    @Test fun subscriptionIsNotUserFollowing(){val s=SportState(profile=profile,posts=listOf(post().copy(subscribed=true),post("two")));assertEquals(1,SportSocialRules.visiblePosts(s,"已订阅","全部圈子","").size)}
    @Test fun searchDoesNotBypassPrivacy(){val s=SportState(profile=profile,posts=listOf(post(owner="stranger",status="审核中")));assertTrue(SportSocialRules.visiblePosts(s,"发现","全部圈子","认真").isEmpty())}
    @Test fun mediaNeverAllowsNetworkOrFileUris(){listOf("https://example.com/a.jpg","file:///tmp/a","content:/a","javascript:bad").forEach{assertFalse(SportSocialRules.validMedia(CircleMedia(it,"image")))};assertTrue(SportSocialRules.validMedia(CircleMedia("content://media/external/one","image")));assertFalse(SportSocialRules.validMedia(CircleMedia("content://media/one","html")))}
    @Test fun notificationIdsStableUntilMeaningfulStatusChanges(){val p=post(status="审核中");val s=SportState(profile=profile,posts=listOf(p));val a=SportSocialRules.messages(s).single();assertEquals(a.id,SportSocialRules.messages(s).single().id);assertNotEquals(a.id,SportSocialRules.messages(s.copy(posts=listOf(p.copy(status="已发布")))).single().id)}
    @Test fun notificationsNeverExposeAnotherOwner(){val s=SportState(profile=profile,posts=listOf(post(owner="stranger")));assertTrue(SportSocialRules.messages(s).isEmpty());assertTrue(SportSocialRules.editorialMovements(emptyList()).isEmpty())
        val m=SportMovement("a","动作","肩部","中束","目标","观察","哑铃",listOf("居家"),"基础","控制",2,10,30,"v")
        val input=listOf(m,m.copy(id="b"),m.copy(id="c",area="核心"),m.copy(id="d",area="腿部"))
        val curated=SportSocialRules.editorialMovements(input)
        assertEquals(listOf("a","c","d","b"),curated.map{it.id});assertEquals(input.map{it.id}.toSet(),curated.map{it.id}.toSet())
    }
}
