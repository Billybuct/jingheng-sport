package com.myobalance.duo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The approved visual system. No device, account or training rules live here.
private val VInk=Color(0xFF253331)
private val VMuted=Color(0xFF576A65)
private val VTeal=Color(0xFF176F64)
private val VLine=Color(0xFFE3EAE7)

@Composable fun PortalVisualTheme(content:@Composable ()->Unit){
    val factor=if(LocalElder.current)1.25f else 1f
    fun style(size:Int,weight:FontWeight=FontWeight.Normal)=TextStyle(fontFamily=FontFamily.SansSerif,fontSize=(size*factor).sp,lineHeight=(size*factor*1.45f).sp,fontWeight=weight)
    MaterialTheme(colorScheme=lightColorScheme(primary=VTeal,onPrimary=Color.White,primaryContainer=Color(0xFFE4F2EC),onPrimaryContainer=VTeal,secondary=VTeal,onSecondary=Color.White,background=Color(0xFFF6F8F7),surface=Color.White,onBackground=VInk,onSurface=VInk,onSurfaceVariant=VMuted,outline=Color(0xFF9AAEA5),outlineVariant=VLine,secondaryContainer=Color(0xFFE4F2EC),onSecondaryContainer=VTeal,surfaceTint=VTeal,surfaceContainerLowest=Color.White,surfaceContainerLow=Color.White,surfaceContainer=Color.White,surfaceContainerHigh=Color.White,surfaceContainerHighest=Color(0xFFEAF0ED),surfaceVariant=Color(0xFFEAF0ED)),
        typography=Typography(displayLarge=style(38,FontWeight.Medium),headlineLarge=style(24,FontWeight.Medium),titleLarge=style(18,FontWeight.Medium),titleMedium=style(16,FontWeight.Medium),bodyLarge=style(15),bodyMedium=style(14),bodySmall=style(13),labelLarge=style(15,FontWeight.Medium),labelMedium=style(12,FontWeight.Medium),labelSmall=style(12)),content=content)
}

@Composable fun VPage(tag:String,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxSize().testTag(tag).verticalScroll(rememberScrollState()).imePadding().padding(horizontal=24.dp).padding(top=20.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(18.dp),content=content)
}
@Composable fun VBrand(){Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Image(painterResource(R.drawable.ic_duo),null,Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
    Column{Text("肌衡 Duo",style=MaterialTheme.typography.titleMedium);Text("MyoBalance Duo",style=MaterialTheme.typography.bodySmall,color=VMuted)}
}}
@Composable fun VRoleSelector(role:String,change:(String)->Unit){
    Row(Modifier.fillMaxWidth().background(Color(0xFFEAF0ED),RoundedCornerShape(12.dp)).padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        PortalRole.entries.forEach{r->val active=role==r.name
            Surface(onClick={change(r.name)},modifier=Modifier.weight(1f).heightIn(min=48.dp).testTag("role-${r.name}").semantics{selected=active},shape=RoundedCornerShape(9.dp),color=if(active)Color.White else Color.Transparent,contentColor=if(active)VTeal else VMuted,shadowElevation=if(active)1.dp else 0.dp){Box(Modifier.padding(horizontal=4.dp,vertical=10.dp),contentAlignment=Alignment.Center){Text(pc(r.name.lowercase()),style=MaterialTheme.typography.bodyMedium)}}
        }
    }
}
@Composable fun VPrimary(text:String,tag:String,enabled:Boolean=true,onClick:()->Unit){
    Button(onClick=onClick,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=if(LocalElder.current)60.dp else 52.dp).testTag(tag),shape=RoundedCornerShape(14.dp),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFE9A36E),contentColor=Color(0xFF352210)),contentPadding=PaddingValues(14.dp)){Text(text,style=MaterialTheme.typography.labelLarge)}
}
@Composable fun VCard(content:@Composable ColumnScope.()->Unit){Surface(shape=RoundedCornerShape(20.dp),color=Color.White,border=BorderStroke(1.dp,VLine),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)}}
@Composable fun VQuickLink(text:String,tag:String,enabled:Boolean=true,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=if(LocalElder.current)60.dp else 52.dp).clickable(enabled=enabled,role=Role.Button,onClick=onClick).testTag(tag).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){Text(text,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=if(enabled)VInk else VMuted.copy(alpha=.6f));Text("›",style=MaterialTheme.typography.titleLarge,color=if(enabled)VMuted else VMuted.copy(alpha=.6f))}
}
@Composable fun VChoice(text:String,active:Boolean,tag:String="choice",onClick:()->Unit){
    Surface(onClick=onClick,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).testTag(tag).semantics{selected=active},shape=RoundedCornerShape(10.dp),color=if(active)Color(0xFFEAF5EF)else Color.White,border=BorderStroke(1.dp,if(active)VTeal else VLine)){
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){Text(text,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge,color=if(active)VTeal else VInk);if(active)Text("✓",color=VTeal)}
    }
}
@Composable fun VSectionHeader(identity:String,status:String,showBack:Boolean,deviceEnabled:Boolean,receiving:Boolean,onBack:()->Unit,onDevice:()->Unit,onLogout:()->Unit){
    val expanded=LocalElder.current||LocalDensity.current.fontScale>1.2f
    Surface(color=Color.White){Column(Modifier.statusBarsPadding().padding(horizontal=16.dp,vertical=6.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            if(showBack)TextButton(onClick=onBack,modifier=Modifier.heightIn(min=48.dp).testTag("header-back"),contentPadding=PaddingValues(horizontal=8.dp)){Text(pc("back"),style=MaterialTheme.typography.bodyMedium)}
            if(expanded)Spacer(Modifier.weight(1f))else Column(Modifier.weight(1f).padding(horizontal=8.dp)){Text("肌衡 Duo",style=MaterialTheme.typography.titleMedium);Text(identity,style=MaterialTheme.typography.bodySmall,color=VMuted,maxLines=2,overflow=TextOverflow.Ellipsis)}
            TextButton(onClick=onLogout,modifier=Modifier.heightIn(min=48.dp).testTag("logout")){Text(pc("logout_short"),style=MaterialTheme.typography.bodyMedium)}
        }
        if(expanded)Text(identity,Modifier.padding(horizontal=8.dp),style=MaterialTheme.typography.bodySmall,color=VMuted)
        TextButton(onClick=onDevice,enabled=deviceEnabled,modifier=Modifier.heightIn(min=48.dp).padding(horizontal=8.dp).testTag("device-status"),contentPadding=PaddingValues(0.dp)){Text("●  $status  ›",style=MaterialTheme.typography.bodyMedium,color=if(receiving)VTeal else VMuted)}
    }}
}
@Composable fun VHomeHeader(status:String,onDevice:()->Unit,onLogout:()->Unit,receiving:Boolean=false){
    val expanded=LocalElder.current||LocalDensity.current.fontScale>1.2f
    Surface(color=Color.White){Column(Modifier.statusBarsPadding().padding(horizontal=24.dp,vertical=6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f)){if(expanded)Text("肌衡 Duo",style=MaterialTheme.typography.titleMedium)else VBrand()};TextButton(onClick=onLogout,modifier=Modifier.heightIn(min=48.dp).testTag("home-profile")){Text(pc("me"),style=MaterialTheme.typography.bodyMedium)}}
        TextButton(onClick=onDevice,modifier=Modifier.heightIn(min=48.dp).testTag("device-status"),contentPadding=PaddingValues(0.dp)){Text("●  $status  ›",style=MaterialTheme.typography.bodyMedium,color=if(receiving)VTeal else VMuted)}
    }}
}
@Composable fun VPatientHome(name:String,demo:Boolean,minutes:Int?,frequency:Int?,total:Int?,version:String,mode:String,onMode:(String)->Unit,startText:String,onStart:()->Unit,onProfile:()->Unit,onAdvice:()->Unit,onRecords:()->Unit){
    val expanded=LocalElder.current||LocalDensity.current.fontScale>1.2f
    VPage("patient-home"){
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(pc("visual_today"),Modifier.weight(1f),style=MaterialTheme.typography.headlineLarge);if(demo)Surface(color=Color(0xFFFFF1DE),shape=RoundedCornerShape(6.dp)){Text(pc("demo"),Modifier.padding(horizontal=8.dp,vertical=4.dp),color=Color(0xFF78500E),style=MaterialTheme.typography.labelMedium)}}
            Text(pc("visual_greeting",name),style=MaterialTheme.typography.bodyMedium,color=VMuted)
        }
        VCard{
            Row(verticalAlignment=Alignment.CenterVertically){Text(pc("plan_title"),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge);if(version.isNotBlank())Text(version,style=MaterialTheme.typography.bodySmall,color=VMuted)}
            if(minutes!=null&&frequency!=null&&total!=null){
                val stats=listOf(pc("visual_minutes",minutes) to pc("visual_per_session"),pc("visual_frequency",frequency) to pc("visual_per_week"),pc("visual_total",total) to pc("visual_plan_total"))
                if(expanded)Column(verticalArrangement=Arrangement.spacedBy(12.dp)){stats.forEach{(value,label)->Column(verticalArrangement=Arrangement.spacedBy(2.dp)){Text(label,style=MaterialTheme.typography.bodySmall,color=VMuted);Text(value,style=MaterialTheme.typography.titleLarge)}}}
                else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){stats.forEach{(value,label)->Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(value,style=MaterialTheme.typography.titleLarge);Text(label,style=MaterialTheme.typography.bodySmall,color=VMuted)}}}
            }else Text(pc("no_plan"),style=MaterialTheme.typography.bodyMedium,color=VMuted)
            HorizontalDivider(color=VLine)
            Text(rs(R.string.rehab_choose_mode),style=MaterialTheme.typography.titleMedium)
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){RehabMode.entries.chunked(if(expanded)1 else 2).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){row.forEach{m->val active=mode==m.name
                Surface(onClick={onMode(m.name)},modifier=Modifier.weight(1f).heightIn(min=60.dp).testTag("mode-${m.name}").semantics{selected=active},shape=RoundedCornerShape(10.dp),color=if(active)Color(0xFFEAF5EF)else Color(0xFFF7F9F8),border=BorderStroke(1.dp,if(active)VTeal else VLine)){
                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text(modeName(m),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=if(active)VTeal else VInk);if(active)Text("✓",color=VTeal)}
                }
            }}}}
            VPrimary(startText,"start-plan",onClick=onStart)
        }
        Column{
            VQuickLink(pc("profile"),"my-profile",onClick=onProfile);HorizontalDivider(color=VLine)
            VQuickLink(pc("advice"),"my-advice",onClick=onAdvice);HorizontalDivider(color=VLine)
            VQuickLink(pc("records"),"my-records",onClick=onRecords)
        }
        Text(pc("data_scope"),style=MaterialTheme.typography.bodySmall,color=VMuted)
    }
}
