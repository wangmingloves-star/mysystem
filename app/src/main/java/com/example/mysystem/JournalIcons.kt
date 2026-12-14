package com.example.mysystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val iconFont = FontFamily(Font(R.font.journal_icons))
private val glyphs = mapOf(
    "arrow_drop_down" to 0xe098,
    "check_circle_outline" to 0xe15a,
    "close" to 0xe16a,
    "delete_outline" to 0xe1bb,
    "expand_less" to 0xe245,
    "expand_more" to 0xe246,
    "mic" to 0xe3e1,
    "photo_camera" to 0xe4b6,
    "add" to 0xe047,
    "add_alarm_outlined" to 0xee3a,
    "add_photo_alternate_outlined" to 0xee48,
    "alarm" to 0xe072,
    "alarm_add_outlined" to 0xee63,
    "auto_awesome_outlined" to 0xeea9,
    "auto_stories_outlined" to 0xeeaf,
    "bolt" to 0xe0ee,
    "bolt_outlined" to 0xeedd,
    "bolt_rounded" to 0xf5ca,
    "bookmark_added_outlined" to 0xeee1,
    "calendar_month_outlined" to 0xf051f,
    "casino_outlined" to 0xef32,
    "check" to 0xe156,
    "check_rounded" to 0xf636,
    "chevron_left" to 0xe15e,
    "chevron_right" to 0xe15f,
    "content_paste_outlined" to 0xef82,
    "copy_all_outlined" to 0xef86,
    "copy_outlined" to 0xef7f,
    "copy_rounded" to 0xf66c,
    "download_outlined" to 0xeff2,
    "edit_note" to 0xf04f6,
    "edit_note_outlined" to 0xf05f0,
    "edit_outlined" to 0xf00d,
    "edit_road_outlined" to 0xf00e,
    "event" to 0xe23e,
    "explore" to 0xe248,
    "explore_outlined" to 0xf037,
    "flag_outlined" to 0xf07b,
    "flag_rounded" to 0xf768,
    "graphic_eq" to 0xe2e3,
    "key_outlined" to 0xf0624,
    "local_fire_department" to 0xe392,
    "local_fire_department_outlined" to 0xf17a,
    "menu_book" to 0xe3dd,
    "mic_none" to 0xe3e4,
    "my_location_outlined" to 0xf1fe,
    "notifications_active_outlined" to 0xf234,
    "notifications_off_outlined" to 0xf236,
    "notifications_outlined" to 0xf237,
    "pause_rounded" to 0xf0056,
    "photo_camera_outlined" to 0xf29b,
    "photo_outlined" to 0xf29e,
    "play_arrow" to 0xe4cb,
    "play_arrow_rounded" to 0xf00a0,
    "post_add" to 0xe4df,
    "save_outlined" to 0xf334,
    "search" to 0xe567,
    "snooze" to 0xe5cc,
    "timer_outlined" to 0xf44a,
    "tune" to 0xe683,
    "tune_outlined" to 0xf466,
    "upload_file_outlined" to 0xf478,
    "verified_outlined" to 0xf47c,
    "verified_rounded" to 0xf026e,
    "wb_sunny_outlined" to 0xf4bc,
)

@Composable
internal fun JournalIcon(name: String, size: Dp = 18.dp, color: Color = LocalContentColor.current) {
    val code = glyphs.getValue(name)
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Box(Modifier.size(size).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Text(String(Character.toChars(code)), color = color, maxLines = 1, softWrap = false,
            style = TextStyle(fontFamily = iconFont, fontSize = fontSize, lineHeight = fontSize,
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)))
    }
}
