package com.hamza.studyhub.family

/** Foreign keys enforce both existence and child ownership, even outside the Kotlin model. */
object FamilySchema {
    val statements = listOf(
        """CREATE TABLE meta (id INTEGER PRIMARY KEY CHECK(id=1), migrated INTEGER NOT NULL CHECK(migrated IN (0,1)))""",
        """INSERT INTO meta(id,migrated) VALUES(1,0)""",
        """CREATE TABLE children (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, grade TEXT NOT NULL)""",
        """CREATE TABLE sources (id TEXT PRIMARY KEY NOT NULL, child_id TEXT NOT NULL REFERENCES children(id) ON DELETE CASCADE, kind TEXT NOT NULL CHECK(kind IN ('TEAMS','WEBUNTIS','WHATSAPP','SCHOOL_PORTAL','OTHER')), label TEXT NOT NULL, active INTEGER NOT NULL CHECK(active IN (0,1)), UNIQUE(id,child_id))""",
        """CREATE TABLE tasks (id TEXT PRIMARY KEY NOT NULL, child_id TEXT NOT NULL REFERENCES children(id) ON DELETE CASCADE, title TEXT NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('HOMEWORK','EXAM','EVENT','SUPPLY')), due TEXT, done INTEGER NOT NULL CHECK(done IN (0,1)), source_id TEXT, external_ref TEXT, CHECK((source_id IS NULL AND external_ref IS NULL) OR (source_id IS NOT NULL AND external_ref IS NOT NULL AND length(trim(external_ref))>0)), FOREIGN KEY(source_id,child_id) REFERENCES sources(id,child_id) ON DELETE CASCADE, UNIQUE(source_id,external_ref))""",
        """CREATE INDEX tasks_child_due ON tasks(child_id,due)""",
        """CREATE INDEX sources_child ON sources(child_id)""",
        """CREATE TABLE school_records (id TEXT PRIMARY KEY NOT NULL, child_id TEXT NOT NULL REFERENCES children(id) ON DELETE CASCADE, kind TEXT NOT NULL, title TEXT NOT NULL CHECK(length(trim(title))>0), date TEXT NOT NULL, value INTEGER NOT NULL, maximum INTEGER NOT NULL, status TEXT NOT NULL, CHECK((kind IN ('GRADE','PRACTICE') AND status='SCORED' AND maximum BETWEEN 1 AND 100000 AND value BETWEEN 0 AND maximum) OR (kind='ATTENDANCE' AND status IN ('PRESENT','ABSENT','LATE','EXCUSED') AND value=0 AND maximum=0) OR (kind='FEE' AND status IN ('DUE','PAID_REPORTED') AND value BETWEEN 1 AND 1000000000 AND maximum=0)))""",
        """CREATE UNIQUE INDEX attendance_child_day ON school_records(child_id,date) WHERE kind='ATTENDANCE'"""
    )
}
