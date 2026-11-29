package com.hamza.studyhub.family

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.AtomicFile
import java.io.File
import java.time.LocalDate

/** Private relational database. All mutations, migrations and restores are transactions. */
class FamilyStore(context: Context) {
    private val app = context.applicationContext
    private val legacy = AtomicFile(File(app.noBackupFilesDir, "family_manual_v1.json"))
    private val helper = Database(app)
    fun read(): FamilyState = transaction { readState(it) }
    fun change(transform: (FamilyState) -> FamilyState): FamilyState = transaction { db ->
        val next = transform(readState(db))
        replace(db, next)
        next
    }
    /** Never overwrite changes made after the parent reviewed the restore. */
    fun restore(expected: FamilyState, replacement: FamilyState): FamilyState = change {
        check(it == expected) { "Family data changed; review restore again" }
        replacement
    }
    fun close() = synchronized(lock) { helper.close() }

    private fun <T> transaction(action: (SQLiteDatabase) -> T): T = synchronized(lock) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            migrate(db)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        legacy.delete()
        check(listOf(legacy.baseFile, File(legacy.baseFile.path + ".bak"), File(legacy.baseFile.path + ".new")).none { it.exists() }) { "Migration committed; legacy cleanup failed" }
        db.beginTransaction()
        try {
            val result = action(db)
            db.setTransactionSuccessful()
            result
        } finally { db.endTransaction() }
    }
    private fun migrate(db: SQLiteDatabase) {
        val done = db.rawQuery("SELECT migrated FROM meta WHERE id=1", null).use { c ->
            check(c.moveToFirst()); c.getInt(0) == 1
        }
        if (done) return
        // Do not interpret a corrupt/oversize existing snapshot as an empty family.
        val raw = try {
            legacy.openRead().use { FamilyBackup.readBounded(it, FamilyBackup.MAX_PLAINTEXT) }.let { bytes ->
                try { FamilyBackup.decodeUtf8(bytes) } finally { bytes.fill(0) }
            }
        } catch (e: java.io.FileNotFoundException) {
            if (listOf(legacy.baseFile, File(legacy.baseFile.path + ".bak"), File(legacy.baseFile.path + ".new")).any { it.exists() }) throw e
            null
        }
        if (raw != null) replace(db, FamilyCodec.decode(raw))
        db.execSQL("UPDATE meta SET migrated=1 WHERE id=1")
    }
    private fun readState(db: SQLiteDatabase): FamilyState {
        val children = db.rawQuery("SELECT id,name,grade FROM children ORDER BY rowid", null).use { c ->
            buildList { while (c.moveToNext()) add(Child(c.getString(0),c.getString(1),c.getString(2))) }
        }
        val sources = db.rawQuery("SELECT id,child_id,kind,label,active FROM sources ORDER BY rowid", null).use { c ->
            buildList { while (c.moveToNext()) add(FamilySource(c.getString(0),c.getString(1),SourceKind.valueOf(c.getString(2)),c.getString(3),c.getInt(4)==1)) }
        }
        val tasks = db.rawQuery("SELECT id,child_id,title,kind,due,done,source_id,external_ref FROM tasks ORDER BY rowid", null).use { c ->
            buildList { while (c.moveToNext()) add(FamilyTask(c.getString(0),c.getString(1),c.getString(2),Kind.valueOf(c.getString(3)),if(c.isNull(4)) null else LocalDate.parse(c.getString(4)),c.getInt(5)==1,if(c.isNull(6)) null else c.getString(6),if(c.isNull(7)) null else c.getString(7))) }
        }
        val records = db.rawQuery("SELECT id,child_id,kind,title,date,value,maximum,status FROM school_records ORDER BY rowid",null).use { c ->
            buildList { while(c.moveToNext()) add(SchoolRecord(c.getString(0),c.getString(1),RecordKind.valueOf(c.getString(2)),c.getString(3),LocalDate.parse(c.getString(4)),c.getInt(5),c.getInt(6),RecordStatus.valueOf(c.getString(7)))) }
        }
        return FamilyState(children,tasks,sources,records).also(FamilyLimits::validate)
    }
    private fun replace(db: SQLiteDatabase, state: FamilyState) {
        FamilyLimits.validate(state)
        require(FamilyCodec.encode(state).toByteArray(Charsets.UTF_8).size <= FamilyBackup.MAX_PLAINTEXT)
        db.delete("school_records",null,null); db.delete("tasks",null,null); db.delete("sources",null,null); db.delete("children",null,null)
        state.children.forEach { c -> db.insertOrThrow("children",null,ContentValues().apply { put("id",c.id);put("name",c.name);put("grade",c.grade) }) }
        state.sources.forEach { s -> db.insertOrThrow("sources",null,ContentValues().apply { put("id",s.id);put("child_id",s.childId);put("kind",s.kind.name);put("label",s.label);put("active",if(s.active) 1 else 0) }) }
        state.tasks.forEach { t -> db.insertOrThrow("tasks",null,ContentValues().apply { put("id",t.id);put("child_id",t.childId);put("title",t.title);put("kind",t.kind.name);put("due",t.due?.toString());put("done",if(t.done) 1 else 0);put("source_id",t.sourceId);put("external_ref",t.externalRef) }) }
        state.records.forEach { r -> db.insertOrThrow("school_records",null,ContentValues().apply { put("id",r.id);put("child_id",r.childId);put("kind",r.kind.name);put("title",r.title);put("date",r.date.toString());put("value",r.value);put("maximum",r.maximum);put("status",r.status.name) }) }
    }
    private class Database(context: Context): SQLiteOpenHelper(context, File(context.noBackupFilesDir,"family_alpha03.db").absolutePath, null, 2, android.database.DatabaseErrorHandler { throw android.database.sqlite.SQLiteDatabaseCorruptException("Family database corrupt; preserve for recovery") }) {
        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
            db.rawQuery("PRAGMA secure_delete=ON", null).use { check(it.moveToFirst() && it.getInt(0) == 1) }
        }
        override fun onCreate(db: SQLiteDatabase) { FamilySchema.statements.forEach { db.execSQL(it) } }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            check(oldVersion == 1 && newVersion == 2)
            FamilySchema.statements.takeLast(2).forEach { db.execSQL(it) }
        }
    }
    companion object { private val lock = Any() }
}
