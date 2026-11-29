package com.hamza.studyhub.family

/** Same limits for live writes, migration and restore. No silent truncation. */
object FamilyLimits {
    private fun validUnicode(value: String): Boolean = Charsets.UTF_8.newEncoder().canEncode(value)
    private fun validText(value: String): Boolean = validUnicode(value) && value.none { it.isISOControl() }
    fun validate(state: FamilyState) {
        require(state.children.size <= 100 && state.sources.size <= 1000 && state.tasks.size <= 5000)
        fun id(value: String) = value.isNotBlank() && value.length <= 128 && value.none { it.isISOControl() } && validUnicode(value)
        require(state.children.all { id(it.id) && it.name.isNotBlank() && it.name.length <= 80 && it.grade.length <= 80 && validText(it.name) && validText(it.grade) })
        require(state.sources.all { id(it.id) && it.label.isNotBlank() && it.label.length <= 80 && validText(it.label) })
        // Mirror case-insensitive source label uniqueness from addSource, including restored records.
        require(state.sources.groupBy { it.childId to it.kind }.values.all { group ->
            group.indices.all { i -> (0 until i).none { j -> group[i].label.trim().equals(group[j].label.trim(), true) } }
        })
        require(state.tasks.all { id(it.id) && it.title.isNotBlank() && it.title.length <= 200 && validText(it.title) && (it.externalRef == null || (it.externalRef == it.externalRef.trim() && validText(it.externalRef))) })
    }
}
