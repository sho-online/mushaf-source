//! Prayer times — the same local astronomical calculation the Kotlin app used.
//! Egyptian General Authority of Survey (fajr 19.5, isha 17.5), Asr on the
//! Shafi'i rule (shadow = one length). No network, no external crates.
//! The timezone offset is supplied by the shell, so the core stays pure.

pub const DEFAULT_LAT: f64 = 30.68;
pub const DEFAULT_LON: f64 = 31.30;

fn d2r(d: f64) -> f64 {
    d * std::f64::consts::PI / 180.0
}

fn r2d(r: f64) -> f64 {
    r * 180.0 / std::f64::consts::PI
}

fn julian(y: i32, m: u32, d: u32) -> f64 {
    let (mut yy, mut mm) = (y, m);
    if mm <= 2 {
        yy -= 1;
        mm += 12;
    }
    let a = (yy as f64 / 100.0).floor();
    let b = 2.0 - a + (a / 4.0).floor();
    (365.25 * (yy as f64 + 4716.0)).floor()
        + (30.6001 * (mm as f64 + 1.0)).floor()
        + d as f64
        + b
        - 1524.5
}

/// Returns (declination, equation of time) in degrees / minutes.
fn sun(jd: f64) -> (f64, f64) {
    let t = (jd - 2451545.0) / 36525.0;
    let l0 = (280.46646 + t * (36000.76983 + t * 0.0003032)) % 360.0;
    let m = 357.52911 + t * (35999.05029 - 0.0001537 * t);
    let c = d2r(m).sin() * (1.914602 - t * (0.004817 + 0.000014 * t))
        + d2r(2.0 * m).sin() * (0.019993 - 0.000101 * t)
        + d2r(3.0 * m).sin() * 0.000289;
    let true_long = l0 + c;
    let omega = 125.04 - 1934.136 * t;
    let lambda = true_long - 0.00569 - 0.00478 * d2r(omega).sin();
    let eps0 = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0;
    let eps = eps0 + 0.00256 * d2r(omega).cos();
    let dec = r2d((d2r(eps).sin() * d2r(lambda).sin()).asin());
    let y = d2r(eps / 2.0).tan().powi(2);
    let eot = 4.0
        * r2d(y * (2.0 * d2r(l0)).sin() - 2.0 * 0.016708634 * d2r(m).sin()
            + 4.0 * 0.016708634 * y * d2r(m).sin() * (2.0 * d2r(l0)).cos()
            - 0.5 * y * y * (4.0 * d2r(l0)).sin()
            - 1.25 * 0.016708634f64.powi(2) * (2.0 * d2r(m)).sin());
    (dec, eot)
}

fn hour_angle(lat: f64, dec: f64, alt: f64) -> Option<f64> {
    let cos_h = (d2r(alt).sin() - d2r(lat).sin() * d2r(dec).sin())
        / (d2r(lat).cos() * d2r(dec).cos());
    if cos_h > 1.0 || cos_h < -1.0 {
        return None;
    }
    Some(r2d(cos_h.acos()) / 15.0)
}

/// The six times as decimal hours: fajr, sunrise, dhuhr, asr, maghrib, isha.
pub fn raw(lat: f64, lon: f64, tz_hours: f64, y: i32, mo: u32, d: u32) -> [f64; 6] {
    raw_angles(lat, lon, tz_hours, y, mo, d, 19.5, 17.5, 0)
}

/// Same calculation with custom angles — Ramadan imsakiya uses four methods.
pub fn raw_angles(
    lat: f64,
    lon: f64,
    tz_hours: f64,
    y: i32,
    mo: u32,
    d: u32,
    fajr_angle: f64,
    isha_angle: f64,
    isha_minutes: i32,
) -> [f64; 6] {
    let jd = julian(y, mo, d);
    let (dec, eot) = sun(jd);
    let noon = 12.0 + tz_hours - lon / 15.0 - eot / 60.0;
    let h_sun = hour_angle(lat, dec, -0.833).unwrap_or(6.0);
    let h_fajr = hour_angle(lat, dec, -fajr_angle).unwrap_or(h_sun);
    let h_isha = if isha_minutes > 0 {
        0.0
    } else {
        hour_angle(lat, dec, -isha_angle).unwrap_or(h_sun)
    };
    let alt_asr = r2d((1.0 / (1.0 + d2r(lat - dec).abs().tan())).atan());
    let h_asr = hour_angle(lat, dec, alt_asr).unwrap_or(h_sun);
    let isha = if isha_minutes > 0 {
        noon + h_sun + isha_minutes as f64 / 60.0
    } else {
        noon + h_isha
    };
    [
        noon - h_fajr,
        noon - h_sun,
        noon + 1.0 / 60.0,
        noon + h_asr,
        noon + h_sun,
        isha,
    ]
}

/// 5:44 pm style, Arabic suffix, the same text the app shows.
pub fn clock(h: f64) -> String {
    if !h.is_finite() {
        return "--:--".to_string();
    }
    let x = ((h % 24.0) + 24.0) % 24.0;
    let mut hh = x.trunc() as i32;
    let mut mm = ((x - hh as f64) * 60.0).round() as i32;
    if mm == 60 {
        mm = 0;
        hh = (hh + 1) % 24;
    }
    let h12 = if hh == 0 {
        12
    } else if hh > 12 {
        hh - 12
    } else {
        hh
    };
    let suf = if hh < 12 { "ص" } else { "م" };
    format!("{}:{:02} {}", h12, mm, suf)
}

/// The six formatted times plus the next prayer and how long until it.
pub struct Times {
    pub fajr: String,
    pub sunrise: String,
    pub dhuhr: String,
    pub asr: String,
    pub maghrib: String,
    pub isha: String,
    pub next_name: String,
    pub next_in: String,
}

pub fn times(lat: f64, lon: f64, tz_hours: f64, y: i32, mo: u32, d: u32, now_h: f64) -> Times {
    let t = raw(lat, lon, tz_hours, y, mo, d);
    let names = ["الفجر", "الشروق", "الظهر", "العصر", "المغرب", "العشاء"];
    let mut next = 0usize;
    let mut found = false;
    for (i, v) in t.iter().enumerate() {
        if *v > now_h {
            next = i;
            found = true;
            break;
        }
    }
    if !found {
        next = 0;
    }
    let mut diff = t[next] - now_h;
    if diff < 0.0 {
        diff += 24.0;
    }
    let mins = (diff * 60.0).round() as i64;
    let in_txt = if mins >= 60 {
        format!("{} س {} د", mins / 60, mins % 60)
    } else {
        format!("{} د", mins)
    };
    Times {
        fajr: clock(t[0]),
        sunrise: clock(t[1]),
        dhuhr: clock(t[2]),
        asr: clock(t[3]),
        maghrib: clock(t[4]),
        isha: clock(t[5]),
        next_name: names[next].to_string(),
        next_in: in_txt,
    }
}
