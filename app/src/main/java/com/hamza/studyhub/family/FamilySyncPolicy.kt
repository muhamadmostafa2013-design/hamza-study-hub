package com.hamza.studyhub.family

/** Pure sync decisions, deliberately not connected to Android storage or network yet.
 * A baseline must be persisted atomically with the local snapshot before live use. */
object FamilySyncPolicy {
    enum class Role { OWNER, EDITOR, VIEWER }
    data class Remote(val familyId: String, val revision: Long, val state: FamilyState, val role: Role)
    data class Baseline(val familyId: String, val revision: Long, val state: FamilyState)
    enum class Action { REVIEW_LINK, NO_CHANGE, PULL, PUSH, CONFLICT, READ_ONLY_LOCAL_CHANGES, BLOCK }
    fun decide(expectedFamily: String, local: FamilyState, baseline: Baseline?, remote: Remote): Action {
        if (local.records.isNotEmpty() || remote.state.records.isNotEmpty() || baseline?.state?.records?.isNotEmpty() == true) return Action.BLOCK
        if (expectedFamily.isBlank() || remote.familyId != expectedFamily || remote.revision < 0 ||
            (baseline != null && (baseline.familyId != expectedFamily || baseline.revision < 0 || remote.revision < baseline.revision))) return Action.BLOCK
        // A first link never silently uploads private local data or replaces it.
        if (baseline == null) return Action.REVIEW_LINK
        if (remote.revision == baseline.revision && remote.state != baseline.state) return Action.BLOCK
        if (local == remote.state) return Action.NO_CHANGE
        val localChanged = local != baseline.state
        val remoteChanged = remote.state != baseline.state
        if (!localChanged) return Action.PULL
        if (remote.role == Role.VIEWER) return Action.READ_ONLY_LOCAL_CHANGES
        if (remoteChanged) return Action.CONFLICT
        return Action.PUSH
    }
    /** Before applying a pulled snapshot, check that the reviewed local state has not changed. */
    fun canApplyPull(reviewed: FamilyState, actual: FamilyState): Boolean = reviewed == actual
}
