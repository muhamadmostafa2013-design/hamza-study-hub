package com.hamza.studyhub.family

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FamilyDatabaseTest {
    private lateinit var context: Context
    private lateinit var store: FamilyStore
    private val legacy get()=File(context.noBackupFilesDir,"family_manual_v1.json")
    private val db get()=File(context.noBackupFilesDir,"family_alpha03.db")
    @Before fun setup() { context=ApplicationProvider.getApplicationContext(); cleanup(); store=FamilyStore(context) }
    @After fun teardown() { store.close(); cleanup() }
    private fun cleanup() { listOf(legacy,db,File(db.path+"-journal"),File(db.path+"-wal"),File(db.path+"-shm"),File(legacy.path+".bak"),File(legacy.path+".new")).forEach { it.delete() } }
    @Test fun migrateAlpha02AndDoNotResurrectDeletedChild() {
        val initial=FamilyState().addChild("A","5","a").addSource("a",SourceKind.TEAMS,"School","s").importReviewed("a","s","ref","Math",Kind.HOMEWORK,null,newId="t").setDone("a","t",true)
        legacy.writeText(FamilyCodec.encode(initial)); assertEquals(initial,store.read()); assertFalse(legacy.exists())
        store.change { it.removeChild("a") }; legacy.writeText(FamilyCodec.encode(initial)); assertEquals(FamilyState(),store.read()); assertFalse(legacy.exists())
    }
    @Test fun malformedMigrationPreservesLegacy() { legacy.writeText("broken"); assertTrue(runCatching { store.read() }.isFailure); assertEquals("broken",legacy.readText()) }
    @Test fun staleRestoreRejected() { val old=store.read(); store.change { it.addChild("A","5","a") }; assertTrue(runCatching { store.restore(old,FamilyState()) }.isFailure); assertEquals("a",store.read().children.single().id) }
    @Test fun validRestoreReplacesSnapshot() { val old=store.change { it.addChild("A","5","a") }; val next=FamilyState().addChild("B","2","b"); assertEquals(next,store.restore(old,next)); assertEquals(next,store.read()) }
    @Test fun failedMutationRollsBack() { val old=store.change { it.addChild("A","5","a") }; assertTrue(runCatching { store.change { it.addTask("missing","T",Kind.EXAM,null) } }.isFailure); assertEquals(old,store.read()) }
}
