//! Semantic 3-Way Merge Algorithm (diff3).
//!
//! Performs line-level 3-way reconciliation across Base, Local, and Remote versions.
//! Distinguishes clean non-overlapping edits from conflicting regions.

use serde::{Deserialize, Serialize};

/// Type of diff hunk in 3-way comparison.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum HunkType {
    Unchanged,
    LocalChange,
    RemoteChange,
    IdenticalChange,
    Conflict,
}

/// Represents an individual region in the 3-way diff.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DiffHunk {
    pub hunk_type: HunkType,
    pub base_lines: Vec<String>,
    pub local_lines: Vec<String>,
    pub remote_lines: Vec<String>,
}

/// Result of 3-way semantic merge.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum MergeResult {
    /// Merged cleanly with no overlapping modifications.
    Clean(String),
    /// Overlapping modifications detected, requiring quarantine and user inspection.
    Conflict {
        overlapping_lines_count: usize,
        hunks: Vec<DiffHunk>,
    },
}

/// Splits text into lines, keeping each line's terminator (LF or CRLF) so the
/// merged output reproduces the original line endings byte for byte.
fn split_lines(text: &str) -> Vec<&str> {
    text.split_inclusive('\n').collect()
}

/// Lines as shown to the UI: without their terminators.
fn display(lines: &[&str]) -> Vec<String> {
    lines
        .iter()
        .map(|l| {
            let l = l.strip_suffix('\n').unwrap_or(l);
            l.strip_suffix('\r').unwrap_or(l).to_string()
        })
        .collect()
}

/// For each base line, the index of the matching line in `other` (if the diff keeps it).
fn matches_against(base: &[&str], other: &[&str]) -> Vec<Option<usize>> {
    let mut out = vec![None; base.len()];
    for op in similar::capture_diff_slices(similar::Algorithm::Myers, base, other) {
        if let similar::DiffOp::Equal { old_index, new_index, len } = op {
            for k in 0..len {
                out[old_index + k] = Some(new_index + k);
            }
        }
    }
    out
}

/// Executes line-level 3-way merge across base, local, and remote contents.
///
/// Classic diff3: the three texts are walked in parallel, alternating between
/// *stable* regions (lines all three agree on) and *unstable* regions (everything
/// between two stable regions). An unstable region is clean when only one side
/// changed it or both made the same change; otherwise it is a conflict. Insertions
/// are regions with an empty base slice, so they are never dropped.
pub fn merge3(base_str: &str, local_str: &str, remote_str: &str) -> MergeResult {
    // Fast-path identical cases
    if local_str == remote_str {
        return MergeResult::Clean(local_str.to_string());
    }
    if base_str == local_str {
        return MergeResult::Clean(remote_str.to_string());
    }
    if base_str == remote_str {
        return MergeResult::Clean(local_str.to_string());
    }

    let base = split_lines(base_str);
    let local = split_lines(local_str);
    let remote = split_lines(remote_str);
    let match_l = matches_against(&base, &local);
    let match_r = matches_against(&base, &remote);

    let (mut o, mut a, mut b) = (0usize, 0usize, 0usize);
    let mut hunks = Vec::new();
    let mut merged = String::with_capacity(local_str.len().max(remote_str.len()));
    let mut overlapping = 0usize;

    loop {
        // Stable run: base, local and remote all hold the same line here.
        let mut k = 0;
        while o + k < base.len() && match_l[o + k] == Some(a + k) && match_r[o + k] == Some(b + k) {
            k += 1;
        }
        if k > 0 {
            let slice = &base[o..o + k];
            merged.extend(slice.iter().copied());
            let lines = display(slice);
            hunks.push(DiffHunk {
                hunk_type: HunkType::Unchanged,
                base_lines: lines.clone(),
                local_lines: lines.clone(),
                remote_lines: lines,
            });
            o += k;
            a += k;
            b += k;
            continue;
        }

        if o == base.len() && a == local.len() && b == remote.len() {
            break;
        }

        // Unstable region ends at the next base line kept by both sides (or at the end).
        let (o_end, a_end, b_end) = (o..base.len())
            .find_map(|i| match (match_l[i], match_r[i]) {
                (Some(x), Some(y)) if x >= a && y >= b => Some((i, x, y)),
                _ => None,
            })
            .unwrap_or((base.len(), local.len(), remote.len()));

        if (o_end, a_end, b_end) == (o, a, b) {
            // Unreachable: such a line would have been consumed as stable above.
            break;
        }

        let base_slice = &base[o..o_end];
        let local_slice = &local[a..a_end];
        let remote_slice = &remote[b..b_end];

        let (hunk_type, chosen): (HunkType, Option<&[&str]>) = if local_slice == base_slice {
            (HunkType::RemoteChange, Some(remote_slice))
        } else if remote_slice == base_slice {
            (HunkType::LocalChange, Some(local_slice))
        } else if local_slice == remote_slice {
            (HunkType::IdenticalChange, Some(local_slice))
        } else {
            overlapping += local_slice.len().max(remote_slice.len()).max(1);
            (HunkType::Conflict, None)
        };

        if let Some(lines) = chosen {
            merged.extend(lines.iter().copied());
        }
        hunks.push(DiffHunk {
            hunk_type,
            base_lines: display(base_slice),
            local_lines: display(local_slice),
            remote_lines: display(remote_slice),
        });

        o = o_end;
        a = a_end;
        b = b_end;
    }

    if overlapping > 0 {
        MergeResult::Conflict {
            overlapping_lines_count: overlapping,
            hunks,
        }
    } else {
        MergeResult::Clean(merged)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn clean(base: &str, local: &str, remote: &str) -> String {
        match merge3(base, local, remote) {
            MergeResult::Clean(m) => m,
            MergeResult::Conflict { hunks, .. } => panic!("expected clean merge, got conflict: {:?}", hunks),
        }
    }

    #[test]
    fn test_clean_non_overlapping_merge() {
        let base = "Line 1\nLine 2\nLine 3\nLine 4\nLine 5\n";
        let local = "Line 1 modified by local\nLine 2\nLine 3\nLine 4\nLine 5\n";
        let remote = "Line 1\nLine 2\nLine 3\nLine 4\nLine 5 modified by remote\n";
        assert_eq!(
            clean(base, local, remote),
            "Line 1 modified by local\nLine 2\nLine 3\nLine 4\nLine 5 modified by remote\n"
        );
    }

    #[test]
    fn test_overlapping_conflict() {
        let base = "Header\nShared Content\nFooter\n";
        let local = "Header\nShared Content edited by Alice\nFooter\n";
        let remote = "Header\nShared Content edited by Bob\nFooter\n";

        match merge3(base, local, remote) {
            MergeResult::Conflict { overlapping_lines_count, hunks } => {
                assert!(overlapping_lines_count > 0);
                assert!(hunks.iter().any(|h| h.hunk_type == HunkType::Conflict));
            }
            MergeResult::Clean(_) => panic!("Expected conflict for overlapping edit"),
        }
    }

    #[test]
    fn test_insertion_and_distant_edit_both_survive() {
        let base = "a\nb\nc\nd\ne\n";
        let local = "a\nx\nb\nc\nd\ne\n"; // insert x after a
        let remote = "a\nb\nc\nd\nE\n"; // edit e
        assert_eq!(clean(base, local, remote), "a\nx\nb\nc\nd\nE\n");
    }

    #[test]
    fn test_insertion_adjacent_to_remote_edit_is_not_lost() {
        // Previously the inserted line was silently dropped and the merge reported clean.
        let base = "a\nb\n";
        let local = "a\nx\nb\n";
        let remote = "a\nB\n";
        match merge3(base, local, remote) {
            MergeResult::Conflict { .. } => {}
            MergeResult::Clean(m) => assert!(m.contains('x') && m.contains('B'), "lost an edit: {m:?}"),
        }
    }

    #[test]
    fn test_multi_line_edit_not_duplicated() {
        // Local rewrites lines 2-4; remote edits line 6.
        let base = "1\n2\n3\n4\n5\n6\n";
        let local = "1\nTWO-FOUR\n5\n6\n";
        let remote = "1\n2\n3\n4\n5\nSIX\n";
        assert_eq!(clean(base, local, remote), "1\nTWO-FOUR\n5\nSIX\n");
    }

    #[test]
    fn test_both_add_to_empty_base_is_conflict() {
        match merge3("", "local only\n", "remote only\n") {
            MergeResult::Conflict { .. } => {}
            MergeResult::Clean(m) => panic!("unrelated contents must not merge cleanly: {m:?}"),
        }
    }

    #[test]
    fn test_crlf_and_missing_final_newline_preserved() {
        let base = "a\r\nb\r\nc";
        let local = "A\r\nb\r\nc";
        let remote = "a\r\nb\r\nC";
        assert_eq!(clean(base, local, remote), "A\r\nb\r\nC");
    }

    #[test]
    fn test_identical_change_on_both_sides() {
        let base = "a\nb\nc\n";
        let remote = "a\nBB\nc\n";
        let local = "a\nBB\nc\nlocal tail\n";
        assert_eq!(clean(base, local, remote), local);
    }

    #[test]
    fn test_hunk_lines_have_no_terminators() {
        match merge3("a\r\nb\r\n", "a\r\nL\r\n", "a\r\nR\r\n") {
            MergeResult::Conflict { hunks, .. } => {
                let c = hunks.iter().find(|h| h.hunk_type == HunkType::Conflict).unwrap();
                assert_eq!(c.local_lines, vec!["L".to_string()]);
                assert_eq!(c.remote_lines, vec!["R".to_string()]);
            }
            MergeResult::Clean(m) => panic!("expected conflict, got {m:?}"),
        }
    }

    /// Randomized check: edits confined to regions separated by untouched lines must
    /// always merge cleanly, and the result must equal applying both edits.
    #[test]
    fn test_randomized_disjoint_edits_merge_exactly() {
        let mut seed: u64 = 0x5EED_1234_ABCD_0001;
        let mut rnd = move |n: usize| -> usize {
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            ((seed >> 33) % n as u64) as usize
        };

        fn edit(lines: &mut Vec<String>, tag: &str, rnd: &mut dyn FnMut(usize) -> usize) {
            let count = 1 + rnd(3);
            for n in 0..count {
                let at = rnd(lines.len().max(1));
                match rnd(3) {
                    0 => lines.insert(at, format!("{tag} inserted {n}")),
                    1 if !lines.is_empty() => lines[at] = format!("{tag} changed {n}"),
                    _ if lines.len() > 1 => {
                        lines.remove(at);
                    }
                    _ => lines.push(format!("{tag} appended {n}")),
                }
            }
        }
        let join = |parts: &[&Vec<String>]| -> String {
            parts.iter().flat_map(|v| v.iter()).map(|l| format!("{l}\n")).collect()
        };

        for round in 0..500 {
            let head: Vec<String> = (0..5 + rnd(15)).map(|i| format!("head {i}")).collect();
            let gap: Vec<String> = (0..2).map(|i| format!("gap {i}")).collect();
            let tail: Vec<String> = (0..5 + rnd(15)).map(|i| format!("tail {i}")).collect();

            let mut head_l = head.clone();
            edit(&mut head_l, "local", &mut rnd);
            let mut tail_r = tail.clone();
            edit(&mut tail_r, "remote", &mut rnd);

            let base = join(&[&head, &gap, &tail]);
            let local = join(&[&head_l, &gap, &tail]);
            let remote = join(&[&head, &gap, &tail_r]);
            let expected = join(&[&head_l, &gap, &tail_r]);
            assert_eq!(clean(&base, &local, &remote), expected, "round {round}");
        }
    }
}
