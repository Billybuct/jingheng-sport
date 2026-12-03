package com.myobalance.duo

import java.security.MessageDigest
import java.net.URI

data class SportInboxItem(val id:String,val category:String,val title:String,val body:String,val route:String)
object SportSocialRules{
    val spaces=listOf("训练交流","居家训练","新手入门","力量训练","饮食记录")
    fun editorialMovements(rows:List<SportMovement>):List<SportMovement>{
        val areas=rows.groupBy{it.area}.values.toList()
        return (0 until (areas.maxOfOrNull{it.size}?:0)).flatMap{i->areas.mapNotNull{it.getOrNull(i)}}
    }
    fun validMedia(m:CircleMedia)=runCatching{URI(m.uri).scheme=="content"&&URI(m.uri).authority?.isNotBlank()==true&&m.type in listOf("image","video")}.getOrDefault(false)
    private fun stamp(text:String)=MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString(""){"%02x".format(it)}
    fun messages(s:SportState):List<SportInboxItem>{
        val owner=s.profile?.id?:return emptyList()
        val tasks=s.assignments.filter{it.profileId==owner}.map{a->
            SportInboxItem("plan:${a.id}:${a.status}","教练安排","训练单 V${a.version} · ${a.status}",a.note.ifBlank{"预览计划后再领取，不会自动开始训练。"},"today")
        }
        val reviews=s.reports.filter{it.ownerId==owner&&!it.coachReview.isNullOrBlank()}.map{r->
            SportInboxItem("review:${r.id}:${stamp(r.coachReview!!)}","复盘反馈","收到本机教练复盘",r.coachReview,"report/${r.id}")
        }
        val moderation=s.posts.filter{it.owner==owner}.flatMap{p->
            val post=SportInboxItem("post:${p.id}:${p.status}:${stamp(p.reason)}","圈子通知","你的分享 · ${p.status}",p.title+if(p.reason.isBlank())""else"\n${p.reason}","community?post=${p.id}")
            listOf(post)+p.comments.filter{it.status!="审核中"}.map{c->SportInboxItem("reply:${c.id}:${c.status}:${stamp(c.reason)}","圈子通知","回复审核 · ${c.status}",c.body,"community?post=${p.id}")}
        }
        return tasks+reviews+moderation
    }
    fun visiblePosts(s:SportState,filter:String,space:String,query:String):List<CirclePost> = s.posts.filter{p->
        val accessible=p.status=="已发布"||p.owner==s.profile?.id
        accessible&&(space=="全部圈子"||p.space==space)&&
        (query.isBlank()||p.title.contains(query,true)||p.body.contains(query,true))&&when(filter){
            "我的分享"->p.owner==s.profile?.id
            "已订阅"->p.subscribed&&p.status=="已发布"
            "我的圈子"->p.space in s.joinedSpaces&&p.status=="已发布"
            else->p.status=="已发布"
        }
    }
}
