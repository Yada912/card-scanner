package io.github.yada912.cardscanner.system.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.yada912.cardscanner.model.ApduLogEntry
import io.github.yada912.cardscanner.model.CardCollection
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.CardRevision
import io.github.yada912.cardscanner.model.DiagnosticEvent
import io.github.yada912.cardscanner.model.DiagnosticSeverity
import io.github.yada912.cardscanner.model.EMoneyIssuer
import io.github.yada912.cardscanner.model.EMoneySnapshot
import io.github.yada912.cardscanner.model.EmulationSlot
import io.github.yada912.cardscanner.model.MifareKeyEntry
import io.github.yada912.cardscanner.model.NfcCard
import io.github.yada912.cardscanner.model.NfcTechnology
import io.github.yada912.cardscanner.model.ScanHistoryEntry
import io.github.yada912.cardscanner.model.VaultStats
import io.github.yada912.cardscanner.model.codec.HexCodec
import io.github.yada912.cardscanner.model.validation.EmulationAssessor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.util.UUID

class SqliteCardStorage(
    context: Context,
    dbName: String = DEFAULT_DB_NAME,
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION), CardStorage, Closeable {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val changeTick = MutableStateFlow(0L)

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE cards (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                origin TEXT NOT NULL,
                category TEXT NOT NULL,
                uid_hex TEXT,
                favorite INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                last_used_at INTEGER,
                usage_count INTEGER NOT NULL DEFAULT 0,
                payload_json TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_cards_updated ON cards(updated_at DESC)")
        db.execSQL("CREATE INDEX idx_cards_uid ON cards(uid_hex)")
        db.execSQL("CREATE INDEX idx_cards_origin ON cards(origin)")
        db.execSQL("CREATE INDEX idx_cards_archived ON cards(archived)")

        db.execSQL(
            """
            CREATE TABLE card_revisions (
                revision_id TEXT PRIMARY KEY,
                card_id TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                reason TEXT NOT NULL,
                snapshot_json TEXT NOT NULL,
                FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_revisions_card ON card_revisions(card_id, created_at DESC)")

        db.execSQL(
            """
            CREATE TABLE collections (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                description TEXT NOT NULL,
                color_hex TEXT,
                icon_key TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE collection_cards (
                collection_id TEXT NOT NULL,
                card_id TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(collection_id, card_id),
                FOREIGN KEY(collection_id) REFERENCES collections(id) ON DELETE CASCADE,
                FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE emulation_slots (
                slot_index INTEGER PRIMARY KEY,
                card_id TEXT,
                label TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE SET NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE mifare_keys (
                key_hex TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                is_built_in INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE apdu_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                card_id TEXT,
                card_name TEXT,
                command_hex TEXT NOT NULL,
                response_hex TEXT NOT NULL,
                status_word TEXT NOT NULL,
                matched_rule TEXT,
                duration_micros INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE scan_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                uid_hex TEXT,
                chip_name TEXT,
                technologies_json TEXT NOT NULL,
                saved_card_id TEXT,
                summary TEXT NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE diagnostic_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                severity TEXT NOT NULL,
                component TEXT NOT NULL,
                message TEXT NOT NULL,
                details_json TEXT NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE kv_state (
                key TEXT PRIMARY KEY,
                value TEXT
            )
            """.trimIndent(),
        )

        createEMoneySnapshotsTable(db)
        seedDefaultKeys(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createEMoneySnapshotsTable(db)
        }
        if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE emoney_snapshots ADD COLUMN note TEXT") }
            runCatching { db.execSQL("ALTER TABLE emoney_snapshots ADD COLUMN category TEXT") }
        }
    }

    private fun createEMoneySnapshotsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS emoney_snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                card_id TEXT,
                signature_key TEXT NOT NULL,
                issuer TEXT NOT NULL,
                card_number TEXT,
                balance_minor_units INTEGER NOT NULL,
                delta_minor_units INTEGER,
                currency_code TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                note TEXT,
                category TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_emoney_sig_time ON emoney_snapshots(signature_key, timestamp DESC)")
    }

    private fun seedDefaultKeys(db: SQLiteDatabase) {
        for (entry in DefaultMifareKeys.BUILT_IN) {
            val cv = ContentValues().apply {
                put("key_hex", entry.keyHex)
                put("label", entry.label)
                put("is_built_in", 1)
                put("added_at", entry.addedAtEpochMs)
            }
            db.insertWithOnConflict("mifare_keys", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun notifyChanged() {
        changeTick.value = changeTick.value + 1L
    }

    override fun observeCards(filter: CardFilter): Flow<List<NfcCard>> =
        changeTick.map { listCards(filter) }

    override fun listCards(filter: CardFilter): List<NfcCard> {
        val db = readableDatabase
        val all = mutableListOf<NfcCard>()
        db.rawQuery("SELECT payload_json FROM cards", null).use { cursor ->
            val idx = cursor.getColumnIndexOrThrow("payload_json")
            while (cursor.moveToNext()) {
                runCatching { json.decodeFromString<NfcCard>(cursor.getString(idx)) }
                    .getOrNull()
                    ?.let { all += it }
            }
        }
        val colCardIds = filter.collectionId?.let { getCollectionCardIds(db, it) }
        return CardFilterMatcher.apply(all, filter, colCardIds)
    }

    override fun getCard(cardId: String): NfcCard? {
        readableDatabase.rawQuery(
            "SELECT payload_json FROM cards WHERE id = ? LIMIT 1",
            arrayOf(cardId),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return runCatching { json.decodeFromString<NfcCard>(cursor.getString(0)) }.getOrNull()
        }
    }

    override fun upsertCard(card: NfcCard, revisionReason: String?): NfcCard {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (revisionReason != null) {
                val prev = db.rawQuery(
                    "SELECT payload_json FROM cards WHERE id = ? LIMIT 1",
                    arrayOf(card.id),
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        runCatching { json.decodeFromString<NfcCard>(cursor.getString(0)) }.getOrNull()
                    } else {
                        null
                    }
                }
                if (prev != null) {
                    val revCv = ContentValues().apply {
                        put("revision_id", UUID.randomUUID().toString())
                        put("card_id", card.id)
                        put("created_at", card.updatedAtEpochMs)
                        put("reason", revisionReason)
                        put("snapshot_json", json.encodeToString(prev))
                    }
                    db.insert("card_revisions", null, revCv)
                }
            }
            val cv = ContentValues().apply {
                put("id", card.id)
                put("name", card.name)
                put("origin", card.origin.name)
                put("category", card.category.name)
                put("uid_hex", card.uidHex)
                put("favorite", if (card.favorite) 1 else 0)
                put("archived", if (card.archived) 1 else 0)
                put("created_at", card.createdAtEpochMs)
                put("updated_at", card.updatedAtEpochMs)
                if (card.lastUsedAtEpochMs != null) put("last_used_at", card.lastUsedAtEpochMs) else putNull("last_used_at")
                put("usage_count", card.usageCount)
                put("payload_json", json.encodeToString(card))
            }
            val updatedRows = db.update("cards", cv, "id = ?", arrayOf(card.id))
            if (updatedRows == 0) {
                db.insert("cards", null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
        return card
    }

    override fun deleteCard(cardId: String): Boolean {
        val db = writableDatabase
        val count = db.delete("cards", "id = ?", arrayOf(cardId))
        if (getActiveEmulationCardId() == cardId) {
            setActiveEmulationCardId(null)
        }
        if (count > 0) notifyChanged()
        return count > 0
    }

    override fun listRevisions(cardId: String): List<CardRevision> {
        val list = mutableListOf<CardRevision>()
        readableDatabase.rawQuery(
            "SELECT revision_id, card_id, created_at, reason, snapshot_json FROM card_revisions WHERE card_id = ? ORDER BY created_at DESC",
            arrayOf(cardId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val snap = runCatching { json.decodeFromString<NfcCard>(cursor.getString(4)) }.getOrNull() ?: continue
                list += CardRevision(
                    revisionId = cursor.getString(0),
                    cardId = cursor.getString(1),
                    createdAtEpochMs = cursor.getLong(2),
                    reason = cursor.getString(3),
                    snapshot = snap,
                )
            }
        }
        return list
    }

    override fun getRevision(cardId: String, revisionId: String): CardRevision? {
        readableDatabase.rawQuery(
            "SELECT revision_id, card_id, created_at, reason, snapshot_json FROM card_revisions WHERE card_id = ? AND revision_id = ? LIMIT 1",
            arrayOf(cardId, revisionId),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val snap = runCatching { json.decodeFromString<NfcCard>(cursor.getString(4)) }.getOrNull() ?: return null
            return CardRevision(
                revisionId = cursor.getString(0),
                cardId = cursor.getString(1),
                createdAtEpochMs = cursor.getLong(2),
                reason = cursor.getString(3),
                snapshot = snap,
            )
        }
    }

    override fun observeCollections(): Flow<List<CardCollection>> =
        changeTick.map { listCollections() }

    override fun listCollections(): List<CardCollection> {
        val db = readableDatabase
        val cols = mutableListOf<CardCollection>()
        db.rawQuery(
            "SELECT id, name, description, color_hex, icon_key, created_at, updated_at FROM collections ORDER BY LOWER(name) ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val cardIds = getCollectionCardIdsList(db, id)
                cols += CardCollection(
                    id = id,
                    name = cursor.getString(1),
                    description = cursor.getString(2),
                    colorHex = cursor.getString(3),
                    iconKey = cursor.getString(4),
                    cardIds = cardIds,
                    createdAtEpochMs = cursor.getLong(5),
                    updatedAtEpochMs = cursor.getLong(6),
                )
            }
        }
        return cols
    }

    override fun getCollection(collectionId: String): CardCollection? {
        val db = readableDatabase
        db.rawQuery(
            "SELECT id, name, description, color_hex, icon_key, created_at, updated_at FROM collections WHERE id = ? LIMIT 1",
            arrayOf(collectionId),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return CardCollection(
                id = cursor.getString(0),
                name = cursor.getString(1),
                description = cursor.getString(2),
                colorHex = cursor.getString(3),
                iconKey = cursor.getString(4),
                cardIds = getCollectionCardIdsList(db, collectionId),
                createdAtEpochMs = cursor.getLong(5),
                updatedAtEpochMs = cursor.getLong(6),
            )
        }
    }

    override fun upsertCollection(collection: CardCollection): CardCollection {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("id", collection.id)
            put("name", collection.name)
            put("description", collection.description)
            put("color_hex", collection.colorHex)
            put("icon_key", collection.iconKey)
            put("created_at", collection.createdAtEpochMs)
            put("updated_at", collection.updatedAtEpochMs)
        }
        val updatedRows = db.update("collections", cv, "id = ?", arrayOf(collection.id))
        if (updatedRows == 0) {
            db.insert("collections", null, cv)
        }
        notifyChanged()
        return getCollection(collection.id) ?: collection
    }

    override fun deleteCollection(collectionId: String): Boolean {
        val count = writableDatabase.delete("collections", "id = ?", arrayOf(collectionId))
        if (count > 0) notifyChanged()
        return count > 0
    }

    override fun addCardToCollection(collectionId: String, cardId: String): CardCollection? {
        val db = writableDatabase
        if (getCollection(collectionId) == null || getCard(cardId) == null) return null
        val cv = ContentValues().apply {
            put("collection_id", collectionId)
            put("card_id", cardId)
            put("sort_order", System.currentTimeMillis().toInt())
        }
        db.insertWithOnConflict("collection_cards", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        notifyChanged()
        return getCollection(collectionId)
    }

    override fun removeCardFromCollection(collectionId: String, cardId: String): CardCollection? {
        val db = writableDatabase
        if (getCollection(collectionId) == null) return null
        db.delete("collection_cards", "collection_id = ? AND card_id = ?", arrayOf(collectionId, cardId))
        notifyChanged()
        return getCollection(collectionId)
    }

    private fun getCollectionCardIds(db: SQLiteDatabase, collectionId: String): Set<String> =
        getCollectionCardIdsList(db, collectionId).toSet()

    private fun getCollectionCardIdsList(db: SQLiteDatabase, collectionId: String): List<String> {
        val ids = mutableListOf<String>()
        db.rawQuery(
            "SELECT card_id FROM collection_cards WHERE collection_id = ? ORDER BY sort_order ASC",
            arrayOf(collectionId),
        ).use { cursor ->
            while (cursor.moveToNext()) ids += cursor.getString(0)
        }
        return ids
    }

    override fun observeSlots(): Flow<List<EmulationSlot>> =
        changeTick.map { listSlots() }

    override fun listSlots(): List<EmulationSlot> {
        val map = mutableMapOf<Int, EmulationSlot>()
        readableDatabase.rawQuery(
            "SELECT slot_index, card_id, label, updated_at FROM emulation_slots",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val idx = cursor.getInt(0)
                map[idx] = EmulationSlot(
                    slotIndex = idx,
                    cardId = cursor.getString(1),
                    label = cursor.getString(2),
                    updatedAtEpochMs = cursor.getLong(3),
                )
            }
        }
        return (0..9).map { idx -> map[idx] ?: EmulationSlot(slotIndex = idx, cardId = null) }
    }

    override fun assignSlot(
        slotIndex: Int,
        cardId: String?,
        label: String?,
        updatedAtEpochMs: Long,
    ): EmulationSlot {
        val cv = ContentValues().apply {
            put("slot_index", slotIndex)
            if (cardId != null) put("card_id", cardId) else putNull("card_id")
            put("label", label ?: "")
            put("updated_at", updatedAtEpochMs)
        }
        writableDatabase.insertWithOnConflict("emulation_slots", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        notifyChanged()
        return EmulationSlot(slotIndex, cardId, label ?: "", updatedAtEpochMs)
    }

    override fun getActiveEmulationCardId(): String? {
        readableDatabase.rawQuery(
            "SELECT value FROM kv_state WHERE key = ? LIMIT 1",
            arrayOf(KEY_ACTIVE_EMULATION_CARD),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    override fun setActiveEmulationCardId(cardId: String?) {
        val db = writableDatabase
        if (cardId == null) {
            db.delete("kv_state", "key = ?", arrayOf(KEY_ACTIVE_EMULATION_CARD))
        } else {
            val cv = ContentValues().apply {
                put("key", KEY_ACTIVE_EMULATION_CARD)
                put("value", cardId)
            }
            db.insertWithOnConflict("kv_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        notifyChanged()
    }

    override fun listMifareKeys(): List<MifareKeyEntry> {
        val list = mutableListOf<MifareKeyEntry>()
        readableDatabase.rawQuery(
            "SELECT key_hex, label, is_built_in, added_at FROM mifare_keys ORDER BY is_built_in DESC, added_at ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list += MifareKeyEntry(
                    keyHex = cursor.getString(0),
                    label = cursor.getString(1),
                    isBuiltIn = cursor.getInt(2) != 0,
                    addedAtEpochMs = cursor.getLong(3),
                )
            }
        }
        return list
    }

    override fun addMifareKey(entry: MifareKeyEntry): MifareKeyEntry {
        val normalized = entry.copy(keyHex = HexCodec.normalize(entry.keyHex))
        val cv = ContentValues().apply {
            put("key_hex", normalized.keyHex)
            put("label", normalized.label)
            put("is_built_in", if (normalized.isBuiltIn) 1 else 0)
            put("added_at", normalized.addedAtEpochMs)
        }
        writableDatabase.insertWithOnConflict("mifare_keys", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        notifyChanged()
        return normalized
    }

    override fun removeMifareKey(keyHex: String): Boolean {
        val norm = HexCodec.normalize(keyHex)
        val count = writableDatabase.delete("mifare_keys", "key_hex = ? AND is_built_in = 0", arrayOf(norm))
        if (count > 0) notifyChanged()
        return count > 0
    }

    override fun observeApduLogs(limit: Int): Flow<List<ApduLogEntry>> =
        changeTick.map { readApduLogs(limit) }

    private fun readApduLogs(limit: Int): List<ApduLogEntry> {
        val list = mutableListOf<ApduLogEntry>()
        readableDatabase.rawQuery(
            "SELECT id, timestamp, card_id, card_name, command_hex, response_hex, status_word, matched_rule, duration_micros FROM apdu_logs ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list += ApduLogEntry(
                    id = cursor.getLong(0),
                    timestampEpochMs = cursor.getLong(1),
                    cardId = cursor.getString(2),
                    cardName = cursor.getString(3),
                    commandHex = cursor.getString(4),
                    responseHex = cursor.getString(5),
                    statusWord = cursor.getString(6),
                    matchedRuleName = cursor.getString(7),
                    processingTimeMicros = cursor.getLong(8),
                )
            }
        }
        return list
    }

    override fun appendApduLog(entry: ApduLogEntry): ApduLogEntry {
        val cv = ContentValues().apply {
            put("timestamp", entry.timestampEpochMs)
            put("card_id", entry.cardId)
            put("card_name", entry.cardName)
            put("command_hex", entry.commandHex)
            put("response_hex", entry.responseHex)
            put("status_word", entry.statusWord)
            put("matched_rule", entry.matchedRuleName)
            put("duration_micros", entry.processingTimeMicros)
        }
        val id = writableDatabase.insert("apdu_logs", null, cv)
        notifyChanged()
        return entry.copy(id = id)
    }

    override fun clearApduLogs(cardId: String?) {
        val db = writableDatabase
        if (cardId == null) {
            db.delete("apdu_logs", null, null)
        } else {
            db.delete("apdu_logs", "card_id = ?", arrayOf(cardId))
        }
        notifyChanged()
    }

    override fun observeScanHistory(limit: Int): Flow<List<ScanHistoryEntry>> =
        changeTick.map { readScanHistory(limit) }

    private fun readScanHistory(limit: Int): List<ScanHistoryEntry> {
        val list = mutableListOf<ScanHistoryEntry>()
        readableDatabase.rawQuery(
            "SELECT id, timestamp, uid_hex, chip_name, technologies_json, saved_card_id, summary FROM scan_history ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val techs = runCatching {
                    json.decodeFromString<List<NfcTechnology>>(cursor.getString(4))
                }.getOrDefault(emptyList())
                list += ScanHistoryEntry(
                    id = cursor.getLong(0),
                    timestampEpochMs = cursor.getLong(1),
                    uidHex = cursor.getString(2),
                    chipName = cursor.getString(3),
                    technologies = techs,
                    savedCardId = cursor.getString(5),
                    summary = cursor.getString(6),
                )
            }
        }
        return list
    }

    override fun appendScanHistory(entry: ScanHistoryEntry): ScanHistoryEntry {
        val cv = ContentValues().apply {
            put("timestamp", entry.timestampEpochMs)
            put("uid_hex", entry.uidHex)
            put("chip_name", entry.chipName)
            put("technologies_json", json.encodeToString(entry.technologies))
            put("saved_card_id", entry.savedCardId)
            put("summary", entry.summary)
        }
        val id = writableDatabase.insert("scan_history", null, cv)
        notifyChanged()
        return entry.copy(id = id)
    }

    override fun clearScanHistory() {
        writableDatabase.delete("scan_history", null, null)
        notifyChanged()
    }

    override fun observeDiagnosticEvents(limit: Int): Flow<List<DiagnosticEvent>> =
        changeTick.map { readDiagnosticEvents(limit) }

    private fun readDiagnosticEvents(limit: Int): List<DiagnosticEvent> {
        val list = mutableListOf<DiagnosticEvent>()
        readableDatabase.rawQuery(
            "SELECT id, timestamp, severity, component, message, details_json FROM diagnostic_events ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sev = runCatching { DiagnosticSeverity.valueOf(cursor.getString(2)) }
                    .getOrDefault(DiagnosticSeverity.INFO)
                val details = runCatching {
                    json.decodeFromString<Map<String, String>>(cursor.getString(5))
                }.getOrDefault(emptyMap())
                list += DiagnosticEvent(
                    id = cursor.getLong(0),
                    timestampEpochMs = cursor.getLong(1),
                    severity = sev,
                    component = cursor.getString(3),
                    message = cursor.getString(4),
                    details = details,
                )
            }
        }
        return list
    }

    override fun appendDiagnosticEvent(event: DiagnosticEvent): DiagnosticEvent {
        val cv = ContentValues().apply {
            put("timestamp", event.timestampEpochMs)
            put("severity", event.severity.name)
            put("component", event.component)
            put("message", event.message)
            put("details_json", json.encodeToString(event.details))
        }
        val id = writableDatabase.insert("diagnostic_events", null, cv)
        notifyChanged()
        return event.copy(id = id)
    }

    override fun clearDiagnosticEvents() {
        writableDatabase.delete("diagnostic_events", null, null)
        notifyChanged()
    }

    override fun appendEMoneySnapshot(snapshot: EMoneySnapshot): EMoneySnapshot {
        val cv = ContentValues().apply {
            put("card_id", snapshot.cardId)
            put("signature_key", snapshot.signatureKey)
            put("issuer", snapshot.issuer.name)
            put("card_number", snapshot.cardNumber)
            put("balance_minor_units", snapshot.balanceMinorUnits)
            if (snapshot.deltaMinorUnits != null) {
                put("delta_minor_units", snapshot.deltaMinorUnits)
            } else {
                putNull("delta_minor_units")
            }
            put("currency_code", snapshot.currencyCode)
            put("timestamp", snapshot.timestampEpochMs)
            put("note", snapshot.note)
            put("category", snapshot.category)
        }
        val id = writableDatabase.insert("emoney_snapshots", null, cv)
        notifyChanged()
        return snapshot.copy(id = id)
    }

    override fun observeEMoneySnapshots(signatureKey: String?, limit: Int): Flow<List<EMoneySnapshot>> =
        changeTick.map { readEMoneySnapshots(signatureKey, limit) }

    override fun getLatestEMoneySnapshot(signatureKey: String): EMoneySnapshot? =
        readEMoneySnapshots(signatureKey, 1).firstOrNull()

    private fun readEMoneySnapshots(signatureKey: String?, limit: Int): List<EMoneySnapshot> {
        val list = mutableListOf<EMoneySnapshot>()
        val sql = if (signatureKey != null) {
            "SELECT id, card_id, signature_key, issuer, card_number, balance_minor_units, delta_minor_units, currency_code, timestamp, note, category FROM emoney_snapshots WHERE signature_key = ? ORDER BY timestamp DESC, id DESC LIMIT ?"
        } else {
            "SELECT id, card_id, signature_key, issuer, card_number, balance_minor_units, delta_minor_units, currency_code, timestamp, note, category FROM emoney_snapshots ORDER BY timestamp DESC, id DESC LIMIT ?"
        }
        val args = if (signatureKey != null) {
            arrayOf(signatureKey, limit.toString())
        } else {
            arrayOf(limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                val issuer = runCatching { EMoneyIssuer.valueOf(cursor.getString(3)) }
                    .getOrDefault(EMoneyIssuer.UNKNOWN_EMONEY)
                list += EMoneySnapshot(
                    id = cursor.getLong(0),
                    cardId = if (cursor.isNull(1)) null else cursor.getString(1),
                    signatureKey = cursor.getString(2),
                    issuer = issuer,
                    cardNumber = if (cursor.isNull(4)) null else cursor.getString(4),
                    balanceMinorUnits = cursor.getLong(5),
                    deltaMinorUnits = if (cursor.isNull(6)) null else cursor.getLong(6),
                    currencyCode = cursor.getString(7),
                    timestampEpochMs = cursor.getLong(8),
                    note = if (cursor.isNull(9)) null else cursor.getString(9),
                    category = if (cursor.isNull(10)) null else cursor.getString(10),
                )
            }
        }
        return list
    }

    override fun updateEMoneySnapshotMeta(snapshotId: Long, note: String?, category: String?): Boolean {
        val cv = ContentValues().apply {
            put("note", note?.trim()?.takeIf { it.isNotEmpty() })
            put("category", category?.trim()?.takeIf { it.isNotEmpty() })
        }
        val rows = writableDatabase.update("emoney_snapshots", cv, "id = ?", arrayOf(snapshotId.toString()))
        if (rows > 0) notifyChanged()
        return rows > 0
    }

    override fun clearEMoneySnapshots(signatureKey: String?) {
        if (signatureKey == null) {
            writableDatabase.delete("emoney_snapshots", null, null)
        } else {
            writableDatabase.delete("emoney_snapshots", "signature_key = ?", arrayOf(signatureKey))
        }
        notifyChanged()
    }

    override fun getLastExportEpochMs(): Long? {
        readableDatabase.rawQuery(
            "SELECT value FROM kv_state WHERE key = ? LIMIT 1",
            arrayOf(KEY_LAST_EXPORT_EPOCH),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0)?.toLongOrNull() else null
        }
    }

    override fun setLastExportEpochMs(epochMs: Long) {
        val cv = ContentValues().apply {
            put("key", KEY_LAST_EXPORT_EPOCH)
            put("value", epochMs.toString())
        }
        writableDatabase.insertWithOnConflict("kv_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        notifyChanged()
    }

    override fun getVaultStats(): VaultStats {
        val all = listCards(CardFilter(includeArchived = true))
        val colCount = readableDatabase.rawQuery("SELECT COUNT(*) FROM collections", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        val revCount = readableDatabase.rawQuery("SELECT COUNT(*) FROM card_revisions", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        val slotsAssigned = listSlots().count { it.cardId != null }
        return VaultStats(
            totalCards = all.size,
            activeCards = all.count { !it.archived },
            archivedCards = all.count { it.archived },
            favoriteCards = all.count { it.favorite },
            hceEmulatableCards = all.count { EmulationAssessor.assess(it).canActivateHce },
            collectionsCount = colCount,
            quickSlotsAssigned = slotsAssigned,
            totalRevisions = revCount,
            countsByOrigin = all.groupingBy { it.origin }.eachCount(),
            countsByCategory = all.groupingBy { it.category }.eachCount(),
        )
    }

    companion object {
        const val DEFAULT_DB_NAME = "card_scanner.db"
        const val DB_VERSION = 3
        private const val KEY_ACTIVE_EMULATION_CARD = "active_emulation_card_id"
        private const val KEY_LAST_EXPORT_EPOCH = "last_export_epoch_ms"
    }
}
