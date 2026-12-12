package com.freepodcast.data.local.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * JVM integrity tests verifying exported Room schema snapshots (v1..v8),
 * v8 tables/columns/indices, and the contiguous MIGRATION_1_2..MIGRATION_7_8 chain.
 */
class RoomSchemaIntegrityTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun exportedSchemas_v1ThroughV8FilesExistAndAreNonEmpty() {
        val schemaDir = resolveSchemaDir()
        for (version in 1..8) {
            val schemaFile = File(schemaDir, "$version.json")
            assertTrue("Missing Room schema file: ${schemaFile.path}", schemaFile.isFile)
            assertTrue("Empty Room schema file: ${schemaFile.path}", schemaFile.length() > 0L)
        }
    }

    @Test
    fun exportedSchemas_v1ThroughV8HaveExpectedFormatAndDatabaseVersions() {
        for (version in 1..8) {
            val root = loadSchemaJson(version)
            assertEquals("Unexpected formatVersion in $version.json", 1, root["formatVersion"]!!.jsonPrimitive.int)

            val database = root["database"]!!.jsonObject
            assertEquals("Unexpected database.version in $version.json", version, database["version"]!!.jsonPrimitive.int)
            assertTrue(
                "Expected non-blank identityHash in $version.json",
                database["identityHash"]!!.jsonPrimitive.content.isNotBlank(),
            )

            val entities = database["entities"]!!.jsonArray
            assertTrue("Expected non-empty entities in $version.json", entities.isNotEmpty())
        }
    }

    @Test
    fun schemaV8_containsAllSixExpectedTables() {
        val v8 = loadSchemaJson(8)
        val tableNames = v8["database"]!!.jsonObject["entities"]!!.jsonArray
            .map { it.jsonObject["tableName"]!!.jsonPrimitive.content }
            .toSet()

        val expectedTables = setOf(
            "subscriptions",
            "episodes",
            "downloads",
            "playback_queue",
            "listening_history",
            "bookmarks",
        )
        assertEquals(expectedTables, tableNames)
    }

    @Test
    fun schemaV8_subscriptionsTableContainsAllExpectedColumnsAndDefaults() {
        val v8 = loadSchemaJson(8)
        val subscriptions = findTable(v8, "subscriptions")
        val fieldsByCol = subscriptions["fields"]!!.jsonArray
            .associateBy { it.jsonObject["columnName"]!!.jsonPrimitive.content }

        val expectedIntegerWithZeroDefault = listOf(
            "auto_download_new",
            "custom_order",
            "is_private",
            "skip_intro_sec",
            "skip_outro_sec",
        )
        for (col in expectedIntegerWithZeroDefault) {
            val field = fieldsByCol[col]?.jsonObject
            assertNotNull("Missing column '$col' on subscriptions in 8.json", field)
            assertEquals("INTEGER", field!!["affinity"]!!.jsonPrimitive.content)
            assertTrue("Expected $col to be notNull", field["notNull"]!!.jsonPrimitive.boolean)
            assertEquals("0", field["defaultValue"]!!.jsonPrimitive.content)
        }

        val preferredSpeed = fieldsByCol["preferred_speed"]?.jsonObject
        assertNotNull("Missing column 'preferred_speed' on subscriptions in 8.json", preferredSpeed)
        assertEquals("REAL", preferredSpeed!!["affinity"]!!.jsonPrimitive.content)
        assertFalse(
            "Expected preferred_speed to be nullable",
            preferredSpeed["notNull"]?.jsonPrimitive?.boolean ?: false,
        )
    }

    @Test
    fun schemaV8_containsOptimizedIndicesAndOmitsDroppedSubscriptionIndices() {
        val v8 = loadSchemaJson(8)

        // Episodes optimized indices
        val episodes = findTable(v8, "episodes")
        val episodeIndicesByName = indicesByName(episodes)

        val compositeEpIdx = episodeIndicesByName["index_episodes_subscription_id_is_played_published_at_id"]
        assertNotNull("Missing index_episodes_subscription_id_is_played_published_at_id in 8.json", compositeEpIdx)
        assertFalse(compositeEpIdx!!["unique"]!!.jsonPrimitive.boolean)
        assertEquals(
            listOf("subscription_id", "is_played", "published_at", "id"),
            compositeEpIdx["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("ASC", "ASC", "DESC", "DESC"),
            compositeEpIdx["orders"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        val lastPlayedIdx = episodeIndicesByName["index_episodes_is_played_last_played_at"]
        assertNotNull("Missing index_episodes_is_played_last_played_at in 8.json", lastPlayedIdx)
        assertFalse(lastPlayedIdx!!["unique"]!!.jsonPrimitive.boolean)
        assertEquals(
            listOf("is_played", "last_played_at"),
            lastPlayedIdx["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        // Downloads optimized index
        val downloads = findTable(v8, "downloads")
        val downloadIndicesByName = indicesByName(downloads)
        val downloadStatusSystemIdIdx = downloadIndicesByName["index_downloads_status_system_download_id"]
        assertNotNull("Missing index_downloads_status_system_download_id in 8.json", downloadStatusSystemIdIdx)
        assertFalse(downloadStatusSystemIdIdx!!["unique"]!!.jsonPrimitive.boolean)
        assertEquals(
            listOf("status", "system_download_id"),
            downloadStatusSystemIdIdx["columnNames"]!!.jsonArray.map { it.jsonPrimitive.content },
        )

        // Dropped redundant subscription indices must be absent
        val subscriptions = findTable(v8, "subscriptions")
        val subscriptionIndexNames = indicesByName(subscriptions).keys
        assertFalse(
            "index_subscriptions_is_favorite should be absent in 8.json",
            "index_subscriptions_is_favorite" in subscriptionIndexNames,
        )
        assertFalse(
            "index_subscriptions_source_type should be absent in 8.json",
            "index_subscriptions_source_type" in subscriptionIndexNames,
        )
        assertTrue(
            "Expected composite index_subscriptions_source_type_is_favorite in 8.json",
            "index_subscriptions_source_type_is_favorite" in subscriptionIndexNames,
        )
        assertTrue(
            "Expected index_subscriptions_custom_order_title in 8.json",
            "index_subscriptions_custom_order_title" in subscriptionIndexNames,
        )
    }

    @Test
    fun migrations_formContiguousUnbrokenVersionChainFrom1To8() {
        val migrations = listOf(
            FreePodcastDatabase.MIGRATION_1_2,
            FreePodcastDatabase.MIGRATION_2_3,
            FreePodcastDatabase.MIGRATION_3_4,
            FreePodcastDatabase.MIGRATION_4_5,
            FreePodcastDatabase.MIGRATION_5_6,
            FreePodcastDatabase.MIGRATION_6_7,
            FreePodcastDatabase.MIGRATION_7_8,
        )

        assertEquals(7, migrations.size)
        assertEquals(1, migrations.first().startVersion)
        assertEquals(8, migrations.last().endVersion)

        migrations.forEachIndexed { index, migration ->
            val expectedStart = index + 1
            val expectedEnd = index + 2
            assertEquals("Unexpected startVersion at index $index", expectedStart, migration.startVersion)
            assertEquals("Unexpected endVersion at index $index", expectedEnd, migration.endVersion)
        }

        migrations.zipWithNext { current, next ->
            assertEquals(
                "Gap or mismatch between (${current.startVersion}->${current.endVersion}) and (${next.startVersion}->${next.endVersion})",
                current.endVersion,
                next.startVersion,
            )
        }
    }

    @Test
    fun schemaEvolution_historicalSnapshotsMatchMigrationMilestones() {
        val v1 = loadSchemaJson(1)
        val v2 = loadSchemaJson(2)
        val v3 = loadSchemaJson(3)
        val v4 = loadSchemaJson(4)
        val v5 = loadSchemaJson(5)
        val v6 = loadSchemaJson(6)
        val v7 = loadSchemaJson(7)

        assertTrue("index_subscriptions_source_type" in indicesByName(findTable(v1, "subscriptions")))
        assertTrue("index_subscriptions_is_favorite" in indicesByName(findTable(v2, "subscriptions")))
        assertTrue(tableExists(v3, "playback_queue"))
        assertTrue(tableExists(v4, "listening_history"))
        assertTrue(tableExists(v4, "bookmarks"))
        assertTrue(columnExists(v5, "episodes", "chapters_url"))
        assertTrue(columnExists(v6, "subscriptions", "custom_order"))
        assertTrue(columnExists(v6, "subscriptions", "is_private"))
        assertTrue(columnExists(v7, "subscriptions", "skip_intro_sec"))
        assertTrue(columnExists(v7, "subscriptions", "skip_outro_sec"))
    }

    // --- Helpers ---

    private fun resolveSchemaDir(): File {
        val relative = "schemas/com.freepodcast.data.local.db.FreePodcastDatabase"
        return listOf(File(relative), File("app/$relative"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate Room schema directory from working dir ${File(".").absolutePath}")
    }

    private fun loadSchemaJson(version: Int): JsonObject {
        val file = File(resolveSchemaDir(), "$version.json")
        return json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
    }

    private fun findTable(schema: JsonObject, tableName: String): JsonObject {
        return schema["database"]!!.jsonObject["entities"]!!.jsonArray
            .first { it.jsonObject["tableName"]!!.jsonPrimitive.content == tableName }
            .jsonObject
    }

    private fun tableExists(schema: JsonObject, tableName: String): Boolean {
        return schema["database"]!!.jsonObject["entities"]!!.jsonArray
            .any { it.jsonObject["tableName"]!!.jsonPrimitive.content == tableName }
    }

    private fun columnExists(schema: JsonObject, tableName: String, columnName: String): Boolean {
        return findTable(schema, tableName)["fields"]!!.jsonArray
            .any { it.jsonObject["columnName"]!!.jsonPrimitive.content == columnName }
    }

    private fun indicesByName(table: JsonObject): Map<String, JsonObject> {
        return table["indices"]!!.jsonArray
            .map { it.jsonObject }
            .associateBy { it["name"]!!.jsonPrimitive.content }
    }
}
