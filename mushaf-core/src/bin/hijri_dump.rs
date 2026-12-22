use mushaf_core::hijri;
use std::io::{self, BufRead};

fn main() {
    let stdin = io::stdin();
    for line in stdin.lock().lines() {
        let line = match line { Ok(l) => l, Err(_) => break };
        let f: Vec<i32> = line.split_whitespace().filter_map(|x| x.parse().ok()).collect();
        if f.len() < 3 { continue; }
        let (y, m, d) = (f[0], f[1], f[2]);
        let (hy, hm, hd) = hijri::to_hijri(y, m, d);
        let (gy, gm, gd) = hijri::to_gregorian(hy, hm, hd);
        let dim = hijri::days_in_month(hy, hm);
        println!("{} {} {} {} {} {} {} {} {} {}", y, m, d, hy, hm, hd, gy, gm, gd, dim);
    }
}
