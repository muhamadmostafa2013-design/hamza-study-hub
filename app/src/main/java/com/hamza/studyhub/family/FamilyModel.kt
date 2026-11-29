package com.hamza.studyhub.family

import java.time.LocalDate
import java.util.UUID

data class Child(val id: String, val name: String, val grade: String)
enum class Kind { HOMEWORK, EXAM, EVENT, SUPPLY }
data class FamilyTask(val id: String, val childId: String, val title: String, val kind: Kind,
                      val due: LocalDate?, val done: Boolean = false,
                      val sourceId: String? = null, val externalRef: String? = null)
data class Summary(val open: Int, val overdue: Int, val today: Int, val completed: Int, val unknownDate: Int)
enum class SourceKind { TEAMS, WEBUNTIS, WHATSAPP, SCHOOL_PORTAL, OTHER }
/** Parent-declared source, not a verified login or permission grant. Never store credentials here. */
data class FamilySource(val id: String, val childId: String, val kind: SourceKind,
                        val label: String, val active: Boolean = true)
enum class RecordKind { GRADE, PRACTICE, ATTENDANCE, FEE }
enum class RecordStatus { SCORED, PRESENT, ABSENT, LATE, EXCUSED, DUE, PAID_REPORTED }
/** Parent-entered observations, not official grades or payment receipts. Fee units are EGP piastres. */
data class SchoolRecord(val id: String, val childId: String, val kind: RecordKind,
    val title: String, val date: LocalDate, val value: Int, val maximum: Int, val status: RecordStatus) {
    init {
        require(id.isNotBlank() && id.length <= 128 && title.isNotBlank() && title.length <= 200 &&
            listOf(id,childId,title).all { s -> Charsets.UTF_8.newEncoder().canEncode(s) && s.none { it.isISOControl() } })
        require(date.year in 1..9999)
        when(kind) {
            RecordKind.GRADE, RecordKind.PRACTICE -> require(status == RecordStatus.SCORED && maximum in 1..100000 && value in 0..maximum)
            RecordKind.ATTENDANCE -> require(status in setOf(RecordStatus.PRESENT,RecordStatus.ABSENT,RecordStatus.LATE,RecordStatus.EXCUSED) && value == 0 && maximum == 0)
            RecordKind.FEE -> require(status in setOf(RecordStatus.DUE,RecordStatus.PAID_REPORTED) && value in 1..1000000000 && maximum == 0)
        }
    }
}
data class FamilyState(val children: List<Child> = emptyList(), val tasks: List<FamilyTask> = emptyList(),
                       val sources: List<FamilySource> = emptyList(), val records: List<SchoolRecord> = emptyList()) {
    init {
        val childIds = children.map { it.id }.toHashSet()
        val sourceOwners = sources.associate { it.id to it.childId }
        require(childIds.size == children.size)
        require(records.size <= 5000 && records.map { it.id }.distinct().size == records.size && records.all { it.childId in childIds })
        val attendance = records.filter { it.kind == RecordKind.ATTENDANCE }.map { it.childId to it.date }
        require(attendance.distinct().size == attendance.size)
        require(tasks.map { it.id }.distinct().size == tasks.size)
        require(tasks.all { t -> t.childId in childIds })
        require(sources.map { it.id }.distinct().size == sources.size)
        require(sources.all { s -> s.id.isNotBlank() && s.label.isNotBlank() && s.label.length <= 80 && s.childId in childIds })
        require(tasks.all { t ->
            if (t.sourceId == null) t.externalRef == null
            else !t.externalRef.isNullOrBlank() && t.externalRef.length <= 160 &&
                sourceOwners[t.sourceId] == t.childId
        })
        val imported = tasks.filter { it.sourceId != null }.map { it.sourceId to it.externalRef }
        require(imported.distinct().size == imported.size)
    }
    fun addChild(name: String, grade: String, id: String = UUID.randomUUID().toString()): FamilyState {
        require(name.isNotBlank() && name.length <= 80 && grade.length <= 80)
        require(id.isNotBlank() && children.none { it.id == id })
        return copy(children = children + Child(id, name.trim(), grade.trim()))
    }
    /** Edits apply only to the reviewed snapshot; never overwrite a concurrent change. */
    fun editChild(expected: Child, name: String, grade: String): FamilyState {
        require(children.any { it == expected }) { "Profile changed; review again" }
        require(name.isNotBlank() && name.length <= 80 && grade.length <= 80)
        return copy(children = children.map { if (it.id == expected.id) it.copy(name = name.trim(), grade = grade.trim()) else it })
    }
    fun editManualTask(expected: FamilyTask, title: String, kind: Kind, due: LocalDate?): FamilyState {
        require(expected.sourceId == null && tasks.any { it == expected }) { "Manual task changed; review again" }
        require(title.isNotBlank() && title.length <= 200)
        val updated = expected.copy(title = title.trim(), kind = kind, due = due)
        return copy(tasks = tasks.map { if (it.id == expected.id) updated else it })
    }
    fun setReviewedDone(expected: FamilyTask, done: Boolean): FamilyState {
        require(tasks.any { it == expected }) { "Task changed; review again" }
        return setDone(expected.childId, expected.id, done)
    }
    fun removeReviewedTask(expected: FamilyTask): FamilyState {
        require(tasks.any { it == expected }) { "Task changed; review again" }
        return removeTask(expected.childId, expected.id)
    }
    fun enableSource(expected: FamilySource): FamilyState {
        require(!expected.active && sources.any { it == expected }) { "Source changed; review again" }
        return copy(sources = sources.map { if (it.id == expected.id) it.copy(active = true) else it })
    }
    fun addTask(childId: String, title: String, kind: Kind, due: LocalDate?, id: String = UUID.randomUUID().toString()): FamilyState {
        require(children.any { it.id == childId })
        require(title.isNotBlank() && title.length <= 200 && id.isNotBlank() && tasks.none { it.id == id })
        return copy(tasks = tasks + FamilyTask(id, childId, title.trim(), kind, due))
    }
    fun setDone(childId: String, taskId: String, done: Boolean): FamilyState {
        require(tasks.any { it.id == taskId && it.childId == childId })
        return copy(tasks = tasks.map { if (it.id == taskId && it.childId == childId) it.copy(done = done) else it })
    }
    fun removeTask(childId: String, taskId: String): FamilyState {
        require(tasks.any { it.id == taskId && it.childId == childId })
        return copy(tasks = tasks.filterNot { it.id == taskId && it.childId == childId })
    }
    fun removeChild(childId: String): FamilyState {
        require(children.any { it.id == childId })
        return FamilyState(children.filterNot { it.id == childId }, tasks.filterNot { it.childId == childId }, sources.filterNot { it.childId == childId }, records.filterNot { it.childId == childId })
    }
    fun saveRecord(record: SchoolRecord, expected: SchoolRecord? = null): FamilyState {
        require(children.any { it.id == record.childId })
        val existing = records.firstOrNull { it.id == record.id }
        require(existing == expected && (existing == null || (existing.childId == record.childId && existing.kind == record.kind)))
        return copy(records = if(existing == null) records + record else records.map { if(it.id == record.id) record else it })
    }
    fun deleteRecord(expected: SchoolRecord): FamilyState {
        require(records.any { it == expected })
        return copy(records = records.filterNot { it.id == expected.id })
    }
    fun addSource(childId: String, kind: SourceKind, label: String,
                  id: String = UUID.randomUUID().toString()): FamilyState {
        require(children.any { it.id == childId })
        require(label.isNotBlank() && label.length <= 80 && id.isNotBlank())
        require(sources.none { it.id == id || (it.childId == childId && it.kind == kind && it.label.equals(label.trim(), true)) })
        return copy(sources = sources + FamilySource(id, childId, kind, label.trim()))
    }
    fun disableSource(childId: String, sourceId: String): FamilyState {
        require(sources.any { it.id == sourceId && it.childId == childId })
        return copy(sources = sources.map { if (it.id == sourceId) it.copy(active = false) else it })
    }
    fun sourcesFor(childId: String): List<FamilySource> {
        require(children.any { it.id == childId })
        return sources.filter { it.childId == childId }
    }
    /** Only after explicit parent review. Reference is local to one source, not globally unique.
     * Updates require the previously reviewed task, so concurrent edits cannot be silently lost. */
    fun importReviewed(childId: String, sourceId: String, externalRef: String, title: String,
                       kind: Kind, due: LocalDate?, expected: FamilyTask? = null,
                       newId: String = UUID.randomUUID().toString()): FamilyState {
        require(sources.any { it.id == sourceId && it.childId == childId && it.active })
        require(externalRef.isNotBlank() && externalRef.length <= 160 && title.isNotBlank() && title.length <= 200)
        val ref = externalRef.trim()
        val old = tasks.firstOrNull { it.sourceId == sourceId && it.externalRef == ref }
        require(old == expected) { "Import changed since review; review again" }
        if (old != null) {
            require(old.childId == childId)
            // Retain completion for identical reimports, reopen changed work for review.
            val changed = old.title != title.trim() || old.kind != kind || old.due != due
            return copy(tasks = tasks.map { if (it.id == old.id) old.copy(title = title.trim(), kind = kind,
                due = due, done = old.done && !changed) else it })
        }
        require(newId.isNotBlank() && tasks.none { it.id == newId })
        return copy(tasks = tasks + FamilyTask(newId, childId, title.trim(), kind, due,
            sourceId = sourceId, externalRef = ref))
    }
    fun visible(childId: String? = null): List<FamilyTask> {
        if (childId != null) require(children.any { it.id == childId })
        return tasks.filter { childId == null || it.childId == childId }
            .sortedWith(compareBy<FamilyTask> { it.done }.thenBy { it.due ?: LocalDate.MAX }.thenBy { it.id })
    }
    fun summary(now: LocalDate, childId: String? = null): Summary {
        if (childId != null) require(children.any { it.id == childId })
        val all = tasks.filter { childId == null || it.childId == childId }; val open = all.filterNot { it.done }
        return Summary(open.size, open.count { it.due?.isBefore(now) == true }, open.count { it.due == now },
            all.count { it.done }, open.count { it.due == null })
    }
}
