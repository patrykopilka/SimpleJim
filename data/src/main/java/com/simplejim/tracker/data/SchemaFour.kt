package com.simplejim.tracker.data

import androidx.sqlite.db.SupportSQLiteDatabase

// Frozen DDL from the exported 4.json. Future schemas get separate migrations.
internal fun SupportSQLiteDatabase.createVersionFour() {
    execSQL(
        """CREATE TABLE `exercise` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `strength_key` TEXT NOT NULL,
           `catalog_key` TEXT, `kind` TEXT, `load_rule` TEXT, `unit_override` TEXT, `weight_step` INTEGER,
           `rest_seconds` INTEGER, `notes` TEXT, `archived` INTEGER NOT NULL, `created_at` INTEGER NOT NULL,
           `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, PRIMARY KEY(`id`))""",
    )
    execSQL("CREATE UNIQUE INDEX `index_exercise_strength_key` ON `exercise` (`strength_key`)")
    execSQL("CREATE UNIQUE INDEX `index_exercise_catalog_key` ON `exercise` (`catalog_key`)")
    execSQL("CREATE INDEX `index_exercise_name` ON `exercise` (`name`)")
    execSQL(
        """CREATE TABLE `exercise_alias` (`id` TEXT NOT NULL, `normalized_name` TEXT NOT NULL, `exercise_id` TEXT
           NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, PRIMARY
           KEY(`id`), FOREIGN KEY(`exercise_id`) REFERENCES `exercise`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
           )""",
    )
    execSQL(
        """CREATE UNIQUE INDEX `index_exercise_alias_normalized_name_exercise_id` ON `exercise_alias`
           (`normalized_name`, `exercise_id`)""",
    )
    execSQL("CREATE INDEX `index_exercise_alias_exercise_id` ON `exercise_alias` (`exercise_id`)")
    execSQL(
        """CREATE TABLE `workout` (`id` TEXT NOT NULL, `status` TEXT NOT NULL, `from_v3` INTEGER NOT NULL,
           `session_key` INTEGER, `saved_at` INTEGER, `performed_at` INTEGER, `local_date` TEXT, `zone` TEXT,
           `zone_inferred` INTEGER NOT NULL, `started_at` INTEGER, `ended_at` INTEGER, `name` TEXT, `notes` TEXT NOT
           NULL, `details_incomplete` INTEGER NOT NULL, `draft_slot` INTEGER, `draft_state` TEXT, `revision`
           INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, PRIMARY
           KEY(`id`))""",
    )
    execSQL("CREATE UNIQUE INDEX `index_workout_session_key` ON `workout` (`session_key`)")
    execSQL("CREATE UNIQUE INDEX `index_workout_draft_slot` ON `workout` (`draft_slot`)")
    execSQL(
        """CREATE INDEX `index_workout_status_deleted_at_performed_at_session_key` ON `workout` (`status`,
           `deleted_at`, `performed_at`, `session_key`)""",
    )
    execSQL("CREATE INDEX `index_workout_local_date` ON `workout` (`local_date`)")
    execSQL(
        """CREATE TABLE `workout_exercise` (`id` TEXT NOT NULL, `workout_id` TEXT NOT NULL, `exercise_id` TEXT,
           `position` INTEGER NOT NULL, `original_position` INTEGER, `draft_exercise_key` INTEGER, `recorded_name`
           TEXT NOT NULL, `apply_name_merges` INTEGER NOT NULL, `legacy_paused_bench` INTEGER NOT NULL,
           `superset_key` TEXT, `notes` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL,
           `deleted_at` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`exercise_id`) REFERENCES `exercise`(`id`) ON UPDATE
           NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`workout_id`) REFERENCES `workout`(`id`) ON UPDATE NO ACTION
           ON DELETE RESTRICT )""",
    )
    execSQL(
        """CREATE INDEX `index_workout_exercise_workout_id_position_id` ON `workout_exercise` (`workout_id`,
           `position`, `id`)""",
    )
    execSQL("CREATE INDEX `index_workout_exercise_exercise_id` ON `workout_exercise` (`exercise_id`)")
    execSQL(
        """CREATE TABLE `set_entry` (`id` TEXT NOT NULL, `workout_exercise_id` TEXT NOT NULL, `position` INTEGER NOT
           NULL, `original_position` INTEGER, `draft_set_key` TEXT, `load_thousandths` INTEGER, `load_exact_text`
           TEXT, `load_unit` TEXT, `raw_load` TEXT, `raw_reps` TEXT, `reps` INTEGER, `load_kind` TEXT, `duration_s`
           INTEGER, `side` TEXT, `warm_up` INTEGER NOT NULL, `reps_left` INTEGER, `done` INTEGER NOT NULL, `note`
           TEXT, `technique_ok` INTEGER, `to_failure` INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER
           NOT NULL, `deleted_at` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`workout_exercise_id`) REFERENCES
           `workout_exercise`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )""",
    )
    execSQL(
        """CREATE INDEX `index_set_entry_workout_exercise_id_position_id` ON `set_entry` (`workout_exercise_id`,
           `position`, `id`)""",
    )
    execSQL(
        """CREATE TABLE `cardio_entry` (`id` TEXT NOT NULL, `entry_key` TEXT NOT NULL, `from_v3` INTEGER NOT NULL,
           `recorded_at` INTEGER NOT NULL, `kind` TEXT NOT NULL, `duration_seconds` INTEGER NOT NULL,
           `distance_thousandths` INTEGER, `distance_unit` TEXT, `incline_thousandths` INTEGER, `floor_thousandths`
           INTEGER, `level_thousandths` INTEGER, `local_date` TEXT NOT NULL, `zone` TEXT NOT NULL, `zone_inferred`
           INTEGER NOT NULL, `notes` TEXT, `counts` INTEGER NOT NULL, `confirmed` INTEGER NOT NULL, `all_out`
           INTEGER NOT NULL, `source` TEXT NOT NULL, `source_key` TEXT, `details_incomplete` INTEGER NOT NULL,
           `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, PRIMARY KEY(`id`))""",
    )
    execSQL("CREATE UNIQUE INDEX `index_cardio_entry_entry_key` ON `cardio_entry` (`entry_key`)")
    execSQL("CREATE INDEX `index_cardio_entry_recorded_at_entry_key` ON `cardio_entry` (`recorded_at`, `entry_key`)")
    execSQL("CREATE INDEX `index_cardio_entry_local_date` ON `cardio_entry` (`local_date`)")
    execSQL(
        """CREATE TABLE `legacy_unreadable` (`id` TEXT NOT NULL, `source` TEXT NOT NULL, `original_key` TEXT NOT
           NULL, `part` INTEGER NOT NULL, `part_count` INTEGER NOT NULL, `byte_count` INTEGER NOT NULL, `payload`
           BLOB NOT NULL, `encoding` TEXT NOT NULL, `reason` TEXT NOT NULL, `workout_id` TEXT, `cardio_id` TEXT,
           `resolved_at` INTEGER, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at`
           INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`workout_id`) REFERENCES `workout`(`id`) ON UPDATE NO ACTION ON
           DELETE RESTRICT , FOREIGN KEY(`cardio_id`) REFERENCES `cardio_entry`(`id`) ON UPDATE NO ACTION ON DELETE
           RESTRICT )""",
    )
    execSQL(
        """CREATE UNIQUE INDEX `index_legacy_unreadable_source_original_key_part` ON `legacy_unreadable` (`source`,
           `original_key`, `part`)""",
    )
    execSQL("CREATE INDEX `index_legacy_unreadable_workout_id` ON `legacy_unreadable` (`workout_id`)")
    execSQL("CREATE INDEX `index_legacy_unreadable_cardio_id` ON `legacy_unreadable` (`cardio_id`)")
    execSQL("CREATE INDEX `index_legacy_unreadable_source_resolved_at` ON `legacy_unreadable` (`source`, `resolved_at`)")
}
