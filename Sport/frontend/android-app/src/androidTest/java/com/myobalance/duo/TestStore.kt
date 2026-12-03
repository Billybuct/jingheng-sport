package com.myobalance.duo
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import java.util.UUID
import java.io.File
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry

/** Test data never reads, clears or replaces the user's actual preference files. */
class TestStore {
    private val base=ApplicationProvider.getApplicationContext<Application>()
    private val prefix="instrumentation_${UUID.randomUUID()}_"
    private val files=mutableSetOf<String>()
    val app=object:Application(){init{attachBaseContext(base)}
        override fun getSharedPreferences(name:String,mode:Int):SharedPreferences{val key=prefix+name;files+=key;return base.getSharedPreferences(key,mode)}
    }
    private val store=ViewModelStore()
    fun <T:ViewModel> model(type:Class<T>,key:String=type.name):T=ViewModelProvider(store,ViewModelProvider.AndroidViewModelFactory(app)).get(key,type)
    fun close(){store.clear();files.forEach{base.deleteSharedPreferences(it)}}
}
fun ComposeContentTestRule.snapshot(name:String,rootTag:String?=null){
    require(Regex("[a-z-]+").matches(name))
    mainClock.advanceTimeBy(800)
    // Android's render-thread ripple uses wall time, not the Compose test clock.
    android.os.SystemClock.sleep(500);waitForIdle()
    val file=File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,"qa-$name.png")
    val node=if(rootTag==null)onRoot()else onNodeWithTag(rootTag)
    file.outputStream().use{node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
}
