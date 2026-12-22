use crate::hijri;
use crate::imsakiya::{self, CITIES, METHODS};
use crate::prayers;
use crate::store::Store;

fn param<'a>(query: &'a str, name: &str) -> Option<&'a str> {
    for kv in query.split('&') {
        let mut it = kv.splitn(2, '=');
        if it.next() == Some(name) {
            return it.next();
        }
    }
    None
}

fn num(query: &str, name: &str) -> Option<f64> {
    param(query, name).and_then(|v| v.parse::<f64>().ok())
}

fn int(query: &str, name: &str) -> Option<i64> {
    param(query, name).and_then(|v| v.parse::<i64>().ok())
}

pub fn handle_api(store: &Store, method: &str, path: &str, body: &[u8]) -> (u16, Vec<u8>) {
    let (path, query) = match path.split_once('?') {
        Some((p, q)) => (p, q),
        None => (path, ""),
    };
    if method == "POST" && path.trim_matches('/') == "api/tasmee/align" {
        return tasmee_align(body);
    }
    if method != "GET" {
        return (405, b"{\"ok\":false,\"error\":\"method\"}".to_vec());
    }
    let parts: Vec<&str> = path.trim_matches('/').split('/').collect();
    match parts.as_slice() {
        ["api", "health"] => (200, health()),
        ["api", "state"] => (200, state(store)),
        ["api", "surahs"] => raw(store, "surah_pages.json"),
        ["api", "adhkar"] => raw(store, "adhkar.json"),
        ["api", "tafsir-map"] => raw(store, "tafsir_v2.json"),
        ["api", "irab-map"] => raw(store, "irab_v2.json"),
        ["api", "waqf", s, a] => match (s.parse::<u32>(), a.parse::<u32>()) {
            (Ok(surah), Ok(ayah)) => waqf_json(store, surah, ayah),
            _ => (400, b"{\"ok\":false,\"error\":\"ayah\"}".to_vec()),
        },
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
        ["api", "prayers"] => prayers_json(query),
        ["api", "hijri"] => hijri_json(query),
        ["api", "hijri", "to-greg"] => hijri_to_greg_json(query),
        ["api", "prayers", "raw"] => prayers_raw_json(query),
        ["api", "imsakiya"] => imsakiya_json(query),
        ["api", "imsakiya", "cities"] => cities_json(),
        ["api", "imsakiya", "raw"] => imsakiya_raw_json(query),
        ["api", "ramadan"] => ramadan_json(query),
        _ => (404, b"{\"ok\":false,\"error\":\"route\"}".to_vec()),
    }
}

fn raw(store: &Store, rel: &str) -> (u16, Vec<u8>) {
    match store.read_bytes(rel) {
        Some(b) => (200, b),
        None => (500, format!("{{\"ok\":false,\"error\":\"{}\"}}", esc(rel)).into_bytes()),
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

/// Word positions where a waqf falls for one ayah: {"ok":true,"words":[..]}.
fn waqf_json(store: &Store, surah: u32, ayah: u32) -> (u16, Vec<u8>) {
    let text = match store.read_text("waqf_positions.json") {
        Some(t) => t,
        None => return (500, b"{\"ok\":false,\"error\":\"waqf_positions.json\"}".to_vec()),
    };
    let key = format!("\"{}:{}\"", surah, ayah);
    let i = match text.find(&key) {
        Some(i) => i,
        None => return (200, b"{\"ok\":true,\"words\":[]}".to_vec()),
    };
    let rest = &text[i + key.len()..];
    let open = match rest.find('[') {
        Some(o) => o,
        None => return (200, b"{\"ok\":true,\"words\":[]}".to_vec()),
    };
    let close = match rest[open..].find(']') {
        Some(c) => open + c,
        None => return (200, b"{\"ok\":true,\"words\":[]}".to_vec()),
    };
    let inner = &rest[open + 1..close];
    let nums: Vec<String> = inner
        .split(',')
        .filter_map(|v| v.trim().parse::<i64>().ok())
        .map(|v| v.to_string())
        .collect();
    (
        200,
        format!("{{\"ok\":true,\"words\":[{}]}}", nums.join(",")).into_bytes(),
    )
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
        let mut ayat: Vec<(&u32, &String)> = m
            .iter()
            .filter(|((s, _), _)| *s == surah)
            .map(|(k, v)| (&k.1, v))
            .collect();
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

fn date_of(query: &str) -> (i32, u32, u32) {
    (
        int(query, "y").unwrap_or(2026) as i32,
        int(query, "m").unwrap_or(1) as u32,
        int(query, "d").unwrap_or(1) as u32,
    )
}

fn prayers_json(query: &str) -> (u16, Vec<u8>) {
    let lat = num(query, "lat").unwrap_or(prayers::DEFAULT_LAT);
    let lon = num(query, "lon").unwrap_or(prayers::DEFAULT_LON);
    let tz = num(query, "tz").unwrap_or(0.0);
    let (y, mo, d) = date_of(query);
    if !(1..=12).contains(&mo) || !(1..=31).contains(&d) {
        return (400, b"{\"ok\":false,\"error\":\"date\"}".to_vec());
    }
    let now_h = num(query, "now").unwrap_or(0.0);
    let t = prayers::times(lat, lon, tz, y, mo, d, now_h);
    let raw = prayers::raw(lat, lon, tz, y, mo, d);
    let raws: Vec<String> = raw.iter().map(|v| format!("{:.6}", v)).collect();
    (
        200,
        format!(
            "{{\"ok\":true,\"lat\":{},\"lon\":{},\"tz\":{},\"y\":{},\"m\":{},\"d\":{},\"fajr\":\"{}\",\"sunrise\":\"{}\",\"dhuhr\":\"{}\",\"asr\":\"{}\",\"maghrib\":\"{}\",\"isha\":\"{}\",\"next\":\"{}\",\"in\":\"{}\",\"raw\":[{}]}}",
            lat, lon, tz, y, mo, d,
            esc(&t.fajr), esc(&t.sunrise), esc(&t.dhuhr), esc(&t.asr), esc(&t.maghrib), esc(&t.isha),
            esc(&t.next_name), esc(&t.next_in), raws.join(",")
        )
        .into_bytes(),
    )
}

fn hijri_json(query: &str) -> (u16, Vec<u8>) {
    let (y, m, d) = date_of(query);
    let (hy, hm, hd) = hijri::to_hijri(y, m as i32, d as i32);
    let (gy, gm, gd) = hijri::to_gregorian(hy, hm, hd);
    let dim = hijri::days_in_month(hy, hm);
    (
        200,
        format!(
            "{{\"ok\":true,\"y\":{},\"m\":{},\"d\":{},\"hy\":{},\"hm\":{},\"hd\":{},\"back\":[{},{},{}],\"days_in_month\":{}}}",
            y, m, d, hy, hm, hd, gy, gm, gd, dim
        )
        .into_bytes(),
    )
}

fn hijri_to_greg_json(query: &str) -> (u16, Vec<u8>) {
    let hy = int(query, "hy").unwrap_or(1448) as i32;
    let hm = int(query, "hm").unwrap_or(1) as i32;
    let hd = int(query, "hd").unwrap_or(1) as i32;
    if !(1..=12).contains(&hm) || hd < 1 || hd > 30 {
        return (400, b"{\"ok\":false,\"error\":\"hijri date\"}".to_vec());
    }
    let (gy, gm, gd) = hijri::to_gregorian(hy, hm, hd);
    let dim = hijri::days_in_month(hy, hm);
    (
        200,
        format!(
            "{{\"ok\":true,\"hy\":{},\"hm\":{},\"hd\":{},\"y\":{},\"m\":{},\"d\":{},\"days_in_month\":{}}}",
            hy, hm, hd, gy, gm, gd, dim
        )
        .into_bytes(),
    )
}

fn prayers_raw_json(query: &str) -> (u16, Vec<u8>) {
    let lat = num(query, "lat").unwrap_or(prayers::DEFAULT_LAT);
    let lon = num(query, "lon").unwrap_or(prayers::DEFAULT_LON);
    let tz = num(query, "tz").unwrap_or(0.0);
    let (y, mo, d) = date_of(query);
    if !(1..=12).contains(&mo) || !(1..=31).contains(&d) {
        return (400, b"{\"ok\":false,\"error\":\"date\"}".to_vec());
    }
    let fajr = num(query, "fajr").unwrap_or(19.5);
    let isha = num(query, "isha").unwrap_or(17.5);
    let isha_min = int(query, "ishaMin").unwrap_or(0) as i32;
    let r = prayers::raw_angles(lat, lon, tz, y, mo, d, fajr, isha, isha_min);
    let raws: Vec<String> = r.iter().map(|v| format!("{:.6}", v)).collect();
    (
        200,
        format!(
            "{{\"ok\":true,\"lat\":{},\"lon\":{},\"tz\":{},\"y\":{},\"m\":{},\"d\":{},\"raw\":[{}]}}",
            lat, lon, tz, y, mo, d, raws.join(",")
        )
        .into_bytes(),
    )
}

fn cities_json() -> (u16, Vec<u8>) {
    let cities: Vec<String> = CITIES
        .iter()
        .enumerate()
        .map(|(i, c)| format!("{{\"i\":{},\"name\":\"{}\",\"lat\":{},\"lon\":{}}}", i, esc(c.name), c.lat, c.lon))
        .collect();
    let methods: Vec<String> = METHODS
        .iter()
        .enumerate()
        .map(|(i, m)| {
            format!(
                "{{\"i\":{},\"name\":\"{}\",\"fajr\":{},\"isha\":{},\"isha_min\":{}}}",
                i,
                esc(m.name),
                m.fajr,
                m.isha,
                m.isha_min
            )
        })
        .collect();
    (
        200,
        format!(
            "{{\"ok\":true,\"cities\":[{}],\"methods\":[{}]}}",
            cities.join(","),
            methods.join(",")
        )
        .into_bytes(),
    )
}

fn imsakiya_json(query: &str) -> (u16, Vec<u8>) {
    let city_i = int(query, "city").unwrap_or(0);
    let method_i = int(query, "method").unwrap_or(0);
    if city_i < 0 || city_i as usize >= CITIES.len() || method_i < 0 || method_i as usize >= METHODS.len() {
        return (400, b"{\"ok\":false,\"error\":\"city or method\"}".to_vec());
    }
    let city = &CITIES[city_i as usize];
    let method = &METHODS[method_i as usize];
    let off = int(query, "off").unwrap_or(0) as i32;
    let tz = num(query, "tz").unwrap_or(0.0);
    let (y, mo, d) = date_of(query);
    let now_h = num(query, "now").unwrap_or(0.0);
    let t = imsakiya::day_times(city, method, off, tz, y, mo, d);
    let times: Vec<String> = t
        .iter()
        .enumerate()
        .map(|(i, v)| format!("\"{}\":\"{}\"", esc(imsakiya::LABELS[i]), esc(&imsakiya::hhmm(*v))))
        .collect();
    let (label_i, secs) = imsakiya::next_event(city, method, off, tz, y, mo, d, now_h);
    let (hy, hm, hd) = hijri::to_hijri(y, mo as i32, d as i32);
    (
        200,
        format!(
            "{{\"ok\":true,\"city\":\"{}\",\"method\":\"{}\",\"off\":{},\"y\":{},\"m\":{},\"d\":{},\"hijri\":[{},{},{}],\"times\":{{{}}},\"next\":\"{}\",\"in_secs\":{},\"countdown\":\"{}\"}}",
            esc(city.name),
            esc(method.name),
            off,
            y,
            mo,
            d,
            hy,
            hm,
            hd,
            times.join(","),
            esc(imsakiya::LABELS[label_i]),
            secs,
            esc(&imsakiya::clock_of(secs))
        )
        .into_bytes(),
    )
}

fn imsakiya_raw_json(query: &str) -> (u16, Vec<u8>) {
    let lat = num(query, "lat").unwrap_or(prayers::DEFAULT_LAT);
    let lon = num(query, "lon").unwrap_or(prayers::DEFAULT_LON);
    let tz = num(query, "tz").unwrap_or(0.0);
    let (y, mo, d) = date_of(query);
    if !(1..=12).contains(&mo) || !(1..=31).contains(&d) {
        return (400, b"{\"ok\":false,\"error\":\"date\"}".to_vec());
    }
    let fajr = num(query, "fajr").unwrap_or(19.5);
    let isha = num(query, "isha").unwrap_or(17.5);
    let isha_min = int(query, "ishaMin").unwrap_or(0) as i32;
    let off_min = int(query, "off").unwrap_or(0) as i32;
    let r = prayers::raw_angles(lat, lon, tz, y, mo, d, fajr, isha, isha_min);
    let off = off_min as f64 / 60.0;
    let imsak = r[0] - imsakiya::IMSAK_BEFORE_FAJR;
    let vals = [imsak + off, r[0] + off, r[1] + off, r[2] + off, r[3] + off, r[4] + off, r[5] + off];
    let raws: Vec<String> = vals.iter().map(|v| format!("{:.6}", v)).collect();
    (
        200,
        format!(
            "{{\"ok\":true,\"raw\":[{}]}}",
            raws.join(",")
        )
        .into_bytes(),
    )
}

fn ramadan_json(query: &str) -> (u16, Vec<u8>) {
    let (y, m, d) = date_of(query);
    let (hy, hm, hd) = hijri::to_hijri(y, m as i32, d as i32);
    if hm == 9 {
        return (
            200,
            format!(
                "{{\"ok\":true,\"hy\":{},\"in_ramadan\":true,\"day\":{},\"remaining\":0}}",
                hy, hd
            )
            .into_bytes(),
        );
    }
    // Days until 1 Ramadan, walking forward like the app did.
    let mut remaining = 0i32;
    let (mut cy, mut cm, mut cd) = (y, m as i32, d as i32);
    while remaining < 400 {
        let (ny, nm, nd) = next_gregorian(cy, cm, cd);
        cy = ny;
        cm = nm;
        cd = nd;
        remaining += 1;
        let (_, m2, d2) = hijri::to_hijri(cy, cm, cd);
        if m2 == 9 && d2 == 1 {
            break;
        }
    }
    (
        200,
        format!(
            "{{\"ok\":true,\"hy\":{},\"in_ramadan\":false,\"day\":0,\"remaining\":{}}}",
            hy, remaining
        )
        .into_bytes(),
    )
}

/// Body: the expected text, a line with ---, then the heard text.
fn tasmee_align(body: &[u8]) -> (u16, Vec<u8>) {
    let text = String::from_utf8_lossy(body);
    let (exp_t, heard_t) = match text.split_once("\n---\n") {
        Some((a, b)) => (a.to_string(), b.to_string()),
        None => {
            return (
                400,
                b"{\"ok\":false,\"error\":\"body must be expected\\n---\\nheard\"}".to_vec(),
            )
        }
    };
    let exp = crate::tasmee::words(&exp_t);
    let heard = crate::tasmee::words(&heard_t);
    let status = crate::tasmee::align_status(&exp, &heard);
    let heard_status = crate::tasmee::align_heard(&exp, &heard);
    let mut reached = vec![false; exp.len()];
    let _ = crate::tasmee::align_status_reached(&exp, &heard, &mut reached);
    let mism = crate::tasmee::mismatch(&exp, &heard);
    let correct = status.iter().filter(|s| **s == 0).count();
    let close = status.iter().filter(|s| **s == 1).count();
    let wrong = status.iter().filter(|s| **s == 2).count();
    let ji = |v: &[i32]| v.iter().map(|x| x.to_string()).collect::<Vec<_>>().join(",");
    let jb = |v: &[bool]| v.iter().map(|b| if *b { "1" } else { "0" }).collect::<Vec<_>>().join(",");
    (
        200,
        format!(
            "{{\"ok\":true,\"expected_words\":{},\"heard_words\":{},\"correct\":{},\"close\":{},\"wrong\":{},\"status\":[{}],\"heard\":[{}],\"reached\":[{}],\"mismatch\":[{}]}}",
            exp.len(),
            heard.len(),
            correct,
            close,
            wrong,
            ji(&status),
            ji(&heard_status),
            jb(&reached),
            jb(&mism)
        )
        .into_bytes(),
    )
}

fn next_gregorian(y: i32, m: i32, d: i32) -> (i32, i32, i32) {
    let dim = match m {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        _ => {
            if (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 {
                29
            } else {
                28
            }
        }
    };
    if d < dim {
        (y, m, d + 1)
    } else if m < 12 {
        (y, m + 1, 1)
    } else {
        (y + 1, 1, 1)
    }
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
