use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ConflictPolicy {
    NewestWins,
    PreferPersonal,
    PreferWork,
    KeepBothRenamed,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct SyncFileEntry {
    pub relative_path: String,
    pub size_bytes: u64,
    pub modified_epoch_ms: i64,
    pub content_hash: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SyncActionKind {
    CopyPersonalToWork,
    CopyWorkToPersonal,
    DeleteFromPersonal,
    DeleteFromWork,
    KeepBothPersonalToWork,
    KeepBothWorkToPersonal,
    SkipUnchanged,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct SyncPlanItem {
    pub relative_path: String,
    pub action: SyncActionKind,
    pub renamed_target_path: Option<String>,
    pub reason: String,
}

fn entries_equivalent(a: &SyncFileEntry, b: &SyncFileEntry) -> bool {
    if let (Some(ha), Some(hb)) = (&a.content_hash, &b.content_hash) {
        if !ha.is_empty() && !hb.is_empty() {
            return ha == hb;
        }
    }
    a.size_bytes == b.size_bytes && (a.modified_epoch_ms - b.modified_epoch_ms).abs() <= 2_000
}

fn entry_changed_since_baseline(current: &SyncFileEntry, baseline: &SyncFileEntry) -> bool {
    !entries_equivalent(current, baseline)
}

fn build_conflict_rename(path: &str, side_tag: &str) -> String {
    if let Some(dot_idx) = path.rfind('.') {
        let slash_idx = path.rfind('/').map(|i| i as isize).unwrap_or(-1);
        if (dot_idx as isize) > slash_idx + 1 {
            let (stem, ext) = path.split_at(dot_idx);
            return format!("{stem} ({side_tag}){ext}");
        }
    }
    format!("{path} ({side_tag})")
}

/// Computes a deterministic 3-way synchronization plan between Personal and Work Landian folders.
/// Handles one-sided creations, edits, deletions, and concurrent conflicts according to `conflict_policy`.
#[uniffi::export]
pub fn compute_folder_sync_plan(
    personal_entries: Vec<SyncFileEntry>,
    work_entries: Vec<SyncFileEntry>,
    last_synced_baseline: Vec<SyncFileEntry>,
    conflict_policy: ConflictPolicy,
) -> Vec<SyncPlanItem> {
    let personal_map: BTreeMap<String, SyncFileEntry> = personal_entries
        .into_iter()
        .map(|e| (e.relative_path.clone(), e))
        .collect();
    let work_map: BTreeMap<String, SyncFileEntry> = work_entries
        .into_iter()
        .map(|e| (e.relative_path.clone(), e))
        .collect();
    let baseline_map: BTreeMap<String, SyncFileEntry> = last_synced_baseline
        .into_iter()
        .map(|e| (e.relative_path.clone(), e))
        .collect();

    let mut all_paths = BTreeSet::new();
    for k in personal_map.keys() {
        all_paths.insert(k.clone());
    }
    for k in work_map.keys() {
        all_paths.insert(k.clone());
    }
    for k in baseline_map.keys() {
        all_paths.insert(k.clone());
    }

    let mut plan = Vec::new();

    for path in all_paths {
        let p = personal_map.get(&path);
        let w = work_map.get(&path);
        let base = baseline_map.get(&path);

        match (p, w, base) {
            (Some(_pe), None, None) => {
                plan.push(SyncPlanItem {
                    relative_path: path,
                    action: SyncActionKind::CopyPersonalToWork,
                    renamed_target_path: None,
                    reason: "new_in_personal".into(),
                });
            }
            (None, Some(_we), None) => {
                plan.push(SyncPlanItem {
                    relative_path: path,
                    action: SyncActionKind::CopyWorkToPersonal,
                    renamed_target_path: None,
                    reason: "new_in_work".into(),
                });
            }
            (Some(pe), None, Some(be)) => {
                if entry_changed_since_baseline(pe, be) {
                    // Modified in Personal while deleted in Work -> preserve Personal copy
                    plan.push(SyncPlanItem {
                        relative_path: path,
                        action: SyncActionKind::CopyPersonalToWork,
                        renamed_target_path: None,
                        reason: "modified_personal_deleted_work".into(),
                    });
                } else {
                    plan.push(SyncPlanItem {
                        relative_path: path,
                        action: SyncActionKind::DeleteFromPersonal,
                        renamed_target_path: None,
                        reason: "deleted_in_work".into(),
                    });
                }
            }
            (None, Some(we), Some(be)) => {
                if entry_changed_since_baseline(we, be) {
                    plan.push(SyncPlanItem {
                        relative_path: path,
                        action: SyncActionKind::CopyWorkToPersonal,
                        renamed_target_path: None,
                        reason: "modified_work_deleted_personal".into(),
                    });
                } else {
                    plan.push(SyncPlanItem {
                        relative_path: path,
                        action: SyncActionKind::DeleteFromWork,
                        renamed_target_path: None,
                        reason: "deleted_in_personal".into(),
                    });
                }
            }
            (Some(pe), Some(we), base_opt) => {
                if entries_equivalent(pe, we) {
                    plan.push(SyncPlanItem {
                        relative_path: path,
                        action: SyncActionKind::SkipUnchanged,
                        renamed_target_path: None,
                        reason: "identical".into(),
                    });
                    continue;
                }

                // If baseline exists and only ONE side changed, propagate without conflict
                if let Some(be) = base_opt {
                    let p_changed = entry_changed_since_baseline(pe, be);
                    let w_changed = entry_changed_since_baseline(we, be);
                    if p_changed && !w_changed {
                        plan.push(SyncPlanItem {
                            relative_path: path,
                            action: SyncActionKind::CopyPersonalToWork,
                            renamed_target_path: None,
                            reason: "updated_in_personal".into(),
                        });
                        continue;
                    }
                    if w_changed && !p_changed {
                        plan.push(SyncPlanItem {
                            relative_path: path,
                            action: SyncActionKind::CopyWorkToPersonal,
                            renamed_target_path: None,
                            reason: "updated_in_work".into(),
                        });
                        continue;
                    }
                }

                // Concurrent conflict on both sides -> apply conflict policy
                match conflict_policy {
                    ConflictPolicy::NewestWins => {
                        if pe.modified_epoch_ms >= we.modified_epoch_ms {
                            plan.push(SyncPlanItem {
                                relative_path: path,
                                action: SyncActionKind::CopyPersonalToWork,
                                renamed_target_path: None,
                                reason: "conflict_newest_personal".into(),
                            });
                        } else {
                            plan.push(SyncPlanItem {
                                relative_path: path,
                                action: SyncActionKind::CopyWorkToPersonal,
                                renamed_target_path: None,
                                reason: "conflict_newest_work".into(),
                            });
                        }
                    }
                    ConflictPolicy::PreferPersonal => {
                        plan.push(SyncPlanItem {
                            relative_path: path,
                            action: SyncActionKind::CopyPersonalToWork,
                            renamed_target_path: None,
                            reason: "conflict_prefer_personal".into(),
                        });
                    }
                    ConflictPolicy::PreferWork => {
                        plan.push(SyncPlanItem {
                            relative_path: path,
                            action: SyncActionKind::CopyWorkToPersonal,
                            renamed_target_path: None,
                            reason: "conflict_prefer_work".into(),
                        });
                    }
                    ConflictPolicy::KeepBothRenamed => {
                        plan.push(SyncPlanItem {
                            relative_path: path.clone(),
                            action: SyncActionKind::KeepBothPersonalToWork,
                            renamed_target_path: Some(build_conflict_rename(&path, "Privat")),
                            reason: "conflict_keep_both".into(),
                        });
                        plan.push(SyncPlanItem {
                            relative_path: path.clone(),
                            action: SyncActionKind::KeepBothWorkToPersonal,
                            renamed_target_path: Some(build_conflict_rename(&path, "Arbeit")),
                            reason: "conflict_keep_both".into(),
                        });
                    }
                }
            }
            (None, None, Some(_)) | (None, None, None) => {}
        }
    }

    plan
}

#[cfg(test)]
mod tests {
    use super::*;

    fn entry(path: &str, size: u64, mtime: i64, hash: Option<&str>) -> SyncFileEntry {
        SyncFileEntry {
            relative_path: path.into(),
            size_bytes: size,
            modified_epoch_ms: mtime,
            content_hash: hash.map(String::from),
        }
    }

    #[test]
    fn three_way_diff_handles_new_delete_and_conflict() {
        let personal = vec![
            entry("new_p.pdf", 100, 10_000, Some("h1")),
            entry("same.txt", 50, 5_000, Some("h2")),
            entry("conflict.docx", 300, 20_000, Some("hp")),
        ];
        let work = vec![
            entry("same.txt", 50, 5_000, Some("h2")),
            entry("deleted_from_p.jpg", 400, 8_000, Some("h3")),
            entry("conflict.docx", 310, 25_000, Some("hw")),
        ];
        let baseline = vec![
            entry("same.txt", 50, 5_000, Some("h2")),
            entry("deleted_from_p.jpg", 400, 8_000, Some("h3")),
            entry("conflict.docx", 280, 4_000, Some("hb")),
        ];

        let plan = compute_folder_sync_plan(
            personal.clone(),
            work.clone(),
            baseline.clone(),
            ConflictPolicy::NewestWins,
        );

        assert!(plan.iter().any(|i| i.relative_path == "new_p.pdf"
            && i.action == SyncActionKind::CopyPersonalToWork));
        assert!(plan.iter().any(|i| i.relative_path == "same.txt"
            && i.action == SyncActionKind::SkipUnchanged));
        assert!(plan.iter().any(|i| i.relative_path == "deleted_from_p.jpg"
            && i.action == SyncActionKind::DeleteFromWork));
        assert!(plan.iter().any(|i| i.relative_path == "conflict.docx"
            && i.action == SyncActionKind::CopyWorkToPersonal));

        // KeepBothRenamed generates renamed conflict copies on both sides
        let keep_both = compute_folder_sync_plan(
            personal,
            work,
            baseline,
            ConflictPolicy::KeepBothRenamed,
        );
        assert!(keep_both.iter().any(|i| i.relative_path == "conflict.docx"
            && i.action == SyncActionKind::KeepBothPersonalToWork
            && i.renamed_target_path.as_deref() == Some("conflict (Privat).docx")));
        assert!(keep_both.iter().any(|i| i.relative_path == "conflict.docx"
            && i.action == SyncActionKind::KeepBothWorkToPersonal
            && i.renamed_target_path.as_deref() == Some("conflict (Arbeit).docx")));
    }
}
