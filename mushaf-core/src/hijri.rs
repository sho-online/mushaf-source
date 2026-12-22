//! Hijri calendar — Umm al-Qura, the same table the app used.
//! The table holds the Gregorian first day of every Hijri month from 1445/1 to
//! 1456/12, generated from the official islamic-umalqura calendar. Outside that
//! range it falls back to the Kuwaiti approximation, exactly like the app.

const UM: [i32; 144] = [
    20230719, 20230817, 20230916, 20231016, 20231115, 20231214, 20240113, 20240211, 20240311, 20240410, 20240509, 20240607,
    20240707, 20240805, 20240904, 20241004, 20241103, 20241202, 20250101, 20250131, 20250301, 20250330, 20250429, 20250528,
    20250626, 20250726, 20250824, 20250923, 20251023, 20251122, 20251221, 20260120, 20260218, 20260320, 20260418, 20260518,
    20260616, 20260715, 20260814, 20260912, 20261012, 20261111, 20261210, 20270109, 20270208, 20270309, 20270408, 20270507,
    20270606, 20270705, 20270803, 20270902, 20271001, 20271031, 20271129, 20271229, 20280128, 20280226, 20280327, 20280426,
    20280525, 20280624, 20280723, 20280822, 20280920, 20281019, 20281118, 20281217, 20290116, 20290214, 20290316, 20290415,
    20290514, 20290613, 20290713, 20290812, 20290910, 20291009, 20291108, 20291207, 20300105, 20300204, 20300306, 20300404,
    20300504, 20300603, 20300702, 20300801, 20300831, 20300929, 20301028, 20301127, 20301226, 20310124, 20310223, 20310324,
    20310423, 20310523, 20310621, 20310721, 20310820, 20310918, 20311018, 20311116, 20311216, 20320114, 20320212, 20320313,
    20320411, 20320511, 20320609, 20320709, 20320808, 20320906, 20321006, 20321105, 20321204, 20330103, 20330201, 20330303,
    20330401, 20330430, 20330530, 20330628, 20330728, 20330827, 20330925, 20331025, 20331123, 20331223, 20340122, 20340220,
    20340322, 20340420, 20340519, 20340618, 20340717, 20340816, 20340914, 20341014, 20341112, 20341212, 20350111, 20350210,];

const UM_Y: i32 = 1445;

fn jdn(y: i32, m: i32, d: i32) -> i32 {
    let a = (14 - m) / 12;
    let y2 = y + 4800 - a;
    let m2 = m + 12 * a - 3;
    d + (153 * m2 + 2) / 5 + 365 * y2 + y2 / 4 - y2 / 100 + y2 / 400 - 32045
}

fn jdn_of(v: i32) -> i32 {
    jdn(v / 10000, (v / 100) % 100, v % 100)
}

fn from_jdn(jd: i32) -> (i32, i32, i32) {
    let mut l = jd + 68569;
    let n = (4 * l) / 146097;
    l -= (146097 * n + 3) / 4;
    let i = (4000 * (l + 1)) / 1461001;
    l -= (1461 * i) / 4 - 31;
    let j = (80 * l) / 2447;
    let day = l - (2447 * j) / 80;
    l = j / 11;
    let month = j + 2 - 12 * l;
    let year = 100 * (n - 49) + i + l;
    (year, month, day)
}

/// Gregorian -> Hijri (Umm al-Qura).
pub fn to_hijri(y: i32, m: i32, d: i32) -> (i32, i32, i32) {
    let key = jdn(y, m, d);
    let first = jdn_of(UM[0]);
    let last = jdn_of(UM[UM.len() - 1]);
    if key < first || key >= last + 30 {
        return old_to_hijri(y, m, d);
    }
    let (mut lo, mut hi) = (0usize, UM.len() - 1);
    while lo < hi {
        let mid = (lo + hi + 1) / 2;
        if jdn_of(UM[mid]) <= key {
            lo = mid;
        } else {
            hi = mid - 1;
        }
    }
    let idx = lo;
    let hy = UM_Y + (idx / 12) as i32;
    let hm = (idx % 12) as i32 + 1;
    let hd = key - jdn_of(UM[idx]) + 1;
    (hy, hm, hd)
}

/// Hijri -> Gregorian (Umm al-Qura).
pub fn to_gregorian(hy: i32, hm: i32, hd: i32) -> (i32, i32, i32) {
    let idx = (hy - UM_Y) * 12 + (hm - 1);
    if idx >= 0 && (idx as usize) < UM.len() {
        let jd = jdn_of(UM[idx as usize]) + (hd - 1);
        return from_jdn(jd);
    }
    old_to_gregorian(hy, hm, hd)
}

/// Days in a Hijri month, from the table.
pub fn days_in_month(hy: i32, hm: i32) -> i32 {
    let idx = (hy - UM_Y) * 12 + (hm - 1);
    if idx < 0 || idx + 1 >= UM.len() as i32 {
        return month_days(hm);
    }
    jdn_of(UM[(idx + 1) as usize]) - jdn_of(UM[idx as usize])
}

pub fn ramadan_start(hy: i32) -> (i32, i32, i32) {
    to_gregorian(hy, 9, 1)
}

pub fn month_days(hm: i32) -> i32 {
    if hm % 2 == 1 {
        30
    } else {
        29
    }
}

/// Imsak = fajr minus ten minutes, in decimal hours.
pub fn imsak(fajr: f64) -> f64 {
    fajr - 10.0 / 60.0
}

fn old_to_hijri(y0: i32, m0: i32, d0: i32) -> (i32, i32, i32) {
    let (mut y, mut m) = (y0, m0);
    if m < 3 {
        y -= 1;
        m += 12;
    }
    let a = (y as f64 / 100.0).floor() as i32;
    let b = 2 - a + (a as f64 / 4.0).floor() as i32;
    let jd = (365.25 * (y + 4716) as f64).floor() as i32
        + (30.6001 * (m + 1) as f64).floor() as i32
        + d0
        + b
        - 1524;
    let mut l = jd - 1948440 + 10632;
    let n = (l - 1) / 10631;
    l = l - 10631 * n + 354;
    let j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238);
    l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29;
    let hm = (24 * l) / 709;
    let hd = l - (709 * hm) / 24;
    let hy = 30 * n + j - 30;
    (hy, hm, hd)
}

fn old_to_gregorian(hy0: i32, hm0: i32, hd0: i32) -> (i32, i32, i32) {
    let mut n = hy0;
    let mut j = hm0;
    j -= 1;
    n -= 1;
    let jd = ((11 * n + 3) as f64 / 30.0).floor() as i32 + 354 * n + 30 * j - (j - 1) / 2
        + hd0
        + 1948440
        - 385;
    from_jdn(jd)
}
