package com.example.mysystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalAppearance = staticCompositionLocalOf { Appearance() }
internal val LocalDark = staticCompositionLocalOf { false }
internal val JournalPalette: JournalColors
    @Composable get() = LocalAppearance.current.scene.colors(LocalDark.current)

@Composable
internal fun JournalTheme(appearance: Appearance = Appearance(), content: @Composable () -> Unit) {
    val dark = appearance.mode.isDark(isSystemInDarkTheme())
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = with(appearance.scene.colors(dark)) { base.copy(
        primary=pine, onPrimary=onAccent,primaryContainer=pineSoft,onPrimaryContainer=pineDeep,
        secondary=amber,onSecondary=onAccent,secondaryContainer=amberSoft,onSecondaryContainer=ink,
        tertiary=coral,tertiaryContainer=coralSoft,onTertiary=onAccent,background=paper,onBackground=ink,
        surface=surface,onSurface=ink,surfaceVariant=surfaceWarm,onSurfaceVariant=muted,outline=muted,outlineVariant=line,
        surfaceContainerLowest=surface,surfaceContainerLow=surfaceWarm,surfaceContainer=surface,
        surfaceContainerHigh=surface,surfaceContainerHighest=surfaceWarm,
        surfaceTint=Color.Transparent,error=coral,errorContainer=coralSoft,onError=onAccent,onErrorContainer=ink,
        onTertiaryContainer=ink,inverseSurface=ink,inverseOnSurface=paper,inversePrimary=pineSoft
    )}
    CompositionLocalProvider(LocalAppearance provides appearance, LocalDark provides dark) {
        MaterialTheme(colorScheme=colors, content=content)
    }
}

@Composable
internal fun PageColumn(scroll:androidx.compose.foundation.ScrollState=rememberScrollState(),content: @Composable ColumnScope.() -> Unit) {
    val inset = if (LocalConfiguration.current.screenWidthDp >= 720) 28.dp else 16.dp
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(inset),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = JournalPalette.surface,
        border = BorderStroke(1.dp, JournalPalette.line)) {
        Column(Modifier.padding(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
internal fun PageHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = JournalPalette.ink)
        Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = JournalPalette.muted)
    }
}

@Composable
internal fun StatusPill(label: String, fg: Color = JournalPalette.pine, bg: Color = JournalPalette.pineSoft) {
    Surface(shape = RoundedCornerShape(50), color = bg, contentColor = fg) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 11.5.sp,
            lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun Entry(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp), colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = JournalPalette.surface, unfocusedContainerColor = JournalPalette.surface,
            unfocusedBorderColor = JournalPalette.line, focusedBorderColor = JournalPalette.pine))
}

@Composable
internal fun Choice(label: String, current: String, items: Map<String, String>, choose: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, JournalPalette.line)) { Text("$label · ${items[current] ?: current}") }
        DropdownMenu(expanded, { expanded = false }) {
            items.forEach { (key, value) -> DropdownMenuItem(text = { Text(value) }, onClick = { expanded = false; choose(key) }) }
        }
    }
}
