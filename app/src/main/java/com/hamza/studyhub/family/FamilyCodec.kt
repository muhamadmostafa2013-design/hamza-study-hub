package com.hamza.studyhub.family

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Codec isolated from Android storage for migration tests in the host project. */
object FamilyCodec {
    fun encode(state: FamilyState): String {
        FamilyLimits.validate(state)
        val obj = JSONObject().put("version", if(state.records.isEmpty()) 2 else 3)
        .put("children", JSONArray().apply { state.children.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("grade", it.grade)) } })
        .put("tasks", JSONArray().apply { state.tasks.forEach { put(JSONObject().put("id", it.id).put("childId", it.childId).put("title", it.title).put("kind", it.kind.name).put("due", it.due?.toString() ?: JSONObject.NULL).put("done", it.done).put("sourceId", it.sourceId ?: JSONObject.NULL).put("externalRef", it.externalRef ?: JSONObject.NULL)) } })
        .put("sources", JSONArray().apply { state.sources.forEach { put(JSONObject().put("id", it.id).put("childId", it.childId).put("kind", it.kind.name).put("label", it.label).put("active", it.active)) } })
        if(state.records.isNotEmpty()) obj.put("records",JSONArray().apply { state.records.forEach { r ->
            put(JSONObject().put("id",r.id).put("childId",r.childId).put("kind",r.kind.name).put("title",r.title).put("date",r.date.toString()).put("value",r.value).put("maximum",r.maximum).put("status",r.status.name))
        } })
        return obj.toString()
    }
    private fun JSONObject.stringField(key: String): String = get(key) as? String ?: error("Invalid string field: $key")
    private fun JSONObject.boolField(key: String): Boolean = get(key) as? Boolean ?: error("Invalid boolean field: $key")
    private fun JSONObject.nullableString(key: String): String? {
        require(has(key)) { "Missing field: $key" }
        return if (isNull(key)) null else stringField(key)
    }
    fun decode(raw: String): FamilyState {
        require(raw.toByteArray(Charsets.UTF_8).size <= FamilyBackup.MAX_PLAINTEXT)
        require(Charsets.UTF_8.newEncoder().canEncode(raw) && '\u0000' !in raw)
        val parser = org.json.JSONTokener(raw)
        val obj = parser.nextValue() as? JSONObject ?: error("Invalid snapshot")
        require(parser.nextClean() == '\u0000') { "Trailing data" }
        val version = obj.get("version") as? Int ?: error("Invalid version")
        require(version in 1..3)
        require((version == 3) == obj.has("records"))
        val children = obj.getJSONArray("children").let { a -> require(a.length() <= 100); List(a.length()) { i -> a.getJSONObject(i).let { Child(it.stringField("id"), it.stringField("name"), it.stringField("grade")) } } }
        val tasks = obj.getJSONArray("tasks").let { a -> require(a.length() <= 5000); List(a.length()) { i -> a.getJSONObject(i).let {
            FamilyTask(it.stringField("id"), it.stringField("childId"), it.stringField("title"), Kind.valueOf(it.stringField("kind")), it.nullableString("due")?.let(LocalDate::parse), it.boolField("done"),
                if (version == 1) null else it.nullableString("sourceId"),
                if (version == 1) null else it.nullableString("externalRef"))
        } } }
        val sources = if (version == 1) emptyList() else obj.getJSONArray("sources").let { a -> require(a.length() <= 1000); List(a.length()) { i -> a.getJSONObject(i).let { FamilySource(it.stringField("id"), it.stringField("childId"), SourceKind.valueOf(it.stringField("kind")), it.stringField("label"), it.boolField("active")) } } }
        val records = if(version < 3) emptyList() else obj.getJSONArray("records").let { a -> require(a.length() <= 5000); List(a.length()) { i -> a.getJSONObject(i).let { r ->
            SchoolRecord(r.stringField("id"),r.stringField("childId"),RecordKind.valueOf(r.stringField("kind")),r.stringField("title"),LocalDate.parse(r.stringField("date")),r.get("value") as? Int ?: error("Invalid value"),r.get("maximum") as? Int ?: error("Invalid maximum"),RecordStatus.valueOf(r.stringField("status")))
        } } }
        return FamilyState(children, tasks, sources, records).also(FamilyLimits::validate)
    }
}
