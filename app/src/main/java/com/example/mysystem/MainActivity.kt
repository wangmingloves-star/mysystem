package com.example.mysystem

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import java.time.LocalDate
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class MySystemApplication : android.app.Application() {
    val store by lazy { AppDb(this) }
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    var incomingPlan by mutableStateOf("")
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        incomingPlan=intent.getStringExtra("studyPlan").orEmpty()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(savedInstanceState==null) incomingPlan=intent.getStringExtra("studyPlan").orEmpty()
        val store = (application as MySystemApplication).store
        setContent { Workspace(store, this) }
    }
}

internal val LocalRevision = compositionLocalOf { 0 }
internal val LocalNotice = compositionLocalOf<(String) -> Unit> { {} }

private enum class Page(val title: String, val icon: String) {
    Today("今天", "wb_sunny_outlined"),
    Study("学习", "menu_book"),
    Adventure("冒险","explore_outlined"),
    Calendar("足迹", "calendar_month_outlined"),
    Settings("设置与备份", "tune")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Workspace(db: AppDb, activity: ComponentActivity) {
    var refreshRequest by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf(Page.Today) }
    var returnPage by rememberSaveable { mutableStateOf(Page.Today) }
    var calendarDay by rememberSaveable {mutableStateOf("")}
    var calendarVisit by rememberSaveable {mutableIntStateOf(0)}
    val worldOpen = rememberSaveable { mutableStateOf(false) }
    fun navigate(target:Page){
        if(target==page)return
        if(target!=Page.Adventure) worldOpen.value=false
        if(target==Page.Adventure || target==Page.Settings)returnPage=page
        page=target
    }
    fun visitDay(date: LocalDate) {
        calendarDay=date.toString()
        calendarVisit++
        navigate(Page.Calendar)
    }
    var notice by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    val changed: () -> Unit = remember { { refreshRequest++ } }
    var appearance by remember(db) { mutableStateOf(Appearance()) }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    val active = appearance.copy(scene = appearance.on(today))
    val preview = draft?.let(Appearance::decode)
    val focus = LocalFocusManager.current
    val openThemes = {
        focus.clearFocus(force = true)
        draft = active.startingOn(today).encode()
    }
    val host = remember { SnackbarHostState() }
    val states = rememberSaveableStateHolder()
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val wide = screenWidth >= 720

    LaunchedEffect(notice) { if (notice.isNotBlank()) { host.showSnackbar(notice); notice = "" } }
    LaunchedEffect(refreshRequest) {
        try {
            appearance = withContext(Dispatchers.IO) { Appearance.decode(db.pref(Appearance.KEY)) }
            today = LocalDate.now()
            revision++
            ready = true
        } catch (e: Exception) {
            if(e is kotlinx.coroutines.CancellationException)throw e
            notice="本地资料打开失败\n${e.localizedMessage}"
            return@LaunchedEffect
        }
        try { if(withContext(Dispatchers.IO) { reconcileAlarms(db) }) revision++ }
        catch(e:Exception){
            if(e is kotlinx.coroutines.CancellationException)throw e
            notice="资料已保存，提醒尚未安排。请检查权限。"
        }
    }
    val incoming=(activity as? MainActivity)?.incomingPlan
    LaunchedEffect(ready,incoming){
        if(ready && !incoming.isNullOrBlank()){
            if(db.get("study_plans",incoming)!=null) {
                selectStudyPlan(db,incoming);changed();page=Page.Study
            }
            (activity as? MainActivity)?.incomingPlan=""
        }
    }
    LaunchedEffect(Unit){
        while(true){
            val now=java.time.ZonedDateTime.now()
            val boundary=now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
            withContext(Dispatchers.Default) { kotlinx.coroutines.delay(java.time.Duration.between(now,boundary).toMillis().coerceAtLeast(1)) }
            changed()
        }
    }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) changed() }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    BackHandler(page != Page.Today) {
        page=if(page==Page.Adventure || page==Page.Settings)returnPage else Page.Today
        returnPage=Page.Today
    }

    JournalTheme(active) {
        val dark = (preview ?: active).mode.isDark(androidx.compose.foundation.isSystemInDarkTheme())
        SideEffect {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        CompositionLocalProvider(LocalRevision provides revision, LocalNotice provides { notice = it }) {
            if (ready) SyncForeground(db, changed)
            // Keep the working page composed so unsubmitted attachments and edits survive a preview.
            Scaffold(modifier = if (preview == null) Modifier else Modifier.clearAndSetSemantics {}, containerColor = JournalPalette.paper, snackbarHost = { SnackbarHost(host) },
                topBar = {
                    val badge = if (wide && ready) remember(db, revision) {
                        val count = (db.query("SELECT count(*) n FROM ($timelineSql) WHERE kind!='提醒'").single()["n"] as Number).toInt()
                        val rank = chapterRank(count)
                        "Lv.${rank.level} ${rank.name} · 已存本机"
                    } else null
                    JournalAppBar(badge,ready,openThemes) { navigate(Page.Settings) }
                },
                bottomBar = {
                    if (!wide) NavigationBar(containerColor = JournalPalette.surface, tonalElevation = 0.dp) {
                        Page.entries.filter{it!=Page.Settings}.forEach { item ->
                            val selected = page == item
                            NavigationBarItem(selected = selected, onClick = { navigate(item) },
                                icon = { JournalIcon(item.icon, 24.dp) },
                                label = { NavigationLabel(item.title, selected) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = JournalPalette.pineSoft, selectedIconColor = JournalPalette.pine,
                                    unselectedIconColor = JournalPalette.muted))
                        }
                    }
                }) { padding ->
                Row(Modifier.fillMaxSize().padding(padding)) {
                    if (wide) JournalRail(page, screenWidth >= 980) { navigate(it) }
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
                            if (!ready) CircularProgressIndicator(Modifier.align(Alignment.Center))
                            else states.SaveableStateProvider(page.name) {
                                when (page) {
                                    Page.Today -> JournalHome(db, changed, { navigate(Page.Study) }, { navigate(Page.Adventure) },
                                        onCalendar = ::visitDay, openWorld = {
                                            worldOpen.value = true
                                            navigate(Page.Adventure)
                                        })
                                    Page.Adventure -> AdventurePage(db, changed, worldOpen, ::visitDay) {
                                        page=returnPage
                                        returnPage=Page.Today
                                    }
                                    Page.Study -> StudyPage(db, changed)
                                    Page.Calendar -> key(calendarVisit){JournalCalendar(db,changed,calendarDay)}
                                    Page.Settings -> SettingsScreen(db, changed, openThemes)
                                }
                            }
                        }
                    }
                }
            }
            if (preview != null) JournalTheme(preview) {
                BackHandler { draft = null }
                AppearancePicker(preview, today, { draft = it.encode() }, { draft = null }) {
                    try {
                        val day = LocalDate.now()
                        val selected = preview.startingOn(day)
                        db.setPref(Appearance.KEY, selected.encode())
                        today = day
                        appearance = selected
                        draft = null
                    } catch (e: android.database.SQLException) {
                        notice = "配色未保存，请检查本机存储空间。"
                        draft = null
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalAppBar(badge:String?,ready:Boolean,openThemes:()->Unit,settings:()->Unit){
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min=52.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically){
        JournalIcon("explore",23.dp,JournalPalette.pine)
        Spacer(Modifier.width(8.dp))
        Text("我的系统",fontWeight=FontWeight.Bold,fontSize=18.sp,color=JournalPalette.ink)
        if(badge!=null){Spacer(Modifier.width(12.dp));StatusPill(badge)}
        Spacer(Modifier.weight(1f))
        IconButton(openThemes,Modifier.journalDescription("风景与配色"),enabled=ready) { PaletteIcon() }
        IconButton(settings,Modifier.journalDescription("设置与备份"),enabled=ready){JournalIcon("tune",24.dp,JournalPalette.ink)}
    }
}

@Composable
private fun NavigationLabel(title: String, selected: Boolean) {
    Text(title, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) JournalPalette.pine else JournalPalette.muted)
}

@Composable
private fun JournalRail(page: Page, extended: Boolean, navigate: (Page) -> Unit) {
    if (extended) {
        Column(Modifier.width(256.dp).fillMaxHeight().background(JournalPalette.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp)) {
            Page.entries.filter{it!=Page.Settings}.forEach { item ->
                val selected = page == item
                Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp))
                    .selectable(selected, role = Role.Tab, onClick = { navigate(item) }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 56.dp, height = 32.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (selected) JournalPalette.pineSoft else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        JournalIcon(item.icon, 24.dp, if (selected) JournalPalette.pine else JournalPalette.muted)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(item.title, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) JournalPalette.pine else JournalPalette.muted)
                }
            }
        }
    } else NavigationRail(containerColor = JournalPalette.surface, windowInsets = WindowInsets(0)) {
        Page.entries.filter{it!=Page.Settings}.forEach { item ->
            val selected = page == item
            NavigationRailItem(selected = selected, onClick = { navigate(item) },
                icon = { JournalIcon(item.icon,24.dp) }, label = { NavigationLabel(item.title, selected) },
                colors = NavigationRailItemDefaults.colors(selectedIconColor = JournalPalette.pine,
                    unselectedIconColor = JournalPalette.muted, indicatorColor = JournalPalette.pineSoft))
        }
    }
    VerticalDivider(color = JournalPalette.line)
}
