use hmac::{Hmac, Mac};
use sha2::Sha256;
use std::collections::HashMap;
use std::sync::Mutex;
use subtle::ConstantTimeEq;

type HmacSha256 = Hmac<Sha256>;

const MAX_SKEW_PAST_MS: i64 = 30_000;
const MAX_SKEW_FUTURE_MS: i64 = 10_000;
const NONCE_TTL_MS: i64 = 60_000;
const MAX_NONCE_ENTRIES: usize = 4096;

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct IpcExtraEntry {
    pub key: String,
    pub value: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum IpcVerifyOutcome {
    Valid,
    ExpiredTimestamp,
    FutureTimestamp,
    ReplayDetected,
    InvalidSignature,
    MalformedInput,
}

/// Deterministic length-prefixed canonical encoding over action + sorted extras + timestamp + nonce.
/// Prevents delimiter/concatenation ambiguity across IPC boundaries.
#[uniffi::export]
pub fn build_ipc_canonical_payload(
    action: String,
    extras: Vec<IpcExtraEntry>,
    timestamp_ms: i64,
    nonce: String,
) -> Vec<u8> {
    let mut sorted = extras;
    sorted.sort_by(|a, b| a.key.cmp(&b.key).then_with(|| a.value.cmp(&b.value)));

    let mut out = Vec::with_capacity(128 + sorted.len() * 32);
    out.extend_from_slice(b"LANDIAN-IPC-V2\x00");
    push_len_prefixed(&mut out, action.as_bytes());
    out.extend_from_slice(&timestamp_ms.to_be_bytes());
    push_len_prefixed(&mut out, nonce.as_bytes());
    out.extend_from_slice(&(sorted.len() as u32).to_be_bytes());
    for entry in sorted {
        push_len_prefixed(&mut out, entry.key.as_bytes());
        push_len_prefixed(&mut out, entry.value.as_bytes());
    }
    out
}

fn push_len_prefixed(buf: &mut Vec<u8>, bytes: &[u8]) {
    buf.extend_from_slice(&(bytes.len() as u32).to_be_bytes());
    buf.extend_from_slice(bytes);
}

#[uniffi::export]
pub fn compute_ipc_hmac_hex(key_bytes: Vec<u8>, canonical_payload: Vec<u8>) -> String {
    let Ok(mut mac) = HmacSha256::new_from_slice(&key_bytes) else {
        return String::new();
    };
    mac.update(&canonical_payload);
    hex::encode_upper(mac.finalize().into_bytes())
}

/// Stateful, thread-safe IPC verifier with Nonce Replay Cache & constant-time MAC check.
/// Secret key material stays inside Android Keystore; Kotlin passes the Keystore-computed expected MAC
/// into `verify_keystore_mac`, OR raw key bytes in tests via `verify_with_key_bytes`.
#[derive(uniffi::Object)]
pub struct IpcAuthVerifier {
    seen_nonces: Mutex<HashMap<String, i64>>,
}

#[uniffi::export]
impl IpcAuthVerifier {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self {
            seen_nonces: Mutex::new(HashMap::new()),
        }
    }

    pub fn verify_keystore_mac(
        &self,
        timestamp_ms: i64,
        nonce: String,
        provided_sig_hex: String,
        expected_sig_hex: String,
        now_ms: i64,
    ) -> IpcVerifyOutcome {
        if nonce.len() < 16 || provided_sig_hex.len() != 64 || expected_sig_hex.len() != 64 {
            return IpcVerifyOutcome::MalformedInput;
        }
        let delta = now_ms - timestamp_ms;
        if delta > MAX_SKEW_PAST_MS {
            return IpcVerifyOutcome::ExpiredTimestamp;
        }
        if delta < -MAX_SKEW_FUTURE_MS {
            return IpcVerifyOutcome::FutureTimestamp;
        }

        let Ok(provided) = hex::decode(&provided_sig_hex) else {
            return IpcVerifyOutcome::MalformedInput;
        };
        let Ok(expected) = hex::decode(&expected_sig_hex) else {
            return IpcVerifyOutcome::MalformedInput;
        };

        if provided.len() != expected.len() || provided.ct_eq(&expected).unwrap_u8() != 1 {
            return IpcVerifyOutcome::InvalidSignature;
        }

        let mut cache = self.seen_nonces.lock().unwrap_or_else(|e| e.into_inner());
        cache.retain(|_, seen_at| now_ms - *seen_at <= NONCE_TTL_MS);

        if cache.contains_key(&nonce) {
            return IpcVerifyOutcome::ReplayDetected;
        }
        if cache.len() >= MAX_NONCE_ENTRIES {
            // Evict oldest half if flooded
            let cutoff = now_ms - (NONCE_TTL_MS / 2);
            cache.retain(|_, seen_at| *seen_at >= cutoff);
        }
        cache.insert(nonce, now_ms);
        IpcVerifyOutcome::Valid
    }

    pub fn verify_with_key_bytes(
        &self,
        key_bytes: Vec<u8>,
        action: String,
        extras: Vec<IpcExtraEntry>,
        timestamp_ms: i64,
        nonce: String,
        provided_sig_hex: String,
        now_ms: i64,
    ) -> IpcVerifyOutcome {
        if key_bytes.len() < 16 || action.is_empty() {
            return IpcVerifyOutcome::MalformedInput;
        }
        let payload = build_ipc_canonical_payload(action, extras, timestamp_ms, nonce.clone());
        let expected = compute_ipc_hmac_hex(key_bytes, payload);
        self.verify_keystore_mac(timestamp_ms, nonce, provided_sig_hex, expected, now_ms)
    }

    pub fn clear_nonces(&self) {
        if let Ok(mut cache) = self.seen_nonces.lock() {
            cache.clear();
        }
    }
}

impl Default for IpcAuthVerifier {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hmac_validates_extras_and_rejects_replay_and_tampering() {
        let verifier = IpcAuthVerifier::new();
        let key = vec![0x42u8; 32];
        let now = 1_750_000_000_000i64;
        let nonce = "a1b2c3d4e5f6070899aabbccddeeff00".to_string();
        let extras = vec![
            IpcExtraEntry {
                key: "packageName".into(),
                value: "com.whatsapp".into(),
            },
            IpcExtraEntry {
                key: "shouldFreeze".into(),
                value: "true".into(),
            },
        ];

        let payload = build_ipc_canonical_payload(
            "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH".into(),
            extras.clone(),
            now,
            nonce.clone(),
        );
        let sig = compute_ipc_hmac_hex(key.clone(), payload);

        // First verification succeeds
        assert_eq!(
            verifier.verify_with_key_bytes(
                key.clone(),
                "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH".into(),
                extras.clone(),
                now,
                nonce.clone(),
                sig.clone(),
                now + 500
            ),
            IpcVerifyOutcome::Valid
        );

        // Replaying same nonce is rejected!
        assert_eq!(
            verifier.verify_with_key_bytes(
                key.clone(),
                "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH".into(),
                extras.clone(),
                now,
                nonce.clone(),
                sig.clone(),
                now + 1000
            ),
            IpcVerifyOutcome::ReplayDetected
        );

        // Tampering with an extra (e.g. changing packageName) fails signature!
        let tampered = vec![
            IpcExtraEntry {
                key: "packageName".into(),
                value: "com.evil.app".into(),
            },
            IpcExtraEntry {
                key: "shouldFreeze".into(),
                value: "true".into(),
            },
        ];
        assert_eq!(
            verifier.verify_with_key_bytes(
                key.clone(),
                "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH".into(),
                tampered,
                now,
                "ffeeddccbbaa99887766554433221100".into(),
                sig.clone(),
                now + 1000
            ),
            IpcVerifyOutcome::InvalidSignature
        );

        // Expired timestamp fails
        assert_eq!(
            verifier.verify_with_key_bytes(
                key,
                "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH".into(),
                extras,
                now - 60_000,
                "11223344556677889900aabbccddeeff".into(),
                sig,
                now
            ),
            IpcVerifyOutcome::ExpiredTimestamp
        );
    }
}
