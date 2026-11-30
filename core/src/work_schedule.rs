use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct WorkScheduleConfig {
    pub enabled: bool,
    pub start_hour: u8,
    pub start_minute: u8,
    pub end_hour: u8,
    pub end_minute: u8,
    /// ISO day numbers: 1 = Monday .. 7 = Sunday
    pub active_days_iso: Vec<u8>,
    pub exempt_packages: Vec<String>,
}

impl Default for WorkScheduleConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            start_hour: 8,
            start_minute: 30,
            end_hour: 18,
            end_minute: 0,
            active_days_iso: vec![1, 2, 3, 4, 5],
            exempt_packages: Vec::new(),
        }
    }
}

/// Evaluates whether the Work profile should currently be ACTIVE for a given ISO day (1..=7), hour (0..=23), minute (0..=59).
/// Correctly supports both daytime ranges (08:30–18:00) and overnight shifts (22:00–06:00).
#[uniffi::export]
pub fn is_within_work_hours(
    config: WorkScheduleConfig,
    iso_day_of_week: u8,
    hour: u8,
    minute: u8,
) -> bool {
    if !config.enabled {
        return true;
    }
    if config.active_days_iso.is_empty() {
        return false;
    }

    let now_min = u16::from(hour) * 60 + u16::from(minute);
    let start_min = u16::from(config.start_hour) * 60 + u16::from(config.start_minute);
    let end_min = u16::from(config.end_hour) * 60 + u16::from(config.end_minute);

    if start_min <= end_min {
        config.active_days_iso.contains(&iso_day_of_week)
            && now_min >= start_min
            && now_min < end_min
    } else {
        let yesterday_iso = if iso_day_of_week <= 1 {
            7
        } else {
            iso_day_of_week - 1
        };
        (config.active_days_iso.contains(&iso_day_of_week) && now_min >= start_min)
            || (config.active_days_iso.contains(&yesterday_iso) && now_min < end_min)
    }
}

#[uniffi::export]
pub fn packages_to_freeze_outside_hours(
    installed_work_packages: Vec<String>,
    exempt_packages: Vec<String>,
    self_package_name: String,
) -> Vec<String> {
    let exempt: BTreeSet<String> = exempt_packages.into_iter().collect();
    installed_work_packages
        .into_iter()
        .filter(|pkg| pkg != &self_package_name && !exempt.contains(pkg))
        .collect::<BTreeSet<_>>()
        .into_iter()
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn daytime_and_weekend() {
        let cfg = WorkScheduleConfig {
            enabled: true,
            start_hour: 8,
            start_minute: 30,
            end_hour: 17,
            end_minute: 30,
            active_days_iso: vec![1, 2, 3, 4, 5],
            exempt_packages: vec![],
        };
        assert!(is_within_work_hours(cfg.clone(), 3, 10, 0));
        assert!(!is_within_work_hours(cfg.clone(), 3, 18, 0));
        assert!(!is_within_work_hours(cfg, 6, 11, 0));
    }

    #[test]
    fn overnight_shift_and_exemptions() {
        let cfg = WorkScheduleConfig {
            enabled: true,
            start_hour: 22,
            start_minute: 0,
            end_hour: 6,
            end_minute: 0,
            active_days_iso: vec![1, 2, 3, 4, 5],
            exempt_packages: vec!["org.thoughtcrime.securesms".into()],
        };
        assert!(is_within_work_hours(cfg.clone(), 1, 23, 15));
        assert!(is_within_work_hours(cfg.clone(), 2, 3, 30));
        assert!(!is_within_work_hours(cfg.clone(), 2, 12, 0));

        let freeze = packages_to_freeze_outside_hours(
            vec![
                "com.whatsapp".into(),
                "org.thoughtcrime.securesms".into(),
                "eu.reluxgroup.landian".into(),
            ],
            cfg.exempt_packages,
            "eu.reluxgroup.landian".into(),
        );
        assert_eq!(freeze, vec!["com.whatsapp"]);
    }
}
