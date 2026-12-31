package com.lifestyletracker.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Dao
interface AppDao {
    // Check-ins
    @Upsert suspend fun save(c: CheckIn)
    @Delete suspend fun delete(c: CheckIn)
    @Query("SELECT * FROM check_in WHERE at >= :from AND at < :to ORDER BY at DESC")
    fun checkInsBetween(from: Long, to: Long): Flow<List<CheckIn>>
    @Query("SELECT * FROM check_in ORDER BY at") suspend fun allCheckIns(): List<CheckIn>

    // Tasks
    @Upsert suspend fun save(t: TaskItem)
    @Delete suspend fun delete(t: TaskItem)
    @Query("SELECT * FROM task ORDER BY createdAt") fun tasks(): Flow<List<TaskItem>>
    @Query("SELECT * FROM task ORDER BY createdAt") suspend fun allTasks(): List<TaskItem>
    @Query("SELECT * FROM task WHERE id = :id") suspend fun task(id: String): TaskItem?

    // Naps
    @Upsert suspend fun save(n: Nap)
    @Delete suspend fun delete(n: Nap)
    @Query("SELECT * FROM nap ORDER BY startedAt DESC") fun naps(): Flow<List<Nap>>
    @Query("SELECT * FROM nap ORDER BY startedAt") suspend fun allNaps(): List<Nap>
    @Query("SELECT * FROM nap WHERE id = :id") suspend fun nap(id: String): Nap?
    @Query("SELECT * FROM nap WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeNap(): Nap?

    // Food and drinks
    @Upsert suspend fun save(i: Intake)
    @Delete suspend fun delete(i: Intake)
    @Query("SELECT * FROM intake WHERE at >= :from AND at < :to ORDER BY at DESC")
    fun intakesBetween(from: Long, to: Long): Flow<List<Intake>>
    @Query("SELECT * FROM intake ORDER BY at") suspend fun allIntakes(): List<Intake>
    @Query("SELECT MAX(at) FROM intake WHERE type = :type") suspend fun lastIntakeAt(type: IntakeType): Long?
    @Query("SELECT name FROM intake WHERE type = 'FOOD' GROUP BY name ORDER BY COUNT(*) DESC, MAX(at) DESC LIMIT 12")
    fun commonFoods(): Flow<List<String>>
    @Upsert suspend fun save(f: FoodFavourite)
    @Delete suspend fun delete(f: FoodFavourite)
    @Query("SELECT * FROM food_favourite ORDER BY name") fun favourites(): Flow<List<FoodFavourite>>
    @Query("SELECT * FROM food_favourite ORDER BY name") suspend fun allFavourites(): List<FoodFavourite>

    // Notes
    @Query("SELECT * FROM note WHERE createdAt >= :from AND createdAt < :to") fun notesBetween(from: Long, to: Long): Flow<List<Note>>
    @Upsert suspend fun save(n: Note)
    @Delete suspend fun delete(n: Note)
    @Query("SELECT * FROM note ORDER BY updatedAt DESC") fun notes(): Flow<List<Note>>
    @Query("SELECT * FROM note ORDER BY createdAt") suspend fun allNotes(): List<Note>
    @Query("SELECT * FROM note WHERE id = :id") suspend fun note(id: String): Note?
    @Query("SELECT * FROM note WHERE step = 'WAITING' OR look = 'WAITING' ORDER BY createdAt") suspend fun waitingNotes(): List<Note>
    @Query("SELECT * FROM voice_note WHERE step = 'WAITING' ORDER BY createdAt") suspend fun waitingVoiceNotes(): List<VoiceNote>
    @Query("SELECT * FROM voice_note WHERE id = :id") suspend fun voiceNote(id: String): VoiceNote?

    // Prompts
    @Upsert suspend fun save(p: PromptLog)
    @Query("SELECT * FROM prompt_log WHERE sentAt >= :from ORDER BY sentAt DESC")
    suspend fun promptsSince(from: Long): List<PromptLog>
    @Query("SELECT * FROM prompt_log WHERE sentAt >= :from ORDER BY sentAt DESC")
    fun promptsSinceFlow(from: Long): Flow<List<PromptLog>>
    @Query("SELECT * FROM prompt_log ORDER BY sentAt") suspend fun allPrompts(): List<PromptLog>
    @Query("UPDATE prompt_log SET status = 'ANSWERED' WHERE id = :id") suspend fun markAnswered(id: String)
    @Query("UPDATE prompt_log SET status = 'ANSWERED' WHERE kind = 'TASK_DONE' AND refId = :taskId")
    suspend fun markTaskPromptsAnswered(taskId: String)

    // Phone use
    @Upsert suspend fun saveAppDays(l: List<AppDay>)
    @Query("SELECT * FROM app_day WHERE day = :day ORDER BY ms DESC, opens DESC") fun appDay(day: String): Flow<List<AppDay>>
    @Query("SELECT * FROM app_day WHERE day = :day") suspend fun appDayNow(day: String): List<AppDay>
    @Query("SELECT DISTINCT day FROM app_day ORDER BY day") fun appDays(): Flow<List<String>>
    @Query("SELECT * FROM app_day ORDER BY day, ms DESC") suspend fun allAppDays(): List<AppDay>

    // Health
    @Upsert suspend fun save(h: HealthDay)
    @Query("SELECT * FROM health_day WHERE day = :day") suspend fun healthDayNow(day: String): HealthDay?
    @Query("SELECT * FROM health_day ORDER BY day DESC LIMIT :days") fun healthDays(days: Int): Flow<List<HealthDay>>
    @Query("SELECT * FROM health_day ORDER BY day") suspend fun allHealthDays(): List<HealthDay>
    @Upsert suspend fun save(n: WatchNap)
    @Query("DELETE FROM watch_nap WHERE id = :id") suspend fun deleteWatchNap(id: String)
    @Query("SELECT * FROM watch_nap WHERE id = :id") suspend fun watchNap(id: String): WatchNap?
    @Query("SELECT * FROM watch_nap WHERE startedAt >= :from AND startedAt < :to AND hidden = 0 ORDER BY startedAt") fun watchNaps(from: Long, to: Long): Flow<List<WatchNap>>
    @Query("SELECT * FROM watch_nap ORDER BY startedAt") suspend fun allWatchNaps(): List<WatchNap>

    // Voice notes
    @Upsert suspend fun save(v: VoiceNote)
    @Delete suspend fun delete(v: VoiceNote)
    @Query("SELECT * FROM voice_note ORDER BY createdAt DESC") fun voiceNotes(): Flow<List<VoiceNote>>
    @Query("SELECT * FROM voice_note ORDER BY createdAt") suspend fun allVoiceNotes(): List<VoiceNote>
    @Upsert suspend fun save(t: Transcript)
    @Query("SELECT * FROM transcript") fun transcripts(): Flow<List<Transcript>>
    @Query("SELECT * FROM transcript ORDER BY at") suspend fun allTranscripts(): List<Transcript>
    @Query("DELETE FROM transcript WHERE voiceId = :id") suspend fun deleteTranscripts(id: String)

    @Query("SELECT MAX(at) FROM intake WHERE type = 'WATER'") fun lastWater(): Flow<Long?>

    // Goals
    @Upsert suspend fun save(g: Goal)
    @Delete suspend fun delete(g: Goal)
    @Query("SELECT * FROM goal WHERE id = :id") suspend fun goal(id: String): Goal?
    @Query("SELECT * FROM goal ORDER BY createdAt") fun goals(): Flow<List<Goal>>
    @Query("SELECT * FROM goal ORDER BY createdAt") suspend fun allGoals(): List<Goal>
    @Upsert suspend fun save(e: GoalEntry)
    @Query("DELETE FROM goal_entry WHERE goalId = :id") suspend fun deleteEntries(id: String)
    @Query("DELETE FROM goal_entry WHERE goalId = :id AND day = :day") suspend fun deleteEntry(id: String, day: String)
    @Query("SELECT * FROM goal_entry WHERE goalId = :id AND day >= :from") suspend fun goalEntries(id: String, from: String): List<GoalEntry>
    @Query("SELECT * FROM goal_entry WHERE day >= :from") fun goalEntriesFrom(from: String): Flow<List<GoalEntry>>
    @Query("SELECT * FROM goal_entry ORDER BY day") suspend fun allGoalEntries(): List<GoalEntry>

    // Feelings
    @Upsert suspend fun save(f: Feeling)
    @Delete suspend fun delete(f: Feeling)
    @Query("SELECT * FROM feeling WHERE at >= :from AND at < :to ORDER BY at DESC") fun feelingsBetween(from: Long, to: Long): Flow<List<Feeling>>
    @Query("SELECT * FROM feeling WHERE id = :id") suspend fun feeling(id: String): Feeling?
    @Query("SELECT * FROM feeling ORDER BY at") suspend fun allFeelings(): List<Feeling>

    // Screen time by the hour
    @Upsert suspend fun save(p: PhoneDay)
    @Query("SELECT * FROM phone_day WHERE day = :day") suspend fun phoneDay(day: String): PhoneDay?
    @Query("SELECT * FROM phone_day WHERE day < :day ORDER BY day DESC LIMIT 14") fun phoneDaysBefore(day: String): Flow<List<PhoneDay>>
    @Query("SELECT * FROM phone_day ORDER BY day") suspend fun allPhoneDays(): List<PhoneDay>

    // Suggestions
    @Upsert suspend fun save(s: Suggestion)
    @Query("SELECT * FROM suggestion WHERE state = 'OPEN' ORDER BY createdAt DESC, rowid") fun openSuggestions(): Flow<List<Suggestion>>
    @Query("SELECT * FROM suggestion WHERE noteId = :id") suspend fun suggestionsOf(id: String): List<Suggestion>
    @Query("DELETE FROM suggestion WHERE noteId = :id AND state = 'OPEN'") suspend fun deleteOpenSuggestions(id: String)
    @Query("SELECT * FROM suggestion ORDER BY createdAt") suspend fun allSuggestions(): List<Suggestion>

    // Weekly insight
    @Upsert suspend fun save(i: Insight)
    @Query("SELECT * FROM insight WHERE week = :week") fun insight(week: String): Flow<Insight?>
    @Query("SELECT * FROM insight ORDER BY week") suspend fun allInsights(): List<Insight>
    @Query("SELECT day, SUM(ms) AS ms, SUM(opens) AS opens FROM app_day WHERE day BETWEEN :from AND :to GROUP BY day") suspend fun appDaySums(from: String, to: String): List<AppDaySum>
    @Query("SELECT * FROM check_in WHERE at >= :from AND at < :to") suspend fun checkInsIn(from: Long, to: Long): List<CheckIn>
    @Query("SELECT * FROM intake WHERE at >= :from AND at < :to") suspend fun intakesIn(from: Long, to: Long): List<Intake>
    @Query("SELECT * FROM health_day WHERE day BETWEEN :from AND :to") suspend fun healthDaysIn(from: String, to: String): List<HealthDay>
    @Query("SELECT MIN(at) FROM check_in") suspend fun firstCheckIn(): Long?
    @Query("SELECT MIN(sentAt) FROM prompt_log") suspend fun firstPrompt(): Long?
    @Query("SELECT MIN(at) FROM intake") suspend fun firstIntake(): Long?
    @Query("SELECT MIN(day) FROM app_day") suspend fun firstAppDay(): String?

    /** True once anything was saved, so that people who already use the app never see the welcome page. */
    @Query("SELECT EXISTS(SELECT 1 FROM check_in) OR EXISTS(SELECT 1 FROM note) OR EXISTS(SELECT 1 FROM task) OR EXISTS(SELECT 1 FROM intake) OR EXISTS(SELECT 1 FROM nap) OR EXISTS(SELECT 1 FROM goal)") suspend fun inUse(): Boolean

    // Settings
    @Upsert suspend fun save(s: SettingRow)
    @Query("SELECT value FROM setting WHERE `key` = :key") suspend fun setting(key: String): String?
    @Query("SELECT value FROM setting WHERE `key` = :key") fun settingFlow(key: String): Flow<String?>

    // Import: rows that are already here are left alone, so importing twice is harmless.
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addCheckIns(l: List<CheckIn>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addTasks(l: List<TaskItem>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addNaps(l: List<Nap>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addIntakes(l: List<Intake>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFavourites(l: List<FoodFavourite>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addNotes(l: List<Note>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addPrompts(l: List<PromptLog>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addAppDays(l: List<AppDay>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addHealthDays(l: List<HealthDay>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addWatchNaps(l: List<WatchNap>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addVoiceNotes(l: List<VoiceNote>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addTranscripts(l: List<Transcript>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addSuggestions(l: List<Suggestion>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addGoals(l: List<Goal>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addGoalEntries(l: List<GoalEntry>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addFeelings(l: List<Feeling>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addPhoneDays(l: List<PhoneDay>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addInsights(l: List<Insight>)
}

/**
 * When a table changes in a later version: raise [version], write a Migration, add it to
 * [MIGRATIONS] and test it. Never use fallbackToDestructiveMigration: it would erase the user's data.
 */
@Database(
    entities = [CheckIn::class, TaskItem::class, Nap::class, Intake::class, FoodFavourite::class,
        Note::class, PromptLog::class, SettingRow::class, AppDay::class, HealthDay::class, WatchNap::class,
        VoiceNote::class, Transcript::class, Suggestion::class, Insight::class, Feeling::class, PhoneDay::class, Goal::class, GoalEntry::class],
    version = 12,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        const val NAME = "lifestyle.db"
        /** Part B: adds one new table and touches nothing else. */
        private val ADD_APP_DAY = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(
                "CREATE TABLE IF NOT EXISTS `app_day` (`day` TEXT NOT NULL, `pkg` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                    "`ms` INTEGER NOT NULL, `opens` INTEGER NOT NULL, PRIMARY KEY(`day`, `pkg`))"
            )
        }
        /** Part C: again one new table, nothing else. */
        private val ADD_HEALTH_DAY = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(
                "CREATE TABLE IF NOT EXISTS `health_day` (`day` TEXT NOT NULL, `steps` INTEGER, `stepGoal` INTEGER, `stepsSource` TEXT, " +
                    "`stepsUpdatedAt` INTEGER, `sleepMin` INTEGER, `sleepFrom` INTEGER, `sleepTo` INTEGER, `deepMin` INTEGER, `remMin` INTEGER, " +
                    "`lightMin` INTEGER, `sleepUpdatedAt` INTEGER, `heartMin` INTEGER, `heartMax` INTEGER, `heartAvg` INTEGER, " +
                    "`heartLast` INTEGER, `heartLastAt` INTEGER, PRIMARY KEY(`day`))"
            )
        }
        /** More watch data: extra empty columns and one new table. Existing rows stay as they are. */
        private val ADD_VITALS = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("heartLine TEXT", "awakeMin INTEGER", "wakeUps INTEGER", "sleepHeartAvg INTEGER", "sleepHeartMin INTEGER", "restingHeart INTEGER",
                    "hrvMs REAL", "oxygenAvg REAL", "oxygenMin REAL", "breathing REAL", "skinDelta REAL").forEach { db.execSQL("ALTER TABLE health_day ADD COLUMN $it") }
                db.execSQL("CREATE TABLE IF NOT EXISTS `watch_nap` (`id` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL, " +
                    "`asleepMin` INTEGER NOT NULL, `hidden` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_nap_startedAt` ON `watch_nap` (`startedAt`)")
            }
        }
        /** Part D, step 1: two new tables. */
        private val ADD_VOICE = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `voice_note` (`id` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `text` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_voice_note_createdAt` ON `voice_note` (`createdAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `transcript` (`voiceId` TEXT NOT NULL, `model` TEXT NOT NULL, `text` TEXT NOT NULL, `loadMs` INTEGER NOT NULL, " +
                    "`runMs` INTEGER NOT NULL, `heat` REAL, `at` INTEGER NOT NULL, PRIMARY KEY(`voiceId`, `model`))")
            }
        }
        /** Part D, step 2: extra columns. Existing notes and recordings stay as they are. */
        private val ADD_NEAT = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("original TEXT", "voiceId TEXT", "step TEXT NOT NULL DEFAULT 'NONE'", "remark TEXT").forEach { db.execSQL("ALTER TABLE note ADD COLUMN $it") }
                db.execSQL("ALTER TABLE voice_note ADD COLUMN step TEXT NOT NULL DEFAULT 'NONE'")
            }
        }
        /** Part D, step 3: two new tables and extra columns. */
        private val ADD_SUGGESTIONS = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE task ADD COLUMN dueAt INTEGER")
                db.execSQL("ALTER TABLE nap ADD COLUMN moodAfter INTEGER")
                db.execSQL("ALTER TABLE note ADD COLUMN look TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("CREATE TABLE IF NOT EXISTS `suggestion` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `at` INTEGER, `options` TEXT NOT NULL, " +
                    "`sure` INTEGER NOT NULL, `hasTime` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `minutes` INTEGER, `energy` INTEGER, `mood` INTEGER, `state` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_suggestion_noteId` ON `suggestion` (`noteId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `reminder` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `at` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `active` INTEGER NOT NULL, " +
                    "`lastSentAt` INTEGER, `snoozedUntil` INTEGER, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminder_at` ON `reminder` (`at`)")
            }
        }
        /** Part E: one new table. */
        private val ADD_INSIGHT = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("CREATE TABLE IF NOT EXISTS `insight` (`week` TEXT NOT NULL, `text` TEXT NOT NULL, `facts` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`week`))")
        }
        /** Photos in notes: one extra column. */
        private val ADD_PHOTOS = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE note ADD COLUMN photos TEXT NOT NULL DEFAULT ''")
        }
        /** The new layout: reminders become tasks, plus two new tables. Tasks from before keep their Start button and their energy. */
        private val ONE_TASK_LIST = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("remindAt INTEGER", "`repeat` TEXT NOT NULL DEFAULT 'NONE'", "remindedAt INTEGER", "snoozedUntil INTEGER", "timed INTEGER NOT NULL DEFAULT 1", "byMood INTEGER NOT NULL DEFAULT 1").forEach { db.execSQL("ALTER TABLE task ADD COLUMN $it") }
                db.execSQL("INSERT OR IGNORE INTO task (id, title, durationMin, energyNeeded, status, createdAt, remindAt, `repeat`, remindedAt, snoozedUntil, timed, byMood) " +
                    "SELECT id, title, 30, 'MEDIUM', CASE WHEN active = 1 OR snoozedUntil IS NOT NULL THEN 'OPEN' ELSE 'DONE' END, createdAt, `at`, `repeat`, lastSentAt, snoozedUntil, 0, 0 FROM reminder")
                db.execSQL("DROP TABLE reminder")
                db.execSQL("CREATE TABLE IF NOT EXISTS `feeling` (`id` TEXT NOT NULL, `at` INTEGER NOT NULL, `name` TEXT NOT NULL, `then` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feeling_at` ON `feeling` (`at`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `phone_day` (`day` TEXT NOT NULL, `hours` TEXT NOT NULL, PRIMARY KEY(`day`))")
            }
        }
        /** Goals: two new tables. */
        private val ADD_GOALS = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `why` TEXT NOT NULL, `kind` TEXT NOT NULL, `target` INTEGER NOT NULL, `unit` TEXT NOT NULL, `perWeek` INTEGER NOT NULL, " +
                    "`days` INTEGER NOT NULL, `weekly` INTEGER NOT NULL, `askAt` INTEGER, `askDay` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `endedAt` INTEGER, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `goal_entry` (`goalId` TEXT NOT NULL, `day` TEXT NOT NULL, `value` INTEGER NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`goalId`, `day`))")
            }
        }
        /** A colour and a picture for each goal. */
        private val GOAL_LOOK = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE goal ADD COLUMN color INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE goal ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE goal SET color = rowid % 8")
            }
        }
        val MIGRATIONS = arrayOf<Migration>(ADD_APP_DAY, ADD_HEALTH_DAY, ADD_VITALS, ADD_VOICE, ADD_NEAT, ADD_SUGGESTIONS, ADD_INSIGHT, ADD_PHOTOS, ONE_TASK_LIST, ADD_GOALS, GOAL_LOOK)

        fun open(context: Context, name: String = NAME): AppDatabase {
            System.loadLibrary("sqlcipher")
            val key = DatabaseKey.loadOrCreate(context, context.getDatabasePath(name))
            return Room.databaseBuilder(context, AppDatabase::class.java, name)
                .openHelperFactory(SupportOpenHelperFactory(key))
                .addMigrations(*MIGRATIONS)
                .build()
        }
    }
}
