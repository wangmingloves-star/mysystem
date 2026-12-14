package com.example.mysystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val types=listOf("全部","随手记","照片","录音","学习","冒险","心情","提醒","周小结")
private const val batchSize=30

// Group attachments first: a twenty-photo entry still has one result. Match a
// literal phrase, including SQL wildcard characters. Return only a short excerpt.
private const val footprintSql="""
WITH records(id,day,kind,host,body,stamp) AS (
    SELECT id,entry_date,'随手记','note',coalesce(nullif(content,'（多媒体随手记）'),''),created_at
      FROM notes WHERE deleted_at IS NULL
    UNION ALL SELECT id,date,'冒险','adventure_log',quest_text||' '||coalesce(completion_note,''),completed_at
      FROM adventure_logs WHERE deleted_at IS NULL AND status='completed'
    UNION ALL SELECT x.id,x.date,'学习','',trim(coalesce(p.name,'')||' '||x.product||' '||x.minimum_action||
      ' '||x.anchor||' '||x.next_step||' '||x.blocker||' '||x.reflection||' '||
      coalesce((SELECT group_concat(f.content,' ') FROM session_feedbacks f
         WHERE f.session_id=x.id AND f.deleted_at IS NULL),'')),x.created_at
      FROM study_sessions x LEFT JOIN study_plans p ON x.plan_id=p.id AND p.deleted_at IS NULL
      WHERE x.deleted_at IS NULL AND x.record_state='saved'
    UNION ALL SELECT day,day,'心情','',trim(mood||' '||energy||' '||reflection),day
      FROM trail_days WHERE mood<>'' OR energy<>'' OR reflection<>''
    UNION ALL SELECT id,date(scheduled_at,'localtime'),'提醒','',title,scheduled_at
      FROM reminders WHERE deleted_at IS NULL
    UNION ALL SELECT id,week_start,'周小结','',trim(summary||' '||next_step),week_start
      FROM weekly_reviews WHERE deleted_at IS NULL
), media AS (
    SELECT host_id,host_type,sum(type='photo') photos,sum(type='audio') audio,
        min(CASE WHEN type='photo' THEN sha256 END) cover,
        group_concat(coalesce(edited_transcript,machine_transcript,''),' ') transcript
      FROM media_attachments WHERE deleted_at IS NULL GROUP BY host_id,host_type
), matches AS (
    SELECT r.id,r.day,r.kind,r.stamp,m.photos,m.audio,m.cover,trim(r.body||' '||coalesce(m.transcript,'')) content
      FROM records r LEFT JOIN media m ON m.host_id=r.id AND m.host_type=r.host
      WHERE r.day BETWEEN ? AND ? AND (?='' OR r.kind=?)
        AND (?='' OR (?='照片' AND m.photos>0) OR (?='录音' AND m.audio>0))
)
SELECT id,day,kind,photos,audio,cover,substr(content,max(1,instr(lower(content),lower(?))-16),130) excerpt
  FROM matches WHERE instr(lower(content),lower(?))>0
  ORDER BY day DESC,stamp DESC,kind,id LIMIT ?
"""

internal fun AppDb.findFootprints(term:String, type:String="全部", from:String="", to:String="", limit:Int=batchSize+1):List<Row> {
    val media=if(type=="照片" || type=="录音")type else ""
    val kind=if(media.isEmpty() && type!="全部")type else ""
    val text=term.trim()
    return query(footprintSql,arrayOf(from,to.ifEmpty{"9999-12-31"},kind,kind,media,media,media,text,text,limit.toString()))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FootprintSearch(db:AppDb,close:()->Unit,open:(String)->Unit) {
    var term by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("全部") }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    val rev=LocalRevision.current
    val ctx=LocalContext.current
    val start=from.takeIf{it.isNotEmpty()}?.let { LocalDate.parse(it) }
    val end=to.takeIf{it.isNotEmpty()}?.let { LocalDate.parse(it) }
    val today=LocalDate.now()
    var count by remember(term,type,from,to) {mutableIntStateOf(batchSize)}
    val results by produceState<List<Row>?>(null,term,type,from,to,rev,count) {
        value=null
        if(term.isNotBlank()) delay(180)
        value=withContext(Dispatchers.IO){db.findFootprints(term,type,from,to,count+1)}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val focus=LocalFocusManager.current
        Surface(Modifier.fillMaxSize(),color=JournalPalette.paper) {
            Box(Modifier.safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=800.dp).fillMaxWidth().padding(horizontal=16.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text("搜索足迹",Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold)
                        TextButton(onClick=close){Text("返回日历")}
                    }
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=24.dp)) {
                        item {
                            OutlinedTextField(term,{term=it},Modifier.fillMaxWidth().testTag("footprint-query"),
                                label={Text("搜索文字或录音转写")},singleLine=true,
                                leadingIcon={JournalIcon("search",20.dp)},
                                trailingIcon={if(term.isNotEmpty())TextButton({term=""}){Text("清空")}},
                                shape=RoundedCornerShape(16.dp),colors=journalFieldColors(),
                                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                                keyboardActions=KeyboardActions(onSearch={focus.clearFocus()}))
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                types.forEach { label ->
                                    FilterChip(type==label,{focus.clearFocus(); type=label},{Text(label)})
                                }
                            }
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                TextButton({
                                    val max=end?:LocalDate.of(2200,1,1)
                                    journalPickDay(ctx,start?:minOf(max,today),LocalDate.of(1900,1,1),max){from=it.toString()}
                                }) {Text(if(start==null)"起始日期" else "从 $from")}
                                TextButton({
                                    val min=start?:LocalDate.of(1900,1,1)
                                    journalPickDay(ctx,end?:maxOf(min,today),min,LocalDate.of(2200,1,1)){to=it.toString()}
                                }) {Text(if(end==null)"结束日期" else "至 $to")}
                                if(start!=null || end!=null) TextButton({from="";to=""}){Text("不限日期")}
                            }
                        }
                        val rows=results
                        when {
                            rows==null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            rows.isEmpty() -> item {Text("没有找到记录，试试换个词或放宽日期。",color=JournalPalette.muted)}
                            else -> {
                                items(rows.take(count),key={"${it["kind"]}/${it["id"]}"}) { row ->
                                    SearchHit(db,row){open(row.studyText("day"))}
                                }
                                if(rows.size>count) item { TextButton({count+=batchSize}){Text("显示更多")} }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHit(db:AppDb,row:Row,open:()->Unit) {
    val photos=row.studyNumber("photos").toInt()
    val audio=row.studyNumber("audio").toInt()
    val details=listOfNotNull(row.studyText("day"),row.studyText("kind"),
        if(photos>0)"$photos 张照片" else null,if(audio>0)"$audio 段录音" else null).joinToString(" · ")
    Surface(onClick=open,shape=RoundedCornerShape(16.dp),color=JournalPalette.surface,
        modifier=Modifier.fillMaxWidth().testTag("hit-${row["kind"]}-${row["id"]}")) {
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val hash=row["cover"] as? String
            if(hash!=null) key(hash) {
                val file=MediaFiles.locate(db.filesDir,mapOf("sha256" to hash,"relative_path" to "media/$hash"))
                val image=mediaBitmap(file,160)
                if(image!=null) Image(image.asImageBitmap(),null,
                    Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Crop)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(details,color=JournalPalette.pine,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                val body=row.studyText("excerpt")
                if(body.isNotEmpty())Text(body,maxLines=3,overflow=TextOverflow.Ellipsis)
            }
            JournalIcon("chevron_right",18.dp,JournalPalette.muted)
        }
    }
}
