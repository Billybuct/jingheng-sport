package com.myobalance.duo

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Synthetic state only. Do not scan, pair, send commands, or contact the backend in these tests.
@RunWith(AndroidJUnit4::class)
class SportDevicePageLayoutTest {
    @get:Rule val ui=createComposeRule()
    private val store=ViewModelStore()
    private lateinit var device:DeviceModel
    private var scans=0
    private var backs=0

    @Before fun prepare() {
        val app=ApplicationProvider.getApplicationContext<Application>()
        device=ViewModelProvider(store,ViewModelProvider.AndroidViewModelFactory.getInstance(app))[DeviceModel::class.java]
    }
    @After fun cleanup(){ui.runOnIdle{store.clear()}}
    private fun showDevice(state:DeviceState=DeviceState()) {
        ui.setContent { MaterialTheme { Box(Modifier.width(360.dp).height(780.dp)) {
            SportDevicePage(state,device,{scans++},{},{backs++})
        } } }
    }
    @Test fun profileEntryInvokesNavigationCallback() {
        var opened=0
        ui.setContent { MaterialTheme { Box(Modifier.width(360.dp).height(780.dp)) {
            ProfilePage(SportState(),DeviceState(),{opened++},{},{},{})
        } } }
        ui.onNodeWithTag("profile_device_entry").performScrollTo().performClick()
        assertEquals(1,opened)
        assertEquals(0,scans)
    }
    @Test fun enteringPageDoesNotStartDiscoveryOrInventDevices() {
        showDevice()
        ui.onNodeWithTag("sport_device_page").assertExists()
        ui.onNodeWithText("设备连接").assertDoesNotExist()
        ui.onNodeWithText("附近的设备").assertDoesNotExist()
        ui.onNodeWithText("连接前请确认").assertDoesNotExist()
        ui.onNodeWithText("未发现设备").assertExists()
        ui.onNodeWithText("肌衡 Duo 01").assertDoesNotExist()
        assertEquals(0,scans)
        ui.onNodeWithTag("device_scan").performClick()
        assertEquals(1,scans)
    }
    @Test fun wifiTabBlocksMalformedAddressAndPort() {
        showDevice()
        ui.onNodeWithTag("device_tab_wifi").performClick()
        ui.onNodeWithTag("device_ip").performTextReplacement("256.1.1.1")
        ui.onNodeWithTag("device_wifi_connect").assertIsNotEnabled()
        ui.onNodeWithTag("device_ip").performTextReplacement("192.168.4.1")
        ui.onNodeWithTag("device_port").performTextReplacement("65536")
        ui.onNodeWithTag("device_wifi_connect").assertIsNotEnabled()
        assertEquals(0,scans)
    }
    @Test fun wifiTabShowsActualConnectionFailureWithoutLeavingTheTab() {
        showDevice(DeviceState(transport="WiFi 热点",message="设备热点暂未响应。"))
        ui.onNodeWithTag("device_tab_wifi").performClick()
        ui.onNodeWithTag("device_wifi_status").assertIsDisplayed()
            .assertTextContains("设备热点暂未响应。",substring=true)
            .assertTextContains("设备未连接",substring=true)
        ui.onNodeWithText("连接步骤").assertDoesNotExist()
    }
    @Test fun disconnectedRemoteCommandsRemainDisabled() {
        showDevice()
        ui.onNodeWithTag("device_tab_remote").performClick()
        ui.onNodeWithText("设备未连接").assertExists()
        ui.onNodeWithTag("command-5").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithTag("command-3").performScrollTo().assertIsNotEnabled()
    }

    @Test fun connectedStateShowsCompactSuccessAndDisconnectAction() {
        showDevice(DeviceState(connected=true,transport="蓝牙 BLE",message="已连接"))
        ui.onNodeWithText("连接成功",useUnmergedTree=true).assertExists()
        ui.onNodeWithTag("device_disconnect").assertIsDisplayed().assertIsEnabled()
    }
    @Test fun backUsesProvidedReturnCallback() {
        showDevice()
        ui.onNodeWithTag("device_back").performClick()
        assertEquals(1,backs)
        assertEquals(0,scans)
    }

    @Test fun bleRequiresIdentityBeforeEnablingControl() {
        showDevice(DeviceState(connected=true,transport="蓝牙 BLE"))
        ui.onNodeWithTag("device_tab_remote").performClick()
        ui.onNodeWithTag("command-5").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithTag("command-3").performScrollTo().assertIsNotEnabled()
    }
    @Test fun firmware150ExposesBleAndWifiRadioSelectionWithoutSppAction() {
        showDevice(DeviceState(connected=true,transport="蓝牙 BLE",firmware="1.5.0-sport-compat-oled",
            board=Packet.Board("conn",2,2),devicePhase=1))
        ui.onNodeWithTag("device_tab_remote").performClick()
        ui.onNodeWithText("选 BLE").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("选 WiFi").assertExists()
        ui.onNodeWithText("选 SPP").assertDoesNotExist()
        ui.onNodeWithText("● 返回菜单").assertExists()
    }
    @Test fun navigationInFlightDisablesAdditionalRemoteActions() {
        showDevice(DeviceState(connected=true,transport="蓝牙 BLE",firmware="1.5.0-sport-compat-oled",controlBusy=true))
        ui.onNodeWithTag("device_tab_remote").performClick()
        ui.onNodeWithTag("command-5").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithTag("command-3").performScrollTo().assertIsNotEnabled()
    }
}
