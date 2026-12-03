package com.myobalance.duo

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SportEcosystemTest{
    @get:Rule val ui=createComposeRule()
    private lateinit var data:TestStore
    private lateinit var model:SportModel
    @Before fun setup(){ui.runOnUiThread{data=TestStore();model=data.model(SportModel::class.java);model.profile("生态测试","新手","建立习惯","居家")}}
    @After fun cleanup(){ui.runOnUiThread{data.close()}}
    private fun launch(){ui.setContent{ProductApp(data.model(DeviceModel::class.java),{},{},model)}}
    private fun click(text:String){val node=ui.onNodeWithText(text);runCatching{node.performScrollTo()};node.assertIsDisplayed().performClick()}
    private fun enter(){launch();click("进入个人训练")}
    private fun report():SportReport{model.put(SportDose(model.catalog.first{it.area=="核心"},1,8,0));model.begin();model.advance();model.log("8","0");model.advance();return model.save("稳定完成")!!}
    @Test fun communityAndMessagesAreTopLevelAndKeepDistinctSelection(){
        enter();ui.onNodeWithTag("nav-discover").assertIsSelected();ui.snapshot("sport-discover")
        ui.onNodeWithTag("nav-community").performClick().assertIsSelected();ui.onNodeWithContentDescription("发布训练分享").assertIsDisplayed();ui.snapshot("sport-circle-empty")
        ui.onNodeWithTag("nav-messages").performClick().assertIsSelected();ui.onNodeWithText("暂时没有新消息").assertExists();ui.snapshot("sport-inbox-empty")
    }
    @Test fun bookmarkDoesNotMutatePlanAndSurvivesReload(){
        enter();val movement=model.catalog.first()
        ui.onNodeWithContentDescription("收藏 ${movement.name}").performScrollTo().performClick()
        assertEquals(setOf(movement.id),model.state.value.savedMoves);assertTrue(model.state.value.draft.isEmpty());assertNull(model.state.value.flow)
        val restored=data.model(SportModel::class.java,"bookmarks").state.value
        assertEquals(model.state.value.savedMoves,restored.savedMoves)
        ui.onNodeWithTag("nav-mine").performClick();click("我的收藏");ui.onNodeWithText(movement.name).assertExists()
    }
    @Test fun draftCanBeSavedRestoredAndSubmittedFromCircle(){
        enter();ui.onNodeWithTag("nav-community").performClick();ui.onNodeWithContentDescription("发布训练分享").performClick()
        ui.onNodeWithText("分享标题（80字以内）").performScrollTo().performTextInput("居家训练记录")
        ui.onNodeWithText("训练体会（3000字以内）").performScrollTo().performTextInput("今天按自己的节奏完成了训练。")
        click("保存草稿");click("知道了");assertNotNull(model.state.value.circleDraft);assertTrue(model.state.value.posts.isEmpty())
        click("继续编辑草稿");ui.snapshot("sport-circle-composer");click("提交本机审核");click("知道了")
        assertEquals("审核中",model.state.value.posts.single().status);assertNull(model.state.value.circleDraft);assertTrue(model.state.value.posts.single().record.isEmpty())
        ui.snapshot("sport-circle-own-post")
    }
    @Test fun sharedReportUsesItsSnapshotNotCurrentDraftAndExplicitPrivacy(){
        ui.runOnUiThread{
            val r=report();model.put(SportDose(model.catalog.last()))
            assertTrue(model.post("记录","真实记录","训练分享",true,r.id,space="居家训练",removeAttachments=true))
            val post=model.state.value.posts.single();assertEquals(r.plan,post.plan);assertNotEquals(model.state.value.draft,post.plan)
            assertTrue(post.record.contains("无肌电数据"));assertEquals(1,model.state.value.reports.size)
            assertTrue(model.post("编辑","不再附带摘要","训练分享",false,editingId=post.id,removeAttachments=true,includeReport=false))
            assertTrue(model.state.value.posts.single().record.isEmpty());assertTrue(model.state.value.posts.single().plan.isEmpty())
            assertEquals(1,model.state.value.reports.size)
        }
    }
    @Test fun messageReadStatusChangesOnlyWhenOpenedAndNewReviewIsUnread(){
        ui.runOnUiThread{
            model.post("训练感受","体会","训练分享",false);val old=SportSocialRules.messages(model.state.value).single()
            assertTrue(model.readMessage(old.id));assertTrue(old.id in model.state.value.readMessages)
            model.moderate(model.state.value.posts.single().id,true,"")
            val next=SportSocialRules.messages(model.state.value).single();assertNotEquals(old.id,next.id);assertFalse(next.id in model.state.value.readMessages)
        }
        enter();ui.onNodeWithTag("nav-messages").performClick();ui.snapshot("sport-inbox")
        click("查看详情");ui.onNodeWithText("训练感受").assertExists();ui.onNodeWithTag("nav-community").assertIsSelected()
        assertTrue(SportSocialRules.messages(model.state.value).single().id in model.state.value.readMessages)
    }
    @Test fun localPublishedFeedCanOpenAndImportTemplateOnlyAfterPreview(){
        ui.runOnUiThread{
            model.put(SportDose(model.catalog.first(),2,10,30));model.post("今天练肩","先了解动作，再安排训练量。","动作交流",true,space="居家训练")
            model.moderate(model.state.value.posts.single().id,true,"");model.remove(model.catalog.first().id)
        }
        enter();ui.onNodeWithTag("nav-community").performClick();ui.snapshot("sport-circle-feed")
        click("今天练肩");ui.snapshot("sport-circle-detail");click("预览并加入训练单")
        assertTrue(model.state.value.draft.isEmpty());assertNull(model.state.value.flow)
        ui.onNodeWithText("替换草稿并编辑").performClick();assertEquals(1,model.state.value.draft.size);assertNull(model.state.value.flow)
        ui.onNodeWithText("今日训练单").assertExists()
    }
    @Test fun mediaDraftAndEcosystemDataRoundTripWithoutTrainingLoss(){
        ui.runOnUiThread{
            val r=report();model.bookmark(model.catalog.first().id);model.joinSpace("居家训练")
            val d=CircleDraft(title="草稿",body="本机内容",media=CircleMedia("content://media/fixture","image"))
            assertTrue(model.circleDraft(d))
            val old=data.model(SportModel::class.java,"ecosystem-restore").state.value
            assertEquals(d,old.circleDraft);assertEquals(setOf("居家训练"),old.joinedSpaces);assertEquals(r.id,old.reports.single().id);assertEquals(1,old.savedMoves.size)
            assertFalse(model.post("不安全","附件","训练分享",false,media=CircleMedia("https://bad/a","image")))
        }
    }
    @Test fun revokedImagePermissionShowsFallbackInsteadOfCrashing(){
        ui.runOnUiThread{model.post("附件测试","不可用附件应提供重新选择提示","训练分享",false,media=CircleMedia("content://not-a-provider/missing","image"));model.moderate(model.state.value.posts.single().id,true,"")}
        enter();ui.onNodeWithTag("nav-community").performClick();ui.waitForIdle()
        ui.onNodeWithText("附件不可读取，请编辑后重新选择。").assertExists()
    }
    @Test fun editingExistingTemplateDoesNotAttachLaterDraft(){
        ui.runOnUiThread{
            val first=SportDose(model.catalog.first());model.put(first);model.post("原计划","内容","训练分享",true)
            val old=model.state.value.posts.single();model.remove(first.movement.id);model.put(SportDose(model.catalog.last()))
            assertTrue(model.post("改文字","只改内容","训练分享",true,editingId=old.id,removeAttachments=true))
            assertEquals(old.plan,model.state.value.posts.single().plan)
        }
    }
    @Test fun reportToComposerNeverPublishesAutomatically(){
        ui.runOnUiThread{report()};enter();ui.onNodeWithTag("nav-today").performClick();click("训练记录与复盘");click("查看训练报告");click("生成圈子分享草稿")
        ui.onNodeWithText("附带本人训练摘要").assertExists();ui.onNodeWithText("提交本机审核").assertExists()
        assertTrue(model.state.value.posts.isEmpty());assertEquals(1,model.state.value.reports.size)
        ui.snapshot("sport-report-share")
    }
    @Test fun narrowCommunityComposerKeepsControlsAndMultilineText(){
        ui.setContent{
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)){
                Box(Modifier.width(320.dp).fillMaxHeight()){ProductApp(data.model(DeviceModel::class.java),{},{},model)}
            }
        }
        click("进入个人训练");ui.onNodeWithTag("nav-community").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("发布训练分享").performClick()
        ui.onNodeWithText("分享标题（80字以内）").performScrollTo().performTextInput("窄屏笔记")
        ui.onNodeWithText("训练体会（3000字以内）").performScrollTo().performTextInput("第一行\n第二行训练体会")
        click("保存草稿");click("知道了");assertEquals("第一行\n第二行训练体会",model.state.value.circleDraft!!.body)
        ui.snapshot("sport-circle-narrow")
    }
    @Test fun ownedLocalImageDecodesInFeedWithoutNetwork(){
        val resolver=data.app.contentResolver
        val values=android.content.ContentValues().apply{
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,"duo-test-"+java.util.UUID.randomUUID()+".png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,"Pictures/DuoInstrumented")
        }
        val uri=resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)!!
        try{
            val bitmap=android.graphics.Bitmap.createBitmap(24,24,android.graphics.Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(22,140,128))
            resolver.openOutputStream(uri)!!.use{assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
            bitmap.recycle()
            ui.runOnUiThread{
                assertTrue(model.post("本机附件记录","仅测试自建小图片","训练分享",false,media=CircleMedia(uri.toString(),"image")))
                model.moderate(model.state.value.posts.single().id,true,"")
            }
            enter();ui.onNodeWithTag("nav-community").performClick()
            ui.waitUntil(5000){ui.onAllNodesWithContentDescription("用户选择的训练分享图片").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithContentDescription("用户选择的训练分享图片").assertIsDisplayed()
            ui.snapshot("sport-circle-image")
        }finally{resolver.delete(uri,null,null)}
    }
    @Test fun versionThreeStateLoadsWithEmptyNewCollections(){
        ui.runOnUiThread{
            report();val encoded=SportCodec.encode(model.state.value).put("schema",3)
            listOf("savedMoves","joinedSpaces","readMessages","circleDraft").forEach{encoded.remove(it)}
            val restored=SportCodec.decode(encoded);assertEquals(1,restored.reports.size);assertTrue(restored.savedMoves.isEmpty());assertNull(restored.circleDraft)
        }
    }
}
