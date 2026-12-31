package com.startline.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

class Db(context: Context) : SQLiteOpenHelper(context, "startline.db", null, 12) {

    init {
        // WAL: чтение не блокируется записью во время синхронизации и пересборки плана.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE users(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                email TEXT NOT NULL UNIQUE,
                password_hash TEXT NOT NULL,
                salt TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                remote_id TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE profiles(
                user_id INTEGER PRIMARY KEY,
                name TEXT,
                height_cm INTEGER,
                weight_kg REAL,
                age INTEGER,
                sex TEXT,
                hr_max_run INTEGER,
                hr_max_bike INTEGER,
                hr_rest INTEGER,
                lthr_run INTEGER,
                lthr_bike INTEGER,
                threshold_pace_sec INTEGER,
                ftp_watts INTEGER,
                intervals_id TEXT,
                intervals_key TEXT,
                training_days INTEGER NOT NULL DEFAULT 6,
                long_run_day INTEGER NOT NULL DEFAULT 6,
                high_intensity_day INTEGER NOT NULL DEFAULT 2,
                strength_day INTEGER NOT NULL DEFAULT 4,
                strength_every_weeks INTEGER NOT NULL DEFAULT 1,
                ai_base_url TEXT,
                ai_model TEXT,
                ai_key TEXT,
                updated_at INTEGER,
                ai_anonymize INTEGER NOT NULL DEFAULT 1,
                periodization TEXT NOT NULL DEFAULT 'VOLUME_FIRST',
                load_weeks_before_unload INTEGER NOT NULL DEFAULT 3,
                bike_days_mask INTEGER NOT NULL DEFAULT 0,
                run_days_mask INTEGER NOT NULL DEFAULT 0,
                wave_anchor_day INTEGER NOT NULL DEFAULT 0,
                taper_pcts TEXT NOT NULL DEFAULT '80,60,40,30'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE activities(
                id TEXT NOT NULL,
                user_id INTEGER NOT NULL,
                sport TEXT NOT NULL,
                name TEXT,
                date TEXT NOT NULL,
                start_local TEXT,
                start_epoch INTEGER,
                distance_m REAL,
                moving_sec INTEGER,
                elapsed_sec INTEGER,
                load REAL,
                avg_hr INTEGER,
                max_hr INTEGER,
                avg_speed REAL,
                elevation_m REAL,
                calories INTEGER,
                avg_power INTEGER,
                norm_power INTEGER,
                ctl REAL,
                atl REAL,
                is_race INTEGER NOT NULL DEFAULT 0,
                source TEXT NOT NULL DEFAULT 'intervals',
                rpe INTEGER,
                is_trainer INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(user_id, id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_activities_user_date ON activities(user_id, date)")
        db.execSQL(
            """
            CREATE TABLE race_overrides(
                user_id INTEGER NOT NULL,
                activity_id TEXT NOT NULL,
                is_race INTEGER NOT NULL,
                PRIMARY KEY(user_id, activity_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE app_meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL(
            """
            CREATE TABLE activity_intervals(
                user_id INTEGER NOT NULL,
                activity_id TEXT NOT NULL,
                reps INTEGER NOT NULL,
                rep_sec INTEGER NOT NULL,
                pace_sec REAL,
                avg_hr INTEGER,
                label TEXT NOT NULL DEFAULT '',
                warmup_sec INTEGER NOT NULL DEFAULT 0,
                cooldown_sec INTEGER NOT NULL DEFAULT 0,
                rest_count INTEGER NOT NULL DEFAULT 0,
                rest_sec INTEGER NOT NULL DEFAULT 0,
                structured INTEGER NOT NULL DEFAULT 0,
                analysis_version INTEGER NOT NULL DEFAULT 2,
                PRIMARY KEY(user_id, activity_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE calc_overrides(
                user_id INTEGER NOT NULL,
                activity_id TEXT NOT NULL,
                included INTEGER NOT NULL,
                PRIMARY KEY(user_id, activity_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE wellness(
                user_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                ctl REAL,
                atl REAL,
                ramp_rate REAL,
                resting_hr INTEGER,
                weight_kg REAL,
                sleep_secs INTEGER,
                sleep_score REAL,
                PRIMARY KEY(user_id, date)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE races(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL,
                sport TEXT NOT NULL,
                name TEXT NOT NULL,
                date TEXT NOT NULL,
                priority TEXT NOT NULL,
                distance_km REAL,
                target_sec INTEGER,
                notes TEXT,
                taper_disabled INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE workouts(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL,
                sport TEXT NOT NULL,
                date TEXT NOT NULL,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT,
                duration_min INTEGER,
                target TEXT,
                load REAL,
                phase TEXT,
                reps INTEGER NOT NULL DEFAULT 0,
                rep_sec INTEGER NOT NULL DEFAULT 0,
                rest_sec INTEGER NOT NULL DEFAULT 0,
                zone_index INTEGER NOT NULL DEFAULT 0,
                rescheduled_from_id INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_workouts_user_date ON workouts(user_id, date)")
        db.execSQL(
            """
            CREATE TABLE workout_outcomes(
                user_id INTEGER NOT NULL,
                workout_id INTEGER NOT NULL,
                reason TEXT NOT NULL,
                action TEXT NOT NULL,
                moved_to TEXT,
                created_at INTEGER NOT NULL,
                PRIMARY KEY(user_id, workout_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE ai_analysis(
                user_id INTEGER PRIMARY KEY,
                created_at INTEGER NOT NULL,
                content TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE hidden_activities(
                user_id INTEGER NOT NULL,
                activity_id TEXT NOT NULL,
                PRIMARY KEY(user_id, activity_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE rpe_overrides(
                user_id INTEGER NOT NULL,
                activity_id TEXT NOT NULL,
                rpe INTEGER NOT NULL,
                PRIMARY KEY(user_id, activity_id)
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE profiles ADD COLUMN training_days INTEGER NOT NULL DEFAULT 6")
            db.execSQL("ALTER TABLE profiles ADD COLUMN long_run_day INTEGER NOT NULL DEFAULT 6")
            db.execSQL("ALTER TABLE profiles ADD COLUMN high_intensity_day INTEGER NOT NULL DEFAULT 2")
            db.execSQL("ALTER TABLE profiles ADD COLUMN strength_day INTEGER NOT NULL DEFAULT 4")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE activities ADD COLUMN is_race INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE activities ADD COLUMN source TEXT NOT NULL DEFAULT 'intervals'")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE profiles ADD COLUMN strength_every_weeks INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE profiles ADD COLUMN ai_anonymize INTEGER NOT NULL DEFAULT 1")
            // Существующие аккаунты считаем подтверждёнными, новые создаются с флагом 0.
            db.execSQL("ALTER TABLE users ADD COLUMN email_verified INTEGER NOT NULL DEFAULT 1")
            db.execSQL(
                """
                CREATE TABLE email_codes(
                    email TEXT PRIMARY KEY,
                    purpose TEXT NOT NULL,
                    code_hash TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    sent_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE race_overrides(
                    user_id INTEGER NOT NULL,
                    activity_id TEXT NOT NULL,
                    is_race INTEGER NOT NULL,
                    PRIMARY KEY(user_id, activity_id)
                )
                """.trimIndent()
            )
            // Активности: ключ (user_id, id), чтобы одинаковые id из разных источников
            // или аккаунтов не перезаписывали друг друга.
            db.execSQL(
                """
                CREATE TABLE activities_new(
                    id TEXT NOT NULL,
                    user_id INTEGER NOT NULL,
                    sport TEXT NOT NULL,
                    name TEXT,
                    date TEXT NOT NULL,
                    start_local TEXT,
                    start_epoch INTEGER,
                    distance_m REAL,
                    moving_sec INTEGER,
                    elapsed_sec INTEGER,
                    load REAL,
                    avg_hr INTEGER,
                    max_hr INTEGER,
                    avg_speed REAL,
                    elevation_m REAL,
                    calories INTEGER,
                    avg_power INTEGER,
                    norm_power INTEGER,
                    ctl REAL,
                    atl REAL,
                    is_race INTEGER NOT NULL DEFAULT 0,
                    source TEXT NOT NULL DEFAULT 'intervals',
                    PRIMARY KEY(user_id, id)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO activities_new(
                    id, user_id, sport, name, date, start_local, start_epoch, distance_m, moving_sec,
                    elapsed_sec, load, avg_hr, max_hr, avg_speed, elevation_m, calories, avg_power,
                    norm_power, ctl, atl, is_race, source
                )
                SELECT id, user_id, sport, name, date, start_local, start_epoch, distance_m, moving_sec,
                    elapsed_sec, load, avg_hr, max_hr, avg_speed, elevation_m, calories, avg_power,
                    norm_power, ctl, atl, is_race, source
                FROM activities
                """.trimIndent()
            )
            db.execSQL("DROP TABLE activities")
            db.execSQL("ALTER TABLE activities_new RENAME TO activities")
            db.execSQL("CREATE INDEX idx_activities_user_date ON activities(user_id, date)")
        }
        if (oldVersion < 6) {
            // Аккаунты теперь в Supabase Auth; локальная таблица users связывает данные по email/remote_id.
            db.execSQL("ALTER TABLE users ADD COLUMN remote_id TEXT")
            db.execSQL("DROP TABLE IF EXISTS email_codes")
            db.execSQL("ALTER TABLE profiles ADD COLUMN periodization TEXT NOT NULL DEFAULT 'VOLUME_FIRST'")
            db.execSQL("ALTER TABLE profiles ADD COLUMN load_weeks_before_unload INTEGER NOT NULL DEFAULT 3")
            db.execSQL("ALTER TABLE profiles ADD COLUMN bike_days_mask INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE profiles ADD COLUMN wave_anchor_day INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workouts ADD COLUMN reps INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workouts ADD COLUMN rep_sec INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workouts ADD COLUMN rest_sec INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workouts ADD COLUMN zone_index INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE activities ADD COLUMN rpe INTEGER")
            db.execSQL(
                """
                CREATE TABLE activity_intervals(
                    user_id INTEGER NOT NULL,
                    activity_id TEXT NOT NULL,
                    reps INTEGER NOT NULL,
                    rep_sec INTEGER NOT NULL,
                    pace_sec REAL,
                    avg_hr INTEGER,
                    label TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY(user_id, activity_id)
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN warmup_sec INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN cooldown_sec INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN rest_count INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN rest_sec INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN structured INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                CREATE TABLE calc_overrides(
                    user_id INTEGER NOT NULL,
                    activity_id TEXT NOT NULL,
                    included INTEGER NOT NULL,
                    PRIMARY KEY(user_id, activity_id)
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 9) {
            // Версия разбора: старые сводки (v1) перезагружаются при следующей синхронизации.
            db.execSQL("ALTER TABLE activity_intervals ADD COLUMN analysis_version INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 10) {
            // Тренажёр (trainer intervals.icu) — отдельное поле; гонка определяется только по race/sub_type.
            db.execSQL("ALTER TABLE activities ADD COLUMN is_trainer INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE IF NOT EXISTS app_meta(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            // После обновления один раз перечитываем год активностей из API, чтобы исправить
            // старые автоматические отметки «гонка» по названию (Вирт. забег и т. п.).
            db.execSQL("INSERT OR IGNORE INTO app_meta(key, value) VALUES('resync_after_v10', '1')")
        }
        if (oldVersion < 11) {
            // Дни беговых тренировок и решения по пропущенным тренировкам (перенос/игнорирование).
            db.execSQL("ALTER TABLE profiles ADD COLUMN run_days_mask INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workouts ADD COLUMN rescheduled_from_id INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                CREATE TABLE workout_outcomes(
                    user_id INTEGER NOT NULL,
                    workout_id INTEGER NOT NULL,
                    reason TEXT NOT NULL,
                    action TEXT NOT NULL,
                    moved_to TEXT,
                    created_at INTEGER NOT NULL,
                    PRIMARY KEY(user_id, workout_id)
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 12) {
            // Настройки тейпера, отключение тейпера у старта, ручной RPE и локально скрытые активности.
            db.execSQL("ALTER TABLE profiles ADD COLUMN taper_pcts TEXT NOT NULL DEFAULT '80,60,40,30'")
            db.execSQL("ALTER TABLE races ADD COLUMN taper_disabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS hidden_activities(
                    user_id INTEGER NOT NULL,
                    activity_id TEXT NOT NULL,
                    PRIMARY KEY(user_id, activity_id)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS rpe_overrides(
                    user_id INTEGER NOT NULL,
                    activity_id TEXT NOT NULL,
                    rpe INTEGER NOT NULL,
                    PRIMARY KEY(user_id, activity_id)
                )
                """.trimIndent()
            )
        }
    }

    // ---------- users ----------

    fun createUser(email: String, hash: String, salt: String, remoteId: String? = null): User? {
        val values = ContentValues().apply {
            put("email", email)
            put("password_hash", hash)
            put("salt", salt)
            put("created_at", System.currentTimeMillis())
            if (remoteId != null) put("remote_id", remoteId)
        }
        val id = writableDatabase.insert("users", null, values)
        return if (id > 0) User(id, email) else null
    }

    fun findUser(email: String): UserRecord? {
        readableDatabase.query(
            "users", arrayOf("id", "email", "password_hash", "salt"),
            "email = ?", arrayOf(email), null, null, null
        ).use { c ->
            if (!c.moveToFirst()) return null
            return UserRecord(
                user = User(c.getLong(0), c.getString(1)),
                passwordHash = c.getString(2) ?: "",
                salt = c.getString(3) ?: "",
            )
        }
    }

    fun userById(id: Long): User? {
        readableDatabase.query(
            "users", arrayOf("id", "email"), "id = ?", arrayOf(id.toString()), null, null, null
        ).use { c ->
            if (!c.moveToFirst()) return null
            return User(c.getLong(0), c.getString(1))
        }
    }

    fun updateUserPassword(userId: Long, encodedHash: String, salt: String = "") {
        val values = ContentValues().apply {
            put("password_hash", encodedHash)
            put("salt", salt)
        }
        writableDatabase.update("users", values, "id = ?", arrayOf(userId.toString()))
    }

    /** Связывает локальный профиль/данные с пользователем Supabase Auth. */
    fun setRemoteId(userId: Long, remoteId: String) {
        val values = ContentValues().apply { put("remote_id", remoteId) }
        writableDatabase.update("users", values, "id = ?", arrayOf(userId.toString()))
    }

    // ---------- profile ----------

    fun profile(userId: Long): Profile? {
        readableDatabase.query("profiles", null, "user_id = ?", arrayOf(userId.toString()), null, null, null)
            .use { c ->
                if (!c.moveToFirst()) return null
                return Profile(
                    userId = userId,
                    name = c.str("name") ?: "",
                    heightCm = c.intOrNull("height_cm"),
                    weightKg = c.doubleOrNull("weight_kg"),
                    age = c.intOrNull("age"),
                    sex = c.str("sex") ?: "M",
                    hrMaxRun = c.intOrNull("hr_max_run"),
                    hrMaxBike = c.intOrNull("hr_max_bike"),
                    hrRest = c.intOrNull("hr_rest"),
                    lthrRun = c.intOrNull("lthr_run"),
                    lthrBike = c.intOrNull("lthr_bike"),
                    thresholdPaceSec = c.intOrNull("threshold_pace_sec"),
                    ftpWatts = c.intOrNull("ftp_watts"),
                    intervalsId = c.str("intervals_id") ?: "0",
                    intervalsKey = c.str("intervals_key") ?: "",
                    trainingDays = (c.intOrNull("training_days") ?: 6).coerceIn(1, 7),
                    longRunDay = (c.intOrNull("long_run_day") ?: 6).coerceIn(1, 7),
                    highIntensityDay = (c.intOrNull("high_intensity_day") ?: 2).coerceIn(1, 7),
                    strengthDay = (c.intOrNull("strength_day") ?: 4).coerceIn(1, 7),
                    strengthEveryWeeks = (c.intOrNull("strength_every_weeks") ?: 1).coerceIn(1, 4),
                    aiBaseUrl = c.str("ai_base_url") ?: "https://openrouter.ai/api/v1",
                    aiModel = c.str("ai_model") ?: "deepseek/deepseek-chat-v3-0324:free",
                    aiKey = c.str("ai_key") ?: "",
                    aiAnonymize = (c.intOrNull("ai_anonymize") ?: 1) == 1,
                    periodization = c.str("periodization") ?: "VOLUME_FIRST",
                    loadWeeksBeforeUnload = (c.intOrNull("load_weeks_before_unload") ?: 3).coerceIn(1, 4),
                    bikeDaysMask = (c.intOrNull("bike_days_mask") ?: 0) and 0x7F,
                    runDaysMask = (c.intOrNull("run_days_mask") ?: 0) and 0x7F,
                    waveAnchorEpochDay = c.longOrZero("wave_anchor_day"),
                    taperPcts = formatTaperPcts(parseTaperPcts(c.str("taper_pcts"))),
                )
            }
    }

    fun saveProfile(p: Profile) {
        val values = ContentValues().apply {
            put("user_id", p.userId)
            put("name", p.name)
            put("height_cm", p.heightCm)
            put("weight_kg", p.weightKg)
            put("age", p.age)
            put("sex", p.sex)
            put("hr_max_run", p.hrMaxRun)
            put("hr_max_bike", p.hrMaxBike)
            put("hr_rest", p.hrRest)
            put("lthr_run", p.lthrRun)
            put("lthr_bike", p.lthrBike)
            put("threshold_pace_sec", p.thresholdPaceSec)
            put("ftp_watts", p.ftpWatts)
            put("intervals_id", p.intervalsId)
            put("intervals_key", p.intervalsKey)
            put("training_days", p.trainingDays.coerceIn(1, 7))
            put("long_run_day", p.longRunDay.coerceIn(1, 7))
            put("high_intensity_day", p.highIntensityDay.coerceIn(1, 7))
            put("strength_day", p.strengthDay.coerceIn(1, 7))
            put("strength_every_weeks", p.strengthEveryWeeks.coerceIn(1, 4))
            put("ai_base_url", p.aiBaseUrl)
            put("ai_model", p.aiModel)
            put("ai_key", p.aiKey)
            put("ai_anonymize", if (p.aiAnonymize) 1 else 0)
            put("periodization", p.periodization)
            put("load_weeks_before_unload", p.loadWeeksBeforeUnload.coerceIn(1, 4))
            put("bike_days_mask", p.bikeDaysMask and 0x7F)
            put("run_days_mask", p.runDaysMask and 0x7F)
            put("wave_anchor_day", p.waveAnchorEpochDay)
            put("taper_pcts", formatTaperPcts(parseTaperPcts(p.taperPcts)))
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("profiles", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- activities ----------

    private val activityColumns = arrayOf(
        "id", "user_id", "sport", "name", "date", "start_local", "start_epoch",
        "distance_m", "moving_sec", "elapsed_sec", "load", "avg_hr", "max_hr", "avg_speed",
        "elevation_m", "calories", "avg_power", "norm_power", "ctl", "atl", "is_race", "source", "rpe",
        "is_trainer",
    )

    fun upsertActivities(activities: List<Activity>) {
        if (activities.isEmpty()) return
        val db = writableDatabase
        val hiddenByUser = activities.map { it.userId }.distinct().associateWith { hiddenActivities(it) }
        db.beginTransaction()
        try {
            for (a in activities) {
                // Локально скрытые пользователем активности не возвращаем из синхронизации.
                if (a.id in hiddenByUser[a.userId].orEmpty()) continue
                db.insertWithOnConflict("activities", null, activityValues(a), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Активности, скрытые пользователем кнопкой «Удалить» (не показываются и не возвращаются синком). */
    fun hiddenActivities(userId: Long): Set<String> {
        val result = HashSet<String>()
        readableDatabase.query(
            "hidden_activities", arrayOf("activity_id"), "user_id = ?", arrayOf(userId.toString()),
            null, null, null,
        ).use { c ->
            while (c.moveToNext()) c.getString(0)?.let { result.add(it) }
        }
        return result
    }

    fun isHidden(userId: Long, activityId: String): Boolean {
        var found = false
        readableDatabase.rawQuery(
            "SELECT 1 FROM hidden_activities WHERE user_id = ? AND activity_id = ? LIMIT 1",
            arrayOf(userId.toString(), activityId),
        ).use { c -> found = c.moveToFirst() }
        return found
    }

    /**
     * Локальное удаление активности: запоминаем id как скрытый (чтобы синхронизация не вернула
     * тренировку) и удаляем её данные и ручные переопределения. intervals.icu не меняется.
     */
    fun hideActivity(userId: Long, activityId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("user_id", userId)
                put("activity_id", activityId)
            }
            db.insertWithOnConflict("hidden_activities", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("activities", "user_id = ? AND id = ?", arrayOf(userId.toString(), activityId))
            db.delete("activity_intervals", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), activityId))
            db.delete("race_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), activityId))
            db.delete("calc_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), activityId))
            db.delete("rpe_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), activityId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Ручной RPE (1–10); null — вернуть значение из intervals.icu. */
    fun setRpeOverride(userId: Long, activityId: String, rpe: Int?) {
        if (rpe == null) {
            writableDatabase.delete(
                "rpe_overrides", "user_id = ? AND activity_id = ?",
                arrayOf(userId.toString(), activityId),
            )
            return
        }
        val values = ContentValues().apply {
            put("user_id", userId)
            put("activity_id", activityId)
            put("rpe", rpe.coerceIn(1, 10))
        }
        writableDatabase.insertWithOnConflict("rpe_overrides", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun rpeOverrides(userId: Long): Map<String, Int> {
        val map = HashMap<String, Int>()
        readableDatabase.query(
            "rpe_overrides", arrayOf("activity_id", "rpe"), "user_id = ?", arrayOf(userId.toString()),
            null, null, null,
        ).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1)
        }
        return map
    }

    /**
     * Удаляет локальные активности intervals.icu за окно синхронизации [from..to], которых нет
     * в свежем ответе API (тренировки, удалённые в intervals.icu). Ручные/часовые активности
     * (source != 'intervals') не трогаем.
     */
    fun pruneIntervalsActivities(
        userId: Long,
        from: LocalDate,
        to: LocalDate,
        fetchedIds: Set<String>,
    ): Int {
        val db = writableDatabase
        val stale = ArrayList<String>()
        db.query(
            "activities", arrayOf("id"),
            "user_id = ? AND source = 'intervals' AND date >= ? AND date <= ?",
            arrayOf(userId.toString(), from.toString(), to.toString()),
            null, null, null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                if (id !in fetchedIds) stale.add(id)
            }
        }
        if (stale.isEmpty()) return 0
        db.beginTransaction()
        try {
            for (id in stale) {
                db.delete("activities", "user_id = ? AND id = ?", arrayOf(userId.toString(), id))
                db.delete("activity_intervals", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
                db.delete("race_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
                db.delete("calc_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
                db.delete("rpe_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return stale.size
    }

    private fun activityValues(a: Activity): ContentValues = ContentValues().apply {
        put("id", a.id)
        put("user_id", a.userId)
        put("sport", a.sport.key)
        put("name", a.name)
        put("date", a.date.toString())
        put("start_local", a.startLocal)
        put("start_epoch", a.startEpoch)
        put("distance_m", a.distanceM)
        put("moving_sec", a.movingSec)
        put("elapsed_sec", a.elapsedSec)
        put("load", a.load)
        put("avg_hr", a.avgHr)
        put("max_hr", a.maxHr)
        put("avg_speed", a.avgSpeed)
        put("elevation_m", a.elevationM)
        put("calories", a.calories)
        put("avg_power", a.avgPower)
        put("norm_power", a.normPower)
        put("ctl", a.ctl)
        put("atl", a.atl)
        put("is_race", if (a.isRace) 1 else 0)
        put("source", a.source)
        put("rpe", a.rpe)
        put("is_trainer", if (a.isTrainer) 1 else 0)
    }

    fun activities(userId: Long, sport: Sport? = null, limit: Int = 400): List<Activity> {
        val where = if (sport == null) "user_id = ?" else "user_id = ? AND sport = ?"
        val args = if (sport == null) arrayOf(userId.toString()) else arrayOf(userId.toString(), sport.key)
        val overrides = raceOverrides(userId)
        val calc = calcOverrides(userId)
        val intervals = activityIntervals(userId)
        val hidden = hiddenActivities(userId)
        val rpeOverrides = rpeOverrides(userId)
        val result = ArrayList<Activity>()
        readableDatabase.query(
            "activities", activityColumns, where, args, null, null, "date DESC, start_epoch DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                if (id in hidden) continue
                readActivity(c, userId, overrides, calc, intervals, rpeOverrides)?.let { result.add(it) }
            }
        }
        return result
    }

    /** Точечное чтение одной активности по составному ключу, без выгрузки списка. */
    fun activity(userId: Long, id: String): Activity? {
        if (isHidden(userId, id)) return null
        val intervals = activityIntervals(userId, id)
        readableDatabase.query(
            "activities", activityColumns, "id = ? AND user_id = ?", arrayOf(id, userId.toString()),
            null, null, null, "1"
        ).use { c ->
            if (!c.moveToFirst()) return null
            return readActivity(
                c, userId, raceOverrides(userId), calcOverrides(userId), intervals, rpeOverrides(userId),
            )
        }
    }

    private fun readActivity(
        c: android.database.Cursor,
        userId: Long,
        overrides: Map<String, Boolean>,
        calcOverrides: Map<String, Boolean>,
        intervals: Map<String, ActivityIntervals>,
        rpeOverrides: Map<String, Int>,
    ): Activity? {
        val id = c.getString(0) ?: return null
        val sportValue = Sport.fromKey(c.getString(2)) ?: return null
        return Activity(
            id = id,
            userId = userId,
            sport = sportValue,
            name = c.getString(3) ?: "",
            date = LocalDate.parse(c.getString(4)),
            startLocal = c.getString(5) ?: "",
            startEpoch = if (c.isNull(6)) 0L else c.getLong(6),
            distanceM = if (c.isNull(7)) 0.0 else c.getDouble(7),
            movingSec = if (c.isNull(8)) 0 else c.getInt(8),
            elapsedSec = if (c.isNull(9)) 0 else c.getInt(9),
            load = if (c.isNull(10)) 0.0 else c.getDouble(10),
            avgHr = if (c.isNull(11)) null else c.getInt(11),
            maxHr = if (c.isNull(12)) null else c.getInt(12),
            avgSpeed = if (c.isNull(13)) null else c.getDouble(13),
            elevationM = if (c.isNull(14)) null else c.getDouble(14),
            calories = if (c.isNull(15)) null else c.getInt(15),
            avgPower = if (c.isNull(16)) null else c.getInt(16),
            normPower = if (c.isNull(17)) null else c.getInt(17),
            ctl = if (c.isNull(18)) null else c.getDouble(18),
            atl = if (c.isNull(19)) null else c.getDouble(19),
            isRace = overrides[id] ?: (c.getInt(20) == 1),
            source = c.getString(21) ?: "intervals",
            rpe = rpeOverrides[id] ?: if (c.isNull(22)) null else c.getInt(22),
            intervals = intervals[id],
            includeInCalc = calcOverrides[id] ?: false,
            isTrainer = c.getInt(23) == 1,
            rpeManual = id in rpeOverrides,
        )
    }

    /** Нужна ли одноразовая полная синхронизация после обновления схемы v10. */
    fun resyncAfterV10Needed(): Boolean {
        var needed = false
        readableDatabase.rawQuery(
            "SELECT 1 FROM app_meta WHERE key = 'resync_after_v10' LIMIT 1", null
        ).use { c -> needed = c.moveToFirst() }
        return needed
    }

    fun clearResyncAfterV10() {
        writableDatabase.delete("app_meta", "key = ?", arrayOf("resync_after_v10"))
    }

    /** Сводки рабочих отрезков по активностям пользователя (ключ — id активности). */
    fun activityIntervals(userId: Long, activityId: String? = null): Map<String, ActivityIntervals> {
        val map = HashMap<String, ActivityIntervals>()
        val where = if (activityId == null) "user_id = ?" else "user_id = ? AND activity_id = ?"
        val args = if (activityId == null) arrayOf(userId.toString()) else arrayOf(userId.toString(), activityId)
        readableDatabase.query(
            "activity_intervals",
            arrayOf(
                "activity_id", "reps", "rep_sec", "pace_sec", "avg_hr", "label",
                "warmup_sec", "cooldown_sec", "rest_count", "rest_sec", "structured", "analysis_version",
            ),
            where, args, null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                map[id] = ActivityIntervals(
                    reps = c.getInt(1),
                    repSec = c.getInt(2),
                    paceSec = if (c.isNull(3)) null else c.getDouble(3),
                    avgHr = if (c.isNull(4)) null else c.getInt(4),
                    label = c.getString(5) ?: "",
                    warmupSec = c.getInt(6),
                    cooldownSec = c.getInt(7),
                    restCount = c.getInt(8),
                    restSec = c.getInt(9),
                    structured = c.getInt(10) == 1,
                    analysisVersion = c.getInt(11),
                )
            }
        }
        return map
    }

    fun saveActivityIntervals(userId: Long, items: Map<String, ActivityIntervals>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((activityId, value) in items) {
                val values = ContentValues().apply {
                    put("user_id", userId)
                    put("activity_id", activityId)
                    put("reps", value.reps)
                    put("rep_sec", value.repSec)
                    put("pace_sec", value.paceSec)
                    put("avg_hr", value.avgHr)
                    put("label", value.label)
                    put("warmup_sec", value.warmupSec)
                    put("cooldown_sec", value.cooldownSec)
                    put("rest_count", value.restCount)
                    put("rest_sec", value.restSec)
                    put("structured", if (value.structured) 1 else 0)
                    put("analysis_version", 2)
                }
                db.insertWithOnConflict("activity_intervals", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun calcOverrides(userId: Long): Map<String, Boolean> {
        val map = HashMap<String, Boolean>()
        readableDatabase.query(
            "calc_overrides", arrayOf("activity_id", "included"), "user_id = ?", arrayOf(userId.toString()),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1) == 1
        }
        return map
    }

    /** Ручная галочка «Учитывать в расчётах» (глубокий разбор тренировки). */
    fun setCalcOverride(userId: Long, activityId: String, included: Boolean) {
        if (!included) {
            writableDatabase.delete(
                "calc_overrides", "user_id = ? AND activity_id = ?",
                arrayOf(userId.toString(), activityId),
            )
            return
        }
        val values = ContentValues().apply {
            put("user_id", userId)
            put("activity_id", activityId)
            put("included", 1)
        }
        writableDatabase.insertWithOnConflict("calc_overrides", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Для тестов и миграций: версия схемы БД. */
    fun schemaVersion(): Int = readableDatabase.version

    private fun raceOverrides(userId: Long): Map<String, Boolean> {
        val map = HashMap<String, Boolean>()
        readableDatabase.query(
            "race_overrides", arrayOf("activity_id", "is_race"), "user_id = ?", arrayOf(userId.toString()),
            null, null, null
        ).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1) == 1
        }
        return map
    }

    /** Ручная отметка «гонка»: true/false — переопределяет эвристику, null — вернуть автоопределение. */
    fun setRaceOverride(userId: Long, activityId: String, isRace: Boolean?) {
        if (isRace == null) {
            writableDatabase.delete(
                "race_overrides", "user_id = ? AND activity_id = ?",
                arrayOf(userId.toString(), activityId),
            )
        } else {
            val values = ContentValues().apply {
                put("user_id", userId)
                put("activity_id", activityId)
                put("is_race", if (isRace) 1 else 0)
            }
            writableDatabase.insertWithOnConflict(
                "race_overrides", null, values, SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    /**
     * Убирает локальные дубли активностей intervals.icu, у которых то же время старта
     * (start_epoch), что у актуальной активности из свежего ответа API, но другой id.
     * Так после объединения/переименования тренировки на intervals.icu (например, UPLOAD
     * вместо старого HUAWEI-дубля «Morning Бег») в списке остаётся только актуальная запись.
     * Активности без пары по времени старта не удаляются: API может скрывать валидные
     * HUAWEI-тренировки за STRAVA-заглушкой, которую клиент не сохраняет.
     */
    fun deleteDuplicateIntervalsActivities(userId: Long, fetched: List<Activity>): Int {
        if (fetched.isEmpty()) return 0
        val keepIds = fetched.map { it.id }.toSet()
        val fetchedStarts = fetched.filter { it.startEpoch > 0L }.map { it.startEpoch }.toSet()
        if (fetchedStarts.isEmpty()) return 0
        val db = writableDatabase
        val stale = ArrayList<String>()
        db.query(
            "activities", arrayOf("id", "start_epoch"),
            "user_id = ? AND source = 'intervals'",
            arrayOf(userId.toString()), null, null, null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val start = if (c.isNull(1)) 0L else c.getLong(1)
                if (id !in keepIds && start in fetchedStarts) stale.add(id)
            }
        }
        if (stale.isEmpty()) return 0
        db.beginTransaction()
        try {
            for (id in stale) {
                db.delete("activities", "user_id = ? AND id = ?", arrayOf(userId.toString(), id))
                db.delete("activity_intervals", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
                db.delete("race_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
                db.delete("calc_overrides", "user_id = ? AND activity_id = ?", arrayOf(userId.toString(), id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return stale.size
    }

    fun countActivities(userId: Long): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM activities WHERE user_id = ?", arrayOf(userId.toString())).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    // ---------- wellness ----------

    fun upsertWellness(days: List<WellnessDay>, userId: Long) {
        if (days.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (d in days) {
                val values = ContentValues().apply {
                    put("user_id", userId)
                    put("date", d.date.toString())
                    put("ctl", d.ctl)
                    put("atl", d.atl)
                    put("ramp_rate", d.rampRate)
                    put("resting_hr", d.restingHr)
                    put("weight_kg", d.weightKg)
                    put("sleep_secs", d.sleepSecs)
                    put("sleep_score", d.sleepScore)
                }
                db.insertWithOnConflict("wellness", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun wellness(userId: Long, limit: Int = 120): List<WellnessDay> {
        val result = ArrayList<WellnessDay>()
        readableDatabase.query(
            "wellness", null, "user_id = ?", arrayOf(userId.toString()), null, null, "date DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    WellnessDay(
                        date = LocalDate.parse(c.str("date")),
                        ctl = c.doubleOrNull("ctl"),
                        atl = c.doubleOrNull("atl"),
                        rampRate = c.doubleOrNull("ramp_rate"),
                        restingHr = c.intOrNull("resting_hr"),
                        weightKg = c.doubleOrNull("weight_kg"),
                        sleepSecs = c.intOrNull("sleep_secs"),
                        sleepScore = c.doubleOrNull("sleep_score"),
                    )
                )
            }
        }
        return result
    }

    // ---------- races ----------

    fun addRace(r: Race): Long {
        val values = ContentValues().apply {
            put("user_id", r.userId)
            put("sport", r.sport.key)
            put("name", r.name)
            put("date", r.date.toString())
            put("priority", r.priority.key)
            put("distance_km", r.distanceKm)
            put("target_sec", r.targetSec)
            put("notes", r.notes)
            put("taper_disabled", if (r.taperDisabled) 1 else 0)
        }
        return writableDatabase.insert("races", null, values)
    }

    fun updateRace(r: Race) {
        val values = ContentValues().apply {
            put("sport", r.sport.key)
            put("name", r.name)
            put("date", r.date.toString())
            put("priority", r.priority.key)
            put("distance_km", r.distanceKm)
            put("target_sec", r.targetSec)
            put("notes", r.notes)
            put("taper_disabled", if (r.taperDisabled) 1 else 0)
        }
        writableDatabase.update("races", values, "id = ? AND user_id = ?", arrayOf(r.id.toString(), r.userId.toString()))
    }

    /** Включает/отключает тейпер для конкретного старта. */
    fun setRaceTaperDisabled(userId: Long, raceId: Long, disabled: Boolean) {
        val values = ContentValues().apply { put("taper_disabled", if (disabled) 1 else 0) }
        writableDatabase.update(
            "races", values, "id = ? AND user_id = ?", arrayOf(raceId.toString(), userId.toString()),
        )
    }

    fun races(userId: Long): List<Race> {
        val result = ArrayList<Race>()
        readableDatabase.query("races", null, "user_id = ?", arrayOf(userId.toString()), null, null, "date ASC")
            .use { c ->
                while (c.moveToNext()) {
                    val sport = Sport.fromKey(c.str("sport")) ?: continue
                    result.add(
                        Race(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            userId = userId,
                            sport = sport,
                            name = c.str("name") ?: "",
                            date = LocalDate.parse(c.str("date")),
                            priority = RacePriority.fromKey(c.str("priority")),
                            distanceKm = c.doubleOrNull("distance_km"),
                            targetSec = c.intOrNull("target_sec"),
                            notes = c.str("notes") ?: "",
                            taperDisabled = c.intOrNull("taper_disabled") == 1,
                        )
                    )
                }
            }
        return result
    }

    fun deleteRace(userId: Long, id: Long) {
        writableDatabase.delete("races", "id = ? AND user_id = ?", arrayOf(id.toString(), userId.toString()))
    }

    // ---------- workouts ----------

    /**
     * Заменяет текущий и будущий план, сохраняя прошедшие тренировки как историю
     * «план ↔ факт» (нужна для адаптации следующих планов). История старше 60 дней удаляется.
     */
    fun replaceWorkouts(userId: Long, list: List<Workout>, today: LocalDate = LocalDate.now()) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("workouts", "user_id = ? AND date >= ?", arrayOf(userId.toString(), today.toString()))
            db.delete("workouts", "user_id = ? AND date < ?", arrayOf(userId.toString(), today.minusDays(60).toString()))
            for (w in list) {
                val values = ContentValues().apply {
                    put("user_id", userId)
                    put("sport", w.sport.key)
                    put("date", w.date.toString())
                    put("type", w.type)
                    put("title", w.title)
                    put("description", w.description)
                    put("duration_min", w.durationMin)
                    put("target", w.target)
                    put("load", w.load)
                    put("phase", w.phase)
                    put("reps", w.reps)
                    put("rep_sec", w.repSec)
                    put("rest_sec", w.restSec)
                    put("zone_index", w.zoneIndex)
                    put("rescheduled_from_id", w.rescheduledFromId)
                }
                db.insert("workouts", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun workouts(userId: Long): List<Workout> {
        val result = ArrayList<Workout>()
        readableDatabase.query(
            "workouts", null, "user_id = ?", arrayOf(userId.toString()), null, null, "date ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val sport = Sport.fromKey(c.str("sport")) ?: continue
                result.add(
                    Workout(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        userId = userId,
                        sport = sport,
                        date = LocalDate.parse(c.str("date")),
                        type = c.str("type") ?: "",
                        title = c.str("title") ?: "",
                        description = c.str("description") ?: "",
                        durationMin = c.intOrNull("duration_min") ?: 0,
                        target = c.str("target") ?: "",
                        load = c.doubleOrNull("load") ?: 0.0,
                        phase = c.str("phase") ?: "",
                        reps = c.intOrNull("reps") ?: 0,
                        repSec = c.intOrNull("rep_sec") ?: 0,
                        restSec = c.intOrNull("rest_sec") ?: 0,
                        zoneIndex = c.intOrNull("zone_index") ?: 0,
                        rescheduledFromId = c.longOrZero("rescheduled_from_id"),
                    )
                )
            }
        }
        return result
    }

    // ---------- решения по пропущенным тренировкам ----------

    fun workoutOutcomes(userId: Long): List<WorkoutOutcome> {
        val result = ArrayList<WorkoutOutcome>()
        readableDatabase.query(
            "workout_outcomes", null, "user_id = ?", arrayOf(userId.toString()),
            null, null, null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.longOrZero("workout_id")
                val reason = MissedReason.fromKey(c.str("reason")) ?: continue
                val action = MissedAction.fromKey(c.str("action")) ?: continue
                val moved = c.str("moved_to")?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                result.add(WorkoutOutcome(id, reason, action, moved))
            }
        }
        return result
    }

    fun saveWorkoutOutcome(userId: Long, outcome: WorkoutOutcome) {
        val values = ContentValues().apply {
            put("user_id", userId)
            put("workout_id", outcome.workoutId)
            put("reason", outcome.reason.key)
            put("action", outcome.action.key)
            put("moved_to", outcome.movedTo?.toString())
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "workout_outcomes", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun deleteWorkoutOutcome(userId: Long, workoutId: Long) {
        writableDatabase.delete(
            "workout_outcomes", "user_id = ? AND workout_id = ?",
            arrayOf(userId.toString(), workoutId.toString()),
        )
    }

    /** Удаляет созданные переносом копии тренировки (при отмене/изменении решения). */
    fun deleteRescheduledCopies(userId: Long, originalWorkoutId: Long) {
        writableDatabase.delete(
            "workouts", "user_id = ? AND rescheduled_from_id = ?",
            arrayOf(userId.toString(), originalWorkoutId.toString()),
        )
    }

    // ---------- AI ----------

    fun saveAnalysis(userId: Long, content: String) {
        val values = ContentValues().apply {
            put("user_id", userId)
            put("created_at", System.currentTimeMillis())
            put("content", content)
        }
        writableDatabase.insertWithOnConflict("ai_analysis", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun analysis(userId: Long): Pair<Long, String>? {
        readableDatabase.query(
            "ai_analysis", arrayOf("created_at", "content"), "user_id = ?", arrayOf(userId.toString()), null, null, null
        ).use { c ->
            if (!c.moveToFirst()) return null
            return c.getLong(0) to c.getString(1)
        }
    }

    // ---------- cursor helpers ----------

    private fun android.database.Cursor.str(name: String): String? {
        val i = getColumnIndexOrThrow(name)
        return if (isNull(i)) null else getString(i)
    }

    private fun android.database.Cursor.intOrNull(name: String): Int? {
        val i = getColumnIndexOrThrow(name)
        return if (isNull(i)) null else getInt(i)
    }

    private fun android.database.Cursor.longOrZero(name: String): Long {
        val i = getColumnIndexOrThrow(name)
        return if (isNull(i)) 0L else getLong(i)
    }

    private fun android.database.Cursor.doubleOrNull(name: String): Double? {
        val i = getColumnIndexOrThrow(name)
        return if (isNull(i)) null else getDouble(i)
    }
}
