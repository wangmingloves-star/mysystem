package com.example.mysystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Local links survive Android backups without adding fields to the shared Windows rows.
internal fun AppDb.noteAdventureResults(noteId:String):List<Row> = query("""
    SELECT l.id,l.date,l.quest_text,l.completion_note FROM trail_curiosity c
    JOIN trail_preferences n ON n.name='clue_note/'||c.id
    JOIN trail_preferences a ON a.value=c.id
    JOIN adventure_logs l ON a.name='adventure_clue/'||l.id
    WHERE n.value=? AND l.deleted_at IS NULL AND l.status='completed'
    ORDER BY l.completed_at DESC,l.id
""",arrayOf(noteId))

@Composable
internal fun NoteAdventureResults(db:AppDb, noteId:String){
    val results=remember(noteId,LocalRevision.current){db.noteAdventureResults(noteId)}
    if(results.isEmpty())return
    var expanded by rememberSaveable(noteId){mutableStateOf(false)}
    TextButton({expanded=!expanded}) {
        Text(if(expanded)"收起冒险结果" else "查看冒险结果（${results.size}）")
    }
    if(expanded) results.forEach { log ->
        val logId=log.studyText("id")
        key(logId) {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("${log["date"]} · 已盖章",color=JournalPalette.amber,fontSize=12.sp)
                Text(log.studyText("quest_text"),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                val note=log.studyText("completion_note")
                if(note.isNotBlank())Text(note,fontSize=14.sp)
                MediaViewer(db,"adventure_log",logId)
            }
        }
    }
}
