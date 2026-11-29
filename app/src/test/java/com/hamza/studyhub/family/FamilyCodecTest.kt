package com.hamza.studyhub.family

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FamilyCodecTest {
    @Test fun schoolRecordsV3RoundTrip() {
        val state=FamilyState().addChild("A","5","a").saveRecord(SchoolRecord("r","a",RecordKind.FEE,"Term",LocalDate.of(2026,11,29),100050,0,RecordStatus.DUE))
        val encoded=FamilyCodec.encode(state)
        assertTrue(encoded.contains("\"version\":3"))
        assertEquals(state,FamilyCodec.decode(encoded))
        assertTrue(runCatching { FamilyCodec.decode(encoded.replace("\"version\":3","\"version\":2")) }.isFailure)
    }
    @Test fun alpha01MigrationPreservesData() {
        val old = """{"version":1,"children":[{"id":"a","name":"A","grade":"5"}],"tasks":[{"id":"t","childId":"a","title":"Math","kind":"HOMEWORK","due":"2026-11-27","done":true}]}"""
        val state = FamilyCodec.decode(old)
        assertTrue(state.tasks.single().done)
        assertEquals(LocalDate.of(2026,11,27), state.tasks.single().due)
        assertTrue(state.sources.isEmpty())
        assertNull(state.tasks.single().sourceId)
        assertEquals(state, FamilyCodec.decode(FamilyCodec.encode(state)))
    }
    @Test fun sourceRoundTrip() {
        val state = FamilyState().addChild("A","5","a").addSource("a",SourceKind.TEAMS,"School","s")
            .importReviewed("a","s","ref","Math",Kind.HOMEWORK,null,newId="t").disableSource("a","s")
        assertEquals(state,FamilyCodec.decode(FamilyCodec.encode(state)))
    }
    @Test fun unknownVersionFailsClosed() {
        assertTrue(runCatching { FamilyCodec.decode("""{"version":99}""") }.isFailure)
    }
    @Test fun orphanSourceFailsClosed() {
        assertTrue(runCatching { FamilyCodec.decode("""{"version":2,"children":[],"tasks":[],"sources":[{"id":"s","childId":"a","kind":"TEAMS","label":"School","active":true}]}""") }.isFailure)
    }
    @Test fun malformedVersionAndTrailingDataRejected() {
        val valid = FamilyCodec.encode(FamilyState())
        assertTrue(runCatching { FamilyCodec.decode(valid.replace("\"version\":2", "\"version\":\"2\"")) }.isFailure)
        assertTrue(runCatching { FamilyCodec.decode(valid + " {}") }.isFailure)
        assertTrue(runCatching { FamilyCodec.decode(valid + '\u0000') }.isFailure)
    }
    @Test fun missingNullableFieldRejected() {
        val valid = """{"version":2,"children":[{"id":"a","name":"A","grade":"5"}],"tasks":[{"id":"t","childId":"a","title":"Math","kind":"HOMEWORK","done":true,"sourceId":null,"externalRef":null}],"sources":[]}"""
        assertTrue(runCatching { FamilyCodec.decode(valid) }.isFailure)
    }
    @Test fun coercibleInvalidBooleanRejected() {
        val valid = """{"version":2,"children":[{"id":"a","name":"A","grade":"5"}],"tasks":[{"id":"t","childId":"a","title":"Math","kind":"HOMEWORK","due":null,"done":"true","sourceId":null,"externalRef":null}],"sources":[]}"""
        assertTrue(runCatching { FamilyCodec.decode(valid) }.isFailure)
    }
}
