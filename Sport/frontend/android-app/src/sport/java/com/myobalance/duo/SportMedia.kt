package com.myobalance.duo

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun CircleMediaPicker(media:CircleMedia?,change:(CircleMedia?)->Unit,notice:(String?)->Unit){
    val context=LocalContext.current
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)runCatching{
            val resolver=context.contentResolver
            val type=resolver.getType(uri)?:""
            val kind=when{type.startsWith("image/")->"image";type.startsWith("video/")->"video";else->error("请选择图片或视频")}
            val bytes=resolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1
            require(bytes in 1..(if(kind=="image")20L else 100L)*1024*1024){"图片限20MB、视频限100MB；未知大小的文件请改选本机文件。"}
            resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            change(CircleMedia(uri.toString(),kind))
        }.onFailure{notice(it.message?:"无法读取所选附件，请重新选择本机图片或视频。")}
    }
    Row(horizontalArrangement=Arrangement.spacedBy(16.dp)){
        Link(if(media==null)"添加图片或视频"else"更换附件"){picker.launch(arrayOf("image/*","video/*"))}
        if(media!=null)Link("移除附件"){change(null)}
    }
    if(media!=null){CircleMediaView(media,detail=false);Text("附件仅保存在本机引用，不上传云端。",style=MaterialTheme.typography.bodySmall,color=SportMuted)}
}
@Composable fun CircleMediaView(media:CircleMedia,detail:Boolean){
    if(!SportSocialRules.validMedia(media)){Note("附件地址无效，已停止读取。");return}
    val context=LocalContext.current
    if(media.type=="image"){
        var failed by remember(media.uri){mutableStateOf(false)}
        val bitmap by produceState<ImageBitmap?>(null,media.uri){
            value=withContext(Dispatchers.IO){runCatching{
                val resolver=context.contentResolver;val uri=Uri.parse(media.uri)
                val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}
                require(options.outWidth>0&&options.outHeight>0)
                var sample=1;while(options.outWidth/sample>1200||options.outHeight/sample>1200)sample*=2
                val decode=BitmapFactory.Options().apply{inSampleSize=sample}
                resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,decode)}?.asImageBitmap()?:error("图片不可读")
            }.getOrElse{failed=true;null}}
        }
        if(bitmap!=null)Image(bitmap!!,"用户选择的训练分享图片",contentScale=if(detail)ContentScale.Fit else ContentScale.Crop,modifier=Modifier.fillMaxWidth().height(if(detail)280.dp else 150.dp).clip(RoundedCornerShape(14.dp)))
        else Text(if(failed)"附件不可读取，请编辑后重新选择。"else"正在读取本机图片…",style=MaterialTheme.typography.bodySmall,color=SportMuted,modifier=Modifier.padding(12.dp))
    }else{
        var play by rememberSaveable(media.uri){mutableStateOf(false)}
        var error by remember(media.uri){mutableStateOf(false)}
        var view by remember(media.uri){mutableStateOf<VideoView?>(null)}
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        if(detail&&play&&!error){
            AndroidView(modifier=Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(14.dp)),onRelease={it.stopPlayback();if(view===it)view=null},factory={ctx->
                VideoView(ctx).apply{
                    view=this
                    setMediaController(MediaController(ctx).also{it.setAnchorView(this)})
                    setOnErrorListener{_,_,_->error=true;true}
                    setOnPreparedListener{start()}
                    setVideoURI(Uri.parse(media.uri))
                }
            })
            Link("停止视频"){view?.stopPlayback();play=false}
        }else Surface(color=SportColors.dark,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()){
            Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                SportIcon("play",Modifier.size(30.dp),SportColors.bright)
                Text(if(error)"视频不可读取，请重新选择。"else"本机视频附件",color=androidx.compose.ui.graphics.Color.White,style=MaterialTheme.typography.labelMedium)
                if(detail&&!error)TextButton(onClick={play=true}){Text("播放本机视频",color=SportColors.bright)}
            }
        }
        DisposableEffect(lifecycle,media.uri){
            val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP){view?.stopPlayback();view=null;play=false}}
            lifecycle.addObserver(observer)
            onDispose{lifecycle.removeObserver(observer);view?.stopPlayback();view=null}
        }
    }
}
