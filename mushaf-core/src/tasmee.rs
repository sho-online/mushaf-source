//! Recitation grading — the word matching the app used, with no Android in it.
//! Normalisation, phonetic character cost, and the word alignments that decide
//! which word of the ayah is right, close, or wrong.

/// Strip diacritics and waqf marks, and unify letters written several ways.
pub fn norm(w: &str) -> String {
    let mut sb = String::with_capacity(w.len());
    for ch in w.chars() {
        let c = ch as u32;
        match c {
            0x064B..=0x065F => {}
            0x0670 => {}
            0x06D6..=0x06ED => {}
            0x0640 => {}
            0x0621 => {}
            0x0623 | 0x0625 | 0x0622 | 0x0671 => sb.push('ا'),
            0x0649 | 0x0626 => sb.push('ي'),
            0x0624 => sb.push('و'),
            0x0629 => sb.push('ه'),
            _ => sb.push(ch),
        }
    }
    sb
}

/// Same word after normalisation, or one letter apart in a word of four or more.
pub fn similar(a: &str, b: &str) -> bool {
    let x: Vec<char> = norm(a).chars().collect();
    let y: Vec<char> = norm(b).chars().collect();
    if x == y {
        return true;
    }
    if x.is_empty() || y.is_empty() {
        return false;
    }
    if (x.len() as i64 - y.len() as i64).abs() > 1 {
        return false;
    }
    if x.len().min(y.len()) < 4 {
        return false;
    }
    let (mut i, mut j, mut diff) = (0usize, 0usize, 0i32);
    while i < x.len() && j < y.len() {
        if x[i] == y[j] {
            i += 1;
            j += 1;
            continue;
        }
        diff += 1;
        if diff > 1 {
            return false;
        }
        if x.len() > y.len() {
            i += 1;
        } else if y.len() > x.len() {
            j += 1;
        } else {
            i += 1;
            j += 1;
        }
    }
    diff += (x.len() - i) as i32 + (y.len() - j) as i32;
    diff <= 1
}

/// The basmala opening ayah 1 is not part of the recitation.
pub fn strip_basmala(ws: &[String]) -> Vec<String> {
    if ws.len() >= 4 {
        let n: Vec<String> = ws[..4].iter().map(|w| norm(w)).collect();
        if n[0] == "بسم" && n[1] == "الله" && n[2] == "الرحمن" && n[3] == "الرحيم" {
            return ws[4..].to_vec();
        }
    }
    ws.to_vec()
}

pub fn words(text: &str) -> Vec<String> {
    text.split(|c| c == ' ' || c == '\n' || c == '\u{00A0}')
        .filter(|w| !w.trim().is_empty())
        .map(|w| w.to_string())
        .collect()
}

/// Phonetic class: letters that sound alike share a number.
fn ph(c: char) -> u32 {
    match c {
        'س' | 'ص' | 'ث' | 'ش' => 1,
        'ت' | 'ط' => 2,
        'ذ' | 'ز' | 'ظ' => 3,
        'ح' | 'ه' | 'خ' => 4,
        'ق' | 'ك' => 5,
        'ع' | 'غ' => 6,
        'ل' | 'ر' | 'ن' => 7,
        'ب' | 'م' => 8,
        'ج' => 9,
        _ => c as u32,
    }
}

/// Character distance weighted by sound: 0 same, 0.4 close, 1 different.
pub fn char_cost(a: &str, b: &str) -> f64 {
    let a: Vec<char> = a.chars().collect();
    let b: Vec<char> = b.chars().collect();
    let (n, m) = (a.len(), b.len());
    if n == 0 {
        return m as f64;
    }
    if m == 0 {
        return n as f64;
    }
    let mut prev: Vec<f64> = (0..=m).map(|i| i as f64).collect();
    let mut cur = vec![0.0f64; m + 1];
    for i in 1..=n {
        cur[0] = i as f64;
        for j in 1..=m {
            let sub = prev[j - 1]
                + if a[i - 1] == b[j - 1] {
                    0.0
                } else if ph(a[i - 1]) == ph(b[j - 1]) {
                    0.4
                } else {
                    1.0
                };
            cur[j] = sub.min(prev[j] + 1.0).min(cur[j - 1] + 1.0);
        }
        std::mem::swap(&mut prev, &mut cur);
    }
    prev[m]
}

fn subst_matrix(a: &[Vec<char>], b: &[Vec<char>]) -> Vec<Vec<f64>> {
    let n = a.len();
    let m = b.len();
    let mut sub = vec![vec![0.0f64; m]; n];
    for i in 0..n {
        for j in 0..m {
            let ai = a[i].iter().collect::<String>();
            let bj = b[j].iter().collect::<String>();
            let c = char_cost(&ai, &bj);
            let denom = 1.0f64.max(a[i].len().max(b[j].len()) as f64);
            sub[i][j] = 1.0f64.min(c / denom);
        }
    }
    sub
}

fn dp(n: usize, m: usize, sub: &[Vec<f64>]) -> Vec<Vec<f64>> {
    let mut d = vec![vec![0.0f64; m + 1]; n + 1];
    for i in 0..=n {
        d[i][0] = i as f64;
    }
    for j in 0..=m {
        d[0][j] = j as f64;
    }
    for i in 1..=n {
        for j in 1..=m {
            d[i][j] = (d[i - 1][j - 1] + sub[i - 1][j - 1])
                .min(d[i - 1][j] + 1.0)
                .min(d[i][j - 1] + 1.0);
        }
    }
    d
}

fn status_of(a: &[char], b: &[char], s0: f64) -> i32 {
    if a == b {
        0
    } else if s0 <= 0.34 {
        1
    } else {
        2
    }
}

/// Status of every heard word, for the live colouring. 0 match, 1 close, 2 wrong.
pub fn align_heard(expected: &[String], heard: &[String]) -> Vec<i32> {
    let n = expected.len();
    let m = heard.len();
    let mut out = vec![2i32; m];
    if n == 0 || m == 0 {
        return out;
    }
    let a: Vec<Vec<char>> = expected.iter().map(|w| norm(w).chars().collect()).collect();
    let b: Vec<Vec<char>> = heard.iter().map(|w| norm(w).chars().collect()).collect();
    let sub = subst_matrix(&a, &b);
    let d = dp(n, m, &sub);
    let (mut i, mut j) = (n, m);
    while j > 0 {
        if i == 0 {
            out[j - 1] = 2;
            j -= 1;
            continue;
        }
        let s0 = sub[i - 1][j - 1];
        if (d[i][j] - (d[i - 1][j - 1] + s0)).abs() < 1e-9 {
            out[j - 1] = status_of(&a[i - 1], &b[j - 1], s0);
            i -= 1;
            j -= 1;
        } else if (d[i][j] - (d[i][j - 1] + 1.0)).abs() < 1e-9 {
            out[j - 1] = 2;
            j -= 1;
        } else {
            i -= 1;
        }
    }
    out
}

/// Status of every expected word: 0 match, 1 close, 2 wrong.
pub fn align_status(expected: &[String], heard: &[String]) -> Vec<i32> {
    let n = expected.len();
    let m = heard.len();
    let mut out = vec![2i32; n];
    if n == 0 || m == 0 {
        return out;
    }
    let a: Vec<Vec<char>> = expected.iter().map(|w| norm(w).chars().collect()).collect();
    let b: Vec<Vec<char>> = heard.iter().map(|w| norm(w).chars().collect()).collect();
    let sub = subst_matrix(&a, &b);
    let d = dp(n, m, &sub);
    let (mut i, mut j) = (n, m);
    while i > 0 {
        if j == 0 {
            out[i - 1] = 2;
            i -= 1;
            continue;
        }
        let s0 = sub[i - 1][j - 1];
        if (d[i][j] - (d[i - 1][j - 1] + s0)).abs() < 1e-9 {
            out[i - 1] = status_of(&a[i - 1], &b[j - 1], s0);
            i -= 1;
            j -= 1;
        } else if (d[i][j] - (d[i - 1][j] + 1.0)).abs() < 1e-9 {
            out[i - 1] = 2;
            i -= 1;
        } else {
            j -= 1;
        }
    }
    out
}

/// Like align_status, and also says which expected words the alignment passed.
pub fn align_status_reached(
    expected: &[String],
    heard: &[String],
    reached: &mut [bool],
) -> Vec<i32> {
    let n = expected.len();
    let m = heard.len();
    let mut out = vec![2i32; n];
    for r in reached.iter_mut() {
        *r = false;
    }
    if n == 0 || m == 0 {
        return out;
    }
    let a: Vec<Vec<char>> = expected.iter().map(|w| norm(w).chars().collect()).collect();
    let b: Vec<Vec<char>> = heard.iter().map(|w| norm(w).chars().collect()).collect();
    let sub = subst_matrix(&a, &b);
    let d = dp(n, m, &sub);
    let (mut i, mut j) = (n, m);
    while i > 0 {
        if j == 0 {
            out[i - 1] = 2;
            reached[i - 1] = true;
            i -= 1;
            continue;
        }
        let s0 = sub[i - 1][j - 1];
        if (d[i][j] - (d[i - 1][j - 1] + s0)).abs() < 1e-9 {
            out[i - 1] = status_of(&a[i - 1], &b[j - 1], s0);
            reached[i - 1] = true;
            i -= 1;
            j -= 1;
        } else if (d[i][j] - (d[i - 1][j] + 1.0)).abs() < 1e-9 {
            out[i - 1] = 2;
            reached[i - 1] = true;
            i -= 1;
        } else {
            j -= 1;
        }
    }
    out
}

/// Which expected words are wrong — and only when two in a row are wrong,
/// because a single one is usually the recogniser, not the memory.
pub fn mismatch(expected: &[String], heard: &[String]) -> Vec<bool> {
    let n = expected.len();
    let m = heard.len();
    let mut bad = vec![false; n];
    if n == 0 {
        return bad;
    }
    let a: Vec<Vec<char>> = expected.iter().map(|w| norm(w).chars().collect()).collect();
    let b: Vec<Vec<char>> = heard.iter().map(|w| norm(w).chars().collect()).collect();
    let sim: Vec<Vec<bool>> = (0..n)
        .map(|i| {
            (0..m)
                .map(|j| {
                    similar(
                        &a[i].iter().collect::<String>(),
                        &b[j].iter().collect::<String>(),
                    )
                })
                .collect()
        })
        .collect();
    let mut d = vec![vec![0i32; m + 1]; n + 1];
    for i in 0..=n {
        d[i][0] = i as i32;
    }
    for j in 0..=m {
        d[0][j] = j as i32;
    }
    for i in 1..=n {
        for j in 1..=m {
            let sub = d[i - 1][j - 1] + if sim[i - 1][j - 1] { 0 } else { 1 };
            let del = d[i - 1][j] + 1;
            let ins = d[i][j - 1] + 1;
            d[i][j] = sub.min(del).min(ins);
        }
    }
    let (mut i, mut j) = (n, m);
    while i > 0 {
        if j == 0 {
            bad[i - 1] = true;
            i -= 1;
            continue;
        }
        let sub = d[i - 1][j - 1] + if sim[i - 1][j - 1] { 0 } else { 1 };
        if d[i][j] == sub {
            if !sim[i - 1][j - 1] {
                bad[i - 1] = true;
            }
            i -= 1;
            j -= 1;
        } else if d[i][j] == d[i - 1][j] + 1 {
            bad[i - 1] = true;
            i -= 1;
        } else {
            j -= 1;
        }
    }
    let mut out = vec![false; n];
    for i in 0..n {
        if !bad[i] {
            continue;
        }
        let prev = i > 0 && bad[i - 1];
        let next = i + 1 < n && bad[i + 1];
        out[i] = prev || next;
    }
    out
}
