use crate::bridge_policy::{
    BridgePolicyConfig, ContactSyncMode, MirrorDirection, ThemePreference,
};
use crate::error::CoreError;
use crate::work_schedule::WorkScheduleConfig;
use rusqlite::{params, Connection};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::Path;
use std::sync::Mutex;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct LandianSettingsModel {
    pub schema_version: u32,
    pub onboarding_completed: bool,
    pub language_tag: String,
    pub bridge_policy: BridgePolicyConfig,
    pub work_schedule: WorkScheduleConfig,
    pub theme_preference: ThemePreference,
    pub dynamic_color_enabled: bool,
    pub auto_freeze_enabled: bool,
    pub auto_freeze_delay_seconds: u32,
    pub auto_freeze_skip_foreground: bool,
    pub auto_freeze_packages: Vec<String>,
    pub documents_provider_enabled: bool,
    pub screenshot_mirror: MirrorDirection,
    pub camera_mirror: MirrorDirection,
    pub landian_folder_sync_enabled: bool,
    pub clipboard_sync_enabled: bool,
    pub clipboard_text_only: bool,
    pub biometric_app_lock: bool,
    pub biometric_transfer_lock: bool,
    pub custom_app_labels: HashMap<String, String>,
    pub migrated_packages: Vec<String>,
    pub file_shuttle_enabled: bool,
    pub contact_sync_mode: ContactSyncMode,
    pub contact_sync_allowed_labels: Vec<String>,
    pub contact_sync_last_epoch_ms: i64,
    pub landian_folder_tree_uri: String,
    pub ipc_paired: bool,
}

impl Default for LandianSettingsModel {
    fn default() -> Self {
        Self {
            schema_version: 2,
            onboarding_completed: false,
            language_tag: String::new(),
            bridge_policy: BridgePolicyConfig::default(),
            work_schedule: WorkScheduleConfig::default(),
            theme_preference: ThemePreference::Dark,
            dynamic_color_enabled: false,
            auto_freeze_enabled: true,
            auto_freeze_delay_seconds: 0,
            auto_freeze_skip_foreground: false,
            auto_freeze_packages: Vec::new(),
            documents_provider_enabled: true,
            screenshot_mirror: MirrorDirection::Off,
            camera_mirror: MirrorDirection::Off,
            landian_folder_sync_enabled: false,
            clipboard_sync_enabled: false,
            clipboard_text_only: true,
            biometric_app_lock: false,
            biometric_transfer_lock: false,
            custom_app_labels: HashMap::new(),
            migrated_packages: Vec::new(),
            file_shuttle_enabled: true,
            contact_sync_mode: ContactSyncMode::Off,
            contact_sync_allowed_labels: Vec::new(),
            contact_sync_last_epoch_ms: 0,
            landian_folder_tree_uri: String::new(),
            ipc_paired: false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct ShelterMigrationManifest {
    pub exported_at_epoch_ms: i64,
    pub source_app: String,
    pub work_packages: Vec<String>,
    pub auto_freeze_packages: Vec<String>,
    pub cross_profile_packages: Vec<String>,
    pub bridge_policy: BridgePolicyConfig,
}

impl Default for ShelterMigrationManifest {
    fn default() -> Self {
        Self {
            exported_at_epoch_ms: 0,
            source_app: "Shelter/Landian".into(),
            work_packages: Vec::new(),
            auto_freeze_packages: Vec::new(),
            cross_profile_packages: Vec::new(),
            bridge_policy: BridgePolicyConfig::default(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct TransferRecordModel {
    pub id: i64,
    pub file_name: String,
    pub mime_type: String,
    pub total_bytes: i64,
    pub transferred_bytes: i64,
    pub direction: String,
    pub is_move: bool,
    pub status: String,
    pub source_uri: String,
    pub destination_path: String,
    pub blake3_hex: String,
    pub error_message: String,
    pub created_at_epoch_ms: i64,
    pub updated_at_epoch_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct EventLogRecord {
    pub id: i64,
    pub timestamp_epoch_ms: i64,
    pub level: String,
    pub tag: String,
    pub message: String,
    pub details: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct FilterDiagnosticRecord {
    pub rule_id: String,
    pub action: String,
    pub active: bool,
    pub reason: String,
    pub checked_at_epoch_ms: i64,
}

#[uniffi::export]
pub fn export_settings_json(settings: LandianSettingsModel) -> Result<String, CoreError> {
    Ok(serde_json::to_string_pretty(&settings)?)
}

#[uniffi::export]
pub fn import_settings_json(json: String) -> Result<LandianSettingsModel, CoreError> {
    Ok(serde_json::from_str(&json)?)
}

#[uniffi::export]
pub fn export_bridge_config_json(config: BridgePolicyConfig) -> Result<String, CoreError> {
    Ok(serde_json::to_string(&config)?)
}

#[uniffi::export]
pub fn import_bridge_config_json(json: String) -> Result<BridgePolicyConfig, CoreError> {
    Ok(serde_json::from_str(&json)?)
}

#[uniffi::export]
pub fn export_shelter_migration_json(
    manifest: ShelterMigrationManifest,
) -> Result<String, CoreError> {
    Ok(serde_json::to_string_pretty(&manifest)?)
}

#[uniffi::export]
pub fn import_shelter_migration_json(json: String) -> Result<ShelterMigrationManifest, CoreError> {
    Ok(serde_json::from_str(&json)?)
}

#[uniffi::export]
pub fn export_filter_diagnostics_json(
    entries: Vec<FilterDiagnosticRecord>,
) -> Result<String, CoreError> {
    Ok(serde_json::to_string(&entries)?)
}

#[uniffi::export]
pub fn import_filter_diagnostics_json(
    json: String,
) -> Result<Vec<FilterDiagnosticRecord>, CoreError> {
    Ok(serde_json::from_str(&json)?)
}

/// SQLite-backed persistence store (rusqlite, replacing Android Room) for:
/// - Transfer history
/// - Local crash & event log
/// - Per-filter Bridge policy diagnostic results
#[derive(uniffi::Object)]
pub struct LandianStore {
    conn: Mutex<Connection>,
}

#[uniffi::export]
impl LandianStore {
    #[uniffi::constructor]
    pub fn open(db_path: String) -> Result<Self, CoreError> {
        let path = Path::new(&db_path);
        if let Some(parent) = path.parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)?;
            }
        }
        let conn = Connection::open(path)?;
        conn.pragma_update(None, "journal_mode", "WAL")?;
        conn.pragma_update(None, "synchronous", "NORMAL")?;
        conn.execute_batch(
            "
            CREATE TABLE IF NOT EXISTS transfers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                file_name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                total_bytes INTEGER NOT NULL,
                transferred_bytes INTEGER NOT NULL,
                direction TEXT NOT NULL,
                is_move INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                source_uri TEXT NOT NULL DEFAULT '',
                destination_path TEXT NOT NULL DEFAULT '',
                blake3_hex TEXT NOT NULL DEFAULT '',
                error_message TEXT NOT NULL DEFAULT '',
                created_at_epoch_ms INTEGER NOT NULL,
                updated_at_epoch_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS event_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_epoch_ms INTEGER NOT NULL,
                level TEXT NOT NULL,
                tag TEXT NOT NULL,
                message TEXT NOT NULL,
                details TEXT NOT NULL DEFAULT ''
            );

            CREATE TABLE IF NOT EXISTS filter_diagnostics (
                rule_id TEXT PRIMARY KEY,
                action TEXT NOT NULL,
                active INTEGER NOT NULL,
                reason TEXT NOT NULL DEFAULT '',
                checked_at_epoch_ms INTEGER NOT NULL
            );
            ",
        )?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn insert_transfer(&self, record: TransferRecordModel) -> Result<i64, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute(
            "INSERT INTO transfers (
                file_name, mime_type, total_bytes, transferred_bytes, direction, is_move,
                status, source_uri, destination_path, blake3_hex, error_message,
                created_at_epoch_ms, updated_at_epoch_ms
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13)",
            params![
                record.file_name,
                record.mime_type,
                record.total_bytes,
                record.transferred_bytes,
                record.direction,
                if record.is_move { 1 } else { 0 },
                record.status,
                record.source_uri,
                record.destination_path,
                record.blake3_hex,
                record.error_message,
                record.created_at_epoch_ms,
                record.updated_at_epoch_ms,
            ],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn update_transfer_progress(
        &self,
        id: i64,
        transferred_bytes: i64,
        status: String,
        updated_at_epoch_ms: i64,
    ) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute(
            "UPDATE transfers SET transferred_bytes = ?1, status = ?2, updated_at_epoch_ms = ?3 WHERE id = ?4",
            params![transferred_bytes, status, updated_at_epoch_ms, id],
        )?;
        Ok(())
    }

    pub fn finish_transfer(
        &self,
        id: i64,
        transferred_bytes: i64,
        status: String,
        destination_path: String,
        blake3_hex: String,
        error_message: String,
        updated_at_epoch_ms: i64,
    ) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute(
            "UPDATE transfers
             SET transferred_bytes = ?1,
                 status = ?2,
                 destination_path = ?3,
                 blake3_hex = ?4,
                 error_message = ?5,
                 updated_at_epoch_ms = ?6
             WHERE id = ?7",
            params![
                transferred_bytes,
                status,
                destination_path,
                blake3_hex,
                error_message,
                updated_at_epoch_ms,
                id
            ],
        )?;
        Ok(())
    }

    pub fn list_transfers(&self, limit: u32) -> Result<Vec<TransferRecordModel>, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let mut stmt = conn.prepare(
            "SELECT id, file_name, mime_type, total_bytes, transferred_bytes, direction, is_move,
                    status, source_uri, destination_path, blake3_hex, error_message,
                    created_at_epoch_ms, updated_at_epoch_ms
             FROM transfers
             ORDER BY created_at_epoch_ms DESC, id DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit], |row| {
            let is_move_int: i64 = row.get(6)?;
            Ok(TransferRecordModel {
                id: row.get(0)?,
                file_name: row.get(1)?,
                mime_type: row.get(2)?,
                total_bytes: row.get(3)?,
                transferred_bytes: row.get(4)?,
                direction: row.get(5)?,
                is_move: is_move_int != 0,
                status: row.get(7)?,
                source_uri: row.get(8)?,
                destination_path: row.get(9)?,
                blake3_hex: row.get(10)?,
                error_message: row.get(11)?,
                created_at_epoch_ms: row.get(12)?,
                updated_at_epoch_ms: row.get(13)?,
            })
        })?;
        let mut result = Vec::new();
        for r in rows {
            result.push(r?);
        }
        Ok(result)
    }

    pub fn search_transfers_by_name(
        &self,
        query: String,
        limit: u32,
    ) -> Result<Vec<TransferRecordModel>, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let pattern = format!("%{}%", query.trim());
        let mut stmt = conn.prepare(
            "SELECT id, file_name, mime_type, total_bytes, transferred_bytes, direction, is_move,
                    status, source_uri, destination_path, blake3_hex, error_message,
                    created_at_epoch_ms, updated_at_epoch_ms
             FROM transfers
             WHERE file_name LIKE ?1
             ORDER BY created_at_epoch_ms DESC, id DESC
             LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![pattern, limit], |row| {
            let is_move_int: i64 = row.get(6)?;
            Ok(TransferRecordModel {
                id: row.get(0)?,
                file_name: row.get(1)?,
                mime_type: row.get(2)?,
                total_bytes: row.get(3)?,
                transferred_bytes: row.get(4)?,
                direction: row.get(5)?,
                is_move: is_move_int != 0,
                status: row.get(7)?,
                source_uri: row.get(8)?,
                destination_path: row.get(9)?,
                blake3_hex: row.get(10)?,
                error_message: row.get(11)?,
                created_at_epoch_ms: row.get(12)?,
                updated_at_epoch_ms: row.get(13)?,
            })
        })?;
        let mut result = Vec::new();
        for r in rows {
            result.push(r?);
        }
        Ok(result)
    }

    pub fn count_transfers(&self) -> Result<u64, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let count: i64 = conn.query_row("SELECT COUNT(*) FROM transfers", [], |r| r.get(0))?;
        Ok(count.max(0) as u64)
    }

    pub fn clear_transfers(&self) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute("DELETE FROM transfers", [])?;
        Ok(())
    }

    pub fn append_event_log(
        &self,
        timestamp_epoch_ms: i64,
        level: String,
        tag: String,
        message: String,
        details: String,
    ) -> Result<i64, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute(
            "INSERT INTO event_logs (timestamp_epoch_ms, level, tag, message, details)
             VALUES (?1, ?2, ?3, ?4, ?5)",
            params![timestamp_epoch_ms, level, tag, message, details],
        )?;
        let id = conn.last_insert_rowid();
        // Keep last 500 log rows to prevent unbounded growth
        conn.execute(
            "DELETE FROM event_logs WHERE id NOT IN (SELECT id FROM event_logs ORDER BY id DESC LIMIT 500)",
            [],
        )?;
        Ok(id)
    }

    pub fn list_event_logs(&self, limit: u32) -> Result<Vec<EventLogRecord>, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let mut stmt = conn.prepare(
            "SELECT id, timestamp_epoch_ms, level, tag, message, details
             FROM event_logs
             ORDER BY id DESC
             LIMIT ?1",
        )?;
        let rows = stmt.query_map(params![limit], |row| {
            Ok(EventLogRecord {
                id: row.get(0)?,
                timestamp_epoch_ms: row.get(1)?,
                level: row.get(2)?,
                tag: row.get(3)?,
                message: row.get(4)?,
                details: row.get(5)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn export_event_logs_text(&self, limit: u32) -> Result<String, CoreError> {
        let mut logs = self.list_event_logs(limit)?;
        logs.reverse();
        if logs.is_empty() {
            return Ok(String::new());
        }
        let mut buf = String::new();
        for e in logs {
            buf.push_str(&format!(
                "[{}] [{}] {}: {}",
                e.timestamp_epoch_ms, e.level, e.tag, e.message
            ));
            if !e.details.is_empty() {
                buf.push('\n');
                buf.push_str(&e.details);
            }
            buf.push('\n');
        }
        Ok(buf)
    }

    pub fn clear_event_logs(&self) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        conn.execute("DELETE FROM event_logs", [])?;
        Ok(())
    }

    pub fn save_filter_diagnostics(
        &self,
        entries: Vec<FilterDiagnosticRecord>,
    ) -> Result<(), CoreError> {
        let mut conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let tx = conn.transaction()?;
        tx.execute("DELETE FROM filter_diagnostics", [])?;
        for e in entries {
            tx.execute(
                "INSERT INTO filter_diagnostics (rule_id, action, active, reason, checked_at_epoch_ms)
                 VALUES (?1, ?2, ?3, ?4, ?5)",
                params![
                    e.rule_id,
                    e.action,
                    if e.active { 1 } else { 0 },
                    e.reason,
                    e.checked_at_epoch_ms
                ],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    pub fn list_filter_diagnostics(&self) -> Result<Vec<FilterDiagnosticRecord>, CoreError> {
        let conn = self.conn.lock().unwrap_or_else(|e| e.into_inner());
        let mut stmt = conn.prepare(
            "SELECT rule_id, action, active, reason, checked_at_epoch_ms
             FROM filter_diagnostics
             ORDER BY rule_id ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            let active_int: i64 = row.get(2)?;
            Ok(FilterDiagnosticRecord {
                rule_id: row.get(0)?,
                action: row.get(1)?,
                active: active_int != 0,
                reason: row.get(3)?,
                checked_at_epoch_ms: row.get(4)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::bridge_policy::BridgePreset;
    use tempfile::tempdir;

    #[test]
    fn settings_and_migration_json_roundtrip() {
        let mut settings = LandianSettingsModel::default();
        settings.onboarding_completed = true;
        settings.bridge_policy.preset = BridgePreset::FilesOnly;
        settings.contact_sync_mode = ContactSyncMode::Auto;
        settings.contact_sync_allowed_labels = vec!["Kunden".into()];

        let json = export_settings_json(settings.clone()).unwrap();
        let restored = import_settings_json(json).unwrap();
        assert_eq!(restored, settings);

        let mig = ShelterMigrationManifest {
            exported_at_epoch_ms: 1_750_000_000_000,
            source_app: "Shelter".into(),
            work_packages: vec!["com.whatsapp".into()],
            auto_freeze_packages: vec!["com.slack".into()],
            cross_profile_packages: vec!["com.whatsapp".into()],
            bridge_policy: settings.bridge_policy,
        };
        let mig_json = export_shelter_migration_json(mig.clone()).unwrap();
        assert_eq!(import_shelter_migration_json(mig_json).unwrap(), mig);
    }

    #[test]
    fn sqlite_store_persists_transfers_logs_and_filter_diagnostics() {
        let dir = tempdir().unwrap();
        let db_path = dir.path().join("landian.db");
        let store = LandianStore::open(db_path.to_string_lossy().to_string()).unwrap();

        let id = store
            .insert_transfer(TransferRecordModel {
                id: 0,
                file_name: "vertrag.pdf".into(),
                mime_type: "application/pdf".into(),
                total_bytes: 2048,
                transferred_bytes: 0,
                direction: "PERSONAL_TO_WORK".into(),
                is_move: false,
                status: "IN_PROGRESS".into(),
                source_uri: "content://src/1".into(),
                destination_path: String::new(),
                blake3_hex: String::new(),
                error_message: String::new(),
                created_at_epoch_ms: 1000,
                updated_at_epoch_ms: 1000,
            })
            .unwrap();
        assert!(id > 0);
        store
            .finish_transfer(
                id,
                2048,
                "COMPLETED".into(),
                "/storage/Landian/vertrag.pdf".into(),
                "abc123".into(),
                String::new(),
                2000,
            )
            .unwrap();
        let list = store.list_transfers(10).unwrap();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].blake3_hex, "abc123");
        assert_eq!(store.count_transfers().unwrap(), 1);

        store
            .append_event_log(
                3000,
                "ERROR".into(),
                "BridgePolicy".into(),
                "Filter rejected".into(),
                "SecurityException".into(),
            )
            .unwrap();
        let logs_text = store.export_event_logs_text(20).unwrap();
        assert!(logs_text.contains("Filter rejected"));
        assert!(logs_text.contains("SecurityException"));

        store
            .save_filter_diagnostics(vec![
                FilterDiagnosticRecord {
                    rule_id: "ACTION_GET_CONTENT (OPENABLE)".into(),
                    action: "android.intent.action.GET_CONTENT".into(),
                    active: true,
                    reason: String::new(),
                    checked_at_epoch_ms: 4000,
                },
                FilterDiagnosticRecord {
                    rule_id: "ACTION_SEND (MIME)".into(),
                    action: "android.intent.action.SEND".into(),
                    active: false,
                    reason: "OEM blocked".into(),
                    checked_at_epoch_ms: 4000,
                },
            ])
            .unwrap();
        let diags = store.list_filter_diagnostics().unwrap();
        assert_eq!(diags.len(), 2);
        assert!(diags[0].active);
        assert!(!diags[1].active);
    }
}
