//! Draw the original Gore mark in a 256px black plate. Only a signed
//! byte count determines the fill height; clock motion never advances it.
const LOGO: &[u8; 256 * 256 * 3] = include_bytes!("logo.rgb");

pub(super) fn ink(pixels: &mut [u32], seconds: f32, progress: Option<f32>, animate: bool) {
    let t = if animate { seconds } else { 0.0 };
    let pulse = if animate { (t * 2.8).sin() } else { 0. };
    let mut edge = [0f32; 256];
    for (x, y) in edge.iter_mut().enumerate() {
        let ripple = if animate {
            2.7 * (x as f32 * 0.045 + t * 3.7).sin() + 1.6 * (x as f32 * 0.11 - t * 2.2).sin()
        } else {
            0.
        };
        *y = progress.map_or(114. + 65. * pulse, |f| 230. - 210. * f) + ripple;
    }
    for (i, rgb) in LOGO.chunks_exact(3).enumerate() {
        let dy = (i / 256) as f32 - edge[i % 256];
        let crest = if animate {
            (1.0 - dy.abs() / 13.).max(0.).powi(3)
        } else {
            0.
        };
        let submerged = if progress.is_some() {
            ((dy + 1.5) / 3.).clamp(0., 1.)
        } else {
            0.83 + pulse * 0.08
        };
        let red = rgb[0] as f32;
        let intensity = 0.32 + submerged * 1.08 + crest * 0.54;
        let r = (red * intensity).min(255.) as u32;
        let g = (rgb[1] as f32 * intensity + red * (0.034 + crest * 0.21)).min(255.) as u32;
        let b = (rgb[2] as f32 * intensity + red * (0.065 + crest * 0.19)).min(255.) as u32;
        pixels[i] = (r << 16) | (g << 8) | b;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn reduced_motion_is_stationary_and_download_reveals_the_logo() {
        let mut p = vec![0; 65536];
        ink(&mut p, 1., None, false);
        let a = p.clone();
        ink(&mut p, 2., None, false);
        assert_eq!(a, p);
        let mut previous = 0u64;
        for step in 0..=10 {
            ink(&mut p, 1., Some(step as f32 / 10.), false);
            let red = p.iter().map(|v| (v >> 16) as u64).sum();
            assert!(red > previous);
            previous = red;
        }
        ink(&mut p, 0., None, true);
        let on = p.clone();
        ink(&mut p, 0.6, None, true);
        assert_ne!(on, p);
    }
}

// RGB pixels for a single uninterrupted, gently lit band. Drawing a 1px
// source directly to the full destination width keeps the moving edge sharp.
pub(super) fn rail(strip: &mut [u32], time: f32, progress: Option<f32>, animate: bool) {
    let len = strip.len();
    let cap = progress
        .map_or(len, |f| (f * len as f32).floor() as usize)
        .min(len);
    let phase = if animate {
        0.5 - 0.5 * (3.4 * time).cos()
    } else {
        0.5
    };
    let pack = |r: f32, g: f32, b: f32| {
        (r.round() as u32) << 16 | (g.round() as u32) << 8 | (b.round() as u32)
    };
    strip[cap..].fill(0x2d1419);
    for (j, px) in strip[..cap].iter_mut().enumerate() {
        let u = (j as f32 + 0.5) / cap as f32;
        *px = if progress.is_some() {
            let shine = if animate {
                0.30 * (0.5 + 0.5 * (time * 4. - 4. * u).cos()).powi(2)
            } else {
                0.15
            };
            let light = 0.68 * u * u + shine;
            pack(147. + 102. * light, 9. + 40. * light, 20. + 39. * light)
        } else {
            let glow = (1. - ((u - phase) / 0.55).powi(2)).max(0.).powi(2);
            pack(79. + 153. * glow, 8. + 30. * glow, 17. + 30. * glow)
        };
    }
}

#[cfg(test)]
#[test]
fn continuous_rail_never_splits_or_invents_progress() {
    for width in [423usize, 529, 634, 740, 846, 952, 1058, 1269] {
        let mut strip = vec![0; width];
        rail(&mut strip, 0.0, None, false);
        let still = strip.clone();
        rail(&mut strip, 0.75, None, false);
        assert_eq!(strip, still);
        for n in 0..=100 {
            let ratio = n as f32 / 100.;
            let stop = (ratio * width as f32).floor() as usize;
            rail(&mut strip, n as f32 / 20., Some(ratio), true);
            assert!(strip[..stop].iter().all(|&x| x >> 16 >= 147));
            assert!(strip[stop..].iter().all(|&x| x == 0x2d1419));
        }
    }
}
