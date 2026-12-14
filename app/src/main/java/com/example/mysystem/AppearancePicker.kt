package com.example.mysystem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
internal fun PaletteIcon() {
    val palette=JournalPalette
    Canvas(Modifier.size(24.dp)) {
        scale(size.width/24f,size.height/24f,Offset.Zero) {
            drawPath(Path().apply{
                moveTo(12f,2.5f)
                cubicTo(6.6f,2.5f,2f,6.5f,2f,12f)
                cubicTo(2f,17f,6.4f,21.5f,12f,21.5f)
                cubicTo(15.6f,21.5f,14.3f,18.7f,13.8f,17.4f)
                cubicTo(13f,15.1f,15.6f,15.2f,17.7f,15.2f)
                cubicTo(25f,15.2f,22.7f,2.5f,12f,2.5f)
            },palette.ink,style=Stroke(1.8f))
            drawCircle(palette.pine,1.55f,Offset(6.8f,12.7f))
            drawCircle(palette.amber,1.55f,Offset(9.2f,7.9f))
            drawCircle(palette.coral,1.55f,Offset(14.5f,7.4f))
            drawCircle(palette.pine,1.55f,Offset(18f,10.8f))
        }
    }
}

@Composable
internal fun AppearanceEntry(open: () -> Unit) {
    val current=LocalAppearance.current
    val hour=remember(LocalRevision.current){LocalDateTime.now().hour}
    Surface(onClick=open,shape=RoundedCornerShape(18.dp),color=JournalPalette.surface,
        border=BorderStroke(1.dp,JournalPalette.line)) {
        Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            SceneryArt(current.scene,current.scene.lowLight(LocalDark.current,current.mode,hour),
                Modifier.width(88.dp).height(48.dp).clip(RoundedCornerShape(10.dp)),hour)
            Column(Modifier.weight(1f)) {
                Text("风景与配色",fontSize=17.sp,fontWeight=FontWeight.Bold,color=JournalPalette.ink)
                val label=if(current.firstDay==null) current.mode.title else "每日换景"
                Text("${current.scene.title} · $label",fontSize=13.sp,color=JournalPalette.muted)
            }
            JournalIcon("chevron_right",22.dp,JournalPalette.muted)
        }
    }
}

@Composable
internal fun AppearancePicker(
    draft: Appearance, today: LocalDate, change: (Appearance) -> Unit, cancel: () -> Unit, apply: () -> Unit
) {
    val window=LocalWindowInfo.current.containerSize
    val density=LocalDensity.current
    val scale=density.fontScale
    val compact=with(density) { window.width.toDp()<360.dp } || scale>1.25f
    val fixed=with(density) { window.height.toDp()>=660.dp } && scale<=1.22f
    val now=remember(LocalRevision.current){LocalDateTime.now()}
    var group by rememberSaveable { mutableStateOf<SceneGroup?>(null) }
    val scenes=Scenery.entries.filter { group==null || it.group==group }
    val scroll=rememberScrollState()
    LaunchedEffect(group){if(fixed) scroll.scrollTo(0)}
    val header:@Composable () -> Unit = {
        LandscapeBanner(now)
        val daily=draft.firstDay!=null
        FlowRow(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalArrangement=Arrangement.Center) {
            Row(Modifier.align(Alignment.CenterVertically).selectableGroup()
                .background(JournalPalette.surfaceWarm,CircleShape).border(1.dp,JournalPalette.line,CircleShape).padding(3.dp)) {
                LightMode.entries.forEach { option ->
                    val active=draft.mode==option
                    Box(Modifier.clip(CircleShape).background(if(active) JournalPalette.pine else JournalPalette.surfaceWarm)
                        .selectable(active,role=Role.RadioButton){change(draft.copy(mode=option))}
                        .heightIn(min=34.dp).padding(horizontal=if(compact)8.dp else 12.dp,vertical=5.dp),
                        contentAlignment=Alignment.Center) {
                        Text(option.title,fontSize=13.sp,fontWeight=FontWeight.Medium,
                            color=if(active) JournalPalette.onAccent else JournalPalette.muted)
                    }
                }
            }
            Row(Modifier.toggleable(daily,role=Role.Switch){
                change(draft.copy(firstDay=if(it)today.toEpochDay() else null))
            }.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("每日换景",Modifier.padding(end=6.dp),fontSize=13.sp,color=JournalPalette.ink)
                Switch(daily,onCheckedChange=null)
            }
        }
        if(daily) Text("从「${draft.scene.title}」开始，每天换一幅，${Scenery.entries.size} 天走一圈。",fontSize=12.sp,color=JournalPalette.muted)
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            for(option in listOf(null)+SceneGroup.entries) {
                val active=group==option
                val accent=JournalPalette.pine
                Box(Modifier.weight(1f).selectable(active,role=Role.Tab){group=option}
                    .heightIn(min=46.dp).drawBehind {
                        if(active)drawLine(accent,Offset(size.width*.32f,size.height-4.dp.toPx()),
                            Offset(size.width*.68f,size.height-4.dp.toPx()),3.dp.toPx(),androidx.compose.ui.graphics.StrokeCap.Round)
                    },contentAlignment=Alignment.Center) {
                    Text(option?.title ?: if(compact)"全部" else "全部 ${Scenery.entries.size}",fontSize=14.sp,
                        fontWeight=if(active)FontWeight.Bold else FontWeight.Medium,
                        color=if(active)accent else JournalPalette.muted)
                }
            }
        }
    }
    Surface(Modifier.fillMaxSize(),color=JournalPalette.paper) {
        Box(Modifier.safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=880.dp).fillMaxSize().padding(horizontal=16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min=60.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.width(if(compact)48.dp else 66.dp)) {
                        IconButton(cancel,Modifier.journalDescription("取消预览")){
                            JournalIcon("chevron_left",28.dp,JournalPalette.ink)
                        }
                    }
                    Text("风景与配色",Modifier.weight(1f),textAlign=TextAlign.Center,
                        fontSize=if(compact)16.sp else 18.sp,fontWeight=FontWeight.Bold)
                    Button(apply,contentPadding=PaddingValues(horizontal=if(compact)12.dp else 19.dp)) {
                        Text("应用",fontWeight=FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                if(fixed) header()
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val columns=when{
                        maxWidth>=740.dp && scale<=1.2f -> 4
                        maxWidth>=530.dp && scale<=1.25f -> 3
                        maxWidth>=288.dp && scale<=1.5f -> 2
                        else -> 1
                    }
                    Column(Modifier.verticalScroll(scroll).selectableGroup().padding(top=8.dp,bottom=18.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(!fixed) header()
                        scenes.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                for(scene in row) {
                                    SceneTile(scene,draft,now.hour,Modifier.weight(1f)){
                                        change(draft.copy(scene=scene,firstDay=draft.firstDay?.let {today.toEpochDay()}))
                                    }
                                }
                                repeat(columns-row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneTile(scene: Scenery, draft: Appearance, hour: Int, modifier: Modifier, select: () -> Unit) {
    val shape=RoundedCornerShape(17.dp)
    val dark=LocalDark.current
    val selected=scene==draft.scene
    val colors=scene.colors(dark)
    val border=if(selected)BorderStroke(2.dp,JournalPalette.pine) else BorderStroke(1.dp,JournalPalette.line)
    Column(modifier.clip(shape).background(colors.surface).border(border,shape)
        .selectable(selected,role=Role.RadioButton,onClick=select)) {
        Box {
            SceneryArt(scene,scene.lowLight(dark,draft.mode,hour),Modifier.fillMaxWidth().aspectRatio(2.28f),hour)
            if(selected) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(23.dp)
                .background(colors.pine,CircleShape).border(1.5.dp,colors.surface,CircleShape),contentAlignment=Alignment.Center){
                JournalIcon("check_rounded",16.dp,colors.onAccent)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(scene.title,Modifier.weight(1f),fontSize=14.sp,lineHeight=19.sp,
                color=colors.ink,fontWeight=if(selected)FontWeight.Bold else FontWeight.Medium)
            if(LocalDensity.current.fontScale<=1.15f) {
                for(tone in listOf(colors.pine,colors.amber,colors.pineSoft)){
                    Spacer(Modifier.width(3.dp))
                    Spacer(Modifier.size(10.dp).background(tone,CircleShape))
                }
            }
        }
    }
}
