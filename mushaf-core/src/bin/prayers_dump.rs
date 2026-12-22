use mushaf_core::prayers;
use std::io::{self, BufRead};

// Reads "y m d tzHours" lines, prints the six raw times as %.6f
fn main() {
    let stdin = io::stdin();
    for line in stdin.lock().lines() {
        let line = match line { Ok(l) => l, Err(_) => break };
        let f: Vec<&str> = line.split_whitespace().collect();
        if f.len() < 4 { continue; }
        let y: i32 = f[0].parse().unwrap();
        let mo: u32 = f[1].parse().unwrap();
        let d: u32 = f[2].parse().unwrap();
        let tz: f64 = f[3].parse().unwrap();
        let t = prayers::raw(prayers::DEFAULT_LAT, prayers::DEFAULT_LON, tz, y, mo, d);
        println!("{} {} {} {} {}", y, mo, d, tz, t.iter().map(|v| format!("{:.6}", v)).collect::<Vec<_>>().join(" "));
    }
}
