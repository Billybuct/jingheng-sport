package com.myobalance.duo

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun sportDeviceWifiEndpoint(host:String,port:String):String? {
    val ip=host.trim()
    val parts=ip.split('.')
    if(parts.size!=4||parts.any{it.isEmpty()||it.any{c->c !in '0'..'9'}||it.toIntOrNull() !in 0..255})return null
    val digits=port.trim()
    if(digits.isEmpty()||digits.any{it !in '0'..'9'})return null
    val number=digits.toIntOrNull()?.takeIf{it in 1..65535}?:return null
    return if(number==80)ip else "$ip:$number"
}

internal fun sportDeviceConnectionFeedback(state:DeviceState):String=
    listOf(
        if(state.connected)"连接成功" else "设备未连接",
        state.transport.takeIf{it.isNotBlank()},
        state.message.takeIf{it.isNotBlank()}
    ).filterNotNull().joinToString(" · ")

internal fun sportDeviceAcquisitionFeedback(state:DeviceState):String {
    if(!state.connected)return "连接设备后显示采集状态。"
    val rows=mutableListOf<String>()
    state.firmware?.let{rows+="固件 $it"}
    if(state.rawSamplesReceived>0)rows+="原始样本 ${state.rawSamplesReceived} 条"
    state.rawLast?.let{raw->
        rows+="ADC0 ${raw.adc0}"+(if(raw.flags and 1 != 0)" · ADC1 ${raw.adc1}" else " · 单通道")
        val warnings=mutableListOf<String>()
        if(raw.flags and 2 != 0)warnings+="通道0电极脱落"
        if(raw.flags and 4 != 0)warnings+="通道1电极脱落"
        if(raw.flags and 8 != 0)warnings+="通道0接近量程端点"
        if(raw.flags and 16 != 0)warnings+="通道1接近量程端点"
        if(warnings.isNotEmpty())rows+=warnings.joinToString("、")
    }
    state.timing?.let{timing->rows+=(if(timing.valid)"短窗口有效" else "短窗口无效")+
        " · ${timing.samples}样本 · 漏采${timing.missed}"}
    if(state.historyGaps>0)rows+="已明确记录 ${state.historyGaps} 条历史缺口"
    if(rows.isEmpty())rows+="等待设备数据"
    return rows.joinToString("\n")
}

/** Sport presentation only; all device operations use the existing device layer. */
@Composable internal fun SportDevicePage(
    state:DeviceState,device:DeviceModel,loadDevices:()->Unit,bluetoothSettings:()->Unit,back:()->Unit
) {
    var tab by rememberSaveable{mutableStateOf("Wi-Fi")}
    var host by rememberSaveable(state.host){mutableStateOf(state.host.substringBefore(':'))}
    var port by rememberSaveable(state.host){mutableStateOf(state.host.substringAfter(':',"80"))}
    var settingsError by remember{mutableStateOf<String?>(null)}
    val context=LocalContext.current
    val endpoint=sportDeviceWifiEndpoint(host,port)
    val green=MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().testTag("sport_device_page")
        .background(Brush.verticalGradient(listOf(Color(0xFFF7FAF7),Color(0xFFEDF4F0))))
        .statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal=20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=back,modifier=Modifier.testTag("device_back")){Text("‹ 返回")}
            Spacer(Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(Color.White).padding(5.dp),
            horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf("蓝牙","Wi-Fi","遥控器").forEachIndexed{index,label->
                Box(Modifier.weight(1f).testTag(listOf("device_tab_bluetooth","device_tab_wifi","device_tab_remote")[index])
                    .clip(RoundedCornerShape(21.dp)).background(if(tab==label)green else Color.Transparent)
                    .clickable{tab=label}.padding(vertical=12.dp),contentAlignment=Alignment.Center) {
                    Text(label,fontSize=14.sp,color=if(tab==label)Color.White else Color(0xFF506B64),fontWeight=FontWeight.SemiBold)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=16.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            DeviceConnectionCard {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(state.connected)"连接成功" else "设备未连接",fontWeight=FontWeight.Bold,fontSize=17.sp,
                            color=if(state.connected)green else Color(0xFF506B64))
                        Text(sportDeviceConnectionFeedback(state),Modifier.testTag("device_connection_status"),
                            fontSize=12.sp,lineHeight=18.sp,color=Color(0xFF6C817B))
                    }
                    if(state.connected)OutlinedButton(onClick=device::disconnect,modifier=Modifier.testTag("device_disconnect")) {
                        Text("断开")
                    }
                }
            }
            when(tab) {
                "蓝牙"->{
                    DeviceConnectionCard {
                        Text("蓝牙",fontWeight=FontWeight.Bold,fontSize=18.sp)
                        Text("仅用于带 BLE 的 DuoSport Gen3；ESP32-S3 1.2.1 请使用 Wi-Fi。",fontSize=13.sp,color=Color(0xFF6C817B))
                        OutlinedButton(onClick=loadDevices,enabled=!state.discovering,
                            modifier=Modifier.fillMaxWidth().testTag("device_scan")) {
                            Text(if(state.discovering)"扫描中…" else "扫描设备")
                        }
                    }
                    if(state.paired.isEmpty())DeviceConnectionCard {
                        Text("未发现设备",fontWeight=FontWeight.Bold)
                        Text("请打开设备后重新扫描。",fontSize=12.sp,color=Color(0xFF6C817B))
                    }
                    state.paired.forEach{found->
                        DeviceConnectionCard {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(found.name.ifBlank{"未命名设备"},fontWeight=FontWeight.Bold)
                                    Text(found.address,fontSize=11.sp,color=Color(0xFF6C817B))
                                }
                                Button(onClick={device.connectBle(found.address)},enabled=!state.connected) {
                                    Text("连接")
                                }
                            }
                        }
                    }
                }
                "Wi-Fi"->{
                    DeviceConnectionCard {
                        Text("Wi-Fi",fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Text("连接 DuoSport 热点后，填写设备地址。",fontSize=13.sp,color=Color(0xFF6C817B))
                        Text(sportDeviceConnectionFeedback(state),Modifier.testTag("device_wifi_status"),fontSize=12.sp,lineHeight=18.sp)
                        OutlinedTextField(host,{host=it},label={Text("设备 IP 地址")},singleLine=true,
                            modifier=Modifier.fillMaxWidth().testTag("device_ip"))
                        OutlinedTextField(port,{port=it},label={Text("端口")},singleLine=true,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                            modifier=Modifier.fillMaxWidth().testTag("device_port"))
                        if(endpoint==null)Text("请输入有效 IPv4 地址及 1–65535 的端口。",fontSize=12.sp,color=MaterialTheme.colorScheme.error)
                        Button(onClick={endpoint?.let(device::connectWifi)},enabled=endpoint!=null&&!state.connected,
                            modifier=Modifier.fillMaxWidth().testTag("device_wifi_connect")){Text("连接")}
                        TextButton(onClick={
                            settingsError=runCatching{context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))}
                                .exceptionOrNull()?.let{"无法打开 Wi-Fi 设置。"}
                        },modifier=Modifier.fillMaxWidth()){Text("打开 Wi-Fi 设置")}
                        settingsError?.let{Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp)}
                    }
                    if(state.connected)DeviceConnectionCard {
                        Text("实时采集",fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Text(sportDeviceAcquisitionFeedback(state),Modifier.testTag("device_acquisition_status"),
                            fontSize=13.sp,lineHeight=19.sp,color=Color(0xFF506B64))
                        Text("ADC 为设备原始计数，仅作连接与信号质量检查；未标定为 μV，不替代诊断。",
                            fontSize=11.sp,lineHeight=17.sp,color=Color(0xFF6C817B))
                    }
                }
                else->{
                    DeviceConnectionCard {
                        Text("遥控器",fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Text(if(state.connected)"点击下方按键控制设备。" else "请先连接设备。",
                            fontSize=13.sp,color=Color(0xFF6C817B))
                        if(!state.connected)Button(onClick={tab="Wi-Fi"},modifier=Modifier.fillMaxWidth()){Text("去连接")}
                    }
                    RemotePad(state,device,allowClassic=false)
                }
            }
        }
    }
}

@Composable private fun DeviceConnectionCard(content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(23.dp),color=Color.White.copy(.86f)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}
