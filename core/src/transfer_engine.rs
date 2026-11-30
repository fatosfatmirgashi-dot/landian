use crate::error::CoreError;
use serde::{Deserialize, Serialize};
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::UNIX_EPOCH;

const MIN_CHUNK_SIZE: usize = 16 * 1024;
const MAX_CHUNK_SIZE: usize = 8 * 1024 * 1024;
const DEFAULT_CHUNK_SIZE: usize = 256 * 1024;

#[uniffi::export(callback_interface)]
pub trait TransferProgressCallback: Send + Sync {
    fn on_progress(&self, bytes_copied: u64, total_bytes: u64);
    fn is_cancelled(&self) -> bool;
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TransferResult {
    pub bytes_copied: u64,
    pub total_bytes: u64,
    pub blake3_hex: String,
    pub resumed_from_bytes: u64,
    pub completed: bool,
}

#[derive(Debug, Serialize, Deserialize)]
struct TransferCheckpoint {
    source_path: String,
    source_len: u64,
    source_mtime_ms: i64,
    bytes_written: u64,
}

fn part_path_for(dest: &Path) -> PathBuf {
    let mut os = dest.as_os_str().to_os_string();
    os.push(".landian.part");
    PathBuf::from(os)
}

fn meta_path_for(dest: &Path) -> PathBuf {
    let mut os = dest.as_os_str().to_os_string();
    os.push(".landian.meta.json");
    PathBuf::from(os)
}

fn file_mtime_ms(meta: &fs::Metadata) -> i64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn compute_blake3_internal(path: &Path) -> Result<String, CoreError> {
    let mut file = File::open(path)?;
    let mut hasher = blake3::Hasher::new();
    let mut buf = vec![0u8; DEFAULT_CHUNK_SIZE];
    loop {
        let n = file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hasher.finalize().to_hex().to_string())
}

#[uniffi::export]
pub fn compute_file_blake3(path: String) -> Result<String, CoreError> {
    compute_blake3_internal(Path::new(&path))
}

#[uniffi::export]
pub fn compute_bytes_blake3(data: Vec<u8>) -> String {
    blake3::hash(&data).to_hex().to_string()
}

/// Streaming BLAKE3 hasher for Android SAF/ContentResolver streams where only InputStream chunks exist.
#[derive(uniffi::Object)]
pub struct StreamingBlake3Hasher {
    hasher: Mutex<blake3::Hasher>,
    bytes_hashed: Mutex<u64>,
}

#[uniffi::export]
impl StreamingBlake3Hasher {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self {
            hasher: Mutex::new(blake3::Hasher::new()),
            bytes_hashed: Mutex::new(0),
        }
    }

    pub fn update(&self, chunk: Vec<u8>) {
        if let Ok(mut h) = self.hasher.lock() {
            h.update(&chunk);
        }
        if let Ok(mut b) = self.bytes_hashed.lock() {
            *b = b.saturating_add(chunk.len() as u64);
        }
    }

    pub fn bytes_hashed(&self) -> u64 {
        self.bytes_hashed.lock().map(|b| *b).unwrap_or(0)
    }

    pub fn finalize_hex(&self) -> String {
        self.hasher
            .lock()
            .map(|h| h.finalize().to_hex().to_string())
            .unwrap_or_default()
    }
}

impl Default for StreamingBlake3Hasher {
    fn default() -> Self {
        Self::new()
    }
}

/// Copies a file in configurable chunks with BLAKE3 integrity verification, progress callbacks,
/// cooperative cancellation, and automatic resume from `.landian.part` checkpoints.
#[uniffi::export]
pub fn copy_file_chunked_resumable(
    source_path: String,
    dest_path: String,
    chunk_size_bytes: u32,
    verify_source_checksum: bool,
    callback: Option<Box<dyn TransferProgressCallback>>,
) -> Result<TransferResult, CoreError> {
    let src = Path::new(&source_path);
    let dst = Path::new(&dest_path);

    let src_meta = fs::metadata(src)?;
    if !src_meta.is_file() {
        return Err(CoreError::InvalidInput {
            detail: format!("Source is not a regular file: {source_path}"),
        });
    }
    let total_bytes = src_meta.len();
    let src_mtime_ms = file_mtime_ms(&src_meta);

    if let Some(parent) = dst.parent() {
        if !parent.as_os_str().is_empty() {
            fs::create_dir_all(parent)?;
        }
    }

    let part_path = part_path_for(dst);
    let meta_path = meta_path_for(dst);

    let chunk_size = if chunk_size_bytes == 0 {
        DEFAULT_CHUNK_SIZE
    } else {
        (chunk_size_bytes as usize).clamp(MIN_CHUNK_SIZE, MAX_CHUNK_SIZE)
    };

    // Determine if we can safely resume from an existing partial transfer
    let mut resume_offset: u64 = 0;
    if part_path.exists() && meta_path.exists() {
        if let Ok(meta_raw) = fs::read_to_string(&meta_path) {
            if let Ok(cp) = serde_json::from_str::<TransferCheckpoint>(&meta_raw) {
                if let Ok(part_meta) = fs::metadata(&part_path) {
                    if cp.source_len == total_bytes
                        && cp.source_mtime_ms == src_mtime_ms
                        && cp.bytes_written <= total_bytes
                        && part_meta.len() >= cp.bytes_written
                    {
                        resume_offset = cp.bytes_written;
                    }
                }
            }
        }
    }

    let mut src_file = File::open(src)?;
    let mut part_file = if resume_offset > 0 {
        let mut f = OpenOptions::new().read(true).write(true).open(&part_path)?;
        f.set_len(resume_offset)?;
        f.seek(SeekFrom::Start(resume_offset))?;
        src_file.seek(SeekFrom::Start(resume_offset))?;
        f
    } else {
        OpenOptions::new()
            .create(true)
            .truncate(true)
            .read(true)
            .write(true)
            .open(&part_path)?
    };

    let mut bytes_copied = resume_offset;
    let mut buf = vec![0u8; chunk_size];

    if let Some(ref cb) = callback {
        cb.on_progress(bytes_copied, total_bytes);
    }

    let mut chunks_since_checkpoint: usize = 0;
    loop {
        if let Some(ref cb) = callback {
            if cb.is_cancelled() {
                part_file.flush()?;
                write_checkpoint(
                    &meta_path,
                    &TransferCheckpoint {
                        source_path: source_path.clone(),
                        source_len: total_bytes,
                        source_mtime_ms: src_mtime_ms,
                        bytes_written: bytes_copied,
                    },
                )?;
                return Ok(TransferResult {
                    bytes_copied,
                    total_bytes,
                    blake3_hex: String::new(),
                    resumed_from_bytes: resume_offset,
                    completed: false,
                });
            }
        }

        let n = src_file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        part_file.write_all(&buf[..n])?;
        bytes_copied = bytes_copied.saturating_add(n as u64);
        chunks_since_checkpoint += 1;

        if chunks_since_checkpoint >= 4 {
            chunks_since_checkpoint = 0;
            write_checkpoint(
                &meta_path,
                &TransferCheckpoint {
                    source_path: source_path.clone(),
                    source_len: total_bytes,
                    source_mtime_ms: src_mtime_ms,
                    bytes_written: bytes_copied,
                },
            )?;
        }

        if let Some(ref cb) = callback {
            cb.on_progress(bytes_copied, total_bytes);
        }
    }

    part_file.flush()?;
    drop(part_file);

    let dest_hash = compute_blake3_internal(&part_path)?;
    if verify_source_checksum {
        let src_hash = compute_blake3_internal(src)?;
        if dest_hash != src_hash {
            return Err(CoreError::ChecksumMismatch {
                expected: src_hash,
                actual: dest_hash,
            });
        }
    }

    if dst.exists() {
        let _ = fs::remove_file(dst);
    }
    fs::rename(&part_path, dst)?;
    let _ = fs::remove_file(&meta_path);

    if let Some(ref cb) = callback {
        cb.on_progress(total_bytes, total_bytes);
    }

    Ok(TransferResult {
        bytes_copied,
        total_bytes,
        blake3_hex: dest_hash,
        resumed_from_bytes: resume_offset,
        completed: true,
    })
}

fn write_checkpoint(meta_path: &Path, checkpoint: &TransferCheckpoint) -> Result<(), CoreError> {
    let serialized = serde_json::to_string(checkpoint)?;
    fs::write(meta_path, serialized)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
    use std::sync::Arc;
    use tempfile::tempdir;

    struct CancelAfterBytes {
        limit: u64,
        last_bytes: Arc<AtomicU64>,
        cancel_enabled: Arc<AtomicBool>,
    }

    impl TransferProgressCallback for CancelAfterBytes {
        fn on_progress(&self, bytes_copied: u64, _total_bytes: u64) {
            self.last_bytes.store(bytes_copied, Ordering::SeqCst);
        }

        fn is_cancelled(&self) -> bool {
            self.cancel_enabled.load(Ordering::SeqCst)
                && self.last_bytes.load(Ordering::SeqCst) >= self.limit
        }
    }

    #[test]
    fn chunked_copy_cancel_and_resume_with_blake3_verification() {
        let dir = tempdir().unwrap();
        let src = dir.path().join("photo.bin");
        let dst = dir.path().join("out/photo.bin");

        // 160 KiB deterministic payload
        let payload: Vec<u8> = (0..(160 * 1024)).map(|i| (i % 251) as u8).collect();
        fs::write(&src, &payload).unwrap();
        let expected_hash = compute_bytes_blake3(payload.clone());

        let last_bytes = Arc::new(AtomicU64::new(0));
        let cancel_enabled = Arc::new(AtomicBool::new(true));

        // First attempt cancels after 64 KiB
        let first = copy_file_chunked_resumable(
            src.to_string_lossy().to_string(),
            dst.to_string_lossy().to_string(),
            32 * 1024,
            true,
            Some(Box::new(CancelAfterBytes {
                limit: 64 * 1024,
                last_bytes: last_bytes.clone(),
                cancel_enabled: cancel_enabled.clone(),
            })),
        )
        .unwrap();

        assert!(!first.completed);
        assert_eq!(first.resumed_from_bytes, 0);
        assert!(first.bytes_copied >= 64 * 1024);
        assert!(!dst.exists());

        // Second attempt resumes from partial checkpoint and verifies BLAKE3
        cancel_enabled.store(false, Ordering::SeqCst);
        let second = copy_file_chunked_resumable(
            src.to_string_lossy().to_string(),
            dst.to_string_lossy().to_string(),
            32 * 1024,
            true,
            Some(Box::new(CancelAfterBytes {
                limit: u64::MAX,
                last_bytes,
                cancel_enabled,
            })),
        )
        .unwrap();

        assert!(second.completed);
        assert_eq!(second.resumed_from_bytes, first.bytes_copied);
        assert_eq!(second.bytes_copied, payload.len() as u64);
        assert_eq!(second.blake3_hex, expected_hash);
        assert_eq!(fs::read(&dst).unwrap(), payload);
    }

    #[test]
    fn streaming_blake3_matches_direct_hash() {
        let data = b"Landian blue drop cross-profile sync payload".to_vec();
        let direct = compute_bytes_blake3(data.clone());
        let streamer = StreamingBlake3Hasher::new();
        streamer.update(data[..15].to_vec());
        streamer.update(data[15..].to_vec());
        assert_eq!(streamer.bytes_hashed(), data.len() as u64);
        assert_eq!(streamer.finalize_hex(), direct);
    }
}
