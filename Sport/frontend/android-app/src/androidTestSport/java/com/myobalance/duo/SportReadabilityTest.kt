package com.myobalance.duo

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SportReadabilityTest{
    @get:Rule val ui=createComposeRule()
    private fun layout(text:String):TextLayoutResult{
        val result=mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(result)}
        return result.single()
    }
    @Test fun renderedTextKeepsDeliberateWeightHierarchy(){
        ui.setContent{ProductTheme(SportColors){Column{
            Text("主要标题",style=MaterialTheme.typography.headlineMedium)
            Heading("卡片标题")
            Copy("正文清晰，不再发虚")
            Action("主要操作"){}
            SportMetric("本组目标","12 次")
        }}}
        assertEquals(FontWeight.Bold,layout("主要标题").layoutInput.style.fontWeight)
        assertEquals(FontWeight.SemiBold,layout("卡片标题").layoutInput.style.fontWeight)
        assertEquals(FontWeight.Medium,layout("正文清晰，不再发虚").layoutInput.style.fontWeight)
        assertEquals(FontWeight.SemiBold,layout("主要操作").layoutInput.style.fontWeight)
        assertEquals(FontWeight.Bold,layout("12 次").layoutInput.style.fontWeight)
        ui.snapshot("sport-typography")
    }
    @Test fun keyTextAndButtonContrastExceedsFourPointFive(){
        fun ratio(a:Color,b:Color):Float{val x=a.luminance();val y=b.luminance();return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)}
        for(bg in listOf(Color.White,SportColors.background)){
            assertTrue("辅助文字",ratio(SportMuted,bg)>=4.5f)
            assertTrue("正文",ratio(Color(0xFF45594E),bg)>=4.5f)
        }
        assertTrue("青绿按钮上的白字",ratio(Color.White,SportColors.accent)>=4.5f)
        assertTrue("说明卡文字",ratio(Color(0xFF405749),Color(0xFFEBF1EA))>=4.5f)
    }
}
