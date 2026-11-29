package com.hamza.studyhub.family

import java.time.LocalDate
import java.util.Locale

/** Local rule-based suggestions, never authenticated school facts or AI translation. */
object ParentAssistant {
    enum class Lang { AR, DE, EN }
    data class Candidate(val evidence: String, val kind: Kind, val due: LocalDate?)
    data class Daily(val child: Child, val overdue: List<FamilyTask>, val today: List<FamilyTask>,
                     val upcoming: List<FamilyTask>, val undated: List<FamilyTask>, val exams: List<FamilyTask>,
                     val completedTotal: Int, val openTotal: Int)
    data class Session(val task: FamilyTask, val minutes: Int)
    private val exam = Regex("(?iuU)\\b(exam(?:ination)?|test|quiz|klassenarbeit|prüfung|klausur|lernerfolgskontrolle|examen|contrôle|évaluation)\\b|امتحان|اختبار|إمتحان")
    private val homework = Regex("(?iuU)\\b(homework|assignment|hausaufgaben?|arbeitsauftrag|devoirs?)\\b|واجب|الواجب")
    private val event = Regex("(?iuU)\\b(meeting|appointment|termin|elternabend|event|réunion|rendez-vous)\\b|اجتماع|موعد|فعالية")
    private val supply = Regex("(?iuU)\\b(bring|mitbringen|materials?|materialien|apporter|fournitures)\\b|إحضار|احضار|مستلزمات")
    private val uncertainty = Regex("(?iuU)\\b(cancelled|canceled|postponed|rescheduled|not|no|maybe|tentative|if|instead|kein(?:e|en|er|es)?|nicht|entfällt|abgesagt|verschoben|vielleicht|falls|annulé(?:e|es|s)?|reporté(?:e|es|s)?|déplacé(?:e|es|s)?|pas|aucun(?:e)?|peut-être)\\b|إلغاء|الغاء|ألغ|تأجيل|تأجل|تغيير|تغير|لن |ليس |لا يوجد|ربما|بدلا|بدلاً")
    private val iso = Regex("(?<![0-9])([0-9]{4}-[0-9]{2}-[0-9]{2})(?![0-9])")
    private val germanDate = Regex("(?<![0-9])([0-9]{1,2})\\.([0-9]{1,2})\\.([0-9]{4})(?![0-9])")
    private val otherDate = Regex("[0-9]{1,4}[/.-][0-9]{1,2}(?:[/.-][0-9]{1,4})?|(?iuU)\\b(today|tomorrow|yesterday|heute|morgen|gestern|monday|tuesday|wednesday|thursday|friday|saturday|sunday|montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonntag|aujourd’hui|demain|hier|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\\b|اليوم|غدا|غداً|بكرة|الأحد|الاثنين|الثلاثاء|الأربعاء|الخميس|الجمعة|السبت")
    private fun digits(s: String) = s.map { when(it) { in '٠'..'٩' -> '0'+(it-'٠'); in '۰'..'۹' -> '0'+(it-'۰'); else -> it } }.joinToString("")
    private fun explicitDate(line: String): LocalDate? {
        val s=digits(line); val a=iso.findAll(s).toList(); val b=germanDate.findAll(s).toList()
        if(a.size+b.size!=1) return null
        val match = (a+b).single()
        val prefix = s.substring(0,match.range.first).trimEnd()
        if (!Regex("(?iuU)(?:\\b(?:due(?: on)?|on|am|bis|termin|deadline|le|avant le|pour le)\\b|في|يوم|بتاريخ|حتى|التسليم)[: ]*$").containsMatchIn(prefix)) return null
        val remainder=if(a.isNotEmpty()) s.replaceRange(a.single().range, "") else s.replaceRange(b.single().range, "")
        if(otherDate.containsMatchIn(remainder)) return null
        return runCatching { if(a.isNotEmpty()) LocalDate.parse(a.single().value) else b.single().destructured.let { (d,m,y) -> LocalDate.of(y.toInt(),m.toInt(),d.toInt()) } }.getOrNull()?.takeIf { it.year in 1..9999 }
    }
    fun extract(raw: String): List<Candidate> {
        require(raw.length <= 100_000 && Charsets.UTF_8.newEncoder().canEncode(raw))
        val result=mutableListOf<Candidate>()
        for (input in raw.lineSequence()) {
            val line=input.trim().replace(Regex("[ \\t]+")," ")
            if(line.isEmpty() || line.length>200 || line.any { it.isISOControl() || Character.getType(it)==Character.FORMAT.toInt() } || uncertainty.containsMatchIn(line)) continue
            val kinds=listOf(exam to Kind.EXAM,homework to Kind.HOMEWORK,event to Kind.EVENT,supply to Kind.SUPPLY).filter { it.first.containsMatchIn(line) }
            if(kinds.size!=1) continue
            val candidate=Candidate(line,kinds.single().second,explicitDate(line))
            if(candidate !in result) result.add(candidate)
            require(result.size<=50) { "Select a smaller message" }
        }
        return result
    }
    /** Explicit review; do not save raw message or infer the child's identity. Exact duplicates are no-ops. */
    fun save(current: FamilyState, reviewed: FamilyState, childId: String, candidate: Candidate): FamilyState {
        require(current==reviewed && current.children.any { it.id==childId })
        require(extract(candidate.evidence).singleOrNull()==candidate)
        if(current.tasks.any { it.childId==childId && it.title==candidate.evidence && it.kind==candidate.kind && it.due==candidate.due }) return current
        return current.addTask(childId,candidate.evidence,candidate.kind,candidate.due).also(FamilyLimits::validate)
    }
    fun daily(state: FamilyState, now: LocalDate): List<Daily> {
        FamilyLimits.validate(state)
        return state.children.map { child ->
            val all=state.visible(child.id); val open=all.filterNot { it.done }
            Daily(child,open.filter { it.due?.isBefore(now)==true },open.filter { it.due==now },
                open.filter { it.due?.let { d -> d>now && d<=now.plusDays(7) }==true },open.filter { it.due==null },
                open.filter { it.kind==Kind.EXAM },all.count { it.done },open.size)
        }
    }
    /** Parent-selected time budget, no inferred mastery; upcoming/overdue learning tasks only. */
    fun plan(state: FamilyState, childId: String, now: LocalDate, minutes: Int): List<Session> {
        require(minutes in 5..120)
        val d=daily(state,now).single { it.child.id==childId }
        val items=(d.overdue+d.today+d.upcoming).filter { it.kind==Kind.EXAM || it.kind==Kind.HOMEWORK }
            .sortedWith(compareBy<FamilyTask> { it.due }.thenBy { if(it.kind==Kind.EXAM) 0 else 1 }.thenBy { it.id })
        var remaining=minutes; val result=mutableListOf<Session>()
        for(item in items) { if(remaining<5) break; val duration=minOf(remaining,if(item.kind==Kind.EXAM) 20 else 15); result.add(Session(item,duration)); remaining-=duration }
        return result
    }
    fun label(kind: Kind, lang: Lang): String = when(lang) {
        Lang.AR -> when(kind) {Kind.HOMEWORK->"واجب";Kind.EXAM->"امتحان";Kind.EVENT->"موعد";Kind.SUPPLY->"مستلزمات"}
        Lang.DE -> when(kind) {Kind.HOMEWORK->"Hausaufgabe";Kind.EXAM->"Prüfung";Kind.EVENT->"Termin";Kind.SUPPLY->"Material"}
        Lang.EN -> when(kind) {Kind.HOMEWORK->"Homework";Kind.EXAM->"Exam";Kind.EVENT->"Event";Kind.SUPPLY->"Supplies"}
    }
}
