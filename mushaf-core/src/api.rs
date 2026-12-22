use crate::store::Store;

pub fn handle_api(store: &Store, method: &str, path: &str, _body: &[u8]) -> (u16, Vec<u8>) {
    let path = path.split('?').next().unwrap_or(path);
    if method != "GET" {
        return (405, b"{\"ok\":false,\"error\":\"method\"}".to_vec());
    }
    let parts: Vec<&str> = path.trim_matches('/').split('/').collect();
    match parts.as_slice() {
        ["api", "health"] => (200, health()),
        ["api", "state"] => (200, state(store)),
        ["api", "surahs"] => raw(store, "surah_pages.json"),
        ["api", "adhkar"] => raw(store, "adhkar.json"),
        ["api", "stories"] => raw(store, "stories.json"),
        ["api", "quran", n] => match n.parse::<u32>() {
            Ok(surah) => surah_json(store, surah),
            Err(_) => (400, b"{\"ok\":false,\"error\":\"surah\"}".to_vec()),
        },
        ["api", "tafsir", n] => match n.parse::<u32>() {
            Ok(surah) if (1..=114).contains(&surah) => {
                raw(store, &format!("tafsir/{:03}.json", surah))
            }
            _ => (400, b"{\"ok\":false,\"error\":\"surah\"}".to_vec()),
        },
        ["api", "pages"] => pages_json(store),
        ["api", "page", p] => match p.parse::<u16>() {
            Ok(page) => page_json(store, page),
            Err(_) => (400, b"{\"ok\":false,\"error\":\"page\"}".to_vec()),
        },
        ["api", "ayah", s, a] => match (s.parse::<u32>(), a.parse::<u32>()) {
            (Ok(surah), Ok(ayah)) => ayah_json(store, surah, ayah),
            _ => (400, b"{\"ok\":false,\"error\":\"ayah\"}".to_vec()),
        },
        _ => (404, b"{\"ok\":false,\"error\":\"route\"}".to_vec()),
    }
}

fn raw(store: &Store, rel: &str) -> (u16, Vec<u8>) {
    match store.read_bytes(rel) {
        Some(b) => (200, b),
        None => (
            500,
            format!("{{\"ok\":false,\"error\":\"{}\"}}", esc(rel)).into_bytes(),
        ),
    }
}

fn health() -> Vec<u8> {
    format!(
        "{{\"ok\":true,\"core\":\"{}\",\"version\":\"{}\"}}",
        crate::CORE,
        crate::VERSION
    )
    .into_bytes()
}

fn state(store: &Store) -> Vec<u8> {
    let ayahs = store.with_quran(|m| m.len());
    let surahs_json = store.read_text("surah_pages.json").unwrap_or_default();
    let surahs = surahs_json.matches("\"n\":").count();
    let pages = store.count_files("pages", "webp");
    let tafsir = store.count_files("tafsir", "json");
    let rects = store.with_page_map(|m| m.map(|b| (b.pages.len(), b.total)));
    let (rect_pages, rect_total) = match rects {
        Some((p, t)) => (p.to_string(), t.to_string()),
        None => ("0".to_string(), "0".to_string()),
    };
    format!(
        "{{\"ok\":true,\"core\":\"{}\",\"version\":\"{}\",\"root\":\"{}\",\"ayahs\":{},\"surahs\":{},\"pages\":{},\"tafsir_files\":{},\"rect_pages\":{},\"rects\":{}}}",
        crate::CORE,
        crate::VERSION,
        esc(&store.root().display().to_string()),
        ayahs,
        surahs,
        pages,
        tafsir,
        rect_pages,
        rect_total
    )
    .into_bytes()
}

fn surah_name(store: &Store, surah: u32) -> Option<String> {
    let j = store.read_text("surah_pages.json")?;
    let key = format!("\"n\":{},", surah);
    let i = match j.find(&key) {
        Some(i) => i,
        None => j.find(&format!("\"n\":{}}}", surah))?,
    };
    let rest = &j[i..];
    let ni = rest.find("\"name\":\"")? + 8;
    let after = &rest[ni..];
    let end = after.find('"')?;
    Some(after[..end].to_string())
}

fn surah_json(store: &Store, surah: u32) -> (u16, Vec<u8>) {
    let mut out = String::new();
    let mut count = 0usize;
    store.with_quran(|m| {
        let mut ayat: Vec<(&u32, &String)> = m.iter().filter(|((s, _), _)| *s == surah).map(|(k, v)| (&k.1, v)).collect();
        ayat.sort_by_key(|(a, _)| **a);
        for (a, t) in ayat {
            if count > 0 {
                out.push(',');
            }
            out.push_str(&format!("{{\"a\":{},\"t\":\"{}\"}}", a, esc(t)));
            count += 1;
        }
    });
    if count == 0 {
        return (404, b"{\"ok\":false,\"error\":\"no such surah\"}".to_vec());
    }
    let name = surah_name(store, surah).unwrap_or_default();
    (
        200,
        format!(
            "{{\"ok\":true,\"surah\":{},\"name\":\"{}\",\"count\":{},\"ayat\":[{}]}}",
            surah,
            esc(&name),
            count,
            out
        )
        .into_bytes(),
    )
}

fn pages_json(store: &Store) -> (u16, Vec<u8>) {
    let body = store.with_page_map(|m| match m {
        None => None,
        Some(b) => {
            let mut pages: Vec<&u16> = b.pages.keys().collect();
            pages.sort();
            let items: Vec<String> = pages
                .iter()
                .map(|p| format!("{{\"p\":{},\"rects\":{}}}", p, b.pages[*p].len()))
                .collect();
            Some(format!(
                "{{\"ok\":true,\"count\":{},\"total_rects\":{},\"pages\":[{}]}}",
                b.pages.len(),
                b.total,
                items.join(",")
            ))
        }
    });
    match body {
        Some(s) => (200, s.into_bytes()),
        None => (500, b"{\"ok\":false,\"error\":\"ayah_boxes_by_page.bin\"}".to_vec()),
    }
}

fn page_json(store: &Store, page: u16) -> (u16, Vec<u8>) {
    let rects = store.with_page_map(|m| m.and_then(|b| b.pages.get(&page).cloned()));
    let rects = match rects {
        Some(r) => r,
        None => {
            return (
                404,
                format!("{{\"ok\":false,\"error\":\"no page\",\"page\":{}}}", page).into_bytes(),
            )
        }
    };
    let mut items = Vec::with_capacity(rects.len());
    store.with_quran(|q| {
        for (key, (x0, y0, x1, y1)) in &rects {
            let surah = (*key / 1000) as u32;
            let ayah = (*key % 1000) as u32;
            let text = q.get(&(surah, ayah)).cloned().unwrap_or_default();
            items.push(format!(
                "{{\"s\":{},\"a\":{},\"key\":{},\"r\":[{},{},{},{}],\"t\":\"{}\"}}",
                surah,
                ayah,
                key,
                x0,
                y0,
                x1,
                y1,
                esc(&text)
            ));
        }
    });
    (
        200,
        format!(
            "{{\"ok\":true,\"page\":{},\"count\":{},\"ayahs\":[{}]}}",
            page,
            items.len(),
            items.join(",")
        )
        .into_bytes(),
    )
}

fn ayah_json(store: &Store, surah: u32, ayah: u32) -> (u16, Vec<u8>) {
    let text = store.with_quran(|q| q.get(&(surah, ayah)).cloned());
    let text = match text {
        Some(t) => t,
        None => {
            return (
                404,
                format!("{{\"ok\":false,\"error\":\"no ayah\",\"s\":{},\"a\":{}}}", surah, ayah)
                    .into_bytes(),
            )
        }
    };
    let rects = store.ayah_rects(surah, ayah).unwrap_or_default();
    let rs: Vec<String> = rects
        .iter()
        .map(|(x0, y0, x1, y1)| format!("[{},{},{},{}]", x0, y0, x1, y1))
        .collect();
    (
        200,
        format!(
            "{{\"ok\":true,\"s\":{},\"a\":{},\"t\":\"{}\",\"rects\":[{}]}}",
            surah,
            ayah,
            esc(&text),
            rs.join(",")
        )
        .into_bytes(),
    )
}

pub fn esc(s: &str) -> String {
    let mut o = String::with_capacity(s.len() + 8);
    for c in s.chars() {
        match c {
            '"' => o.push_str("\\\""),
            '\\' => o.push_str("\\\\"),
            '\n' => o.push_str("\\n"),
            '\r' => o.push_str("\\r"),
            '\t' => o.push_str("\\t"),
            c if (c as u32) < 0x20 => o.push_str(&format!("\\u{:04x}", c as u32)),
            c => o.push(c),
        }
    }
    o
}
