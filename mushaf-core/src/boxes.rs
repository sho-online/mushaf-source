//! Ayah rectangles, read from the same binary files the Kotlin app uses.
//!
//! ayah_boxes_by_page.bin (little-endian):
//!   int32 pageCount
//!   per page: uint16 page, int32 rectCount, then per rect:
//!             int32 key (surah*1000+ayah), uint16 x0, y0, x1, y1
//!
//! ayah_boxes.bin:
//!   int32 count, then per ayah: int32 key, int32 offset, int32 count;
//!   at offset: uint16 segments, then per segment 4 x uint16.
//!
//! Coordinates are on the 1600 x 2498 page grid.

use std::collections::HashMap;

pub type Rect = (u16, u16, u16, u16);
pub type PageRect = (i32, Rect);

fn u16_at(b: &[u8], p: usize) -> u16 {
    u16::from_le_bytes([b[p], b[p + 1]])
}

fn i32_at(b: &[u8], p: usize) -> i32 {
    i32::from_le_bytes([b[p], b[p + 1], b[p + 2], b[p + 3]])
}

pub struct ByPage {
    pub pages: HashMap<u16, Vec<PageRect>>,
    pub total: usize,
}

pub fn load_by_page(bytes: &[u8]) -> Option<ByPage> {
    if bytes.len() < 4 {
        return None;
    }
    let np = i32_at(bytes, 0);
    if np <= 0 {
        return None;
    }
    let mut pages: HashMap<u16, Vec<PageRect>> = HashMap::new();
    let mut p = 4usize;
    let mut total = 0usize;
    for _ in 0..np {
        if p + 6 > bytes.len() {
            return None;
        }
        let page = u16_at(bytes, p);
        let cnt = i32_at(bytes, p + 2);
        p += 6;
        if cnt < 0 {
            return None;
        }
        let mut rs = Vec::with_capacity(cnt as usize);
        for _ in 0..cnt {
            if p + 12 > bytes.len() {
                return None;
            }
            let key = i32_at(bytes, p);
            let x0 = u16_at(bytes, p + 4);
            let y0 = u16_at(bytes, p + 6);
            let x1 = u16_at(bytes, p + 8);
            let y1 = u16_at(bytes, p + 10);
            p += 12;
            if x1.saturating_sub(x0) >= 8 && y1.saturating_sub(y0) >= 8 {
                rs.push((key, (x0, y0, x1, y1)));
            }
        }
        total += rs.len();
        pages.insert(page, rs);
    }
    Some(ByPage { pages, total })
}

pub struct ByAyah {
    entries: HashMap<i32, (usize, usize)>,
}

pub fn load_by_ayah(bytes: &[u8]) -> Option<ByAyah> {
    if bytes.len() < 4 {
        return None;
    }
    let n = i32_at(bytes, 0);
    if n <= 0 {
        return None;
    }
    let mut entries = HashMap::with_capacity(n as usize);
    for i in 0..n as usize {
        let p = 4 + i * 12;
        if p + 12 > bytes.len() {
            return None;
        }
        let key = i32_at(bytes, p);
        let off = i32_at(bytes, p + 4);
        let cnt = i32_at(bytes, p + 8);
        entries.insert(key, (off.max(0) as usize, cnt.max(0) as usize));
    }
    Some(ByAyah { entries })
}

impl ByAyah {
    pub fn rects(&self, bytes: &[u8], surah: u32, ayah: u32) -> Option<Vec<Rect>> {
        let key = (surah as i32) * 1000 + ayah as i32;
        let (off, cnt) = *self.entries.get(&key)?;
        if off + 2 > bytes.len() {
            return None;
        }
        let segs = u16_at(bytes, off) as usize;
        let mut out = Vec::with_capacity(segs);
        let mut p = off + 2;
        for _ in 0..segs.min(cnt.max(segs)) {
            if p + 8 > bytes.len() {
                break;
            }
            let x0 = u16_at(bytes, p);
            let y0 = u16_at(bytes, p + 2);
            let x1 = u16_at(bytes, p + 4);
            let y1 = u16_at(bytes, p + 6);
            p += 8;
            if x1.saturating_sub(x0) >= 8 && y1.saturating_sub(y0) >= 8 {
                out.push((x0, y0, x1, y1));
            }
        }
        Some(out)
    }
}
