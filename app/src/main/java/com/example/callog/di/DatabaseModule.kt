package com.example.callog.di

import android.content.Context
import androidx.room.Room
import com.example.callog.core.constants.Constants
import com.example.callog.data.local.dao.CallDao
import com.example.callog.data.local.dao.ReminderDao
import com.example.callog.data.local.dao.SalesCallDao
import com.example.callog.data.local.dao.TracebackDao
import com.example.callog.data.local.dao.SyncLogDao
import com.example.callog.data.local.database.CallVaultDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE calls ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE calls ADD COLUMN uploadedAt INTEGER")
            db.execSQL("ALTER TABLE calls ADD COLUMN syncError TEXT")
            db.execSQL("ALTER TABLE calls ADD COLUMN lastAttempt INTEGER")
        }
    }

    private val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `recordings` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                    `filePath` TEXT NOT NULL, 
                    `fileName` TEXT NOT NULL, 
                    `fileSize` INTEGER NOT NULL, 
                    `duration` INTEGER NOT NULL, 
                    `lastModified` INTEGER NOT NULL, 
                    `phoneExtracted` TEXT, 
                    `timestampExtracted` INTEGER, 
                    `matchedCallId` INTEGER, 
                    `matchStatus` TEXT NOT NULL, 
                    `uploadStatus` TEXT NOT NULL, 
                    `cloudUrl` TEXT, 
                    `parser` TEXT, 
                    `reason` TEXT
                )
            """.trimIndent())
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_filePath` ON `recordings` (`filePath`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_matchedCallId` ON `recordings` (`matchedCallId`)")
            
            db.execSQL("""
                INSERT OR IGNORE INTO recordings (filePath, fileName, fileSize, duration, lastModified, phoneExtracted, timestampExtracted, matchedCallId, matchStatus, uploadStatus, cloudUrl, parser, reason)
                SELECT 
                    recordingPath AS filePath,
                    recordingPath AS fileName, 
                    0 AS fileSize,
                    duration AS duration,
                    timestamp AS lastModified,
                    number AS phoneExtracted,
                    timestamp AS timestampExtracted,
                    id AS matchedCallId,
                    'MATCHED' AS matchStatus,
                    COALESCE(recordingUploadStatus, 'PENDING') AS uploadStatus,
                    recordingPath AS cloudUrl,
                    'Legacy' AS parser,
                    'Imported from call logs' AS reason
                FROM calls 
                WHERE recordingPath IS NOT NULL AND recordingPath != ''
            """.trimIndent())
        }
    }

    private val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Create calls_research table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `calls_research` (
                    `id` INTEGER PRIMARY KEY NOT NULL, 
                    `name` TEXT, 
                    `number` TEXT NOT NULL, 
                    `duration` INTEGER NOT NULL, 
                    `timestamp` INTEGER NOT NULL, 
                    `callType` TEXT NOT NULL, 
                    `recordingPath` TEXT, 
                    `phoneAccountId` TEXT, 
                    `phoneAccountComponentName` TEXT, 
                    `isFavorite` INTEGER NOT NULL, 
                    `notes` TEXT, 
                    `tags` TEXT, 
                    `syncStatus` TEXT NOT NULL, 
                    `recordingLocalPath` TEXT, 
                    `recordingCloudPath` TEXT, 
                    `recordingUploadStatus` TEXT NOT NULL, 
                    `recordingUploadedAt` INTEGER, 
                    `recordingUrl` TEXT, 
                    `retryCount` INTEGER NOT NULL, 
                    `uploadedAt` INTEGER, 
                    `syncError` TEXT, 
                    `lastAttempt` INTEGER
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_calls_research_number` ON `calls_research` (`number`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_calls_research_timestamp` ON `calls_research` (`timestamp`)")

            // Copy data from calls to calls_research
            try {
                db.execSQL("""
                    INSERT OR IGNORE INTO calls_research (
                        id, name, number, duration, timestamp, callType, recordingPath, 
                        phoneAccountId, phoneAccountComponentName, isFavorite, notes, tags, 
                        syncStatus, recordingLocalPath, recordingCloudPath, recordingUploadStatus, 
                        recordingUploadedAt, recordingUrl, retryCount, uploadedAt, syncError, lastAttempt
                    ) SELECT 
                        id, name, number, duration, timestamp, callType, recordingPath, 
                        phoneAccountId, phoneAccountComponentName, isFavorite, notes, tags, 
                        syncStatus, recordingLocalPath, recordingCloudPath, recordingUploadStatus, 
                        recordingUploadedAt, recordingUrl, retryCount, uploadedAt, syncError, lastAttempt
                    FROM calls
                """.trimIndent())
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate calls to calls_research", e)
            }

             // 2. Create recordings_research table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `recordings_research` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                    `filePath` TEXT NOT NULL, 
                    `fileName` TEXT NOT NULL, 
                    `fileSize` INTEGER NOT NULL, 
                    `duration` INTEGER NOT NULL, 
                    `lastModified` INTEGER NOT NULL, 
                    `phoneExtracted` TEXT, 
                    `contactExtracted` TEXT, 
                    `timestampExtracted` INTEGER, 
                    `matchedCallId` INTEGER, 
                    `matchStatus` TEXT NOT NULL, 
                    `uploadStatus` TEXT NOT NULL, 
                    `cloudUrl` TEXT, 
                    `parser` TEXT, 
                    `reason` TEXT
                )
            """.trimIndent())
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_research_filePath` ON `recordings_research` (`filePath`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_research_matchedCallId` ON `recordings_research` (`matchedCallId`)")

            // Copy data from recordings to recordings_research
            try {
                db.execSQL("""
                    INSERT OR IGNORE INTO recordings_research (
                        id, filePath, fileName, fileSize, duration, lastModified, 
                        phoneExtracted, contactExtracted, timestampExtracted, matchedCallId, matchStatus, 
                        uploadStatus, cloudUrl, parser, reason
                    ) SELECT 
                        id, filePath, fileName, fileSize, duration, lastModified, 
                        phoneExtracted, NULL AS contactExtracted, timestampExtracted, matchedCallId, matchStatus, 
                        uploadStatus, cloudUrl, parser, reason
                    FROM recordings
                """.trimIndent())
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate recordings to recordings_research", e)
            }

            // 3. Re-create reminders table to point foreign key to calls_research
            db.execSQL("DROP INDEX IF EXISTS `index_reminders_callId`")
            db.execSQL("DROP TABLE IF EXISTS `reminders_old`")
            db.execSQL("ALTER TABLE `reminders` RENAME TO `reminders_old`")
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `reminders` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 
                    `callId` INTEGER NOT NULL, 
                    `reminderTime` INTEGER NOT NULL, 
                    `isCompleted` INTEGER NOT NULL, 
                    `notes` TEXT, 
                    FOREIGN KEY(`callId`) REFERENCES `calls_research`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_callId` ON `reminders` (`callId`)")

            // Copy data from reminders_old to reminders
            try {
                db.execSQL("""
                    INSERT OR IGNORE INTO `reminders` (id, callId, reminderTime, isCompleted, notes)
                    SELECT id, callId, reminderTime, isCompleted, notes FROM `reminders_old`
                """.trimIndent())
                db.execSQL("DROP TABLE IF EXISTS `reminders_old`")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate reminders table", e)
            }
        }
    }

    private val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Devices Table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `devices` (
                    `id` TEXT NOT NULL,
                    `deviceName` TEXT NOT NULL,
                    `devicePhone` TEXT NOT NULL,
                    `deviceIdentifier` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `lastSyncAt` INTEGER,
                    PRIMARY KEY(`id`)
                )
            """.trimIndent())
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_devices_deviceIdentifier` ON `devices` (`deviceIdentifier`)")

            // 2. People Table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `people` (
                    `id` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `companyName` TEXT,
                    `notes` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `syncStatus` TEXT NOT NULL,
                    PRIMARY KEY(`id`)
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_displayName` ON `people` (`displayName`)")

            // 3. Phone Numbers Table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `phone_numbers` (
                    `id` TEXT NOT NULL,
                    `personId` TEXT NOT NULL,
                    `phoneNumber` TEXT NOT NULL,
                    `normalizedNumber` TEXT NOT NULL,
                    `phoneType` TEXT NOT NULL,
                    `isPrimary` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `syncStatus` TEXT NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_phone_numbers_personId` ON `phone_numbers` (`personId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_phone_numbers_normalizedNumber` ON `phone_numbers` (`normalizedNumber`)")

            // 4. Contact Aliases Table
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS `contact_aliases` (
                    `id` TEXT NOT NULL,
                    `personId` TEXT NOT NULL,
                    `deviceId` TEXT NOT NULL,
                    `androidContactId` TEXT NOT NULL,
                    `aliasName` TEXT NOT NULL,
                    `phoneNumber` TEXT NOT NULL,
                    `normalizedNumber` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `syncStatus` TEXT NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`deviceId`) REFERENCES `devices`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contact_aliases_personId` ON `contact_aliases` (`personId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contact_aliases_deviceId` ON `contact_aliases` (`deviceId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contact_aliases_aliasName` ON `contact_aliases` (`aliasName`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contact_aliases_normalizedNumber` ON `contact_aliases` (`normalizedNumber`)")
        }
    }

    private val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("ALTER TABLE `calls_research` ADD COLUMN `personId` TEXT DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_calls_research_personId` ON `calls_research` (`personId`)")
                db.execSQL("ALTER TABLE `sales_calls` ADD COLUMN `personId` TEXT DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_personId` ON `sales_calls` (`personId`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v17", e)
            }
        }
    }

    private val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `leads` (
                        `id` TEXT NOT NULL,
                        `personId` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `feedback` TEXT,
                        `feedbackRating` INTEGER,
                        `notes` TEXT,
                        `ownerId` TEXT,
                        `source` TEXT NOT NULL,
                        `nextFollowUpAt` INTEGER,
                        `isArchived` INTEGER NOT NULL,
                        `archivedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_leads_personId` ON `leads` (`personId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_status` ON `leads` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_priority` ON `leads` (`priority`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_nextFollowUpAt` ON `leads` (`nextFollowUpAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_updatedAt` ON `leads` (`updatedAt`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v18", e)
            }
        }
    }

    private val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                // 1. Create conversations table
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `conversations` (
                        `id` TEXT NOT NULL,
                        `personId` TEXT NOT NULL,
                        `whatsappNumber` TEXT NOT NULL,
                        `status` TEXT NOT NULL DEFAULT 'AI_HANDLING',
                        `assignedUserId` TEXT,
                        `assignedUserName` TEXT,
                        `lastMessage` TEXT,
                        `lastMessageAt` INTEGER NOT NULL,
                        `handoverReason` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`personId`) REFERENCES `people`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_conversations_personId` ON `conversations` (`personId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_whatsappNumber` ON `conversations` (`whatsappNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_status` ON `conversations` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_assignedUserId` ON `conversations` (`assignedUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_updatedAt` ON `conversations` (`updatedAt`)")

                // 2. Create conversation_messages table
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `conversation_messages` (
                        `id` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `senderType` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `messageText` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `deliveryStatus` TEXT NOT NULL DEFAULT 'SENT',
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`conversationId`) REFERENCES `conversations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_messages_conversationId` ON `conversation_messages` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_messages_timestamp` ON `conversation_messages` (`timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_messages_senderType` ON `conversation_messages` (`senderType`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v19", e)
            }
        }
    }

    private val MIGRATION_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `app_presets` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `environment` TEXT NOT NULL,
                        `description` TEXT,
                        `supabaseUrl` TEXT,
                        `firebaseProjectId` TEXT,
                        `storageBucket` TEXT,
                        `apiBaseUrl` TEXT,
                        `featuresJson` TEXT NOT NULL DEFAULT '{}',
                        `isActive` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v20", e)
            }
        }
    }

    private val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("ALTER TABLE `app_presets` ADD COLUMN `firebaseAppId` TEXT")
                db.execSQL("ALTER TABLE `app_presets` ADD COLUMN `gcmSenderId` TEXT")
                db.execSQL("ALTER TABLE `app_presets` ADD COLUMN `databaseUrl` TEXT")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v21", e)
            }
        }
    }

    private val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                // Deduplicate any existing duplicate aliases before creating the unique index
                db.execSQL("""
                    DELETE FROM contact_aliases 
                    WHERE id NOT IN (
                        SELECT MIN(id) 
                        FROM contact_aliases 
                        GROUP BY deviceId, androidContactId, normalizedNumber
                    )
                """.trimIndent())
                
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contact_aliases_deviceId_androidContactId_normalizedNumber` ON `contact_aliases` (`deviceId`, `androidContactId`, `normalizedNumber`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v22", e)
            }
        }
    }

    private val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("ALTER TABLE `recordings_research` ADD COLUMN `checksum` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `recordings_research` ADD COLUMN `mimeType` TEXT DEFAULT 'audio/mp4'")
                db.execSQL("ALTER TABLE `recordings_research` ADD COLUMN `leadId` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `recordings_research` ADD COLUMN `confidence` REAL DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_research_checksum` ON `recordings_research` (`checksum`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v23", e)
            }
        }
    }

    private val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("DROP TABLE IF EXISTS `app_presets`")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `leads_master` (
                        `id` INTEGER NOT NULL,
                        `fkHashKey` TEXT,
                        `leadName` TEXT,
                        `leadMobile` REAL,
                        `fkLeadStatus` INTEGER,
                        `fkLeadStage` INTEGER,
                        `fkPresalesOwner` INTEGER,
                        `fkSalesOwner` INTEGER,
                        `fkNextAction` INTEGER,
                        `nextActionAt` TEXT,
                        `lastWaContactedAt` TEXT,
                        `lastCallContactedAt` TEXT,
                        `requirementCaptured` INTEGER,
                        `requirementCapturedAt` TEXT,
                        `optionsShared` INTEGER,
                        `optionsSharedAt` TEXT,
                        `visitScheduledAt` TEXT,
                        `visitStatus` INTEGER,
                        `leadSource` TEXT,
                        `fkLeadSource` INTEGER,
                        `fkLeadCommunicationId` INTEGER,
                        `adId` TEXT,
                        `createdAt` TEXT,
                        `updatedAt` TEXT,
                        `syncStatus` TEXT NOT NULL DEFAULT 'SYNCED',
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_fkLeadStage` ON `leads_master` (`fkLeadStage`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_fkLeadStatus` ON `leads_master` (`fkLeadStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_leadMobile` ON `leads_master` (`leadMobile`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_updatedAt` ON `leads_master` (`updatedAt`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lead_stages` (
                        `id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        `kind` TEXT NOT NULL DEFAULT 'pipeline',
                        `createdAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_stages_sortOrder` ON `lead_stages` (`sortOrder`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lead_statuses` (
                        `id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        `countsAsActive` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_statuses_sortOrder` ON `lead_statuses` (`sortOrder`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lead_tasks` (
                        `id` INTEGER NOT NULL,
                        `leadId` INTEGER NOT NULL,
                        `taskType` TEXT NOT NULL DEFAULT 'call',
                        `title` TEXT NOT NULL DEFAULT '',
                        `fkAssignee` INTEGER,
                        `dueAt` TEXT NOT NULL,
                        `status` TEXT NOT NULL DEFAULT 'pending',
                        `outcome` TEXT NOT NULL DEFAULT '',
                        `source` TEXT NOT NULL DEFAULT 'auto',
                        `completedAt` TEXT,
                        `completedByName` TEXT NOT NULL DEFAULT '',
                        `completedByRole` TEXT NOT NULL DEFAULT '',
                        `createdAt` TEXT,
                        `updatedAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_leadId` ON `lead_tasks` (`leadId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_status` ON `lead_tasks` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_dueAt` ON `lead_tasks` (`dueAt`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `lead_notes` (
                        `id` INTEGER NOT NULL,
                        `leadId` INTEGER NOT NULL,
                        `noteText` TEXT NOT NULL,
                        `authorName` TEXT NOT NULL,
                        `authorRole` TEXT NOT NULL DEFAULT 'rep',
                        `createdAt` TEXT,
                        `updatedAt` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_notes_leadId` ON `lead_notes` (`leadId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_notes_createdAt` ON `lead_notes` (`createdAt`)")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v24", e)
            }
        }
    }

    private val MIGRATION_24_25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                db.execSQL("DROP TABLE IF EXISTS `calls_log`")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v25", e)
            }
        }
    }

    private val MIGRATION_25_26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                // 1. Map duplicate personIds to canonical winner personId (the lowest/oldest personId per normalizedNumber)
                db.execSQL("""
                    CREATE TEMP TABLE IF NOT EXISTS _person_merge_map AS
                    SELECT 
                        pn.personId AS old_person_id,
                        canonical.winner_person_id
                    FROM phone_numbers pn
                    JOIN (
                        SELECT normalizedNumber, MIN(personId) AS winner_person_id
                        FROM phone_numbers
                        WHERE normalizedNumber IS NOT NULL AND normalizedNumber != ''
                        GROUP BY normalizedNumber
                    ) canonical ON pn.normalizedNumber = canonical.normalizedNumber
                    WHERE pn.personId != canonical.winner_person_id
                """.trimIndent())

                // 2. Safe handle unique-constrained tables (leads, conversations) before updating
                db.execSQL("""
                    DELETE FROM leads
                    WHERE personId IN (
                        SELECT m.old_person_id 
                        FROM _person_merge_map m
                        JOIN leads l_winner ON l_winner.personId = m.winner_person_id
                    )
                """.trimIndent())

                db.execSQL("""
                    DELETE FROM conversations
                    WHERE personId IN (
                        SELECT m.old_person_id 
                        FROM _person_merge_map m
                        JOIN conversations c_winner ON c_winner.personId = m.winner_person_id
                    )
                """.trimIndent())

                // 3. Reassign foreign keys to the winner personId
                db.execSQL("""
                    UPDATE contact_aliases
                    SET personId = (
                        SELECT m.winner_person_id 
                        FROM _person_merge_map m 
                        WHERE m.old_person_id = contact_aliases.personId
                    )
                    WHERE personId IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                db.execSQL("""
                    UPDATE sales_calls
                    SET personId = (
                        SELECT m.winner_person_id 
                        FROM _person_merge_map m 
                        WHERE m.old_person_id = sales_calls.personId
                    )
                    WHERE personId IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                db.execSQL("""
                    UPDATE calls_research
                    SET personId = (
                        SELECT m.winner_person_id 
                        FROM _person_merge_map m 
                        WHERE m.old_person_id = calls_research.personId
                    )
                    WHERE personId IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                db.execSQL("""
                    UPDATE leads
                    SET personId = (
                        SELECT m.winner_person_id 
                        FROM _person_merge_map m 
                        WHERE m.old_person_id = leads.personId
                    )
                    WHERE personId IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                db.execSQL("""
                    UPDATE conversations
                    SET personId = (
                        SELECT m.winner_person_id 
                        FROM _person_merge_map m 
                        WHERE m.old_person_id = conversations.personId
                    )
                    WHERE personId IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                // 4. Delete duplicate phone numbers, keeping only the primary/first record per normalizedNumber
                db.execSQL("""
                    DELETE FROM phone_numbers
                    WHERE id NOT IN (
                        SELECT MIN(id)
                        FROM phone_numbers
                        GROUP BY normalizedNumber
                    )
                """.trimIndent())

                // 5. Delete orphaned duplicate people who were merged away
                db.execSQL("""
                    DELETE FROM people
                    WHERE id IN (SELECT old_person_id FROM _person_merge_map)
                """.trimIndent())

                db.execSQL("DROP TABLE IF EXISTS _person_merge_map")

                // 6. Drop old index and recreate as UNIQUE
                db.execSQL("DROP INDEX IF EXISTS `index_phone_numbers_normalizedNumber`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_phone_numbers_normalizedNumber` ON `phone_numbers` (`normalizedNumber`)")
                android.util.Log.i("DatabaseModule", "Successfully applied MIGRATION_25_26: Phone numbers deduplicated and unique index created.")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v26", e)
            }
        }
    }

    private val MIGRATION_26_27 = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            try {
                // 1. Create sync_cursors table for delta sync checkpoints
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `sync_cursors` (
                        `entityType` TEXT NOT NULL,
                        `lastUpdatedAt` INTEGER NOT NULL,
                        `lastId` TEXT NOT NULL,
                        `serverTimestamp` INTEGER NOT NULL,
                        `lastSyncCompletedAt` INTEGER NOT NULL,
                        `requiresFullSync` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`entityType`)
                    )
                """.trimIndent())

                // 2. Add deletedAt and indexes to people
                db.execSQL("ALTER TABLE `people` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_updatedAt` ON `people` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_deletedAt` ON `people` (`deletedAt`)")

                // 3. Add updatedAt and deletedAt to phone_numbers
                db.execSQL("ALTER TABLE `phone_numbers` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `phone_numbers` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")

                // 4. Add updatedAt and deletedAt to contact_aliases
                db.execSQL("ALTER TABLE `contact_aliases` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `contact_aliases` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")
                android.util.Log.i("DatabaseModule", "Successfully applied MIGRATION_26_27: sync_cursors created and tombstone metadata added.")
            } catch (e: Exception) {
                android.util.Log.e("DatabaseModule", "Failed to migrate database to v27", e)
            }
        }
    }

    private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                    return true
                }
            }
        }
        return false
    }

    private val MIGRATION_27_28 = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Extend leads_master with normalizedMobile + isLocalOnly (idempotent column checks; never swallow failures)
            if (!hasColumn(db, "leads_master", "normalizedMobile")) {
                db.execSQL("ALTER TABLE `leads_master` ADD COLUMN `normalizedMobile` TEXT NOT NULL DEFAULT ''")
            }
            if (!hasColumn(db, "leads_master", "isLocalOnly")) {
                db.execSQL("ALTER TABLE `leads_master` ADD COLUMN `isLocalOnly` INTEGER NOT NULL DEFAULT 0")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_normalizedMobile` ON `leads_master` (`normalizedMobile`)")

            // Backfill normalizedMobile (last 10 digits of ABS(leadMobile) integer value)
            db.execSQL(
                """
                UPDATE `leads_master`
                SET `normalizedMobile` = CASE
                    WHEN `leadMobile` IS NOT NULL AND LENGTH(CAST(ABS(CAST(`leadMobile` AS INTEGER)) AS TEXT)) >= 10
                        THEN SUBSTR(CAST(ABS(CAST(`leadMobile` AS INTEGER)) AS TEXT), -10)
                    WHEN `leadMobile` IS NOT NULL
                        THEN CAST(ABS(CAST(`leadMobile` AS INTEGER)) AS TEXT)
                    ELSE ''
                END
                WHERE `normalizedMobile` = ''
                """.trimIndent()
            )

            // 2. Extend lead_tasks and lead_notes with syncStatus + isLocalOnly
            if (!hasColumn(db, "lead_tasks", "syncStatus")) {
                db.execSQL("ALTER TABLE `lead_tasks` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'SYNCED'")
            }
            if (!hasColumn(db, "lead_tasks", "isLocalOnly")) {
                db.execSQL("ALTER TABLE `lead_tasks` ADD COLUMN `isLocalOnly` INTEGER NOT NULL DEFAULT 0")
            }
            if (!hasColumn(db, "lead_notes", "syncStatus")) {
                db.execSQL("ALTER TABLE `lead_notes` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'SYNCED'")
            }
            if (!hasColumn(db, "lead_notes", "isLocalOnly")) {
                db.execSQL("ALTER TABLE `lead_notes` ADD COLUMN `isLocalOnly` INTEGER NOT NULL DEFAULT 0")
            }

            // 3. Create lookup tables: team_members, next_actions, lead_sources
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `team_members` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `role` TEXT NOT NULL,
                    `phone` TEXT NOT NULL,
                    `email` TEXT NOT NULL,
                    `mobile` TEXT NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `supabaseUserId` TEXT,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `next_actions` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lead_sources` (
                    `id` INTEGER NOT NULL,
                    `code` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `channel` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )

            // 4. Create child tables: lead_consultations, lead_requirements
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lead_consultations` (
                    `id` INTEGER NOT NULL,
                    `leadId` INTEGER NOT NULL,
                    `scheduledAt` TEXT NOT NULL,
                    `durationMinutes` INTEGER NOT NULL,
                    `mode` TEXT NOT NULL,
                    `location` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `fkConsultant` INTEGER,
                    `createdByName` TEXT NOT NULL,
                    `createdByRole` TEXT NOT NULL,
                    `createdAt` TEXT,
                    `updatedAt` TEXT,
                    `syncStatus` TEXT NOT NULL,
                    `isLocalOnly` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_leadId` ON `lead_consultations` (`leadId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_scheduledAt` ON `lead_consultations` (`scheduledAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_status` ON `lead_consultations` (`status`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lead_requirements` (
                    `id` INTEGER NOT NULL,
                    `leadId` INTEGER NOT NULL,
                    `localityText` TEXT NOT NULL,
                    `bhkText` TEXT NOT NULL,
                    `budgetMinLakhs` REAL,
                    `budgetMaxLakhs` REAL,
                    `possession` TEXT,
                    `carpetMin` REAL,
                    `carpetMax` REAL,
                    `notes` TEXT,
                    `capturedByName` TEXT NOT NULL,
                    `capturedByRole` TEXT NOT NULL,
                    `createdAt` TEXT,
                    `updatedAt` TEXT,
                    `syncStatus` TEXT NOT NULL,
                    `isLocalOnly` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_requirements_leadId` ON `lead_requirements` (`leadId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_requirements_updatedAt` ON `lead_requirements` (`updatedAt`)")

            android.util.Log.i("DatabaseModule", "Successfully applied MIGRATION_27_28: leads_master lookups & child tables created.")
        }
    }

    val MIGRATION_28_29 = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Live Supabase schema stores user foreign keys as UUID TEXT referencing user_profiles(user_id).
            // Recreate leads_master, lead_tasks, lead_consultations, and team_members with TEXT user-id columns.
            db.execSQL("DROP TABLE IF EXISTS `team_members`")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `team_members` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `role` TEXT NOT NULL,
                    `phone` TEXT NOT NULL,
                    `email` TEXT NOT NULL,
                    `mobile` TEXT NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `supabaseUserId` TEXT,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `leads_master_v29` (
                    `id` INTEGER NOT NULL,
                    `fkHashKey` TEXT,
                    `leadName` TEXT,
                    `leadMobile` REAL,
                    `normalizedMobile` TEXT NOT NULL,
                    `fkLeadStatus` INTEGER,
                    `fkLeadStage` INTEGER,
                    `fkPresalesOwner` TEXT,
                    `fkSalesOwner` TEXT,
                    `fkNextAction` INTEGER,
                    `nextActionAt` TEXT,
                    `lastWaContactedAt` TEXT,
                    `lastCallContactedAt` TEXT,
                    `requirementCaptured` INTEGER,
                    `requirementCapturedAt` TEXT,
                    `optionsShared` INTEGER,
                    `optionsSharedAt` TEXT,
                    `visitScheduledAt` TEXT,
                    `visitStatus` INTEGER,
                    `leadSource` TEXT,
                    `fkLeadSource` INTEGER,
                    `fkLeadCommunicationId` INTEGER,
                    `adId` TEXT,
                    `createdAt` TEXT,
                    `updatedAt` TEXT,
                    `syncStatus` TEXT NOT NULL,
                    `isLocalOnly` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `leads_master_v29` (
                    id, fkHashKey, leadName, leadMobile, normalizedMobile, fkLeadStatus, fkLeadStage,
                    fkPresalesOwner, fkSalesOwner, fkNextAction, nextActionAt, lastWaContactedAt,
                    lastCallContactedAt, requirementCaptured, requirementCapturedAt, optionsShared,
                    optionsSharedAt, visitScheduledAt, visitStatus, leadSource, fkLeadSource,
                    fkLeadCommunicationId, adId, createdAt, updatedAt, syncStatus, isLocalOnly
                )
                SELECT
                    id, fkHashKey, leadName, leadMobile, normalizedMobile, fkLeadStatus, fkLeadStage,
                    CAST(fkPresalesOwner AS TEXT), CAST(fkSalesOwner AS TEXT), fkNextAction, nextActionAt,
                    lastWaContactedAt, lastCallContactedAt, requirementCaptured, requirementCapturedAt,
                    optionsShared, optionsSharedAt, visitScheduledAt, visitStatus, leadSource, fkLeadSource,
                    fkLeadCommunicationId, adId, createdAt, updatedAt, syncStatus, isLocalOnly
                FROM `leads_master`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `leads_master`")
            db.execSQL("ALTER TABLE `leads_master_v29` RENAME TO `leads_master`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_fkLeadStage` ON `leads_master` (`fkLeadStage`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_fkLeadStatus` ON `leads_master` (`fkLeadStatus`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_leadMobile` ON `leads_master` (`leadMobile`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_normalizedMobile` ON `leads_master` (`normalizedMobile`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_leads_master_updatedAt` ON `leads_master` (`updatedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lead_tasks_v29` (
                    `id` INTEGER NOT NULL,
                    `leadId` INTEGER NOT NULL,
                    `taskType` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `fkAssignee` TEXT,
                    `dueAt` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `completedAt` TEXT,
                    `completedByName` TEXT NOT NULL,
                    `completedByRole` TEXT NOT NULL,
                    `createdAt` TEXT,
                    `updatedAt` TEXT,
                    `syncStatus` TEXT NOT NULL,
                    `isLocalOnly` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `lead_tasks_v29` (
                    id, leadId, taskType, title, fkAssignee, dueAt, status, outcome, source,
                    completedAt, completedByName, completedByRole, createdAt, updatedAt, syncStatus, isLocalOnly
                )
                SELECT
                    id, leadId, taskType, title, CAST(fkAssignee AS TEXT), dueAt, status, outcome, source,
                    completedAt, completedByName, completedByRole, createdAt, updatedAt, syncStatus, isLocalOnly
                FROM `lead_tasks`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `lead_tasks`")
            db.execSQL("ALTER TABLE `lead_tasks_v29` RENAME TO `lead_tasks`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_leadId` ON `lead_tasks` (`leadId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_status` ON `lead_tasks` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_tasks_dueAt` ON `lead_tasks` (`dueAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lead_consultations_v29` (
                    `id` INTEGER NOT NULL,
                    `leadId` INTEGER NOT NULL,
                    `scheduledAt` TEXT NOT NULL,
                    `durationMinutes` INTEGER NOT NULL,
                    `mode` TEXT NOT NULL,
                    `location` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `fkConsultant` TEXT,
                    `createdByName` TEXT NOT NULL,
                    `createdByRole` TEXT NOT NULL,
                    `createdAt` TEXT,
                    `updatedAt` TEXT,
                    `syncStatus` TEXT NOT NULL,
                    `isLocalOnly` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `lead_consultations_v29` (
                    id, leadId, scheduledAt, durationMinutes, mode, location, status, outcome,
                    fkConsultant, createdByName, createdByRole, createdAt, updatedAt, syncStatus, isLocalOnly
                )
                SELECT
                    id, leadId, scheduledAt, durationMinutes, mode, location, status, outcome,
                    CAST(fkConsultant AS TEXT), createdByName, createdByRole, createdAt, updatedAt, syncStatus, isLocalOnly
                FROM `lead_consultations`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `lead_consultations`")
            db.execSQL("ALTER TABLE `lead_consultations_v29` RENAME TO `lead_consultations`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_leadId` ON `lead_consultations` (`leadId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_scheduledAt` ON `lead_consultations` (`scheduledAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_lead_consultations_status` ON `lead_consultations` (`status`)")

            android.util.Log.i("DatabaseModule", "Successfully applied MIGRATION_28_29: UUID TEXT user foreign keys.")
        }
    }

    internal val MIGRATION_29_30 = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // A legacy draft has no reliable company. Never assign it to the next user.
            db.execSQL("ALTER TABLE leads_master ADD COLUMN tenantId TEXT")
            db.execSQL("CREATE TABLE crm_session (userId TEXT NOT NULL, tenantId TEXT NOT NULL, enabled INTEGER NOT NULL, slot INTEGER NOT NULL PRIMARY KEY)")
            db.execSQL("DELETE FROM sync_cursors WHERE entityType = 'LEADS_MASTER'")
        }
    }

    internal val MIGRATION_30_31 = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Rebuild sales_calls with tenantId, isRemoteOnly, and composite UNIQUE(salespersonPhone, callId)
            // Legacy rows keep tenantId = NULL so they remain hidden and are never attributed to the wrong company.
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sales_calls_v31` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `salespersonPhone` TEXT NOT NULL,
                    `salespersonName` TEXT NOT NULL,
                    `buyerPhone` TEXT NOT NULL,
                    `buyerName` TEXT,
                    `callType` TEXT NOT NULL,
                    `callId` INTEGER NOT NULL,
                    `duration` INTEGER NOT NULL,
                    `personId` TEXT,
                    `createdAt` TEXT NOT NULL,
                    `syncStatus` TEXT NOT NULL,
                    `syncError` TEXT,
                    `tenantId` TEXT,
                    `isRemoteOnly` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT OR IGNORE INTO `sales_calls_v31` (
                    id, salespersonPhone, salespersonName, buyerPhone, buyerName,
                    callType, callId, duration, personId, createdAt, syncStatus, syncError,
                    tenantId, isRemoteOnly
                )
                SELECT
                    id, salespersonPhone, salespersonName, buyerPhone, buyerName,
                    callType, callId, duration, personId, createdAt, syncStatus, syncError,
                    NULL, 0
                FROM `sales_calls`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `sales_calls`")
            db.execSQL("ALTER TABLE `sales_calls_v31` RENAME TO `sales_calls`")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sales_calls_salespersonPhone_callId` ON `sales_calls` (`salespersonPhone`, `callId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_callId` ON `sales_calls` (`callId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_salespersonPhone` ON `sales_calls` (`salespersonPhone`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_buyerPhone` ON `sales_calls` (`buyerPhone`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_personId` ON `sales_calls` (`personId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sales_calls_tenantId` ON `sales_calls` (`tenantId`)")
        }
    }

    internal val MIGRATION_31_32 = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `leads`")
        }
    }

    internal val MIGRATION_32_33 = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `people` ADD COLUMN `tenantId` TEXT DEFAULT NULL")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_people_tenantId` ON `people` (`tenantId`)")

            db.execSQL("ALTER TABLE `phone_numbers` ADD COLUMN `tenantId` TEXT DEFAULT NULL")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_phone_numbers_tenantId` ON `phone_numbers` (`tenantId`)")

            db.execSQL("ALTER TABLE `contact_aliases` ADD COLUMN `tenantId` TEXT DEFAULT NULL")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contact_aliases_tenantId` ON `contact_aliases` (`tenantId`)")

            db.execSQL("ALTER TABLE `devices` ADD COLUMN `tenantId` TEXT DEFAULT NULL")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_devices_tenantId` ON `devices` (`tenantId`)")

            // Stamp any pending local contact rows with the currently bound active tenant;
            // purge un-stamped synced contact cache so the next delta sync repopulates cleanly.
            val activeTenantExpr = "(SELECT tenantId FROM `crm_session` WHERE slot = 1 AND enabled = 1)"
            db.execSQL("UPDATE `people` SET tenantId = $activeTenantExpr WHERE syncStatus != 'SYNCED' AND tenantId IS NULL")
            db.execSQL("UPDATE `phone_numbers` SET tenantId = $activeTenantExpr WHERE syncStatus != 'SYNCED' AND tenantId IS NULL")
            db.execSQL("UPDATE `contact_aliases` SET tenantId = $activeTenantExpr WHERE syncStatus != 'SYNCED' AND tenantId IS NULL")
            db.execSQL("UPDATE `devices` SET tenantId = $activeTenantExpr WHERE tenantId IS NULL")

            db.execSQL("DELETE FROM `contact_aliases` WHERE syncStatus = 'SYNCED' AND tenantId IS NULL")
            db.execSQL("DELETE FROM `phone_numbers` WHERE syncStatus = 'SYNCED' AND tenantId IS NULL")
            db.execSQL("DELETE FROM `people` WHERE syncStatus = 'SYNCED' AND tenantId IS NULL")
            db.execSQL("DELETE FROM `sync_cursors` WHERE entityType = 'GLOBAL_CONTACTS'")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context
    ): CallVaultDatabase {
        return Room.databaseBuilder(
            context,
            CallVaultDatabase::class.java,
            Constants.DATABASE_NAME
        ).addMigrations(
            MIGRATION_5_6,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            MIGRATION_20_21,
            MIGRATION_21_22,
            MIGRATION_22_23,
            MIGRATION_23_24,
            MIGRATION_24_25,
            MIGRATION_25_26,
            MIGRATION_26_27,
            MIGRATION_27_28,
            MIGRATION_28_29,
            MIGRATION_29_30,
            MIGRATION_30_31,
            MIGRATION_31_32,
            MIGRATION_32_33
        )
         .fallbackToDestructiveMigration()
         .build()
     }

    @Provides
    fun provideCallDao(db: CallVaultDatabase): CallDao {
        return db.callDao()
    }

    @Provides
    fun provideReminderDao(db: CallVaultDatabase): ReminderDao {
        return db.reminderDao()
    }

    @Provides
    fun provideTracebackDao(db: CallVaultDatabase): TracebackDao {
        return db.tracebackDao()
    }

    @Provides
    fun provideSalesCallDao(db: CallVaultDatabase): SalesCallDao {
        return db.salesCallDao()
    }

    @Provides
    fun provideCrmSessionDao(db: CallVaultDatabase): com.example.callog.data.local.dao.CrmSessionDao {
        return db.crmSessionDao()
    }

    @Provides
    fun provideSyncLogDao(db: CallVaultDatabase): SyncLogDao {
        return db.syncLogDao()
    }

    @Provides
    fun provideRecordingLogDao(db: CallVaultDatabase): com.example.callog.data.local.dao.RecordingLogDao {
        return db.recordingLogDao()
    }

    @Provides
    fun provideRecordingDao(db: CallVaultDatabase): com.example.callog.data.local.dao.RecordingDao {
        return db.recordingDao()
    }

    @Provides
    fun providePersonDao(db: CallVaultDatabase): com.example.callog.data.local.dao.PersonDao {
        return db.personDao()
    }

    @Provides
    fun provideConversationDao(db: CallVaultDatabase): com.example.callog.data.local.dao.ConversationDao {
        return db.conversationDao()
    }


    @Provides
    fun provideLeadMasterDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadMasterDao {
        return db.leadMasterDao()
    }

    @Provides
    fun provideLeadStageDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadStageDao {
        return db.leadStageDao()
    }

    @Provides
    fun provideLeadStatusDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadStatusDao {
        return db.leadStatusDao()
    }

    @Provides
    fun provideLeadTaskDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadTaskDao {
        return db.leadTaskDao()
    }

    @Provides
    fun provideLeadNoteDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadNoteDao {
        return db.leadNoteDao()
    }

    @Provides
    fun provideTeamMemberDao(db: CallVaultDatabase): com.example.callog.data.local.dao.TeamMemberDao {
        return db.teamMemberDao()
    }

    @Provides
    fun provideNextActionDao(db: CallVaultDatabase): com.example.callog.data.local.dao.NextActionDao {
        return db.nextActionDao()
    }

    @Provides
    fun provideLeadSourceDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadSourceDao {
        return db.leadSourceDao()
    }

    @Provides
    fun provideLeadConsultationDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadConsultationDao {
        return db.leadConsultationDao()
    }

    @Provides
    fun provideLeadRequirementDao(db: CallVaultDatabase): com.example.callog.data.local.dao.LeadRequirementDao {
        return db.leadRequirementDao()
    }
}
