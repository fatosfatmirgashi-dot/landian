use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum BridgePreset {
    Open,
    FilesOnly,
    Isolated,
    Custom,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum BridgeVisualState {
    Flowing,
    Dripping,
    Sealed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MirrorDirection {
    Off,
    PersonalToWork,
    WorkToPersonal,
    Both,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ThemePreference {
    Dark,
    Light,
    System,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ContactSyncMode {
    Off,
    OneTime,
    Auto,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct BridgePolicyConfig {
    pub preset: BridgePreset,
    pub allow_send: bool,
    pub allow_send_multiple: bool,
    pub allow_view: bool,
    pub allow_get_content: bool,
    pub allow_open_document: bool,
    pub allow_pick: bool,
    pub allow_create_document: bool,
    pub allow_image_capture: bool,
    pub allow_cross_profile_copy_paste: bool,
    pub allow_contacts_search: bool,
    pub allow_caller_id: bool,
    pub cross_profile_packages: Vec<String>,
}

impl Default for BridgePolicyConfig {
    fn default() -> Self {
        bridge_config_from_preset(BridgePreset::Open, Vec::new())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PolicyDiffEntry {
    pub field: String,
    pub old_value: String,
    pub new_value: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct BridgeIntentSpec {
    pub rule_id: String,
    pub action: String,
    pub categories: Vec<String>,
    pub mime_types: Vec<String>,
    pub data_schemes: Vec<String>,
}

fn normalized_packages(packages: Vec<String>) -> Vec<String> {
    packages
        .into_iter()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .collect::<BTreeSet<_>>()
        .into_iter()
        .collect()
}

#[uniffi::export]
pub fn bridge_config_from_preset(
    preset: BridgePreset,
    existing_packages: Vec<String>,
) -> BridgePolicyConfig {
    let pkgs = normalized_packages(existing_packages);
    match preset {
        BridgePreset::Open => BridgePolicyConfig {
            preset: BridgePreset::Open,
            allow_send: true,
            allow_send_multiple: true,
            allow_view: true,
            allow_get_content: true,
            allow_open_document: true,
            allow_pick: true,
            allow_create_document: true,
            allow_image_capture: true,
            allow_cross_profile_copy_paste: true,
            allow_contacts_search: true,
            allow_caller_id: true,
            cross_profile_packages: pkgs,
        },
        BridgePreset::FilesOnly => BridgePolicyConfig {
            preset: BridgePreset::FilesOnly,
            allow_send: true,
            allow_send_multiple: true,
            allow_view: false,
            allow_get_content: true,
            allow_open_document: true,
            allow_pick: true,
            allow_create_document: true,
            allow_image_capture: false,
            allow_cross_profile_copy_paste: false,
            allow_contacts_search: false,
            allow_caller_id: false,
            cross_profile_packages: pkgs,
        },
        BridgePreset::Isolated => BridgePolicyConfig {
            preset: BridgePreset::Isolated,
            allow_send: false,
            allow_send_multiple: false,
            allow_view: false,
            allow_get_content: false,
            allow_open_document: false,
            allow_pick: false,
            allow_create_document: false,
            allow_image_capture: false,
            allow_cross_profile_copy_paste: false,
            allow_contacts_search: false,
            allow_caller_id: false,
            cross_profile_packages: Vec::new(),
        },
        BridgePreset::Custom => BridgePolicyConfig {
            preset: BridgePreset::Custom,
            cross_profile_packages: pkgs,
            ..bridge_config_from_preset(BridgePreset::Open, Vec::new())
        },
    }
}

#[uniffi::export]
pub fn bridge_visual_state(config: BridgePolicyConfig) -> BridgeVisualState {
    let any_intent = config.allow_send
        || config.allow_send_multiple
        || config.allow_view
        || config.allow_get_content
        || config.allow_open_document
        || config.allow_pick
        || config.allow_create_document
        || config.allow_image_capture;

    if !any_intent
        && !config.allow_cross_profile_copy_paste
        && !config.allow_contacts_search
        && !config.allow_caller_id
    {
        return BridgeVisualState::Sealed;
    }

    if config.allow_send
        && config.allow_send_multiple
        && config.allow_view
        && config.allow_open_document
        && config.allow_cross_profile_copy_paste
    {
        return BridgeVisualState::Flowing;
    }

    BridgeVisualState::Dripping
}

fn flags_equal(a: &BridgePolicyConfig, b: &BridgePolicyConfig) -> bool {
    a.allow_send == b.allow_send
        && a.allow_send_multiple == b.allow_send_multiple
        && a.allow_view == b.allow_view
        && a.allow_get_content == b.allow_get_content
        && a.allow_open_document == b.allow_open_document
        && a.allow_pick == b.allow_pick
        && a.allow_create_document == b.allow_create_document
        && a.allow_image_capture == b.allow_image_capture
        && a.allow_cross_profile_copy_paste == b.allow_cross_profile_copy_paste
        && a.allow_contacts_search == b.allow_contacts_search
        && a.allow_caller_id == b.allow_caller_id
}

#[uniffi::export]
pub fn bridge_detect_matching_preset(config: BridgePolicyConfig) -> BridgePreset {
    if flags_equal(&config, &bridge_config_from_preset(BridgePreset::Open, Vec::new())) {
        BridgePreset::Open
    } else if flags_equal(
        &config,
        &bridge_config_from_preset(BridgePreset::FilesOnly, Vec::new()),
    ) {
        BridgePreset::FilesOnly
    } else if flags_equal(
        &config,
        &bridge_config_from_preset(BridgePreset::Isolated, Vec::new()),
    ) {
        BridgePreset::Isolated
    } else {
        BridgePreset::Custom
    }
}

#[uniffi::export]
pub fn bridge_config_diff(
    old_cfg: BridgePolicyConfig,
    new_cfg: BridgePolicyConfig,
) -> Vec<PolicyDiffEntry> {
    let mut diffs = Vec::new();
    let mut check_bool = |name: &str, o: bool, n: bool| {
        if o != n {
            diffs.push(PolicyDiffEntry {
                field: name.to_string(),
                old_value: o.to_string(),
                new_value: n.to_string(),
            });
        }
    };

    check_bool("allow_send", old_cfg.allow_send, new_cfg.allow_send);
    check_bool(
        "allow_send_multiple",
        old_cfg.allow_send_multiple,
        new_cfg.allow_send_multiple,
    );
    check_bool("allow_view", old_cfg.allow_view, new_cfg.allow_view);
    check_bool(
        "allow_get_content",
        old_cfg.allow_get_content,
        new_cfg.allow_get_content,
    );
    check_bool(
        "allow_open_document",
        old_cfg.allow_open_document,
        new_cfg.allow_open_document,
    );
    check_bool("allow_pick", old_cfg.allow_pick, new_cfg.allow_pick);
    check_bool(
        "allow_create_document",
        old_cfg.allow_create_document,
        new_cfg.allow_create_document,
    );
    check_bool(
        "allow_image_capture",
        old_cfg.allow_image_capture,
        new_cfg.allow_image_capture,
    );
    check_bool(
        "allow_cross_profile_copy_paste",
        old_cfg.allow_cross_profile_copy_paste,
        new_cfg.allow_cross_profile_copy_paste,
    );
    check_bool(
        "allow_contacts_search",
        old_cfg.allow_contacts_search,
        new_cfg.allow_contacts_search,
    );
    check_bool(
        "allow_caller_id",
        old_cfg.allow_caller_id,
        new_cfg.allow_caller_id,
    );

    let old_pkgs = normalized_packages(old_cfg.cross_profile_packages);
    let new_pkgs = normalized_packages(new_cfg.cross_profile_packages);
    if old_pkgs != new_pkgs {
        diffs.push(PolicyDiffEntry {
            field: "cross_profile_packages".to_string(),
            old_value: old_pkgs.join(","),
            new_value: new_pkgs.join(","),
        });
    }

    diffs
}

/// Generates exact Android cross-profile IntentFilter specifications for Kotlin's BridgePolicyManager.
/// Notice: GET_CONTENT & OPEN_DOCUMENT emit BOTH with and without CATEGORY_OPENABLE so every Android
/// file picker (including PhotoPicker, SAF DocumentsUI, WhatsApp, and browsers) resolves across profiles!
#[uniffi::export]
pub fn bridge_required_intent_specs(config: BridgePolicyConfig) -> Vec<BridgeIntentSpec> {
    let mut specs = Vec::new();
    let common_mimes: Vec<String> = vec![
        "*/*",
        "image/*",
        "video/*",
        "audio/*",
        "text/*",
        "application/pdf",
        "application/octet-stream",
    ]
    .into_iter()
    .map(String::from)
    .collect();

    let cat_default = "android.intent.category.DEFAULT".to_string();
    let cat_openable = "android.intent.category.OPENABLE".to_string();
    let cat_browsable = "android.intent.category.BROWSABLE".to_string();

    if config.allow_send {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_SEND (MIME)".into(),
            action: "android.intent.action.SEND".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_SEND (plain)".into(),
            action: "android.intent.action.SEND".into(),
            categories: vec![cat_default.clone()],
            mime_types: Vec::new(),
            data_schemes: Vec::new(),
        });
    }

    if config.allow_send_multiple {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_SEND_MULTIPLE".into(),
            action: "android.intent.action.SEND_MULTIPLE".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
    }

    if config.allow_view {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_VIEW (MIME)".into(),
            action: "android.intent.action.VIEW".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_VIEW (Web/Content)".into(),
            action: "android.intent.action.VIEW".into(),
            categories: vec![cat_default.clone(), cat_browsable],
            mime_types: Vec::new(),
            data_schemes: vec!["http".into(), "https".into(), "content".into()],
        });
    }

    if config.allow_get_content {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_GET_CONTENT (OPENABLE)".into(),
            action: "android.intent.action.GET_CONTENT".into(),
            categories: vec![cat_default.clone(), cat_openable.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_GET_CONTENT (DEFAULT)".into(),
            action: "android.intent.action.GET_CONTENT".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
    }

    if config.allow_open_document {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_OPEN_DOCUMENT (OPENABLE)".into(),
            action: "android.intent.action.OPEN_DOCUMENT".into(),
            categories: vec![cat_default.clone(), cat_openable.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_OPEN_DOCUMENT (DEFAULT)".into(),
            action: "android.intent.action.OPEN_DOCUMENT".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
    }

    if config.allow_pick {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_PICK".into(),
            action: "android.intent.action.PICK".into(),
            categories: vec![cat_default.clone()],
            mime_types: common_mimes.clone(),
            data_schemes: Vec::new(),
        });
    }

    if config.allow_create_document {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_CREATE_DOCUMENT".into(),
            action: "android.intent.action.CREATE_DOCUMENT".into(),
            categories: vec![cat_default.clone(), cat_openable],
            mime_types: common_mimes,
            data_schemes: Vec::new(),
        });
    }

    if config.allow_image_capture {
        specs.push(BridgeIntentSpec {
            rule_id: "ACTION_IMAGE_CAPTURE".into(),
            action: "android.media.action.IMAGE_CAPTURE".into(),
            categories: vec![cat_default],
            mime_types: Vec::new(),
            data_schemes: Vec::new(),
        });
    }

    specs
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn presets_and_visual_states() {
        let open = bridge_config_from_preset(BridgePreset::Open, vec!["com.whatsapp".into()]);
        assert_eq!(bridge_detect_matching_preset(open.clone()), BridgePreset::Open);
        assert_eq!(bridge_visual_state(open.clone()), BridgeVisualState::Flowing);
        let specs = bridge_required_intent_specs(open);
        assert!(specs.iter().any(|s| s.action == "android.intent.action.GET_CONTENT"
            && s.categories.contains(&"android.intent.category.OPENABLE".to_string())));
        assert!(specs.iter().any(|s| s.action == "android.intent.action.OPEN_DOCUMENT"));
        assert!(specs.iter().any(|s| s.action == "android.media.action.IMAGE_CAPTURE"));

        let files = bridge_config_from_preset(BridgePreset::FilesOnly, vec![]);
        assert_eq!(bridge_detect_matching_preset(files.clone()), BridgePreset::FilesOnly);
        assert_eq!(bridge_visual_state(files), BridgeVisualState::Dripping);

        let isolated = bridge_config_from_preset(BridgePreset::Isolated, vec![]);
        assert_eq!(bridge_detect_matching_preset(isolated.clone()), BridgePreset::Isolated);
        assert_eq!(bridge_visual_state(isolated.clone()), BridgeVisualState::Sealed);
        assert!(bridge_required_intent_specs(isolated).is_empty());
    }

    #[test]
    fn config_diff_detects_changed_fields() {
        let a = bridge_config_from_preset(BridgePreset::Open, vec!["a".into()]);
        let mut b = a.clone();
        b.allow_view = false;
        b.cross_profile_packages = vec!["b".into()];
        let diff = bridge_config_diff(a, b);
        assert_eq!(diff.len(), 2);
        assert!(diff.iter().any(|d| d.field == "allow_view" && d.new_value == "false"));
        assert!(diff.iter().any(|d| d.field == "cross_profile_packages" && d.new_value == "b"));
    }
}
