package com.example.rummypulse.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.lang.reflect.Field;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class GameOperationDatabaseTest {
    private GameOperationDatabase database;

    @Before
    public void createDatabase() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(
                        context, GameOperationDatabase.class)
                .allowMainThreadQueries()
                .build();
    }

    @After
    public void closeDatabase() {
        database.close();
    }

    @Test
    public void snapshotDraftAndOperationsSurviveIndependentReads() {
        GameOperationDao dao = database.operations();
        dao.upsertSnapshot(new GameSnapshotEntity(
                "game", "{}", 4, 2, 100));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(
                "game", 2, "draft", 101));
        dao.insertOperation(new PendingGameOperation(
                "op",
                "game",
                2,
                "player",
                dao.nextSequence("game"),
                GameOperationType.RENAME_PLAYER.name(),
                "{\"name\":\"Debu\"}",
                GameOperationStatus.PENDING.name(),
                0,
                null,
                102));

        assertEquals(4, dao.getSnapshot("game").revision);
        assertEquals("draft", dao.getRoundDraft("game", 2).serializedDraft);
        assertNotNull(dao.getNextPending("game"));
        assertEquals(1, dao.activeOperationCount("game"));
    }

    @Test
    public void migrationFromVersion1KeepsQueuedWorkAndAddsQueueOwnerTable() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String name = "migration-test-" + UUID.randomUUID() + ".db";
        File file = context.getDatabasePath(name);
        file.getParentFile().mkdirs();
        try {
            SQLiteDatabase v1 = SQLiteDatabase.openOrCreateDatabase(file, null);
            v1.execSQL("CREATE TABLE IF NOT EXISTS `game_snapshots` (`gameId` TEXT NOT NULL, `snapshotJson` TEXT NOT NULL, `revision` INTEGER NOT NULL, `editGeneration` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`gameId`))");
            v1.execSQL("CREATE TABLE IF NOT EXISTS `pending_game_operations` (`operationId` TEXT NOT NULL, `gameId` TEXT NOT NULL, `editGeneration` INTEGER NOT NULL, `playerId` TEXT, `sequence` INTEGER NOT NULL, `type` TEXT NOT NULL, `payloadJson` TEXT NOT NULL, `status` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `lastError` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`operationId`))");
            v1.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_game_operations_gameId_sequence` ON `pending_game_operations` (`gameId`, `sequence`)");
            v1.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_game_operations_gameId_status` ON `pending_game_operations` (`gameId`, `status`)");
            v1.execSQL("CREATE TABLE IF NOT EXISTS `round_score_drafts` (`gameId` TEXT NOT NULL, `editGeneration` INTEGER NOT NULL, `serializedDraft` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`gameId`, `editGeneration`))");
            v1.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)");
            v1.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'v1')");
            v1.execSQL("INSERT INTO game_snapshots VALUES ('game', '{}', 7, 3, 100)");
            v1.execSQL("INSERT INTO pending_game_operations VALUES ('op', 'game', 3, 'p1', 4,"
                    + " 'UPDATE_SCORE', '{}', 'BLOCKED', 2, 'rejected', 101)");
            v1.execSQL("INSERT INTO round_score_drafts VALUES ('game', 3, 'draft', 102)");
            v1.setVersion(1);
            v1.close();

            Field field = GameOperationDatabase.class.getDeclaredField("MIGRATION_1_2");
            field.setAccessible(true);
            GameOperationDatabase migrated = Room.databaseBuilder(
                            context, GameOperationDatabase.class, name)
                    .addMigrations((Migration) field.get(null))
                    .allowMainThreadQueries()
                    .build();
            try {
                GameOperationDao dao = migrated.operations();
                assertEquals(7, dao.getSnapshot("game").revision);
                assertEquals("draft", dao.getRoundDraft("game", 3).serializedDraft);
                PendingGameOperation operation = dao.getBlockedOperations("game").get(0);
                assertEquals("op", operation.operationId);
                assertEquals(2, operation.attemptCount);
                assertEquals("rejected", operation.lastError);
                assertEquals(5, dao.nextSequence("game"));

                assertNull(dao.getQueueOwner());
                dao.upsertQueueOwner(new QueueOwnerEntity("uid"));
                assertEquals("uid", dao.getQueueOwner().uid);
            } finally {
                migrated.close();
            }
        } finally {
            context.deleteDatabase(name);
        }
    }
}
