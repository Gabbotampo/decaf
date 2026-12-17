//! What a chain of writers has put into its sink at a given moment.
//!
//! The runtime keeps the text a writer chain was given, per sink, and encodes it with the sink's
//! charset when a file is committed or a `ByteArrayOutputStream` is read. That is Java's answer
//! only while the chain is *settled*: Java's `OutputStreamWriter` holds up to 8192 bytes back until
//! `flush`/`close`, a `BufferedWriter` holds up to 8192 chars, each `OutputStreamWriter` writes its
//! own UTF-16 byte-order mark, and a raw `write(int)` to the byte stream goes around the writers
//! altogether. This module tracks the chain so that a read of a `ByteArrayOutputStream` is
//! answered only when the text is exactly what the stream holds (`jdk-25.0.5` oracle:
//! `tests/fixtures/utf16_writer_bom`), and counted otherwise.

use std::collections::{BTreeMap, BTreeSet};

/// Most UTF-16 units a writer may hold unflushed before Java could have spilled some of them to
/// the sink. `StreamEncoder` buffers 8192 bytes and a unit encodes to at most 3 bytes in the
/// charsets the model encodes (a pair is 4 bytes for two units), so 2000 units stay below it.
pub(crate) const SPILL_UNITS: usize = 2000;

/// Bookkeeping for the writers over modelled byte sinks.
#[derive(Default)]
pub(crate) struct IoMem {
    /// A writer marker to the marker of the writer or stream it wraps.
    wraps: BTreeMap<String, String>,
    /// Writers holding text written since their last flush: marker to sink key and unit count.
    dirty: BTreeMap<String, (String, usize)>,
    /// How many writer chains were opened over each byte sink.
    chains: BTreeMap<String, u32>,
    /// `PrintWriter`s built with `autoFlush`.
    autoflush: BTreeSet<String>,
    /// File sinks a writer has held more than [`SPILL_UNITS`] back from: Java may have written
    /// part of it to the file already, which a reader of the file would see.
    spilled: BTreeSet<String>,
}

impl IoMem {
    pub(crate) fn wrap(&mut self, marker: &str, wrapped: &str) {
        self.wraps.insert(marker.to_owned(), wrapped.to_owned());
    }

    /// A chain that encodes into the byte sink `sink` was opened; the number of chains it has now.
    pub(crate) fn open_chain(&mut self, sink: &str) -> u32 {
        let count = self.chains.entry(sink.to_owned()).or_default();
        *count += 1;
        *count
    }

    pub(crate) fn set_autoflush(&mut self, marker: &str) {
        self.autoflush.insert(marker.to_owned());
    }

    pub(crate) fn autoflush(&self, marker: &str) -> bool {
        self.autoflush.contains(marker)
    }

    /// `units` UTF-16 units went into the buffering writer `marker`; whether it now holds more
    /// than [`SPILL_UNITS`].
    pub(crate) fn wrote(&mut self, marker: &str, sink: &str, units: usize) -> bool {
        let entry = self
            .dirty
            .entry(marker.to_owned())
            .or_insert_with(|| (sink.to_owned(), 0));
        entry.1 = entry.1.saturating_add(units);
        entry.1 > SPILL_UNITS
    }

    /// The file sink `sink` may hold part of the text a writer is holding back.
    pub(crate) fn spill(&mut self, sink: &str) {
        self.spilled.insert(sink.to_owned());
    }

    /// Whether a reader of the file sink `sink` may see part of a writer's held-back text.
    pub(crate) fn is_spilled(&self, sink: &str) -> bool {
        self.spilled.contains(sink)
    }

    /// `marker` was flushed or closed: it and every writer below it hold nothing back. A writer
    /// above it still may, and stays pending.
    pub(crate) fn flushed(&mut self, marker: &str) {
        let mut current = marker.to_owned();
        let mut guard = 0;
        loop {
            self.dirty.remove(&current);
            guard += 1;
            match self.wraps.get(&current) {
                Some(next) if guard < 64 => current = next.clone(),
                _ => break,
            }
        }
        let dirty = &self.dirty;
        self.spilled
            .retain(|sink| dirty.values().any(|(key, _)| key == sink));
    }

    /// Whether some writer over `sink` still holds text back.
    pub(crate) fn pending(&self, sink: &str) -> bool {
        self.dirty.values().any(|(key, _)| key == sink)
    }
}

/// Whether `sink` is a `ByteArrayOutputStream`'s own text sink.
pub(crate) fn is_byte_sink(sink: &str) -> bool {
    sink.starts_with("mem:") && sink.contains("java/io/ByteArrayOutputStream#")
}

/// Whether `class` is a writer that holds text back until it is flushed.
pub(crate) fn buffers_chars(class: &str) -> bool {
    matches!(
        class,
        "java/io/OutputStreamWriter"
            | "java/io/BufferedWriter"
            | "java/io/FileWriter"
            | "java/io/PrintWriter"
            | "java/io/Writer"
    )
}

/// Whether `class` is a stream of bytes a writer chain encodes into.
pub(crate) fn is_byte_stream(class: &str) -> bool {
    matches!(
        class,
        "java/io/ByteArrayOutputStream"
            | "java/io/OutputStream"
            | "java/io/FileOutputStream"
            | "java/io/PrintStream"
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flush_clears_the_writer_and_the_ones_it_wraps_only() {
        let mut mem = IoMem::default();
        mem.wrap("outer", "inner");
        mem.wrote("outer", "mem:a", 3);
        mem.wrote("inner", "mem:a", 1);
        mem.flushed("inner");
        assert!(mem.pending("mem:a"), "the outer writer still holds text");
        mem.flushed("outer");
        assert!(!mem.pending("mem:a"));
    }

    #[test]
    fn a_writer_spills_past_the_limit_until_it_is_flushed() {
        let mut mem = IoMem::default();
        assert!(!mem.wrote("w", "file:a", SPILL_UNITS));
        assert!(mem.wrote("w", "file:a", 1));
        mem.spill("file:a");
        assert!(mem.is_spilled("file:a"));
        mem.flushed("w");
        assert!(!mem.is_spilled("file:a"));
    }
}
