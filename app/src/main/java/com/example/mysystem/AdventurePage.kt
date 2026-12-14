package com.example.mysystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

private val durations=linkedMapOf("5m" to "5 分钟","30m" to "30 分钟","half_day" to "半天")
private val scenes=linkedMapOf("any" to "不限场景","indoor" to "室内","outdoor" to "户外")
private val categories=linkedMapOf("micro_awakening" to "微觉醒","world_exploration" to "世界探索","real_connection" to "真实连接","protagonist_choice" to "主角抉择")

internal class Adventures(private val store:AppDb) {
    fun current(day:String) = store.query("""SELECT * FROM adventure_logs WHERE deleted_at IS NULL
        AND date=? AND status IN ('drawn','accepted') ORDER BY created_at DESC,id LIMIT 1""",arrayOf(day)).firstOrNull()

    private fun replace(day:String, oldId:String?, fields:Row, clueId:String?=null):String {
        val old=current(day)
        check(old?.get("id")==oldId && old?.get("status")!="accepted") { "冒险状态已变化，请刷新后重试" }
        if(clueId!=null) check(store.query("SELECT 1 FROM trail_curiosity WHERE id=? AND resolved=0",
            arrayOf(clueId)).isNotEmpty()) { "这条好奇已探索或不存在，请重新选择" }
        if(oldId!=null) store.update("adventure_logs",oldId,mapOf("status" to "abandoned"))
        val id=store.insert("adventure_logs",fields+("date" to day))
        if(clueId!=null) store.setPref("adventure_clue/$id",clueId)
        return id
    }

    fun draw(day:String,old:Row?,duration:String,scene:String,category:String) = store.tx {
        val card=store.candidate(duration,scene,category)
        store.markSeen(day,card)
        replace(day,old?.get("id") as? String,mapOf("status" to "drawn","template_id" to card.template,"source" to "local_pool",
            "quest_text" to card.question+"\n"+card.paths[1]))
    }
    fun choose(day:String,invite:Invitation,pace:Int) = store.tx {
        replace(day,null,mapOf("status" to "accepted","template_id" to invite.template,
            "source" to if(invite.template==null)"user_custom" else "local_pool",
            "quest_text" to invite.question+"\n"+invite.paths[pace]),invite.clue)
    }
    fun putDown(id:String) = store.tx {
        check(store.get("adventure_logs",id)?.get("status") in listOf("accepted","drawn"))
        store.update("adventure_logs",id,mapOf("status" to "abandoned"))
    }
    fun custom(day:String,old:Row?,text:String,ai:Boolean,clueId:String?=null) = store.tx {
        require(text.isNotBlank())
        replace(day,old?.get("id") as? String,mapOf("quest_text" to text.trim(),"source" to if(ai)"deepseek_ai" else "user_custom",
            "status" to if(ai)"drawn" else "accepted"),clueId)
    }
    fun rewrite(id:String,text:String) = store.tx {
        require(text.isNotBlank()){"请写下想做的事"}
        check(store.get("adventure_logs",id)?.get("status") in listOf("accepted","drawn")){"该冒险已结束"}
        store.update("adventure_logs",id,mapOf("quest_text" to text.trim(),"source" to "user_custom","status" to "accepted"))
    }
    fun accept(id:String) = store.tx {
        check(store.get("adventure_logs",id)?.get("status")=="drawn") { "请重新查看当前冒险" }
        store.update("adventure_logs",id,mapOf("status" to "accepted"))
    }
    fun complete(id:String,note:String,media:List<Row>) = store.tx {
        val log=store.get("adventure_logs",id)
        check(log!=null && log["status"]=="accepted") { "该冒险已结束" }
        store.update("adventure_logs",id,mapOf("status" to "completed","completion_note" to note,"completed_at" to Instant.now().toString()))
        store.attachMedia("adventure_log", id, media)
        val clueId=store.pref("adventure_clue/$id")
        if(clueId.isNotBlank()){
            store.db.execSQL("UPDATE trail_curiosity SET resolved=1 WHERE id=?",arrayOf(clueId))
            store.db.execSQL("INSERT INTO trail_seen(day,clue_id) SELECT ?,id FROM trail_curiosity WHERE id=?",
                arrayOf(log.studyText("date"),clueId))
        }
    }
}


private val badges=linkedMapOf("micro_awakening" to "感官觉醒","world_exploration" to "地图解锁","real_connection" to "信号发射","protagonist_choice" to "主角主权")

@Composable
internal fun AdventurePage(
    db: AppDb, changed: () -> Unit,
    worldOpen: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    onCalendar: (LocalDate) -> Unit = {}, onClose: () -> Unit = {}
) {
    var library by rememberSaveable {mutableStateOf(false)}
    var category by rememberSaveable {mutableStateOf("all")}
    var duration by rememberSaveable {mutableStateOf("5m")}
    var scene by rememberSaveable {mutableStateOf("any")}
    val service=remember(db){Adventures(db)}
    val now=LocalDateTime.now()
    val today=now.toLocalDate()
    val day=today.toString()
    val rev=LocalRevision.current
    val quest=remember(day,rev){service.current(day)}
    val state=remember(rev,day){db.dayState(today)}
    val pace=(state["pace"] as? Number)?.toInt()?:1
    val rest=state.studyFlag("rest")
    var exploreAgain by rememberSaveable(day){mutableStateOf(false)}
    val latest=remember(rev,day){db.query("SELECT quest_text,completion_note FROM adventure_logs WHERE date=? AND deleted_at IS NULL AND status='completed' ORDER BY completed_at DESC,id LIMIT 1",arrayOf(day)).firstOrNull()}
    val invite=remember(day,rev,quest,rest,library,exploreAgain){
        if(quest==null && !rest && !library && (exploreAgain || latest==null))
            try { db.dailyInvite(today) } catch(_:IllegalArgumentException){null}
        else null
    }
    var seed by rememberSaveable{mutableStateOf("")}
    var selectedClue by rememberSaveable(day){mutableStateOf<String?>(null)}
    var filter by rememberSaveable{mutableStateOf(false)}
    var showClues by rememberSaveable{mutableStateOf(false)}
    val logCount=remember(rev){db.query("SELECT count(*) n FROM adventure_logs WHERE deleted_at IS NULL AND status='completed'").single().studyNumber("n").toInt()}
    val templates=remember(rev){db.query("SELECT id,category FROM adventure_templates WHERE deleted_at IS NULL")}
    val templateBadges=remember(templates){templates.associate{it["id"] to it["category"].toString()}}
    var notice by rememberSaveable {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var dialog by rememberSaveable {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var choices by remember(day) {mutableStateOf<List<AiCard>>(emptyList())}
    fun action(work:()->Unit){
        notice=""
        try {work();changed()}catch(e:Exception){notice="操作未完成 · "+e.localizedMessage}
    }
    fun draw(){service.draw(day,quest,duration,scene,category);choices=emptyList()}
    Column(Modifier.fillMaxSize()){
        val heading:@Composable ()->Unit = {
            Column {
                Text("今日冒险",fontSize=24.sp,fontWeight=FontWeight.Bold,color=JournalPalette.ink)
                Text("去发现一件自己真正好奇的事。",fontSize=12.sp,lineHeight=17.sp,color=JournalPalette.muted)
            }
        }
        val segments:@Composable ()->Unit = {
            SingleChoiceSegmentedButtonRow(Modifier.widthIn(max=300.dp).fillMaxWidth()){
                listOf("今日邀请","图鉴 ($logCount)").forEachIndexed { i,label->
                    SegmentedButton(selected=library==(i==1),onClick={library=i==1},
                        shape=SegmentedButtonDefaults.itemShape(i,2)){Text(label,maxLines=1)}
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start=24.dp,end=12.dp,bottom=12.dp)){
            if(maxWidth>=540.dp) Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)){heading()};segments()
                IconButton(onClose,Modifier.semantics{contentDescription="关闭"}){JournalIcon("close",20.dp,JournalPalette.muted)}
            } else Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(verticalAlignment=Alignment.Top){Box(Modifier.weight(1f)){heading()}
                    IconButton(onClose,Modifier.semantics{contentDescription="关闭"}){JournalIcon("close",20.dp,JournalPalette.muted)}}
                segments()
            }
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val scroll=rememberScrollState()
        LaunchedEffect(library,quest?.get("id"),quest?.get("status")){scroll.scrollTo(0)}
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(start=24.dp,end=24.dp,top=6.dp,bottom=32.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)){
            GrowthBanner(db, now, footprintTotal(db), changed, worldOpen, onCalendar)
            if(library){
                LibraryContent(db,logCount,templates.size){dialog="card"}
            } else {
                if(quest==null && latest!=null){
                    QuestBox {
                        Text("今天的发现",color=JournalPalette.amber,fontWeight=FontWeight.Bold)
                        Text(latest.studyText("completion_note").ifBlank{latest.studyText("quest_text")})
                        StudyWrap{
                            TextButton({library=true}){Text("翻看图鉴")}
                            if(!exploreAgain && !rest)TextButton({action { db.dailyInvite(today,true);exploreAgain=true }}){Text("再探索一次")}
                        }
                    }
                }
                if(quest==null && invite!=null && choices.isEmpty()){
                    QuestBox {
                        Text(if(invite.clue!=null)"来自你的好奇清单" else "今天的问题",fontSize=13.sp,color=JournalPalette.pine)
                        Text(invite.question,fontSize=21.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
                        invite.paths.forEachIndexed { i,path->
                            Surface({db.setDay(today,"pace",i);changed()},Modifier.fillMaxWidth(),
                                shape=RoundedCornerShape(14.dp),color=if(i==pace)JournalPalette.pineSoft else JournalPalette.surfaceWarm){
                                Column(Modifier.padding(14.dp)){
                                    Text((if(i==pace)"✓  " else "")+paceNames[i]+(if(i==1 && invite.duration!=null)"  ·  "+durations[invite.duration] else ""),fontWeight=FontWeight.Bold,color=JournalPalette.pine)
                                    Text(path,fontSize=14.sp,lineHeight=21.sp)
                                }
                            }
                        }
                        StudyWrap {
                            PanelButton("就试这个","flag_rounded",enabled=!busy,filled=true){action{service.choose(day,invite,pace)}}
                            TextButton({selectedClue=invite.clue;seed=invite.paths[pace];dialog="custom"}){Text("自己改写")}
                            TextButton({action{db.dailyInvite(today,true)}},enabled=!busy){Text("换个问题")}
                            TextButton({db.setDay(today,"rest",1);changed()}){Text("今天休息")}
                        }
                    }
                } else if(rest && quest==null) {
                    QuestBox {
                        Text("今天留白。想出发时，再回来。")
                        TextButton({db.setDay(today,"rest",0);changed()}){Text("我想试试了")}
                    }
                }
                if(quest?.get("status")!="accepted"){
                    StudyWrap{
                        PanelButton("自创冒险","edit_outlined",!busy){selectedClue=null;seed="";dialog="custom"}
                        TextButton({showClues=!showClues}){Text("好奇清单")}
                        TextButton({filter=!filter}){Text("按场景抽卡 · AI")}
                    }
                    if(showClues)ClueList(db,changed){item->
                        selectedClue=item.studyText("id")
                        seed=item.studyText("title")
                        dialog="custom"
                    }
                }
                if(filter && quest?.get("status")!="accepted") QuestBox {
                    Text("按你当下的空闲与场景挑选",fontSize=12.5.sp,color=JournalPalette.muted,fontWeight=FontWeight.SemiBold)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        listOf("5m" to "5 分钟","30m" to "30 分钟","half_day" to "半天").forEach{(key,label)->
                            FilterChip(duration==key,{duration=key},{Text(label,fontSize=12.sp)},enabled=!busy)
                        }
                        listOf("any" to "不限场景","indoor" to "室内","outdoor" to "户外").forEach{(key,label)->
                            FilterChip(scene==key,{scene=key},{Text(label,fontSize=12.sp)},enabled=!busy)
                        }
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        (mapOf("all" to "全部维度")+badges).forEach{(key,label)->
                            FilterChip(category==key,{category=key},{Text(label,fontSize=12.sp)},enabled=!busy)
                        }
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        PanelButton(if(quest==null)"抽一张" else "换一张","casino_outlined",!busy,true){action{draw()}}

                        PanelButton("AI 定制","auto_awesome_outlined",!busy){dialog="ai"}
                    }
                }
                if(choices.isNotEmpty()) {
                    TextButton({choices=emptyList()}){Text("回到本地邀请")}
                    Text("DeepSeek 为你定制了 3 张专属支线卡（点选一张开启）：",fontSize=13.5.sp,fontWeight=FontWeight.Bold)
                    choices.forEachIndexed{i,card->
                        OutlinedCard(onClick={action{service.custom(day,quest,card.title+"\n"+card.description,true);choices=emptyList()}},
                            enabled=!busy,modifier=Modifier.fillMaxWidth(),border=BorderStroke(1.dp,JournalPalette.pine.copy(alpha=.35f))){
                            Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Box(Modifier.size(30.dp).background(JournalPalette.pineSoft,CircleShape),contentAlignment=Alignment.Center){Text("${i+1}",color=JournalPalette.pine)}
                                Column {Text(card.title,fontWeight=FontWeight.Bold);Text(card.description)}
                            }
                        }
                    }
                }
                if(quest!=null) key(quest["id"]){
                    val id=quest["id"] as String
                    val accepted=quest["status"]=="accepted"
                    val text=quest["quest_text"].toString()
                    var media by remember{mutableStateOf<List<Row>>(emptyList())}
                    val shape=RoundedCornerShape(20.dp)
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(JournalPalette.surface,JournalPalette.amberSoft)),shape)
                        .border(1.4.dp,JournalPalette.amber.copy(alpha=.45f),shape).padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            StatusPill(when(quest["source"]){
                                "user_custom"->"主角自创奇遇";"deepseek_ai"->"DeepSeek 定制奇遇"
                                else->badges[templateBadges[quest["template_id"]]]?:"本地精选奇遇"
                            },JournalPalette.amber,JournalPalette.amberSoft)
                            StatusPill(if(accepted)"挑战进行中" else "待你拍板接取",if(accepted)JournalPalette.pine else JournalPalette.muted,if(accepted)JournalPalette.pineSoft else JournalPalette.surface)
                        }
                        Text(text.substringBefore('\n'),fontWeight=FontWeight.Bold,fontSize=21.sp,color=JournalPalette.ink)
                        val detail=text.substringAfter('\n',"")
                        if(detail.isNotBlank())Text(detail,fontSize=14.5.sp,lineHeight=23.sp)
                        if(accepted) AdventureMediaEditor(db,{media=it}){ ready ->
                            PanelButton("盖章留痕","verified_rounded",!busy && ready,true){dialog="stamp"}
                        } else FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            PanelButton("接下冒险","flag_rounded",!busy,true,JournalPalette.amber){action{service.accept(id);choices=emptyList()}}
                            PanelButton("不感兴趣，换一张",enabled=!busy){action{draw()}}
                        }
                    }
                    StudyWrap {
                        TextButton({seed=text;dialog="rewrite"}){Text("改成我的版本")}
                        TextButton({action { db.tx {service.putDown(id);db.dailyInvite(today,true)} }}){Text("换个问题")}
                        TextButton({action { db.tx {service.putDown(id);db.setDay(today,"rest",1)} }}){Text("今天放下")}
                    }
                    if(dialog=="rewrite"){
                        PanelDialog("改成我的版本","就这样试试",{dialog=""},{
                            action{service.rewrite(id,seed);dialog=""}
                        }){Entry("想怎样尝试",seed){seed=it}}
                    }
                    if(dialog=="stamp"){
                        var note by rememberSaveable{mutableStateOf("")}
                        var clue by rememberSaveable{mutableStateOf("")}
                        PanelDialog("留下这一刻","盖章",{dialog=""},{
                            action{db.tx {
                                service.complete(id,note,media)
                                if(clue.isNotBlank())db.addClue(clue)
                            };exploreAgain=false;notice="已盖章，收进了你的足迹。";dialog=""}
                        }){
                            Column{
                                Entry("有什么出乎你的意料？",note){note=it}
                                Entry("我还想知道……（可选）",clue){clue=it}
                            }
                        }
                    }
                }
            }
            if(notice.isNotEmpty()) Text(notice,Modifier.fillMaxWidth().background(JournalPalette.pineSoft,RoundedCornerShape(12.dp)).padding(14.dp),
                color=JournalPalette.pineDeep,fontWeight=FontWeight.SemiBold)
        }
    }
    if(dialog=="custom"){
        var text by rememberSaveable{mutableStateOf(seed)}
        PanelDialog(if(selectedClue==null)"本人自创今日冒险" else "从好奇清单出发","接下冒险",{dialog="";selectedClue=null},{
            action{
                require(text.isNotBlank()){"请填写冒险内容"}
                service.custom(day,quest,text,false,selectedClue)
                choices=emptyList();dialog="";selectedClue=null;showClues=false
            }
        }){Entry("想做的事",text){text=it}}
    }
    if(dialog=="card") AddPoolCard({dialog=""}){card->
        action{db.insert("adventure_templates",card);notice="✓ 新冒险卡已永久收入你的本地卡池！"};dialog=""
    }
    if(dialog=="ai") TailoredDialog({dialog=""}){energy,mood,share->
        dialog="";busy=true;notice=""
        scope.launch{
            try{
                val snippets=if(share) db.query("SELECT content FROM notes WHERE deleted_at IS NULL ORDER BY created_at DESC LIMIT 5")
                    .map{it["content"].toString().trim()}.filter{it.isNotEmpty()}.map{if(it.length>60)it.take(60)+"…" else it} else emptyList()
                choices=AiClient(db).adventures(energy,duration,scene,mood,snippets)
            }catch(e:CancellationException){throw e}catch(e:Exception){
                val reason=when((e as? AiException)?.reason){
                    AiFailure.missingKey->"尚未配置 API Key"
                    AiFailure.timeout->"请求超时"
                    AiFailure.network->"网络或密钥存储不可用"
                    else->"AI 返回异常"
                }
                action{draw();notice="$reason，已为你从本地精选卡池抽取。"}
            }finally{busy=false}
        }
    }
}

@Composable
private fun QuestBox(content:@Composable ColumnScope.()->Unit){
    Surface(shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,JournalPalette.line),color=JournalPalette.surface,modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
}

@Composable
private fun LibraryContent(db:AppDb,logCount:Int,count:Int,add:()->Unit){
    val revision=LocalRevision.current
    val collected=remember(revision){db.query("""SELECT t.category,count(*) n FROM adventure_logs l JOIN adventure_templates t ON t.id=l.template_id
        WHERE l.deleted_at IS NULL AND l.status='completed' AND l.source='local_pool' GROUP BY t.category""").associate{it.studyText("category") to it.studyNumber("n")}}
    QuestBox {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Text("$logCount 枚冒险印章 · $count 张灵感卡",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=15.sp)
            PanelButton("添专属卡","add",onClick=add)
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            badges.forEach{(k,badge)->StatusPill("$badge · 已解锁 ${collected[k]?:0} 次",JournalPalette.ink,JournalPalette.surfaceWarm)}
        }
    }
    if(logCount==0)Text("图鉴里还没有印章。下一次探索回来，留一句你的发现吧。",
        Modifier.fillMaxWidth().background(JournalPalette.surfaceWarm,RoundedCornerShape(16.dp)).padding(28.dp),fontSize=13.5.sp,
        lineHeight=21.5.sp,color=JournalPalette.muted,textAlign=TextAlign.Center)
    var theme by rememberSaveable{mutableStateOf("all")}
    var offset by rememberSaveable{mutableIntStateOf(0)}
    QuestSelect("按主题翻看",theme,mapOf("all" to "全部","other" to "自创与 AI") + categories){theme=it;offset=0}
    val selected=remember(theme,offset,revision){db.query("""SELECT l.* FROM adventure_logs l
        LEFT JOIN adventure_templates t ON l.template_id=t.id
        WHERE l.deleted_at IS NULL AND l.status='completed'
        AND (?='all' OR CASE WHEN l.source!='local_pool' THEN 'other' ELSE t.category END=?)
        ORDER BY l.completed_at DESC,l.created_at DESC,l.id LIMIT 13 OFFSET ?""",arrayOf(theme,theme,offset.toString()))}
    if(selected.isEmpty() && logCount>0)Text("这个主题还没有收录印章。",color=JournalPalette.muted)
    selected.take(12).forEach{r->key(r["id"]){
        Surface(shape=RoundedCornerShape(16.dp),border=BorderStroke(1.dp,JournalPalette.amber.copy(alpha=.35f)),color=JournalPalette.surface,modifier=Modifier.fillMaxWidth()){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    StatusPill("已盖章",JournalPalette.amber,JournalPalette.amberSoft);Text(r["date"].toString(),fontSize=12.sp,color=JournalPalette.muted)
                }
                Text(r["quest_text"].toString(),fontSize=15.5.sp,fontWeight=FontWeight.Bold)
                (r["completion_note"] as? String)?.takeIf{it.isNotBlank()}?.let{Text("留痕：$it",fontSize=13.5.sp,color=JournalPalette.ink)}
                MediaViewer(db,"adventure_log",r["id"].toString())
            }
        }
    }}
    StudyWrap{
        if(offset>0)TextButton({offset-=12}){Text("上一页")}
        if(selected.size>12)TextButton({offset+=12}){Text("下一页")}
    }
}

@Composable
private fun AddPoolCard(close:()->Unit,save:(Row)->Unit){
    var duration by rememberSaveable{mutableStateOf("5m")};var scene by rememberSaveable{mutableStateOf("any")}
    var category by rememberSaveable{mutableStateOf("micro_awakening")};var title by rememberSaveable{mutableStateOf("")}
    var desc by rememberSaveable{mutableStateOf("")};var error by rememberSaveable{mutableStateOf("")}
    PanelDialog("往本地卡池添一张专属冒险卡","收入卡池",close,{
        if(title.isBlank()||desc.isBlank())error="请填写冒险标题与具体行动描述"
        else save(mapOf("title" to title.trim(),"description" to desc.trim(),"category" to category,"duration_tag" to duration,"scene_tag" to scene))
    }){
        QuestSelect("所属主体性维度",category,badges.mapValues{(k,v)->"$v · ${categories[k]}"}){category=it}
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Box(Modifier.weight(1f)){QuestSelect("时长",duration,durations){duration=it}}
            Box(Modifier.weight(1f)){QuestSelect("场景",scene,scenes){scene=it}}
        }
        OutlinedTextField(title,{title=it},Modifier.fillMaxWidth(),shape=panelShape,colors=panelInputColors(),label={Text("卡片标题")},placeholder={Text("例如：夜色操场散步两圈")})
        OutlinedTextField(desc,{desc=it},Modifier.fillMaxWidth(),shape=panelShape,colors=panelInputColors(),label={Text("具体行动描述")},placeholder={Text("写清怎么做、留意什么细节…")},minLines=3)
        if(error.isNotEmpty())Text(error,color=JournalPalette.coral)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuestSelect(label:String,key:String,items:Map<String,String>,select:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    ExposedDropdownMenuBox(open,{open=!open}){
        OutlinedTextField(items[key].orEmpty(),{},Modifier.menuAnchor().fillMaxWidth(),readOnly=true,shape=panelShape,colors=panelInputColors(),label={Text(label)},
            trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(open)},singleLine=true)
        ExposedDropdownMenu(open,{open=false}){items.forEach{(k,v)->DropdownMenuItem(text={Text(v)},onClick={select(k);open=false})}}
    }
}

@Composable
private fun TailoredDialog(close:()->Unit,generate:(String,String,Boolean)->Unit){
    var energy by rememberSaveable{mutableStateOf("平稳")};var mood by rememberSaveable{mutableStateOf("")};var share by rememberSaveable{mutableStateOf(false)}
    PanelDialog("DeepSeek 现场定制奇遇","生成三张",close,{generate(energy,mood.trim(),share)}){
        Text("将发送精力、时长、场景和下方选填内容。",fontSize=12.5.sp,color=JournalPalette.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("有点疲惫/低电量","平稳","充沛想探索").forEach{FilterChip(energy==it,{energy=it},{Text(it,fontSize=12.sp)})}
        }
        OutlinedTextField(mood,{mood=it},Modifier.fillMaxWidth(),shape=panelShape,colors=panelInputColors(),label={Text("此刻的心情或处境（选填）")},minLines=2,
            placeholder={Text("例如：刚写完两小时资料脑子发木，外面正在下雨…")})
        Row(verticalAlignment=Alignment.CenterVertically){Text("发送最近 5 条手记（每条至多 60 字）",Modifier.weight(1f));Switch(share,{share=it})}
    }
}
@Composable
private fun ClueList(db:AppDb,changed:()->Unit,tryIt:(Row)->Unit){
    var title by rememberSaveable{mutableStateOf("")}
    val clues=remember(LocalRevision.current){db.query("SELECT * FROM trail_curiosity ORDER BY resolved,day DESC,rowid DESC")}
    QuestBox{
        Entry("有什么想试试？",title){title=it}
        Button({db.addClue(title);title="";changed()},enabled=title.isNotBlank()){Text("收进清单")}
        clues.forEach{item->
            val done=item.studyFlag("resolved")
            Text(item.studyText("title"),fontWeight=FontWeight.SemiBold)
            StudyWrap{
                if(!done)TextButton({tryIt(item)}){Text("今天就试")}
                TextButton({
                    db.db.execSQL("UPDATE trail_curiosity SET resolved=? WHERE id=?",arrayOf(if(done)0 else 1,item["id"]))
                    changed()
                }){Text(if(done)"重新打开" else "已探索")}
            }
        }
    }
}
