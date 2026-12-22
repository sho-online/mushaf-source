//! Ramadan imsakiya — the same logic the app used: seven times, four methods,
//! eleven cities, a manual time offset, and the Arabic-Indic number formatting.

use crate::prayers;

pub struct City {
    pub name: &'static str,
    pub lat: f64,
    pub lon: f64,
}

pub struct Method {
    pub name: &'static str,
    pub fajr: f64,
    pub isha: f64,
    pub isha_min: i32,
}

pub const CITIES: [City; 11] = [
    City { name: "شربين", lat: 31.2038897, lon: 31.5254946 },
    City { name: "المنصورة", lat: 31.0409, lon: 31.3785 },
    City { name: "القاهرة", lat: 30.0444, lon: 31.2357 },
    City { name: "الإسكندرية", lat: 31.2001, lon: 29.9187 },
    City { name: "طنطا", lat: 30.7885, lon: 31.0019 },
    City { name: "الزقازيق", lat: 30.5877, lon: 31.5020 },
    City { name: "دمياط", lat: 31.4165, lon: 31.8133 },
    City { name: "بورسعيد", lat: 31.2653, lon: 32.3019 },
    City { name: "أسيوط", lat: 27.1809, lon: 31.1837 },
    City { name: "الأقصر", lat: 25.6872, lon: 32.6396 },
    City { name: "أسوان", lat: 24.0889, lon: 32.8998 },
];

pub const METHODS: [Method; 4] = [
    Method { name: "الهيئة المصرية العامة للمساحة", fajr: 19.5, isha: 17.5, isha_min: 0 },
    Method { name: "رابطة العالم الإسلامي", fajr: 18.0, isha: 17.0, isha_min: 0 },
    Method { name: "أم القرى", fajr: 18.5, isha: 0.0, isha_min: 90 },
    Method { name: "جامعة العلوم الإسلامية — كراتشي", fajr: 18.0, isha: 18.0, isha_min: 0 },
];

pub const IMSAK_BEFORE_FAJR: f64 = 10.0 / 60.0;

pub const LABELS: [&str; 7] = ["الإمساك", "الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"];

/// Seven decimal hours: imsak, fajr, sunrise, dhuhr, asr, maghrib, isha.
pub fn day_times(city: &City, m: &Method, off_min: i32, tz_hours: f64, y: i32, mo: u32, d: u32) -> [f64; 7] {
    let r = prayers::raw_angles(city.lat, city.lon, tz_hours, y, mo, d, m.fajr, m.isha, m.isha_min);
    let off = off_min as f64 / 60.0;
    let imsak = r[0] - IMSAK_BEFORE_FAJR;
    [
        imsak + off,
        r[0] + off,
        r[1] + off,
        r[2] + off,
        r[3] + off,
        r[4] + off,
        r[5] + off,
    ]
}

/// Latin digits to Arabic-Indic, the way the app shows every number.
pub fn ar_num(s: &str) -> String {
    const AR: [char; 10] = ['٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩'];
    s.chars()
        .map(|c| {
            if c.is_ascii_digit() {
                AR[(c as u8 - b'0') as usize]
            } else {
                c
            }
        })
        .collect()
}

pub fn hhmm(h: f64) -> String {
    ar_num(&prayers::clock(h))
}

/// «١١ س ٥١ د» instead of a clock time.
pub fn duration(hours: f64) -> String {
    let tot = (hours * 60.0).round() as i64;
    format!("{} س {} د", ar_num(&(tot / 60).to_string()), ar_num(&(tot % 60).to_string()))
}

/// (label, seconds left) for the next event from now_h.
pub fn next_event(
    city: &City,
    m: &Method,
    off_min: i32,
    tz_hours: f64,
    y: i32,
    mo: u32,
    d: u32,
    now_h: f64,
) -> (usize, i64) {
    let today = day_times(city, m, off_min, tz_hours, y, mo, d);
    for (i, v) in today.iter().enumerate() {
        if *v > now_h {
            return (i, ((v - now_h) * 3600.0) as i64);
        }
    }
    // Tomorrow's imsak, wrapping past midnight.
    let (ny, nm, nd) = next_day(y, mo, d);
    let tomorrow = day_times(city, m, off_min, tz_hours, ny, nm, nd);
    (0, ((24.0 - now_h + tomorrow[0]) * 3600.0) as i64)
}

fn next_day(y: i32, m: u32, d: u32) -> (i32, u32, u32) {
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

/// 00:00:00 style countdown, in Arabic-Indic digits.
pub fn clock_of(secs: i64) -> String {
    let s = if secs < 0 { 0 } else { secs };
    let h = s / 3600;
    let mn = (s % 3600) / 60;
    let sc = s % 60;
    ar_num(&format!("{:02}:{:02}:{:02}", h, mn, sc))
}
