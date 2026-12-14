package com.example.mysystem

import java.time.LocalDate

internal val paceNames=listOf("安静一点","随心走走","来点挑战")
internal data class Invitation(val question:String,val paths:List<String>,val template:String?=null,val clue:String?=null,val duration:String?=null)

private fun AppDb.invitation(template:Row):Invitation {
    val id=template.studyText("id")
    val trio=invites.optJSONArray(id)
    val title=template.studyText("title")
    val normal=when(title){
        "请走三件过期旧物"->"找出三样闲置的小东西。给其中一件想个以前没试过的用法。"
        "干脆利落斩断三处噪音"->"列出今天最打扰你的三件小事，挑一个可以暂时避开的。"
        "桌面与相册极速瘦身"->"把三张喜欢的照片放到同一个相册，为它们取个名字。"
        "30 分钟免责任性特权"->"把半小时留给今天最想做的事。中途改主意也可以。"
        "无导航迷雾拓荒"->"白天沿一条熟悉街区的开放步道走一会儿，在地图上标出喜欢的角落。"
        "解除 NPC 平视视角"->"在安全的地方停下来，换个高度观察周围，再看看哪些东西进入了画面。"
        else->template.studyText("description")
    }
    return if(trio==null || !template.studyFlag("is_builtin"))
        Invitation(title,listOf("先想象一下这件事的第一步。",normal,"按自己的方式，给「$title」加一点难度。"),id,duration=template.studyText("duration_tag"))
    else Invitation(trio.getString(0), listOf(trio.getString(1),normal,trio.getString(2)),id,duration=template.studyText("duration_tag"))
}

internal fun AppDb.candidate(duration:String?=null,scene:String="any",category:String="all"):Invitation {
    val pool=query("""SELECT a.*,v.last_seen,l.last_log FROM adventure_templates a
        LEFT JOIN (SELECT template_id,max(id) last_seen FROM trail_seen GROUP BY template_id) v ON a.id=v.template_id
        LEFT JOIN (SELECT template_id,max(created_at) last_log FROM adventure_logs WHERE deleted_at IS NULL GROUP BY template_id) l
        ON a.id=l.template_id WHERE a.deleted_at IS NULL AND a.is_enabled=1 AND (?='' OR duration_tag=?)
        AND (?='any' OR scene_tag IN ('any',?)) AND (?='all' OR category=?)""",
        arrayOf(duration.orEmpty(),duration.orEmpty(),scene,scene,category,category))
    require(pool.isNotEmpty()){"这里还没有卡片，试试换个场景或自己出题。"}
    val last=query("""SELECT a.category FROM trail_seen v JOIN adventure_templates a ON a.id=v.template_id
        ORDER BY v.id DESC LIMIT 1""").firstOrNull()?.get("category")
    val chosen=pool.shuffled().minWith(compareBy<Row>({it["last_seen"]!=null || it["last_log"]!=null},
        {it.studyNumber("last_seen").toLong()},{it.studyText("last_log")},{it["category"]==last}))
    return invitation(chosen)
}

internal fun AppDb.markSeen(day:String,invite:Invitation) {
    db.execSQL("INSERT INTO trail_seen(day,template_id,clue_id) VALUES(?,?,?)",arrayOf(day,invite.template,invite.clue))
}

internal fun AppDb.dailyInvite(day:LocalDate,replace:Boolean=false):Invitation = tx {
    val date=day.toString()
    val last=query("SELECT * FROM trail_seen WHERE day=? ORDER BY id DESC LIMIT 1",arrayOf(date)).firstOrNull()
    if(!replace && last!=null){
        val card=last["template_id"]?.let{get("adventure_templates",it.toString())}
        if(card!=null && card.studyFlag("is_enabled"))return@tx invitation(card)
    }
    // Even an earlier version's saved daily invitation must never resurface a private clue.
    val result=candidate()
    markSeen(date,result)
    result
}
