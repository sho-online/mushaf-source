use crate::boxes::{self, ByAyah, ByPage};
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

/// The data root: a directory holding quran_uthmani.txt, surah_pages.json,
/// ayah_boxes*.bin, tafsir/, adhkar.json, stories.json, pages/ and fonts/.
pub struct Store {
    root: PathBuf,
    by_page: Mutex<Option<Option<ByPage>>>,
    by_ayah: Mutex<Option<(Vec<u8>, Option<ByAyah>)>>,
    quran: Mutex<Option<std::collections::HashMap<(u32, u32), String>>>,
}

impl Store {
    pub fn open(root: &Path) -> io::Result<Store> {
        if !root.is_dir() {
            return Err(io::Error::new(io::ErrorKind::NotFound, "data root missing"));
        }
        Ok(Store {
            root: root.to_path_buf(),
            by_page: Mutex::new(None),
            by_ayah: Mutex::new(None),
            quran: Mutex::new(None),
        })
    }

    pub fn root(&self) -> &Path {
        &self.root
    }

    pub fn read_text(&self, rel: &str) -> Option<String> {
        fs::read_to_string(self.root.join(rel)).ok()
    }

    pub fn read_bytes(&self, rel: &str) -> Option<Vec<u8>> {
        fs::read(self.root.join(rel)).ok()
    }

    pub fn count_files(&self, rel: &str, ext: &str) -> usize {
        let dir = self.root.join(rel);
        let mut n = 0;
        if let Ok(rd) = fs::read_dir(&dir) {
            for e in rd.flatten() {
                let p = e.path();
                if p.is_file() {
                    if ext.is_empty() || p.extension().map(|x| x == ext).unwrap_or(false) {
                        n += 1;
                    }
                }
            }
        }
        n
    }

    /// Page map, loaded once and kept. None means the file is missing or bad.
    pub fn with_page_map<T>(&self, f: impl FnOnce(Option<&ByPage>) -> T) -> T {
        let mut g = self.by_page.lock().unwrap();
        if g.is_none() {
            *g = Some(
                self.read_bytes("ayah_boxes_by_page.bin")
                    .and_then(|b| boxes::load_by_page(&b)),
            );
        }
        f(g.as_ref().and_then(|o| o.as_ref()))
    }

    /// Per-ayah rect lookup. Keeps the file bytes and the index alive together.
    pub fn ayah_rects(&self, surah: u32, ayah: u32) -> Option<Vec<crate::boxes::Rect>> {
        let mut g = self.by_ayah.lock().unwrap();
        if g.is_none() {
            let bytes = self.read_bytes("ayah_boxes.bin")?;
            let idx = boxes::load_by_ayah(&bytes);
            *g = Some((bytes, idx));
        }
        let (bytes, idx) = g.as_ref().unwrap();
        idx.as_ref()?.rects(bytes, surah, ayah)
    }

    /// Quran text indexed by (surah, ayah), loaded once from quran_uthmani.txt.
    pub fn with_quran<T>(&self, f: impl FnOnce(&std::collections::HashMap<(u32, u32), String>) -> T) -> T {
        let mut g = self.quran.lock().unwrap();
        if g.is_none() {
            let mut m = std::collections::HashMap::new();
            if let Some(text) = self.read_text("quran_uthmani.txt") {
                for line in text.lines() {
                    let mut it = line.splitn(3, '|');
                    if let (Some(s), Some(a), Some(t)) = (it.next(), it.next(), it.next()) {
                        if let (Ok(s), Ok(a)) = (s.trim().parse::<u32>(), a.trim().parse::<u32>()) {
                            m.insert((s, a), t.trim().to_string());
                        }
                    }
                }
            }
            *g = Some(m);
        }
        f(g.as_ref().unwrap())
    }
}
