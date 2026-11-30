use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum CoreError {
    #[error("I/O error: {detail}")]
    Io { detail: String },
    #[error("Database error: {detail}")]
    Database { detail: String },
    #[error("Serialization error: {detail}")]
    Serialization { detail: String },
    #[error("Invalid input: {detail}")]
    InvalidInput { detail: String },
    #[error("Checksum mismatch: expected {expected}, actual {actual}")]
    ChecksumMismatch { expected: String, actual: String },
}

impl From<std::io::Error> for CoreError {
    fn from(err: std::io::Error) -> Self {
        CoreError::Io {
            detail: err.to_string(),
        }
    }
}

impl From<rusqlite::Error> for CoreError {
    fn from(err: rusqlite::Error) -> Self {
        CoreError::Database {
            detail: err.to_string(),
        }
    }
}

impl From<serde_json::Error> for CoreError {
    fn from(err: serde_json::Error) -> Self {
        CoreError::Serialization {
            detail: err.to_string(),
        }
    }
}
