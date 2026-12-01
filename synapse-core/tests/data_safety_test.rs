//! Regression tests for data-loss bugs in merge, incoming writes and chunk storage.
//!
//! Each test sets up the exact situation that used to lose or corrupt user data
//! and asserts the user's bytes survive.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Arc;

use synapse_core::chunker::Chunker;
use synapse_core::conflict::ConflictEngine;
use synapse_core::dag::RevisionNode;
use synapse_core::engine::SyncEngine;
use synapse_core::storage::{FolderRecord, StorageEngine};

const FOLDER: &str = "docs";

struct Env {
    root: PathBuf,
    folder: PathBuf,
    storage: StorageEngine,
    engine: SyncEngine,
}

impl Env {
    fn new() -> Self {
        let root = std::env::temp_dir().join(format!("synapse_safety_{}", uuid::Uuid::new_v4()));
        let folder = root.join("docs");
        fs::create_dir_all(&folder).unwrap();
        let storage = StorageEngine::new(&root).unwrap();
        let (tx, _) = tokio::sync::broadcast::channel(128);
        let conflicts = Arc::new(ConflictEngine::new(storage.clone(), tx.clone(), "local_dev".into()));
        let engine = SyncEngine::new(storage.clone(), conflicts, tx, "local_dev".into());
        storage
            .add_folder(&FolderRecord::new(FOLDER, folder.to_string_lossy()))
            .unwrap();
        Self { root, folder, storage, engine }
    }

    /// Builds a remote revision of `content` with the given parents and stores its
    /// chunks, the way the P2P layer does before calling reconcile.
    fn remote(&self, parents: Vec<String>, content: &str) -> (RevisionNode, Vec<String>) {
        let (chunks, manifest) = Chunker::default().chunk_slice(content.as_bytes());
        for (info, data) in &chunks {
            self.storage.put_chunk(&info.chunk_hash, data).unwrap();
        }
        let hashes = chunks.into_iter().map(|(c, _)| c.chunk_hash).collect();
        let rev = RevisionNode::new(
            parents,
            manifest,
            "remote_dev".into(),
            7,
            chrono::Utc::now().timestamp_nanos_opt().unwrap_or(0),
            content.len() as u64,
        );
        (rev, hashes)
    }

    fn apply(&self, rel: &str, rev: &RevisionNode, hashes: &[String], content: &str) {
        self.engine
            .reconcile_remote_revision(FOLDER, rel, rev, hashes, content.as_bytes())
            .unwrap();
    }

    fn read(&self, rel: &str) -> String {
        fs::read_to_string(self.folder.join(rel)).unwrap()
    }

    fn pending_conflicts(&self) -> usize {
        self.storage.list_pending_conflicts().unwrap().len()
    }
}

impl Drop for Env {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.root);
    }
}

fn find_file(dir: &Path, name: &str) -> Option<PathBuf> {
    for entry in fs::read_dir(dir).ok()? {
        let path = entry.ok()?.path();
        if path.is_dir() {
            if let Some(found) = find_file(&path, name) {
                return Some(found);
            }
        } else if path.file_name().and_then(|n| n.to_str()) == Some(name) {
            return Some(path);
        }
    }
    None
}

/// Two devices created the same path independently (no common ancestor). The old
/// merge used "" as the base, reported a clean merge and wrote an EMPTY file.
#[test]
fn unrelated_histories_are_quarantined_not_emptied() {
    let env = Env::new();
    let local = "written on this device\n";
    fs::write(env.folder.join("notes.txt"), local).unwrap();
    env.engine.index_single_file(FOLDER, "notes.txt").unwrap();

    let remote = "written on the other device\n";
    let (rev, hashes) = env.remote(vec![], remote);
    env.apply("notes.txt", &rev, &hashes, remote);

    assert_eq!(env.read("notes.txt"), local, "local file must be left untouched");
    assert_eq!(env.pending_conflicts(), 1, "divergence must be quarantined");
}

/// A file exists on disk but was never indexed (e.g. created just before sync,
/// or in a folder that was just added). The incoming version used to overwrite it.
#[test]
fn untracked_local_file_is_not_overwritten() {
    let env = Env::new();
    let local = "draft the user just typed\n";
    fs::write(env.folder.join("draft.md"), local).unwrap();

    let remote = "a different file from a peer\n";
    let (rev, hashes) = env.remote(vec![], remote);
    env.apply("draft.md", &rev, &hashes, remote);

    assert_eq!(env.read("draft.md"), local);
    assert_eq!(env.pending_conflicts(), 1);
}

/// Same bytes on both sides with unrelated histories: join quietly, no conflict.
#[test]
fn untracked_identical_file_joins_without_conflict() {
    let env = Env::new();
    let content = "same on both devices\n";
    fs::write(env.folder.join("same.txt"), content).unwrap();

    let (rev, hashes) = env.remote(vec![], content);
    env.apply("same.txt", &rev, &hashes, content);

    assert_eq!(env.read("same.txt"), content);
    assert_eq!(env.pending_conflicts(), 0);
    let record = env.storage.get_file(FOLDER, "same.txt").unwrap().unwrap();
    let head = env.storage.get_revision(&record.current_revision).unwrap().unwrap();
    assert!(head.parent_2.is_some(), "histories should be joined by a merge revision");
}

/// The user edited a tracked file, but the watcher hadn't indexed the edit yet when
/// a remote descendant of the old version arrived. The fast-forward used to
/// overwrite the edit. Now the edit is indexed first and merged.
#[test]
fn unscanned_local_edit_survives_remote_fast_forward() {
    let env = Env::new();
    let base = "title\nline 2\nline 3\nline 4\nline 5\n";
    fs::write(env.folder.join("doc.txt"), base).unwrap();
    env.engine.index_single_file(FOLDER, "doc.txt").unwrap();
    let base_rev = env.storage.get_file(FOLDER, "doc.txt").unwrap().unwrap().current_revision;

    // Local edit on disk, not indexed. Different length so it's detectable even on
    // filesystems with coarse mtimes.
    let local = "title (edited locally)\nline 2\nline 3\nline 4\nline 5\n";
    fs::write(env.folder.join("doc.txt"), local).unwrap();

    // Remote edits a distant line on top of the old base.
    let remote = "title\nline 2\nline 3\nline 4\nline 5 (edited remotely)\n";
    let (rev, hashes) = env.remote(vec![base_rev], remote);
    env.apply("doc.txt", &rev, &hashes, remote);

    assert_eq!(
        env.read("doc.txt"),
        "title (edited locally)\nline 2\nline 3\nline 4\nline 5 (edited remotely)\n"
    );
    assert_eq!(env.pending_conflicts(), 0);
}

/// Merge must not turn Windows line endings into Unix ones.
#[test]
fn merge_keeps_crlf_line_endings() {
    let env = Env::new();
    let base = "a\r\nb\r\nc\r\nd\r\n";
    fs::write(env.folder.join("win.txt"), base).unwrap();
    env.engine.index_single_file(FOLDER, "win.txt").unwrap();
    let base_rev = env.storage.get_file(FOLDER, "win.txt").unwrap().unwrap().current_revision;

    fs::write(env.folder.join("win.txt"), "A\r\nb\r\nc\r\nd\r\n").unwrap();
    env.engine.index_single_file(FOLDER, "win.txt").unwrap();

    let remote = "a\r\nb\r\nc\r\nD\r\n";
    let (rev, hashes) = env.remote(vec![base_rev], remote);
    env.apply("win.txt", &rev, &hashes, remote);

    assert_eq!(env.read("win.txt"), "A\r\nb\r\nc\r\nD\r\n");
}

/// A chunk file truncated by a crash used to stay truncated forever (put_chunk
/// skipped existing files) and be served as-is (get_chunk didn't verify).
#[test]
fn damaged_chunk_is_not_served_and_gets_rewritten() {
    let env = Env::new();
    let data = vec![42u8; 4096];
    let hash = blake3::hash(&data).to_hex().to_string();
    env.storage.put_chunk(&hash, &data).unwrap();

    let path = find_file(&env.root, &format!("{hash}.chunk")).expect("chunk file on disk");
    fs::write(&path, &data[..100]).unwrap(); // simulate a torn write

    assert_eq!(env.storage.get_chunk(&hash).unwrap(), None, "corrupt chunk must not be returned");

    env.storage.put_chunk(&hash, &data).unwrap();
    assert_eq!(env.storage.get_chunk(&hash).unwrap(), Some(data));
}
