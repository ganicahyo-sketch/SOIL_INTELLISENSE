# Validasi v1.5.9

Source-level validation performed after implementation. APK/device validation must be completed by GitHub Actions and on a physical Android device.

- Backup archive: database + manifest; SHA-256 checked.
- Restore: allowed entry names only, archive size cap, format/schema checks, SHA-256, SQLite `PRAGMA integrity_check`, required operational/reference tables.
- Restore extracts and validates a candidate in private cache, stages it beside the active DB, atomically renames the old DB to a rollback file, then opens the replacement. The rollback file is retained until the replacement opens and basic records can be read.
- Reminder: persisted timestamp/message, cancel path, notification permission check, reboot reschedule.
- Database schema remains v5; no migration.

- ZIP entry allowlist blocks path traversal/unexpected files; manifest is limited to 64 KB and database payload to 128 MB.

- Reminder is a single one-shot event; Detail Rekomendasi pre-fills the note from the selected SOP schedule while the user chooses an actual date/time.
