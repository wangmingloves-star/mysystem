package com.example.mysystem

import android.content.Context

internal fun selectedStudyPlan(db: AppDb, plans: List<Row> = db.list("study_plans")): Row? {
    val prefs = db.context.getSharedPreferences("study_preferences", Context.MODE_PRIVATE)
    val id = db.pref("active_plan").ifBlank { prefs.getString("active_plan", null).orEmpty() }
    if(id=="free")return null
    return plans.find { it["id"] == id } ?: plans.firstOrNull()
}
internal fun selectStudyPlan(db: AppDb, id: String) {
    db.setPref("active_plan",id)
}

