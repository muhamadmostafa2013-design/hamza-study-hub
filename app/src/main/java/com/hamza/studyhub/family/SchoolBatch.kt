package com.hamza.studyhub.family

import java.time.LocalDate
import java.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

enum class SchoolProvider(val sourceKind: SourceKind) {
    CLASSROOM(SourceKind.SCHOOL_PORTAL), TEAMS(SourceKind.TEAMS), WEBUNTIS(SourceKind.WEBUNTIS),
    CALENDAR(SourceKind.OTHER), WHATSAPP(SourceKind.WHATSAPP), PDF(SourceKind.OTHER),
    IMAGE(SourceKind.OTHER), EMAIL(SourceKind.OTHER)
}
data class SchoolRow(val ref: String, val title: String, val kind: Kind, val due: LocalDate?)
data class SchoolBatch(val provider: SchoolProvider, val childId: String, val sourceId: String, val rows: List<SchoolRow>)
data class SchoolReview(val batch: SchoolBatch, val before: FamilyState, val after: FamilyState, val added: Int, val changed: Int, val unchanged: Int)

/** Only reviewed, explicitly bound file imports. Provider names are claims, not authentication. */
object SchoolBatchEngine {
    const val MAX_BYTES = 256 * 1024
    const val MAX_ROWS = 200
    private fun field(raw: String): String {
        require(raw.length <= 1200 && raw.matches(Regex("[A-Za-z0-9_-]+")))
        val bytes = Base64.getUrlDecoder().decode(raw)
        require(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) == raw)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }
    private fun text(value: String, max: Int) = value.isNotBlank() && value.length <= max && value == value.trim() &&
        Charsets.UTF_8.newEncoder().canEncode(value) && value.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
    fun parse(raw: String): SchoolBatch {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES && Charsets.UTF_8.newEncoder().canEncode(raw))
        val lines = raw.removeSuffix("\n").split('\n')
        require(lines.size in 2..MAX_ROWS+1)
        val header = lines.first().split('\t'); require(header.size == 4 && header[0] == "SFH1")
        val provider = SchoolProvider.valueOf(header[1])
        val rows = lines.drop(1).map { line ->
            val f = line.split('\t'); require(f.size == 4)
            val due = if (f[2] == "-") null else { require(f[2].matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))); LocalDate.parse(f[2]).also { require(it.year in 1..9999) } }
            SchoolRow(f[0], field(f[3]), Kind.valueOf(f[1]), due)
        }
        return SchoolBatch(provider,field(header[2]),field(header[3]),rows).also(::validate)
    }
    private fun validate(batch: SchoolBatch) {
        require(text(batch.childId,128) && text(batch.sourceId,128) && batch.rows.size in 1..MAX_ROWS)
        require(batch.rows.map { it.ref }.distinct().size == batch.rows.size)
        require(batch.rows.all { it.ref.matches(Regex("[a-f0-9]{64}")) && text(it.title,200) && (it.due == null || it.due.year in 1..9999) })
    }
    fun preview(state: FamilyState, childId: String, sourceId: String, batch: SchoolBatch): SchoolReview {
        validate(batch); FamilyLimits.validate(state)
        require(childId == batch.childId && sourceId == batch.sourceId) { "Wrong destination" }
        val source = state.sources.single { it.id == sourceId && it.childId == childId }
        require(source.active && source.kind == batch.provider.sourceKind)
        var next = state; var added = 0; var changed = 0; var unchanged = 0
        for (row in batch.rows) {
            val ref = "sfh1:${batch.provider.name}:${row.ref}"
            val old = next.tasks.firstOrNull { it.sourceId == sourceId && it.externalRef == ref }
            when { old == null -> added++; old.title != row.title || old.kind != row.kind || old.due != row.due -> changed++; else -> unchanged++ }
            next = next.importReviewed(childId,sourceId,ref,row.title,row.kind,row.due,old)
        }
        FamilyLimits.validate(next)
        return SchoolReview(batch,state,next,added,changed,unchanged)
    }
    /** Recheck against current store inside its transaction. Never trust an externally constructed after-state. */
    fun apply(current: FamilyState, review: SchoolReview): FamilyState {
        require(current == review.before) { "Data changed; review again" }
        return preview(current,review.batch.childId,review.batch.sourceId,review.batch).after
    }
}
