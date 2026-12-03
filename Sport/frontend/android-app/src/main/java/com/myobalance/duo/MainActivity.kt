package com.myobalance.duo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val model: DeviceModel by viewModels()
    /** API 31+：「附近的设备」= CONNECT（读已配对/连接）+ SCAN（搜索附近）。 */
    private val nearby = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) read() else model.notice("「附近的设备」权限未授权。仍可使用演示；真实连接需在系统应用权限中允许。")
    }
    /** API 30 及以下：BLE / 经典蓝牙搜索要定位权限。 */
    private val location = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) read() else model.notice(if(BuildConfig.FLAVOR=="sport")
            "定位权限未授权，无法扫描 BLE。请在系统应用权限中允许定位后重新扫描；BLE 不要求经典蓝牙配对。"
            else "定位权限未授权，无法搜索附近设备。可到系统蓝牙设置里手动配对 DuoSport。")
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ProductEntry(model, ::loadDevices, { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) }
    }
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    /** Sport 扫描 BLE；其他 flavor 保留经典蓝牙已配对列表和发现。 */
    private fun read() {
        if (BuildConfig.FLAVOR == "sport") model.discoverBle()
        else { model.paired(); model.discover() }
    }
    private fun loadDevices() {
        if (Build.VERSION.SDK_INT >= 31) {
            val need = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN).filterNot(::granted)
            if (need.isEmpty()) read() else nearby.launch(need.toTypedArray())
        } else {
            if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) read() else location.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    override fun onStop() { model.background(); super.onStop() }
}
