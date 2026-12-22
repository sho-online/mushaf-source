use mushaf_core::prayers;

fn main() {
    let hs = [0.0, 0.9999, 5.249006, 11.902059, 12.0, 12.5, 16.964434, 18.359823, 23.999, 24.5, 13.0/60.0];
    for h in hs {
        println!("clock {:.6} {}", h, prayers::clock(h));
    }
    let methods = [(19.5,17.5,0),(18.0,17.0,0),(18.5,0.0,90),(18.0,18.0,0)];
    for (y,m,d) in [(2026,12u32,22u32),(2027,3,15)] {
        for (f,i,im) in methods {
            let r = prayers::raw_angles(31.0409, 31.3785, 2.0, y, m, d, f, i, im);
            let vals: Vec<String> = r.iter().map(|v| format!("{:.6}", v)).collect();
            println!("ang {} {} {} {:.1} {:.1} {} 2.0 {}", y, m, d, f, i, im, vals.join(" "));
        }
    }

}
