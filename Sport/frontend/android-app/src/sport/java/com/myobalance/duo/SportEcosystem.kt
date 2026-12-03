package com.myobalance.duo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable fun FeedHeading(title:String,subtitle:String){
    Text(title,style=MaterialTheme.typography.headlineMedium)
    Text(subtitle,style=MaterialTheme.typography.bodySmall,color=SportMuted)
}
@Composable fun EmptyFeed(title:String,body:String,action:String,click:()->Unit){
    Surface(color=Color(0xFFEAF0E8),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            SportIcon("community",Modifier.size(30.dp),SportColors.accent);Heading(title);Copy(body);Link(action,click)
        }
    }
}
@Composable fun <T> EditorialGrid(items:List<T>,card:@Composable (T)->Unit){
    val font=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()){
        if(maxWidth<320.dp||font>1.25f)Column(verticalArrangement=Arrangement.spacedBy(12.dp)){items.forEach{card(it)}}
        else Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            listOf(0,1).forEach{col->Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)){items.filterIndexed{i,_->i%2==col}.forEach{card(it)}}}
        }
    }
}
@Composable fun MovementEditorial(m:SportMovement,content:SportContent,saved:Boolean,open:()->Unit,bookmark:()->Unit){
    Surface(color=Color.White,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){
        Column{
            Box(Modifier.fillMaxWidth().clickable(onClick=open)){
                SportMotion(content.poses[m.id],m.name,true,116.dp,false,false)
                Text("路径示意",style=MaterialTheme.typography.labelSmall,color=SportMuted,modifier=Modifier.padding(9.dp))
            }
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(m.name,style=MaterialTheme.typography.titleMedium)
                Text("${m.area} · ${m.equipment}",style=MaterialTheme.typography.bodySmall,color=SportMuted)
                Text("项目教学草案 · 待专业复核",style=MaterialTheme.typography.labelSmall,color=SportMuted)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(onClick=open,contentPadding=PaddingValues(0.dp)){Text("查看教学",style=MaterialTheme.typography.labelMedium)}
                    IconButton(onClick=bookmark,modifier=Modifier.testTag("bookmark-${m.id}")){
                        SportIcon(if(saved)"bookmark-filled"else"bookmark",Modifier.size(20.dp),SportColors.accent,if(saved)"取消收藏 ${m.name}"else"收藏 ${m.name}")
                    }
                }
            }
        }
    }
}
@Composable fun SportDiscover(s:SportState,model:SportModel,go:(String)->Unit){
    var query by rememberSaveable{mutableStateOf("")};var filter by rememberSaveable{mutableStateOf("精选教学")}
    var limit by rememberSaveable(query,filter){mutableIntStateOf(12)}
    val rows=SportSocialRules.editorialMovements(model.catalog).filter{(query.isBlank()||it.name.contains(query)||it.area.contains(query)||it.equipment.contains(query))&&when(filter){"居家"->"居家" in it.scenes;"健身房"->"健身房" in it.scenes;"已收藏"->it.id in s.savedMoves;else->true}}
    Page{
        FeedHeading("发现，让训练有方向","动作教学 / 训练灵感 / 饮食记录")
        if(s.flow!=null)Surface(color=SportColors.dark,contentColor=Color.White,shape=RoundedCornerShape(16.dp)){
            Row(Modifier.fillMaxWidth().clickable{go("workout")}.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                SportIcon("play",Modifier.size(22.dp),SportColors.bright)
                Column(Modifier.weight(1f)){Text(if(s.flow.phase==SportPhase.SUMMARY)"继续未保存复盘"else"继续未结束训练",style=MaterialTheme.typography.titleSmall);Text(s.flow.current.movement.name,style=MaterialTheme.typography.bodySmall,color=Color(0xFFCBDCCB))}
                SportIcon("chevron",Modifier.size(18.dp))
            }
        }
        if(s.profile==null)Panel{Heading("先建立自己的训练档案");Copy("确认经验、目标与场景，不用设备也能训练。");Action("完成个人建档"){go("profile")}}
        Field("搜索动作、部位或器械",query,{query=it})
        Choices(listOf("精选教学","居家","健身房","已收藏"),filter){filter=it}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Surface(onClick={go("today")},shape=RoundedCornerShape(14.dp),color=Color(0xFFE1EBDE),modifier=Modifier.weight(1f)){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){SportIcon("training",color=SportColors.accent);Text("安排今天",style=MaterialTheme.typography.titleSmall);Text("选择动作与训练量",style=MaterialTheme.typography.labelSmall,color=SportMuted)}
            }
            Surface(onClick={go("nutrition")},shape=RoundedCornerShape(14.dp),color=Color(0xFFF3EBDD),modifier=Modifier.weight(1f)){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){SportIcon("nutrition",color=Color(0xFF9C7752));Text("吃得有数",style=MaterialTheme.typography.titleSmall);Text("参考餐盘与实际记录",style=MaterialTheme.typography.labelSmall,color=SportMuted)}
            }
        }
        Text(if(query.isBlank())"从动作开始，找到训练灵感"else"找到 ${rows.size} 个动作",style=MaterialTheme.typography.titleMedium)
        if(rows.isEmpty())EmptyFeed("暂时没有匹配内容","换一个关键词；收藏只保存教学入口，不会更改训练单。","浏览动作库"){go("catalog/personal")}
        EditorialGrid(rows.take(limit)){m->MovementEditorial(m,model.content,m.id in s.savedMoves,{go("movement/personal/${m.id}")},{model.bookmark(m.id)})}
        if(rows.size>limit)Link("显示更多教学（还有${rows.size-limit}项）"){limit+=12}
        Link("浏览全部72个动作"){go("catalog/personal")}
        Panel{SportMenuRow("community","去圈子交流","看看自己的训练分享与讨论"){go("community")}}
        Text("内容按部位轮换与筛选展示，不是个性化推荐排名。当前为本机预览。",style=MaterialTheme.typography.bodySmall,color=SportMuted)
    }
}
@Composable fun SportCollections(s:SportState,model:SportModel,go:(String)->Unit){
    Page{
        FeedHeading("我的收藏","收藏教学 ≠ 加入训练单")
    val rows=SportSocialRules.editorialMovements(model.catalog).filter{it.id in s.savedMoves}
        if(rows.isEmpty())EmptyFeed("把想练的动作先留下","可以从发现页或动作详情收藏，之后再决定组次与休息。","去发现动作"){go("discover")}
        EditorialGrid(rows){m->MovementEditorial(m,model.content,true,{go("movement/personal/${m.id}")},{model.bookmark(m.id)})}
        Link("查看常用训练单"){go("templates/personal")}
    }
}
@Composable fun SportMessages(s:SportState,model:SportModel,go:(String)->Unit){
    var filter by rememberSaveable{mutableStateOf("全部")}
    val messages=SportSocialRules.messages(s);val unread=messages.count{it.id !in s.readMessages}
    Page{
        FeedHeading("训练之外，也有回应","本机通知 · ${unread} 条未读")
        Link("全部标为已读"){model.readAllMessages()}
        Choices(listOf("全部","教练安排","复盘反馈","圈子通知"),filter){filter=it}
        val rows=messages.filter{filter=="全部"||it.category==filter}
        if(rows.isEmpty())EmptyFeed("暂时没有新消息","这里展示真实产生的计划、复盘和圈子审核状态。尚未接入云推送和跨用户私信。","回到训练"){go("today")}
        rows.forEach{item->Surface(color=Color.White,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    if(item.id !in s.readMessages)Box(Modifier.size(7.dp).background(SportColors.accent,RoundedCornerShape(4.dp)))
                    Text(item.category,style=MaterialTheme.typography.labelSmall,color=SportMuted)
                }
                Heading(item.title);Copy(item.body)
                Link("查看详情"){if(model.readMessage(item.id))go(item.route)}
            }
        }}
    }
}
