package com.polar.pulsecoach.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/**
 * Checks that every migration creates its tables and indices with exactly the SQL Room
 * generated in PulseDatabase_Impl (createAllTables), so a migrated database passes Room's
 * schema validation just like a fresh one.
 */
class MigrationSqlTest {

    private val impl: String by lazy {
        val file = File("build/generated/ksp/pulsecoachDebug/java/com/polar/pulsecoach/data/PulseDatabase_Impl.java")
        assertTrue("Generated ${file.path} not found; run from the app module", file.exists())
        file.readText()
    }

    /** CREATE statements Room runs for a fresh database. */
    private val generatedCreates: List<String> by lazy {
        Regex("""execSQL\("(CREATE (?:TABLE|INDEX) IF NOT EXISTS [^"]*)"\)""").findAll(impl).map { it.groupValues[1] }.toList()
    }

    private fun sqlOf(migration: Migration): List<String> {
        val recorded = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader, arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            require(method.name == "execSQL") { "Migration calls ${method.name}; extend this test" }
            recorded += args[0] as String
            null
        } as SupportSQLiteDatabase
        migration.migrate(db)
        return recorded
    }

    /** Table a CREATE TABLE / CREATE INDEX statement is about; null for Room's own tables. */
    private fun tableOf(sql: String): String? =
        Regex("""(?:TABLE IF NOT EXISTS|ON) `([^`]+)`""").find(sql)?.groupValues?.get(1)

    private fun check(migration: Migration) {
        val sql = sqlOf(migration)
        sql.forEach { assertTrue("Not in PulseDatabase_Impl:\n$it", it in generatedCreates) }
        // ...and nothing Room creates for these tables is missing from the migration.
        val tables = sql.mapNotNull(::tableOf).toSet()
        assertEquals(generatedCreates.filter { tableOf(it) in tables }.toSet(), sql.toSet())
    }

    @Test
    fun migration1to2MatchesGeneratedSchema() = check(PulseDatabase.MIGRATION_1_2)

    @Test
    fun migration2to3MatchesGeneratedSchema() = check(PulseDatabase.MIGRATION_2_3)

    @Test
    fun migration3to4MatchesGeneratedSchema() = check(PulseDatabase.MIGRATION_3_4)

    @Test
    fun migration4to5MatchesGeneratedSchema() = check(PulseDatabase.MIGRATION_4_5)

    @Test
    fun migrationsChainUpToCurrentVersion() {
        val m = PulseDatabase.ALL_MIGRATIONS
        m.toList().zipWithNext().forEach { (a, b) -> assertEquals(a.endVersion, b.startVersion) }
        val version = Regex("""RoomOpenHelper\.Delegate\((\d+)\)""").find(impl)!!.groupValues[1].toInt()
        assertEquals(version, m.last().endVersion)
    }
}
