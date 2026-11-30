use crate::error::CoreError;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ContactPhone {
    pub number: String,
    pub normalized: String,
    pub label: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ContactEmail {
    pub address: String,
    pub label: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ContactRecord {
    pub stable_id: String,
    pub source_key: String,
    pub display_name: String,
    pub given_name: String,
    pub family_name: String,
    pub organization: String,
    pub phones: Vec<ContactPhone>,
    pub emails: Vec<ContactEmail>,
    pub labels: Vec<String>,
    pub notes: String,
    pub content_hash: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct ContactDiffPlan {
    pub to_insert: Vec<ContactRecord>,
    pub to_update: Vec<ContactRecord>,
    pub to_delete_stable_ids: Vec<String>,
    pub unchanged_count: u32,
}

#[uniffi::export]
pub fn normalize_phone_number(raw: String) -> String {
    let trimmed = raw.trim();
    let mut out = String::with_capacity(trimmed.len());
    for (idx, ch) in trimmed.chars().enumerate() {
        if ch.is_ascii_digit() {
            out.push(ch);
        } else if ch == '+' && idx == 0 {
            out.push('+');
        }
    }
    if let Some(rest) = out.strip_prefix("00") {
        format!("+{rest}")
    } else {
        out
    }
}

#[uniffi::export]
pub fn compute_contact_stable_id(
    source_key: String,
    display_name: String,
    primary_phone_or_email: String,
) -> String {
    let key = source_key.trim();
    let seed = if !key.is_empty() {
        format!("src:{key}")
    } else {
        format!(
            "fallback:{}|{}",
            display_name.trim().to_lowercase(),
            primary_phone_or_email.trim().to_lowercase()
        )
    };
    let hash = blake3::hash(seed.as_bytes()).to_hex().to_string();
    format!("ldc_{}", &hash[..24])
}

#[uniffi::export]
pub fn compute_contact_content_hash(contact: ContactRecord) -> String {
    let mut phones = contact.phones;
    for p in &mut phones {
        if p.normalized.is_empty() {
            p.normalized = normalize_phone_number(p.number.clone());
        }
    }
    phones.sort_by(|a, b| {
        a.normalized
            .cmp(&b.normalized)
            .then_with(|| a.label.cmp(&b.label))
    });

    let mut emails = contact.emails;
    for e in &mut emails {
        e.address = e.address.trim().to_lowercase();
    }
    emails.sort_by(|a, b| {
        a.address
            .cmp(&b.address)
            .then_with(|| a.label.cmp(&b.label))
    });

    let labels: Vec<String> = contact
        .labels
        .into_iter()
        .map(|l| l.trim().to_string())
        .filter(|l| !l.is_empty())
        .collect::<BTreeSet<_>>()
        .into_iter()
        .collect();

    let mut hasher = blake3::Hasher::new();
    hasher.update(b"LANDIAN-CONTACT-V1\x00");
    for field in [
        contact.display_name.trim(),
        contact.given_name.trim(),
        contact.family_name.trim(),
        contact.organization.trim(),
        contact.notes.trim(),
    ] {
        hasher.update(&(field.len() as u32).to_be_bytes());
        hasher.update(field.as_bytes());
    }
    for p in &phones {
        hasher.update(b"P");
        hasher.update(p.normalized.as_bytes());
        hasher.update(b":");
        hasher.update(p.label.as_bytes());
        hasher.update(b"\x00");
    }
    for e in &emails {
        hasher.update(b"E");
        hasher.update(e.address.as_bytes());
        hasher.update(b":");
        hasher.update(e.label.as_bytes());
        hasher.update(b"\x00");
    }
    for l in &labels {
        hasher.update(b"L");
        hasher.update(l.as_bytes());
        hasher.update(b"\x00");
    }
    hasher.finalize().to_hex().to_string()
}

fn canonicalize_contact(mut c: ContactRecord) -> ContactRecord {
    for p in &mut c.phones {
        if p.normalized.is_empty() {
            p.normalized = normalize_phone_number(p.number.clone());
        }
    }
    let primary_endpoint = c
        .phones
        .first()
        .map(|p| p.normalized.clone())
        .or_else(|| c.emails.first().map(|e| e.address.clone()))
        .unwrap_or_default();

    if c.stable_id.trim().is_empty() {
        c.stable_id = compute_contact_stable_id(
            c.source_key.clone(),
            c.display_name.clone(),
            primary_endpoint,
        );
    }
    c.content_hash = compute_contact_content_hash(c.clone());
    c
}

fn decode_quoted_printable(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'=' && i + 2 < bytes.len() {
            let h1 = bytes[i + 1];
            let h2 = bytes[i + 2];
            if let (Some(d1), Some(d2)) = (hex_nibble(h1), hex_nibble(h2)) {
                out.push((d1 << 4) | d2);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn hex_nibble(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

fn unescape_vcard_value(val: &str) -> String {
    val.replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
}

fn escape_vcard_value(val: &str) -> String {
    val.replace('\\', "\\\\")
        .replace('\n', "\\n")
        .replace(';', "\\;")
        .replace(',', "\\,")
}

/// Unfolds RFC 6350 / RFC 2426 folded lines (CRLF/LF followed by space or tab)
/// and quoted-printable soft line breaks (`=\r\n`).
fn unfold_vcard_lines(raw: &str) -> Vec<String> {
    let normalized = raw.replace("\r\n", "\n").replace('\r', "\n");
    let mut lines: Vec<String> = Vec::new();
    for line in normalized.split('\n') {
        if let Some(last) = lines.last_mut() {
            if last.ends_with('=') && last.to_uppercase().contains("QUOTED-PRINTABLE") {
                last.pop();
                last.push_str(line);
                continue;
            }
            if line.starts_with(' ') || line.starts_with('\t') {
                last.push_str(&line[1..]);
                continue;
            }
        }
        lines.push(line.to_string());
    }
    lines
}

fn extract_type_label(params: &[&str]) -> String {
    for p in params {
        let upper = p.to_uppercase();
        if let Some(rest) = upper.strip_prefix("TYPE=") {
            let first = rest.split(',').next().unwrap_or("").trim();
            if !first.is_empty() && first != "PREF" && first != "VOICE" && first != "INTERNET" {
                return first.to_string();
            }
        } else if matches!(
            upper.as_str(),
            "CELL" | "MOBILE" | "HOME" | "WORK" | "MAIN" | "FAX" | "OTHER"
        ) {
            return upper;
        }
    }
    "MOBILE".into()
}

/// Parses one or more vCard 2.1 / 3.0 / 4.0 records into canonical `ContactRecord`s.
#[uniffi::export]
pub fn parse_vcards(vcard_text: String) -> Vec<ContactRecord> {
    let lines = unfold_vcard_lines(&vcard_text);
    let mut results = Vec::new();
    let mut current: Option<ContactRecord> = None;

    for raw_line in lines {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        let upper = line.to_uppercase();
        if upper == "BEGIN:VCARD" {
            current = Some(ContactRecord {
                stable_id: String::new(),
                source_key: String::new(),
                display_name: String::new(),
                given_name: String::new(),
                family_name: String::new(),
                organization: String::new(),
                phones: Vec::new(),
                emails: Vec::new(),
                labels: Vec::new(),
                notes: String::new(),
                content_hash: String::new(),
            });
            continue;
        }
        if upper == "END:VCARD" {
            if let Some(mut c) = current.take() {
                if c.display_name.is_empty() {
                    let combined = format!("{} {}", c.given_name, c.family_name)
                        .trim()
                        .to_string();
                    c.display_name = if !combined.is_empty() {
                        combined
                    } else if !c.organization.is_empty() {
                        c.organization.clone()
                    } else if let Some(p) = c.phones.first() {
                        p.number.clone()
                    } else {
                        c.emails
                            .first()
                            .map(|e| e.address.clone())
                            .unwrap_or_default()
                    };
                }
                if !c.display_name.is_empty() || !c.phones.is_empty() || !c.emails.is_empty() {
                    results.push(canonicalize_contact(c));
                }
            }
            continue;
        }

        let Some(ref mut c) = current else {
            continue;
        };
        let Some((lhs, rhs)) = line.split_once(':') else {
            continue;
        };
        let parts: Vec<&str> = lhs.split(';').collect();
        let prop_raw = parts[0];
        // Handle grouped properties like item1.TEL
        let prop = prop_raw
            .rsplit_once('.')
            .map(|(_, p)| p)
            .unwrap_or(prop_raw)
            .to_uppercase();
        let params = &parts[1..];
        let is_qp = params
            .iter()
            .any(|p| p.to_uppercase().contains("QUOTED-PRINTABLE"));
        let decoded = if is_qp {
            decode_quoted_printable(rhs)
        } else {
            unescape_vcard_value(rhs)
        };

        match prop.as_str() {
            "UID" | "X-LANDIAN-SOURCE-KEY" => {
                if c.source_key.is_empty() {
                    c.source_key = decoded.trim().to_string();
                }
            }
            "X-LANDIAN-STABLE-ID" => {
                c.stable_id = decoded.trim().to_string();
            }
            "FN" => {
                c.display_name = decoded.trim().to_string();
            }
            "N" => {
                let comps: Vec<&str> = decoded.split(';').collect();
                if let Some(fam) = comps.first() {
                    c.family_name = fam.trim().to_string();
                }
                if let Some(giv) = comps.get(1) {
                    c.given_name = giv.trim().to_string();
                }
            }
            "ORG" => {
                c.organization = decoded
                    .split(';')
                    .next()
                    .unwrap_or("")
                    .trim()
                    .to_string();
            }
            "TEL" => {
                let num = decoded.trim().to_string();
                let norm = normalize_phone_number(num.clone());
                if !norm.is_empty() {
                    c.phones.push(ContactPhone {
                        number: num,
                        normalized: norm,
                        label: extract_type_label(params),
                    });
                }
            }
            "EMAIL" => {
                let addr = decoded.trim().to_string();
                if !addr.is_empty() {
                    c.emails.push(ContactEmail {
                        address: addr,
                        label: extract_type_label(params),
                    });
                }
            }
            "CATEGORIES" => {
                for cat in decoded.split(',') {
                    let trimmed = cat.trim();
                    if !trimmed.is_empty() && !c.labels.iter().any(|l| l.eq_ignore_ascii_case(trimmed)) {
                        c.labels.push(trimmed.to_string());
                    }
                }
            }
            "NOTE" => {
                c.notes = decoded.trim().to_string();
            }
            _ => {}
        }
    }

    results
}

#[uniffi::export]
pub fn export_vcards(contacts: Vec<ContactRecord>) -> String {
    let mut out = String::new();
    for raw in contacts {
        let c = canonicalize_contact(raw);
        out.push_str("BEGIN:VCARD\r\n");
        out.push_str("VERSION:3.0\r\n");
        if !c.source_key.is_empty() {
            out.push_str(&format!("UID:{}\r\n", escape_vcard_value(&c.source_key)));
        }
        out.push_str(&format!("X-LANDIAN-STABLE-ID:{}\r\n", c.stable_id));
        out.push_str(&format!("FN:{}\r\n", escape_vcard_value(&c.display_name)));
        out.push_str(&format!(
            "N:{};{};;;\r\n",
            escape_vcard_value(&c.family_name),
            escape_vcard_value(&c.given_name)
        ));
        if !c.organization.is_empty() {
            out.push_str(&format!("ORG:{}\r\n", escape_vcard_value(&c.organization)));
        }
        for p in &c.phones {
            let label = if p.label.is_empty() { "CELL" } else { &p.label };
            out.push_str(&format!("TEL;TYPE={}:{}\r\n", label, p.number));
        }
        for e in &c.emails {
            let label = if e.label.is_empty() { "HOME" } else { &e.label };
            out.push_str(&format!("EMAIL;TYPE={}:{}\r\n", label, e.address));
        }
        if !c.labels.is_empty() {
            let joined = c
                .labels
                .iter()
                .map(|l| escape_vcard_value(l))
                .collect::<Vec<_>>()
                .join(",");
            out.push_str(&format!("CATEGORIES:{joined}\r\n"));
        }
        if !c.notes.is_empty() {
            out.push_str(&format!("NOTE:{}\r\n", escape_vcard_value(&c.notes)));
        }
        out.push_str("END:VCARD\r\n");
    }
    out
}

/// Computes the exact insert/update/delete mirror plan from Personal contacts to Work's `"Landian"` account.
/// If `allowed_labels` is non-empty, only Personal contacts having at least one matching label (case-insensitive)
/// are mirrored; previously synced contacts no longer matching are scheduled for deletion.
#[uniffi::export]
pub fn compute_contacts_diff(
    personal_contacts: Vec<ContactRecord>,
    existing_work_contacts: Vec<ContactRecord>,
    allowed_labels: Vec<String>,
) -> ContactDiffPlan {
    let filter_labels: BTreeSet<String> = allowed_labels
        .into_iter()
        .map(|l| l.trim().to_lowercase())
        .filter(|l| !l.is_empty())
        .collect();

    let mut desired: BTreeMap<String, ContactRecord> = BTreeMap::new();
    for raw in personal_contacts {
        let c = canonicalize_contact(raw);
        if !filter_labels.is_empty() {
            let matches = c
                .labels
                .iter()
                .any(|l| filter_labels.contains(&l.trim().to_lowercase()));
            if !matches {
                continue;
            }
        }
        desired.insert(c.stable_id.clone(), c);
    }

    let mut existing: BTreeMap<String, ContactRecord> = BTreeMap::new();
    for raw in existing_work_contacts {
        let c = canonicalize_contact(raw);
        existing.insert(c.stable_id.clone(), c);
    }

    let mut to_insert = Vec::new();
    let mut to_update = Vec::new();
    let mut unchanged_count = 0u32;

    for (stable_id, want) in &desired {
        match existing.get(stable_id) {
            None => to_insert.push(want.clone()),
            Some(have) => {
                if have.content_hash != want.content_hash {
                    to_update.push(want.clone());
                } else {
                    unchanged_count += 1;
                }
            }
        }
    }

    let to_delete_stable_ids: Vec<String> = existing
        .keys()
        .filter(|id| !desired.contains_key(*id))
        .cloned()
        .collect();

    ContactDiffPlan {
        to_insert,
        to_update,
        to_delete_stable_ids,
        unchanged_count,
    }
}

#[uniffi::export]
pub fn serialize_contacts_json(contacts: Vec<ContactRecord>) -> Result<String, CoreError> {
    let canonical: Vec<ContactRecord> = contacts.into_iter().map(canonicalize_contact).collect();
    Ok(serde_json::to_string(&canonical)?)
}

#[uniffi::export]
pub fn deserialize_contacts_json(json: String) -> Result<Vec<ContactRecord>, CoreError> {
    let parsed: Vec<ContactRecord> = serde_json::from_str(&json)?;
    Ok(parsed.into_iter().map(canonicalize_contact).collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn vcard_roundtrip_and_quoted_printable() {
        let vcf = "\
BEGIN:VCARD\r\n\
VERSION:3.0\r\n\
UID:lookup-1001\r\n\
FN;ENCODING=QUOTED-PRINTABLE:M=C3=BCller, Anna\r\n\
N:Müller;Anna;;;\r\n\
TEL;TYPE=CELL:+49 170 123 4567\r\n\
EMAIL;TYPE=WORK:anna@example.de\r\n\
CATEGORIES:Familie,Wichtig\r\n\
END:VCARD\r\n";

        let parsed = parse_vcards(vcf.into());
        assert_eq!(parsed.len(), 1);
        let c = &parsed[0];
        assert_eq!(c.display_name, "Müller, Anna");
        assert_eq!(c.phones[0].normalized, "+491701234567");
        assert_eq!(c.labels, vec!["Familie", "Wichtig"]);
        assert!(c.stable_id.starts_with("ldc_"));

        let exported = export_vcards(parsed.clone());
        let reparsed = parse_vcards(exported);
        assert_eq!(reparsed.len(), 1);
        assert_eq!(reparsed[0].stable_id, c.stable_id);
        assert_eq!(reparsed[0].content_hash, c.content_hash);
    }

    #[test]
    fn contact_diff_handles_insert_update_delete_and_label_filter() {
        let p1 = canonicalize_contact(ContactRecord {
            stable_id: String::new(),
            source_key: "k1".into(),
            display_name: "Alice".into(),
            given_name: "Alice".into(),
            family_name: "A".into(),
            organization: String::new(),
            phones: vec![ContactPhone {
                number: "+49 171 0001".into(),
                normalized: "+491710001".into(),
                label: "CELL".into(),
            }],
            emails: vec![],
            labels: vec!["Kunden".into()],
            notes: String::new(),
            content_hash: String::new(),
        });
        let mut p1_edited = p1.clone();
        p1_edited.display_name = "Alice Updated".into();
        p1_edited.content_hash.clear();

        let p2_new = ContactRecord {
            stable_id: String::new(),
            source_key: "k2".into(),
            display_name: "Bob".into(),
            given_name: "Bob".into(),
            family_name: "B".into(),
            organization: String::new(),
            phones: vec![],
            emails: vec![ContactEmail {
                address: "bob@example.com".into(),
                label: "WORK".into(),
            }],
            labels: vec!["Kunden".into()],
            notes: String::new(),
            content_hash: String::new(),
        };

        let p3_excluded = ContactRecord {
            stable_id: String::new(),
            source_key: "k3".into(),
            display_name: "Private Only".into(),
            given_name: "Private".into(),
            family_name: "Only".into(),
            organization: String::new(),
            phones: vec![],
            emails: vec![],
            labels: vec!["Privat".into()],
            notes: String::new(),
            content_hash: String::new(),
        };

        let old_deleted = canonicalize_contact(ContactRecord {
            stable_id: String::new(),
            source_key: "k_old".into(),
            display_name: "Old Contact".into(),
            given_name: "Old".into(),
            family_name: "Contact".into(),
            organization: String::new(),
            phones: vec![],
            emails: vec![],
            labels: vec!["Kunden".into()],
            notes: String::new(),
            content_hash: String::new(),
        });

        let diff = compute_contacts_diff(
            vec![p1_edited, p2_new, p3_excluded],
            vec![p1.clone(), old_deleted.clone()],
            vec!["Kunden".into()],
        );

        assert_eq!(diff.to_insert.len(), 1);
        assert_eq!(diff.to_insert[0].display_name, "Bob");
        assert_eq!(diff.to_update.len(), 1);
        assert_eq!(diff.to_update[0].display_name, "Alice Updated");
        assert_eq!(diff.to_delete_stable_ids, vec![old_deleted.stable_id]);
        assert_eq!(diff.unchanged_count, 0);
    }
}
