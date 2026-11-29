package com.hamza.studyhub.family
import java.time.LocalDate
object SchoolDay {
    enum class Topic { FEE, TRIP, TRANSPORT, MEETING, UNIFORM, SUPPLIES, EXAM, HOMEWORK }
    data class Notice(val text:String,val topics:Set<Topic>,val changed:Boolean)
    data class Entry(val child:Child,val task:FamilyTask)
    data class Overview(val urgent:List<Entry>,val upcoming:List<Entry>,val unknown:List<Entry>,val later:List<Entry>,val active:Int,val disabled:Int)
    private val patterns=mapOf(
        Topic.FEE to "fees?|tuition|instal+ments?|payment|schulgeld|gebühren|zahlung|مصروفات|مصاريف|رسوم|قسط|أقساط|سداد",
        Topic.TRIP to "trip|excursion|ausflug|klassenfahrt|رحلة|رحلات",
        Topic.TRANSPORT to "bus|transport|pickup|schulbus|abholung|أتوبيس|اتوبيس|الباص|الحافلة|النقل المدرسي",
        Topic.MEETING to "meeting|conference|elternabend|elterngespräch|اجتماع|مقابلة",
        Topic.UNIFORM to "uniform|sportswear|schuluniform|sportkleidung|الزي|الزى|يونيفورم|ملابس رياضية",
        Topic.SUPPLIES to "bring|supplies|materials?|mitbringen|materialien|إحضار|احضار|مستلزمات|أدوات",
        Topic.EXAM to "exam|test|quiz|klassenarbeit|prüfung|klausur|امتحان|اختبار",
        Topic.HOMEWORK to "homework|assignment|hausaufgaben?|arbeitsauftrag|واجب"
    ).mapValues { (_,v) -> Regex("(?iu)"+v.split('|').joinToString("|"){ if(it.first().code<128 || it.first() in 'ä'..'ü') "\\b(?:$it)\\b" else it }) }
    private val change=Regex("(?iu)\\b(cancelled|canceled|postponed|rescheduled|changed|instead|not|no|if|maybe|abgesagt|entfällt|verschoben|geändert|nicht|kein(?:e|en|er|es)?|statt|falls|vielleicht)\\b|إلغاء|الغاء|ألغ|تأجيل|تأجل|تعديل|تغيير|تغير|بدل|لن |ليس |لا يوجد|ربما|لو ")
    fun notices(raw:String):List<Notice> {
        require(raw.length<=100000 && Charsets.UTF_8.newEncoder().canEncode(raw))
        val out=raw.lineSequence().map{it.trim().replace(Regex("[ \\t]+")," ")}.filter{it.isNotEmpty()}.mapNotNull { line ->
            val t=patterns.filterValues{it.containsMatchIn(line)}.keys; val c=change.containsMatchIn(line)
            if(t.isEmpty()&&!c) null else { require(line.length<=200 && line.none{it.isISOControl()||Character.getType(it)==Character.FORMAT.toInt()}); Notice(line,t,c) }
        }.distinct().take(51).toList(); require(out.size<=50); return out
    }
    fun kind(n:Notice):Kind=when { n.topics==setOf(Topic.EXAM)->Kind.EXAM; n.topics==setOf(Topic.HOMEWORK)->Kind.HOMEWORK; n.topics.isNotEmpty()&&n.topics.all{it==Topic.UNIFORM||it==Topic.SUPPLIES}->Kind.SUPPLY; else->Kind.EVENT }
    fun overview(state:FamilyState,now:LocalDate,childId:String?=null):Overview {
        FamilyLimits.validate(state); val owners=state.children.associateBy{it.id}
        val e=state.visible(childId).filterNot{it.done}.map{Entry(owners.getValue(it.childId),it)}
        val sources=state.sources.filter{childId==null||it.childId==childId}
        return Overview(e.filter{it.task.due?.let{d->d<=now}==true},e.filter{it.task.due?.let{d->d>now&&d<=now.plusDays(7)}==true},e.filter{it.task.due==null},e.filter{it.task.due?.let{d->d>now.plusDays(7)}==true},sources.count{it.active},sources.count{!it.active})
    }
}
