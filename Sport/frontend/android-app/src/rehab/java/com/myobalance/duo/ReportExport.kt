package com.myobalance.duo

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.io.OutputStream
import java.util.Locale

/** 报告里的一格指标：标签 / 主数值 / 一行小字说明。 */
data class ReportMetric(val label:String,val value:String,val hint:String?=null)

/**
 * 报告的一节。`rows` 是「标签 : 数值」两列，`lines` 是逐条的流水（过程事件），
 * `note` 是这一节的补充说明（医生意见、免责话术）。
 *
 * 只有 [ReportDoc.view] 为空（比如单元测试里手搓的报告）才用这套通用结构排版。
 */
data class ReportSection(val title:String,val badge:String?=null,val rows:List<Pair<String,String>> =emptyList(),
                         val lines:List<String>?=null,val note:String?=null)

/** 阶段卡：01 训练开始 / 02 持续训练 / 03 训练结束。 */
data class ReportStage(val no:String,val title:String,val desc:String,val status:String)

/** 一条通道曲线：label 决定图例文字，center/amp 是这条线在图纸里的基线和幅度。 */
data class ReportChannel(val label:String,val status:String,val color:Int,
                         val center:Float,val amp:Float,val values:FloatArray)

/** 通道卡下面那三个小格（左右对称性 88% / 患侧健侧比 0.84 / 共同收缩趋势 不适用）。 */
data class ReportStat(val label:String,val value:String)

/**
 * 复刻版式的内容。字段名对齐 `_preview/report_preview2.py` 里的 DEMO 字典，
 * 位置和字号也一一对应 —— 改这里别忘了那边同步。
 */
data class ReportView(
    val title:String,val reportNo:String,val generatedAt:String,
    val status:String,val statusNote:String,
    val bannerTitle:String,val bannerBody:String,
    val metrics:List<ReportMetric>,                                  // 4 格
    val qualityBadge:String?,val qualityTitle:String,val qualityScore:String,val qualityScoreLabel:String,
    val qualityRows:List<Pair<String,String>>,val qualityNote:String,
    val channelsBadge:String?,val channelsTitle:String,
    val channels:List<ReportChannel>,val stats:List<ReportStat>,      // 3 格
    val stagesBadge:String?,val stagesTitle:String,val stages:List<ReportStage>,
    val trendBadge:String,val trendTitle:String,val trendPoints:List<Float>,
    val trendFirst:String,val trendNow:String,val trendNote:String,
    val adviceBadge:String?,val adviceTitle:String,val adviceQuote:String,val adviceFoot:String,
    val scopeTitle:String,val scopeBody:String
)

/**
 * 一整份报告的内容。版式由 [ReportExport] 画，这里只管"有什么"。
 * 没有的数不要编 —— 阶段一没有真实采集链，指标一律走「未评价」。
 */
data class ReportDoc(val title:String,val reportNo:String="",val generatedAt:String="",val badge:String?=null,
                     val metrics:List<ReportMetric> = emptyList(),val sections:List<ReportSection> = emptyList(),
                     val disclaimer:String="",val view:ReportView?=null)

object ReportExport {
    private val safe=Regex("[^A-Za-z0-9_-]")

    /** 文件名照原来的习惯：`肌衡Duo_<报告编号>_训练报告.pdf`。 */
    internal fun fileName(doc:ReportDoc,format:String):String{
        val no=doc.reportNo.replace(safe,"").ifBlank{UUID_NAMESPACE}
        return "肌衡Duo_${no}_训练报告.$format"
    }
    private const val UUID_NAMESPACE="report"

    internal fun rows(doc:ReportDoc):List<Pair<String,String>>{
        val out=mutableListOf<Pair<String,String>>()
        out+=listOf("报告编号" to doc.reportNo,"生成时间" to doc.generatedAt)
        doc.metrics.forEach{out+=it.label to it.value}
        doc.sections.forEach{s->
            s.rows.forEach{out+=it}
            s.lines?.forEach{out+=s.title to it}
            s.note?.takeIf{it.isNotBlank()}?.let{out+=s.title to it}
        }
        return out
    }

    internal fun summary(doc:ReportDoc):String=(listOf(doc.title)+rows(doc).map{"${it.first}: ${it.second}"}).joinToString("\n")

    internal fun artifact(context:Context,doc:ReportDoc,format:String):File{
        require(format in setOf("csv","pdf"))
        val directory=File(context.cacheDir,"exports").apply{check(isDirectory||mkdirs())}
        val file=File(directory,fileName(doc,format))
        if(format=="csv")file.writeText("\uFEFF"+rows(doc).joinToString("\r\n"){(a,b)->listOf(a,b).joinToString(",",transform=ExportRules::csvCell)})
        else file.outputStream().use{out->
            val view=doc.view
            if(view!=null)ReportDesignPainter(context,doc,view).render(out)
            else ReportPainter(context,doc).render(out)
        }
        return file
    }

    fun share(context:Context,doc:ReportDoc,format:String){
        require(format in setOf("csv","pdf","text"))
        val intent=if(format=="text")Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,summary(doc))}
        else {
            val file=artifact(context,doc,format)
            val uri=FileProvider.getUriForFile(context,"${context.packageName}.reports",file)
            Intent(Intent.ACTION_SEND).apply{
                type=if(format=="csv")"text/csv" else "application/pdf"
                putExtra(Intent.EXTRA_STREAM,uri)
                clipData=android.content.ClipData.newRawUri("report",uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent,doc.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * 复刻版式（对照 `D:\肌衡Duo_SES-DEMO-001_训练报告_副本.pdf`）。
 *
 * 原报告是一整张 3062x3020 的位图，贴在 A4 的 (22.677, 22.677)、宽 549.92 pt，
 * 所以这里也按"设计单位"来画：画布 595.28 x 587.1，页面平移+缩放 0.92390 之后落位一致。
 * 坐标/字号全部取自 `_preview/report_preview2.py`（那边是同一套数的 Python 复刻，
 * 用来在电脑上逐像素核版式）。改版式请两边一起改。
 */
private class ReportDesignPainter(private val context:Context,private val doc:ReportDoc,private val v:ReportView){
    private val document=PdfDocument()
    private val font:Typeface=ResourcesCompat.getFont(context,R.font.source_han)?:Typeface.DEFAULT
    private val logo:Bitmap?=runCatching{
        BitmapFactory.decodeResource(context.resources,R.drawable.logo_jiangzao)
    }.getOrNull()

    fun render(out:OutputStream){
        try{
            val page=document.startPage(PdfDocument.PageInfo.Builder(595,842,1).create())
            val c=page.canvas
            c.drawColor(WHITE)
            c.save()
            c.translate(22.677f,22.677f)
            c.scale(0.92390f,0.92390f)
            background(c);header(c);banner(c);kpis(c)
            quality(c);channels(c);stages(c);trend(c);advice(c);scope(c)
            c.restore()
            document.finishPage(page)
            document.writeTo(out)
        }finally{document.close()}
    }

    // ------------------------------------------------------------------ 大块

    private fun background(c:Canvas){
        c.drawRect(0f,0f,W,H,filling(PAGE_BG))
    }

    private fun header(c:Canvas){
        val box=RectF(0.6f,0.8f,594.9f,91.9f)
        c.drawRoundRect(box,4f,4f,Paint(Paint.ANTI_ALIAS_FLAG).apply{
            shader=LinearGradient(0.6f,0f,594.9f,0f,HDR_L,HDR_R,Shader.TileMode.CLAMP)
        })

        // 品牌标：原图里就是一张小位图，直接贴回去
        c.drawRoundRect(RectF(12.25f,11.66f,35.19f,34.80f),5.5f,5.5f,filling(WHITE))
        logo?.let{b->
            c.drawBitmap(b,null,RectF(12.70f,12.11f,34.74f,34.35f),Paint(Paint.ANTI_ALIAS_FLAG).apply{isFilterBitmap=true})
        }
        text(c,40.4f,23.8f,"肌衡 Duo · 患者训练报告",5.25f,WHITE,2)
        text(c,40.4f,29.8f,"研发团队：匠造 Bio-Signal",3.05f,rgb(169,214,214),0)
        text(c,40.4f,33.4f,"北京市卓璞智康科技有限责任公司",2.8f,rgb(169,214,214),0)
        text(c,12.0f,47.2f,"MYOBALANCE DUO · PATIENT REPORT",3.9f,rgb(133,225,222),0,track=0.82f)

        text(c,12.4f,70.3f,v.title,10.45f,WHITE,2)
        text(c,12.2f,81.8f,"报告编号: ${v.reportNo}    ·    生成时间: ${v.generatedAt}",4.35f,rgb(183,220,220),0)

        // 右上徽标
        val tw=width(v.status,4.25f,2)
        val px1=583.5f
        val px0=px1-tw-11.9f
        c.drawRoundRect(RectF(px0,36.4f,px1,49.6f),6.6f,6.6f,filling(0x22FFFFFF))
        text(c,(px0+px1)/2f,46.1f,v.status,4.25f,WHITE,2,align=Paint.Align.CENTER)
        text(c,582.6f,58.3f,v.statusNote,4.1f,rgb(169,211,211),0,align=Paint.Align.RIGHT)
    }

    private fun banner(c:Canvas){
        c.drawRoundRect(RectF(2.1f,97.4f,593.9f,117.4f),2f,2f,filling(AMBER_BG))
        c.drawRoundRect(RectF(2.1f,97.4f,593.9f,117.4f),2f,2f,stroking(rgb(246,227,205)))
        c.drawRoundRect(RectF(2.1f,97.4f,3.6f,117.4f),0.8f,0.8f,filling(rgb(226,160,90)))
        text(c,8.9f,112.4f,v.bannerTitle,5.2f,rgb(112,81,58),2)
        text(c,52.1f,112.0f,v.bannerBody,3.95f,AMBER_FG,0)
    }

    private fun kpis(c:Canvas){
        val xs=arrayOf(0.6f to 145.1f,150.2f to 295.2f,300.3f to 445.3f,450.4f to 594.9f)
        v.metrics.take(4).forEachIndexed{i,m->
            val (x0,x1)=xs[i]
            card(c,x0,123.4f,x1,164.3f,3f)
            text(c,x0+7.8f,137.4f,m.label,4.1f,rgb(126,137,140),0)
            text(c,x0+7.8f,150.4f,m.value,6.5f,INK,2,track=0.5f)
            m.hint?.takeIf{it.isNotBlank()}?.let{text(c,x0+7.8f,158.6f,it,3.95f,rgb(46,114,115),0)}
        }
    }

    private fun sectionHead(c:Canvas,x0:Float,y0:Float,no:String,name:String,title:String,badge:String?,badgeRight:Float){
        text(c,x0,y0,"$no / $name",4.05f,rgb(125,139,141),0,track=0.45f)
        if(!badge.isNullOrBlank()){
            val tw=width(badge,4.3f)
            val px1=badgeRight
            val px0=px1-tw-6.4f
            c.drawRoundRect(RectF(px0,y0-5.35f,px1,y0+5.35f),5.35f,5.35f,filling(BADGE_BG))
            text(c,(px0+px1)/2f,y0+4.7f,badge,4.3f,rgb(46,116,114),0,align=Paint.Align.CENTER)
        }
        text(c,x0,y0+14.6f,title,7.55f,INK,2)
    }

    private fun quality(c:Canvas){
        card(c,0.6f,171.1f,294.3f,345.1f)
        sectionHead(c,10.3f,192.5f,"01","数据质量",v.qualityTitle,v.qualityBadge,284.4f)

        // 圆环：一整条浅环 + 顶部一段青弧（弧不表示数值，纯装饰）
        val cx=35.5f;val cy=240.0f
        ring(c,cx,cy,23.35f,4.1f,rgb(223,235,232),0f,360f)
        ring(c,cx,cy,22.95f,3.7f,TEAL,215f,335f)
        text(c,cx,247.5f,v.qualityScore,12.2f,INK,1,align=Paint.Align.CENTER,track=0.5f)
        text(c,cx,253.5f,v.qualityScoreLabel,4.0f,rgb(125,140,141),0,align=Paint.Align.CENTER)

        var base=223.6f
        v.qualityRows.take(4).forEach{(label,value)->
            text(c,77.4f,base,label,4.1f,rgb(27,45,54),0)
            text(c,284.2f,base,value,4.1f,rgb(45,115,115),0,align=Paint.Align.RIGHT)
            c.drawRect(77.4f,base+2.8f,284.2f,base+2.8f+0.4f,filling(LINE))
            base+=14.07f
        }
        c.drawRoundRect(RectF(10.3f,274.9f,284.4f,288.1f),3f,3f,filling(NOTE_BG))
        text(c,14.8f,285.0f,v.qualityNote,3.24f,rgb(122,108,97),0)
    }

    private fun channels(c:Canvas){
        card(c,301.1f,171.1f,594.9f,345.1f)
        sectionHead(c,310.9f,192.5f,"02","双通道趋势",v.channelsTitle,v.channelsBadge,585.0f)

        val top=212.5f;val bot=286.0f
        var x=301.4f
        while(x<=592.6f){line(c,x,top,x,bot,GRID,0.35f);x+=19.43f}
        for(y in floatArrayOf(224.1f,243.5f,262.9f,282.4f))line(c,301.4f,y,592.6f,y,GRID,0.35f)
        v.channels.take(2).forEach{ch->
            if(ch.values.size<2){
                text(c,(301.9f+593.5f)/2f,ch.center+1f,"本次未提供波形数据",3.4f,MUTED,0,align=Paint.Align.CENTER)
            }else{
                val pts=wave(ch)
                stroke(c,pts,ch.color,0.95f)
                val last=pts.last()
                c.drawCircle(last.first,last.second,1.5f,filling(ch.color))
            }
        }

        val legend=arrayOf(310.9f to 446.0f,450.1f to 585.2f)
        v.channels.take(2).forEachIndexed{i,ch->
            val (x0,x1)=legend[i]
            c.drawRoundRect(RectF(x0,284.6f,x1,308.0f),3f,3f,filling(SOFT))
            c.drawRoundRect(RectF(x0+4.2f,293.2f,x0+9.9f,298.9f),1.2f,1.2f,filling(ch.color))
            text(c,x0+14.2f,297.3f,ch.label,4.0f,INK,2)
            text(c,x0+14.2f,304.2f,ch.status,3.15f,MUTED,0)
        }
        val boxes=arrayOf(310.9f to 399.7f,403.6f to 492.4f,496.3f to 585.2f)
        v.stats.take(3).forEachIndexed{i,m->
            val (x0,x1)=boxes[i]
            c.drawRoundRect(RectF(x0,312.0f,x1,337.7f),3f,3f,filling(SOFT))
            text(c,x0+4.4f,322.7f,m.label,3.4f,rgb(127,140,142),0)
            text(c,x0+4.4f,334.4f,m.value,5.9f,INK,2)
        }
    }

    private fun stages(c:Canvas){
        card(c,0.6f,351.9f,594.9f,424.2f)
        sectionHead(c,10.3f,373.1f,"03","训练过程",v.stagesTitle,v.stagesBadge,585.0f)
        val boxes=arrayOf(10.3f to 198.9f,203.4f to 391.9f,396.4f to 585.2f)
        v.stages.take(3).forEachIndexed{i,it->
            val (x0,x1)=boxes[i]
            c.drawRoundRect(RectF(x0,393.3f,x1,417.0f),3f,3f,filling(SOFT))
            c.drawRoundRect(RectF(x0+5.3f,398.5f,x0+18.1f,411.2f),3.5f,3.5f,filling(rgb(22,127,130)))
            text(c,x0+11.7f,407.0f,it.no,4.6f,WHITE,2,align=Paint.Align.CENTER)
            text(c,x0+22.9f,406.5f,it.title,4.5f,INK,2)
            text(c,x0+22.9f,413.1f,it.desc,3.4f,MUTED,0)
            text(c,x1-5.9f,404.5f,it.status,3.4f,TEAL,0,align=Paint.Align.RIGHT)
        }
    }

    private fun trend(c:Canvas){
        card(c,0.6f,425.4f,294.3f,545.3f)
        sectionHead(c,10.3f,446.6f,"04","康复趋势",v.trendTitle,null,0f)
        val tw=width(v.trendBadge,3.9f)
        c.drawRoundRect(RectF(284.4f-tw-8.4f,442.6f,284.4f,453.4f),5.4f,5.4f,filling(BADGE_BG))
        text(c,284.4f-4.2f,451.0f,v.trendBadge,3.9f,ACCENT,2,align=Paint.Align.RIGHT)

        for(y in floatArrayOf(482.8f,499.1f,515.6f))line(c,10.3f,y,284.4f,y,GRID,0.35f)
        if(v.trendPoints.size>=2){
            val xs=floatArrayOf(14.5f,57.0f,101.0f,146.0f,190.0f,234.5f,278.5f)
            val ys=v.trendPoints.take(7).let{p->if(p.size==7)p.toFloatArray() else resample(p)}
            val pts=Array(7){i->xs[i] to ys[i]}
            stroke(c,pts,TEAL,1.36f)
            for((px,py) in pts){
                c.drawCircle(px,py,2.43f,filling(WHITE))
                c.drawCircle(px,py,2.43f,stroking(TEAL,0.9f))
            }
        }
        text(c,38.7f,539.5f,v.trendFirst,3.8f,MUTED,0)
        text(c,132.2f,539.5f,v.trendNow,3.8f,TEAL,2)
        text(c,225.5f,539.5f,v.trendNote,3.8f,MUTED,0)
    }

    private fun advice(c:Canvas){
        card(c,301.1f,425.4f,594.9f,545.3f)
        sectionHead(c,310.9f,446.6f,"05","医生建议",v.adviceTitle,v.adviceBadge,585.0f)
        c.drawRoundRect(RectF(310.9f,466.6f,585.0f,490.1f),3f,3f,filling(rgb(242,248,246)))
        c.drawRoundRect(RectF(310.9f,466.6f,312.9f,490.1f),1f,1f,filling(TEAL))
        text(c,320.2f,483.7f,v.adviceQuote,4.9f,rgb(78,96,99),-1)
        text(c,310.9f,502.5f,v.adviceFoot,3.35f,rgb(130,115,102),0)
    }

    private fun scope(c:Canvas){
        c.drawRoundRect(RectF(1.9f,552.0f,593.9f,586.7f),3f,3f,filling(SCOPE_BG))
        c.drawRoundRect(RectF(1.9f,552.0f,593.9f,586.7f),3f,3f,stroking(rgb(246,231,212)))
        text(c,8.4f,570.4f,v.scopeTitle,4.0f,AMBER_TITLE,2)
        text(c,8.4f,580.7f,v.scopeBody,4.1f,rgb(117,107,97),-1)
    }

    // ------------------------------------------------------------------ 画笔

    private fun wave(ch:ReportChannel):Array<Pair<Float,Float>>{
        val n=ch.values.size
        if(n<2)return arrayOf(301.9f to ch.center,593.5f to ch.center)
        return Array(n){i->
            val t=i.toFloat()/(n-1)
            (301.9f+(593.5f-301.9f)*t) to (ch.center+ch.amp*ch.values[i])
        }
    }

    private fun resample(src:List<Float>):FloatArray{
        if(src.isEmpty())return FloatArray(7){0f}
        if(src.size==1)return FloatArray(7){src[0]}
        return FloatArray(7){i->
            val p=i*(src.size-1)/(7.0f-1f)
            val i0=p.toInt().coerceIn(0,src.size-1)
            val i1=(i0+1).coerceAtMost(src.size-1)
            src[i0]+(src[i1]-src[i0])*(p-i0)
        }
    }

    private fun stroke(c:Canvas,pts:Array<Pair<Float,Float>>,color:Int,w:Float){
        if(pts.size<2)return
        val p=Path().apply{moveTo(pts[0].first,pts[0].second)}
        for(i in 1 until pts.size)p.lineTo(pts[i].first,pts[i].second)
        c.drawPath(p,Paint(Paint.ANTI_ALIAS_FLAG).apply{
            style=Paint.Style.STROKE;strokeWidth=w;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;this.color=color
        })
    }

    private fun line(c:Canvas,x0:Float,y0:Float,x1:Float,y1:Float,color:Int,w:Float){
        c.drawLine(x0,y0,x1,y1,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=w;this.color=color})
    }

    private fun ring(c:Canvas,cx:Float,cy:Float,rm:Float,th:Float,color:Int,start:Float,end:Float){
        val box=RectF(cx-rm,cy-rm,cx+rm,cy+rm)
        c.drawArc(box,start,end-start,false,Paint(Paint.ANTI_ALIAS_FLAG).apply{
            style=Paint.Style.STROKE;strokeWidth=th;this.color=color;strokeCap=Paint.Cap.BUTT
        })
    }

    private fun card(c:Canvas,x0:Float,y0:Float,x1:Float,y1:Float,r:Float=4f){
        c.drawRoundRect(RectF(x0,y0,x1,y1),r,r,filling(CARD))
        c.drawRoundRect(RectF(x0,y0,x1,y1),r,r,stroking(CARD_LINE))
    }

    private fun filling(color:Int)=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.FILL;this.color=color}
    private fun stroking(color:Int,w:Float=0.4f)=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE;strokeWidth=w;this.color=color
    }

    /**
     * weight：0 常规 / 1 中等 / 2 粗。
     * 原报告的小字比 Regular 粗半档（同样是 4pt，它的笔画覆盖率更高），
     * 这里用极细描边补上；描边宽度是字号的 3%/4.5%，和 Python 复刻一致。
     */
    private fun paint(size:Float,color:Int,weight:Int,align:Paint.Align):Paint{
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        // source_han 只有一个字重，原报告的"粗"靠的是笔画更实；这里也用描边补，
        // 不再套 Typeface.BOLD（合成加粗会比原报告重一档）。
        p.typeface=font
        p.textSize=size
        p.color=color
        p.textAlign=align
        if(weight>0){
            p.style=Paint.Style.FILL_AND_STROKE
            p.strokeWidth=size*if(weight>=2)0.045f else 0.03f
            p.strokeJoin=Paint.Join.ROUND
        }
        return p
    }

    private fun width(s:String,size:Float,weight:Int=0)=paint(size,INK,weight,Paint.Align.LEFT).measureText(s)

    /**
     * weight：-1 强制常规（用于医生意见、边界说明这类本来就淡的正文）；
     * 0 = 自动（小于 6 号的小字补一点描边，原报告的小字比 Regular 粗半档）；1 中等；2 粗。
     */
    private fun text(c:Canvas,x:Float,baseline:Float,s:String,size:Float,color:Int,weight:Int=0,
                     align:Paint.Align=Paint.Align.LEFT,track:Float=0f){
        if(s.isEmpty())return
        val w=if(weight<0)0 else if(weight==0&&size<6f)1 else weight
        if(track==0f){
            c.drawText(s,x,baseline,paint(size,color,w,align))
            return
        }
        val p=paint(size,color,w,Paint.Align.LEFT)
        val ws=FloatArray(s.length){p.measureText(s[it].toString())}
        var total=0f
        for(i in ws.indices)total+=ws[i]+(if(i<s.length-1)track else 0f)
        var cx=when(align){
            Paint.Align.RIGHT->x-total
            Paint.Align.CENTER->x-total/2f
            else->x
        }
        for(i in ws.indices){
            c.drawText(s[i].toString(),cx,baseline,p)
            cx+=ws[i]+track
        }
    }

    private companion object{
        const val W=595.28f
        const val H=587.1f
        val PAGE_BG=rgb(243,247,246)
        val WHITE=rgb(255,255,255)
        val CARD=rgb(255,255,255)
        val CARD_LINE=rgb(224,233,232)
        val INK=rgb(20,45,59)
        val MUTED=rgb(126,140,143)
        val ACCENT=rgb(14,124,123)
        val TEAL=rgb(23,128,127)
        val LINE=rgb(228,235,234)
        val SOFT=rgb(244,248,247)
        val GRID=rgb(232,238,237)
        val BADGE_BG=rgb(230,245,240)
        val NOTE_BG=rgb(255,244,234)
        val AMBER_BG=rgb(255,245,233)
        val AMBER_FG=rgb(122,87,53)
        val AMBER_TITLE=rgb(169,102,58)
        val SCOPE_BG=rgb(255,248,238)
        val HDR_L=rgb(10,88,100)
        val HDR_R=rgb(21,134,127)
        fun rgb(r:Int,g:Int,b:Int)=0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }
}

/**
 * 通用多页排版：`ReportDoc.view` 为空时走这里（单元测试手搓的报告、以及任何
 * 没提供复刻内容的调用方）。深青页眉 → 四格指标 → 分节卡片 → 结果适用范围。
 */
private class ReportPainter(private val context:Context,private val doc:ReportDoc) {
    private val document=PdfDocument()
    private val font:Typeface=ResourcesCompat.getFont(context,R.font.source_han)?:Typeface.DEFAULT
    private var page:PdfDocument.Page?=null
    private var paper:Canvas?=null
    private var number=0
    private var y=0f

    fun render(out:OutputStream){
        try{
            newPage();header();metrics();doc.sections.forEachIndexed{i,s->section(i,s)};disclaimer()
            closePage();document.writeTo(out)
        }finally{runCatching{closePage()};document.close()}
    }

    private fun newPage(){
        closePage();number++
        val p=document.startPage(PdfDocument.PageInfo.Builder(PW,PH,number).create())
        page=p;paper=p.canvas;y=MARGIN
        if(number>1){
            text(fit(doc.title,PW-2*MARGIN-60f),MARGIN,MARGIN+2f,9f,INK,true)
            text("接上页",PW-MARGIN,MARGIN+2f,7f,MUTED,false,Paint.Align.RIGHT)
            y=MARGIN+16f
        }
    }

    private fun closePage(){
        val p=page?:return
        val c=p.canvas
        c.drawRect(MARGIN,PH-34f,PW-MARGIN,PH-33.4f,filling(LINE))
        text("肌衡Duo · 患者训练报告 · ${doc.reportNo}",MARGIN,PH-21f,6.6f,MUTED)
        text("第 $number 页",PW-MARGIN,PH-21f,6.6f,MUTED,false,Paint.Align.RIGHT)
        document.finishPage(p);page=null;paper=null
    }

    private fun ensure(space:Float){if(y+space>PH-52f)newPage()}

    private fun header(){
        val c=paper?:return
        val top=y;val h=132f
        c.drawRoundRect(MARGIN,top,PW-MARGIN,top+h,16f,16f,Paint(Paint.ANTI_ALIAS_FLAG).apply{
            shader=LinearGradient(MARGIN,top,PW-MARGIN,top+h,0xFF11806E.toInt(),0xFF08463E.toInt(),Shader.TileMode.CLAMP)
        })
        text("肌衡Duo · 患者训练报告",MARGIN+22f,top+32f,15f,WHITE,true)
        text("MYOBALANCE DUO · PATIENT REPORT",MARGIN+22f,top+45f,6.5f,0xFFB9E2DA.toInt())
        doc.badge?.takeIf{it.isNotBlank()}?.let{badge->
            val w=paint(7.5f,WHITE,true).measureText(badge)+22f
            val left=PW-MARGIN-22f-w
            c.drawRoundRect(left,top+18f,left+w,top+38f,10f,10f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0x33FFFFFF;style=Paint.Style.FILL})
            text(badge,left+w/2f,top+31f,7.5f,WHITE,true,Paint.Align.CENTER)
        }
        c.drawRect(MARGIN+22f,top+58f,PW-MARGIN-22f,top+58.7f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0x33FFFFFF;style=Paint.Style.FILL})
        val room=PW-2*MARGIN-48f
        val size=if(width(doc.title,22f,true)>room)18f else 22f
        text(fit(doc.title,size,room,true),MARGIN+22f,top+90f,size,WHITE,true)
        text("报告编号 ${doc.reportNo}    ·    生成时间 ${doc.generatedAt}",MARGIN+22f,top+111f,7.5f,0xFFC9EAE3.toInt())
        y=top+h+14f
    }

    private fun metrics(){
        val items=doc.metrics.take(4)
        if(items.isEmpty())return
        val gap=8f;val w=(PW-2*MARGIN-gap*(items.size-1))/items.size;val h=54f
        ensure(h+8f)
        var x=MARGIN
        for(m in items){
            card(x,y,x+w,y+h)
            text(fit(m.label,7.2f,w-20f),x+10f,y+16f,7.2f,MUTED)
            var size=15f
            while(size>9f&&width(m.value,size,true)>w-20f)size-=1f
            text(m.value,x+10f,y+35f,size,INK,true)
            m.hint?.takeIf{it.isNotBlank()}?.let{text(fit(it,6.4f,w-20f),x+10f,y+47f,6.4f,MUTED)}
            x+=w+gap
        }
        y+=h+16f
    }

    private fun keep(space:Float){
        if(y+space<=PH-52f)return
        if(space<=PH-52f-MARGIN||y>MARGIN+120f)newPage() else ensure(38f)
    }

    private fun rowsHeight(items:List<Pair<String,String>>):Float{
        val valueW=PW-2*MARGIN-12f*2-142f-12f
        val prepared=items.map{wrap(it.second.ifBlank{"—"},9.5f,valueW)}
        return 18f+prepared.sumOf{maxOf(1,it.size)}*12f+(prepared.size-1)*7f
    }

    private fun linesHeight(items:List<String>):Float{
        val prepared=items.map{wrap(it,9.2f,PW-2*MARGIN-40f)}
        return 16f+prepared.sumOf{maxOf(1,it.size)}*12f+(prepared.size-1)*6f
    }

    private fun noteHeight(value:String)=16f+wrap(value,9f,PW-2*MARGIN-42f).size*12f

    private fun sectionHeight(s:ReportSection):Float{
        var h=0f
        if(s.rows.isNotEmpty())h+=rowsHeight(s.rows)
        s.lines?.takeIf{it.isNotEmpty()}?.let{h+=linesHeight(it)}
        s.note?.takeIf{it.isNotBlank()}?.let{h+=noteHeight(it)}
        return h
    }

    private fun section(index:Int,s:ReportSection){
        keep(24f+sectionHeight(s)+12f)
        text(String.format(Locale.ROOT,"%02d",index+1),MARGIN+2f,y+12f,10f,ACCENT,true)
        text(fit(s.title,12.5f,PW-2*MARGIN-110f,true),MARGIN+26f,y+12f,12.5f,INK,true)
        s.badge?.takeIf{it.isNotBlank()}?.let{badge->
            val w=paint(7f,ACCENT,true).measureText(badge)+18f
            val left=PW-MARGIN-w
            card(left,y+1f,left+w,y+17f,0xFFE8F3F0.toInt(),0xFFCFE6E0.toInt())
            text(badge,left+w/2f,y+12f,7f,ACCENT,true,Paint.Align.CENTER)
        }
        y+=24f
        if(s.rows.isNotEmpty())rows(s.rows)
        s.lines?.takeIf{it.isNotEmpty()}?.let{lines(it)}
        s.note?.takeIf{it.isNotBlank()}?.let{note(it)}
        y+=10f
    }

    private fun rows(items:List<Pair<String,String>>){
        val padX=12f;val labelW=142f;val valueRight=PW-MARGIN-padX;val valueW=PW-2*MARGIN-padX*2-labelW-12f
        val lineH=12f;val gap=7f
        val prepared=items.map{it.first to wrap(it.second.ifBlank{"—"},9.5f,valueW)}
        val h=18f+prepared.sumOf{maxOf(1,it.second.size)}*lineH+(prepared.size-1)*gap
        ensure(h+4f);card(MARGIN,y,PW-MARGIN,y+h)
        var baseline=y+18f
        prepared.forEach{(label,value)->
            text(fit(label,9f,labelW),MARGIN+padX,baseline,9f,MUTED)
            value.forEachIndexed{i,line->text(line,valueRight,baseline+i*lineH,9.5f,INK,false,Paint.Align.RIGHT)}
            baseline+=maxOf(1,value.size)*lineH+gap
        }
        y+=h+8f
    }

    private fun lines(items:List<String>){
        val prepared=items.map{wrap(it,9.2f,PW-2*MARGIN-40f)}
        val lineH=12f;val gap=6f
        var index=0
        while(index<prepared.size){
            val budget=PH-52f-y-16f-4f
            if(budget<24f&&y>MARGIN+40f){newPage();continue}
            var used=0f;var end=index
            while(end<prepared.size){
                val height=maxOf(1,prepared[end].size)*lineH+gap
                if(used+height>budget&&end>index)break
                used+=height;end++
            }
            val h=16f+used-gap
            card(MARGIN,y,PW-MARGIN,y+h)
            var baseline=y+16f
            for(k in index until end){
                paper?.drawCircle(MARGIN+13f,baseline-3f,1.6f,filling(ACCENT))
                prepared[k].forEachIndexed{i,line->text(line,MARGIN+22f,baseline+i*lineH,9.2f,INK)}
                baseline+=maxOf(1,prepared[k].size)*lineH+gap
            }
            y+=h+8f
            index=end
            if(index<prepared.size)newPage()
        }
    }

    private fun note(value:String){
        val body=wrap(value,9f,PW-2*MARGIN-42f)
        val h=16f+body.size*12f
        ensure(h+6f)
        val c=paper?:return
        c.drawRoundRect(MARGIN,y,PW-MARGIN,y+h,6f,6f,filling(0xFFF1F7F5.toInt()))
        c.drawRoundRect(MARGIN,y,MARGIN+3f,y+h,1.5f,1.5f,filling(ACCENT))
        body.forEachIndexed{i,line->text(line,MARGIN+16f,y+14f+i*12f,9f,INK)}
        y+=h+8f
    }

    private fun disclaimer(){
        if(doc.disclaimer.isBlank())return
        val body=wrap(doc.disclaimer,7.4f,PW-2*MARGIN-24f)
        val h=14f+body.size*10.5f
        ensure(h+10f)
        val c=paper?:return
        c.drawRoundRect(MARGIN,y,PW-MARGIN,y+h,6f,6f,filling(0xFFF6F8F7.toInt()))
        c.drawRoundRect(MARGIN,y,PW-MARGIN,y+h,6f,6f,stroking(LINE))
        body.forEachIndexed{i,line->text(line,MARGIN+12f,y+13f+i*10.5f,7.4f,MUTED)}
        y+=h
    }

    private fun paint(size:Float,color:Int,bold:Boolean=false,align:Paint.Align=Paint.Align.LEFT)=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        typeface=if(bold)Typeface.create(font,Typeface.BOLD) else font
        textSize=size;this.color=color;textAlign=align
    }
    private fun filling(color:Int)=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.FILL;this.color=color}
    private fun stroking(color:Int)=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=0.8f;this.color=color}

    private fun text(value:String,x:Float,baseline:Float,size:Float,color:Int,bold:Boolean=false,align:Paint.Align=Paint.Align.LEFT){
        if(value.isEmpty())return
        paper?.drawText(value,x,baseline,paint(size,color,bold,align))
    }

    private fun card(left:Float,top:Float,right:Float,bottom:Float,fill:Int=CARD,border:Int=LINE){
        val c=paper?:return
        c.drawRoundRect(left,top,right,bottom,8f,8f,filling(fill))
        c.drawRoundRect(left,top,right,bottom,8f,8f,stroking(border))
    }

    private fun width(value:String,size:Float,bold:Boolean=false)=paint(size,INK,bold).measureText(value)

    private fun wrap(value:String,size:Float,maxWidth:Float):List<String>{
        if(value.isBlank())return listOf("")
        val p=paint(size,INK)
        val out=mutableListOf<String>()
        for(raw in value.split('\n')){
            var rest=raw.trim()
            if(rest.isEmpty()){out+="";continue}
            while(p.measureText(rest)>maxWidth){
                val n=p.breakText(rest,true,maxWidth,null).coerceAtLeast(1)
                out+=rest.substring(0,n).trimEnd()
                rest=rest.substring(n).trimStart()
                if(rest.isEmpty())break
            }
            if(rest.isNotEmpty())out+=rest
        }
        return if(out.isEmpty())listOf("") else out
    }

    private fun fit(value:String,size:Float,maxWidth:Float,bold:Boolean=false):String{
        val p=paint(size,INK,bold)
        if(p.measureText(value)<=maxWidth)return value
        var text=value
        while(text.length>1&&p.measureText(text+"…")>maxWidth)text=text.dropLast(1)
        return "$text…"
    }

    private fun fit(value:String,maxWidth:Float)=fit(value,9f,maxWidth)

    private companion object {
        private const val PW=595
        private const val PH=842
        private const val MARGIN=36f
        private val INK=0xFF1B2A27.toInt()
        private val MUTED=0xFF6D7C79.toInt()
        private val ACCENT=0xFF0F7A69.toInt()
        private val LINE=0xFFE2E8E6.toInt()
        private val CARD=0xFFF7F9F8.toInt()
        private val WHITE=0xFFFFFFFF.toInt()
    }
}
