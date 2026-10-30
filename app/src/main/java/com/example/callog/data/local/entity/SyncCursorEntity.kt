package com.example.callog.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persists high-water mark synchronization cursors for offline-first delta synchronization.
 *
 * @property entityType Unique identifier for the sync domain (e.g. "GLOBAL_CONTACTS").
 * @property lastUpdatedAt Compound cursor timestamp component (milliseconds epoch from server TIMESTAMPTZ).
 * @property lastId Compound cursor tie-breaker ID component.
 * @property serverTimestamp Server-issued authoritative timestamp at completion of sync batch.
 * @property lastSyncCompletedAt Local client clock timestamp when sync transaction committed.
 * @property requiresFullSync Flag indicating whether server tombstone retention was exceeded, requiring full cache rebuild.
 */
@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey val entityType: String,
    val lastUpdatedAt: Long,
    val lastId: String,
    val serverTimestamp: Long,
    val lastSyncCompletedAt: Long,
    val requiresFullSync: Boolean = false
)
