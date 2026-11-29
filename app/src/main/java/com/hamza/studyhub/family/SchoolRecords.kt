package com.hamza.studyhub.family

/** Practice observations are not school grades or diagnostic assessments. */
object SchoolRecords {
    data class Practice(val subject: String, val attempts: Int, val earned: Long, val possible: Long) {
        val percent get() = 100.0 * earned / possible
        val reviewSuggested get() = attempts >= 3 && percent < 70.0
    }
    data class Overview(val attendance: Map<RecordStatus,Int>, val duePiastres: Long, val reportedPaidPiastres: Long,
        val grades: List<SchoolRecord>, val practice: List<Practice>)
    fun overview(state: FamilyState, childId: String): Overview {
        require(state.children.any { it.id == childId })
        val r=state.records.filter { it.childId == childId }
        return Overview(r.filter { it.kind == RecordKind.ATTENDANCE }.groupingBy { it.status }.eachCount(),
            r.filter { it.kind == RecordKind.FEE && it.status == RecordStatus.DUE }.sumOf { it.value.toLong() },
            r.filter { it.kind == RecordKind.FEE && it.status == RecordStatus.PAID_REPORTED }.sumOf { it.value.toLong() },
            r.filter { it.kind == RecordKind.GRADE }.sortedByDescending { it.date },
            r.filter { it.kind == RecordKind.PRACTICE }.groupBy { it.title.trim() }.map { (subject, rows) ->
                Practice(subject,rows.size,rows.sumOf { it.value.toLong() },rows.sumOf { it.maximum.toLong() })
            }.sortedBy { it.subject })
    }
}
