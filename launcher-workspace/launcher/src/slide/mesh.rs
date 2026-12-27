//! One vertex format for the whole scene, so a frame is a handful of draw calls.
use std::f32::consts::TAU;

pub type P = [f32; 2];

/// A picture in the atlas. `px` is its box in texels, `at` where that box starts and `f` texels per scene unit.
pub struct Sprite {
    pub px: [f32; 4],
    pub at: P,
    pub f: f32,
}
include!("atlas.rs");

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Vertex {
    pub at: P,
    pub uv: P,
    pub a: [u8; 4],
    pub b: [u8; 4],
}

/// Colour as red, green, blue, alpha. Stored premultiplied when it reaches a vertex.
pub type Ink = [f32; 4];
pub const fn ink(hex: u32) -> Ink {
    [(hex >> 16 & 255) as f32 / 255., (hex >> 8 & 255) as f32 / 255., (hex & 255) as f32 / 255., 1.]
}
pub fn fade(mut c: Ink, a: f32) -> Ink {
    c[3] *= a;
    c
}
fn pack(c: Ink, k: f32) -> [u8; 4] {
    let a = (c[3] * k).clamp(0., 1.);
    let q = |v: f32| (v * 255. + 0.5) as u8;
    [q(c[0] * a), q(c[1] * a), q(c[2] * a), q(a)]
}

pub fn mix(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}
pub fn mixp(a: P, b: P, t: f32) -> P {
    [mix(a[0], b[0], t), mix(a[1], b[1], t)]
}
pub fn quad_at(a: P, b: P, c: P, t: f32) -> P {
    mixp(mixp(a, b, t), mixp(b, c, t), t)
}
pub fn cubic_at(a: P, b: P, c: P, d: P, t: f32) -> P {
    mixp(quad_at(a, b, c, t), quad_at(b, c, d, t), t)
}
fn unit(v: P) -> P {
    let l = v[0].hypot(v[1]);
    if l < 1e-6 { [0., 0.] } else { [v[0] / l, v[1] / l] }
}

/// Rotation, scale and shift applied to everything that is added.
#[derive(Clone, Copy)]
pub struct Turn {
    pub m: [f32; 4],
    pub t: P,
}
impl Turn {
    pub const NONE: Turn = Turn { m: [1., 0., 0., 1.], t: [0., 0.] };
    pub fn shift(x: f32, y: f32) -> Self {
        Turn { t: [x, y], ..Self::NONE }
    }
    pub fn about(c: P, angle: f32, sx: f32, sy: f32, to: P) -> Self {
        let (s, k) = angle.sin_cos();
        let m = [k * sx, s * sx, -s * sy, k * sy];
        Turn { m, t: [to[0] - m[0] * c[0] - m[2] * c[1], to[1] - m[1] * c[0] - m[3] * c[1]] }
    }
    pub fn at(&self, p: P) -> P {
        [self.m[0] * p[0] + self.m[2] * p[1] + self.t[0], self.m[1] * p[0] + self.m[3] * p[1] + self.t[1]]
    }
    pub fn then(&self, o: &Turn) -> Turn {
        let [a, b, c, d] = self.m;
        let m = [
            o.m[0] * a + o.m[2] * b,
            o.m[1] * a + o.m[3] * b,
            o.m[0] * c + o.m[2] * d,
            o.m[1] * c + o.m[3] * d,
        ];
        Turn { m, t: o.at(self.t) }
    }
}

pub struct Mesh {
    pub v: Vec<Vertex>,
    pub i: Vec<u32>,
    /// Scene units in one screen pixel: the width of the soft edge.
    pub px: f32,
    pub turn: Turn,
    pts: Vec<P>,
}
const SOLID: P = [-10., 0.];

impl Default for Mesh {
    fn default() -> Self {
        Self { v: Vec::new(), i: Vec::new(), px: 1., turn: Turn::NONE, pts: Vec::new() }
    }
}

impl Mesh {
    pub fn clear(&mut self) {
        self.v.clear();
        self.i.clear();
        self.turn = Turn::NONE;
    }
    fn push(&mut self, at: P, uv: P, a: [u8; 4], b: [u8; 4]) -> u32 {
        self.v.push(Vertex { at: self.turn.at(at), uv, a, b });
        self.v.len() as u32 - 1
    }
    fn tri(&mut self, a: u32, b: u32, c: u32) {
        self.i.extend([a, b, c]);
    }
    fn four(&mut self, a: u32, b: u32, c: u32, d: u32) {
        self.i.extend([a, b, c, b, d, c]);
    }

    /// A closed outline that can be seen whole from `c`, with a soft edge.
    pub fn fan(&mut self, c: P, line: &[P], col: Ink) {
        let n = line.len();
        if n < 3 {
            return;
        }
        let (h, none) = (self.px * 0.5, [0; 4]);
        let mid = self.push(c, SOLID, pack(col, 1.), none);
        let first = mid + 1;
        for k in 0..n {
            let p = line[k];
            let (q, r) = (line[(k + n - 1) % n], line[(k + 1) % n]);
            let e = unit([r[0] - q[0], r[1] - q[1]]);
            let out = [p[0] - c[0], p[1] - c[1]];
            let mut m = [e[1], -e[0]];
            if m[0] * out[0] + m[1] * out[1] < 0. {
                m = [-m[0], -m[1]];
            }
            let d = out[0].hypot(out[1]);
            let inset = h.min(d * 0.5);
            let k = pack(col, (d / h).min(1.));
            self.push([p[0] - m[0] * inset, p[1] - m[1] * inset], SOLID, k, none);
            self.push([p[0] + m[0] * h, p[1] + m[1] * h], SOLID, none, none);
        }
        for k in 0..n as u32 {
            let (a, b) = (first + k * 2, first + (k + 1) % n as u32 * 2);
            self.tri(mid, a, b);
            self.four(a, b, a + 1, b + 1);
        }
    }

    /// The band between two lines with the same number of points.
    pub fn band(&mut self, l: &[P], r: &[P], col: Ink) {
        let n = l.len().min(r.len());
        if n < 2 {
            return;
        }
        let (h, none) = (self.px * 0.5, [0; 4]);
        let first = self.v.len() as u32;
        for k in 0..n {
            let wide = (l[k][0] - r[k][0]).hypot(l[k][1] - r[k][1]);
            let c = pack(col, (wide / self.px).clamp(0.12, 1.));
            let inset = h.min(wide * 0.5);
            for (side, other) in [(l, r), (r, l)] {
                let (q, s) = (side[k.saturating_sub(1)], side[(k + 1).min(n - 1)]);
                let e = unit([s[0] - q[0], s[1] - q[1]]);
                let (p, o) = (side[k], other[k]);
                // At a closed end both lines meet; point the edge along the way the band was going.
                let mut m = [e[1], -e[0]];
                let mut out = [p[0] - o[0], p[1] - o[1]];
                if wide < 1e-4 {
                    let b = if k > 0 { k - 1 } else { 1 };
                    out = [side[b][0] - other[b][0], side[b][1] - other[b][1]];
                }
                if m[0] * out[0] + m[1] * out[1] < 0. {
                    m = [-m[0], -m[1]];
                }
                self.push([p[0] - m[0] * inset, p[1] - m[1] * inset], SOLID, c, none);
                self.push([p[0] + m[0] * h, p[1] + m[1] * h], SOLID, none, none);
            }
        }
        for k in 0..n as u32 - 1 {
            let (a, b) = (first + k * 4, first + k * 4 + 4);
            self.four(a, a + 2, b, b + 2);
            self.four(a, a + 1, b, b + 1);
            self.four(a + 2, a + 3, b + 2, b + 3);
        }
    }

    pub fn stroke(&mut self, a: P, b: P, w: f32, col: Ink) {
        let e = unit([b[0] - a[0], b[1] - a[1]]);
        let n = [-e[1] * w * 0.5, e[0] * w * 0.5];
        self.band(
            &[[a[0] + n[0], a[1] + n[1]], [b[0] + n[0], b[1] + n[1]]],
            &[[a[0] - n[0], a[1] - n[1]], [b[0] - n[0], b[1] - n[1]]],
            col,
        );
    }

    pub fn oval(&mut self, c: P, rx: f32, ry: f32, col: Ink) {
        let n = ((rx.max(ry) / self.px).sqrt() * 5.).clamp(8., 48.) as usize;
        let mut line = std::mem::take(&mut self.pts);
        line.clear();
        line.extend((0..n).map(|i| {
            let (s, k) = (i as f32 / n as f32 * TAU).sin_cos();
            [c[0] + k * rx, c[1] + s * ry]
        }));
        self.fan(c, &line, col);
        self.pts = line;
    }

    /// Hard edged box with its own colour in each corner: left top, right top, left bottom, right bottom.
    pub fn shade(&mut self, x: f32, y: f32, x2: f32, y2: f32, c: [Ink; 4]) {
        let none = [0; 4];
        let a = self.push([x, y], SOLID, pack(c[0], 1.), none);
        let b = self.push([x2, y], SOLID, pack(c[1], 1.), none);
        let d = self.push([x, y2], SOLID, pack(c[2], 1.), none);
        let e = self.push([x2, y2], SOLID, pack(c[3], 1.), none);
        self.four(a, b, d, e);
    }
    pub fn rect(&mut self, x: f32, y: f32, x2: f32, y2: f32, c: Ink) {
        self.shade(x, y, x2, y2, [c; 4]);
    }
    /// A convex outline without a soft edge.
    pub fn flat(&mut self, line: &[P], col: Ink) {
        let c = pack(col, 1.);
        let first = self.v.len() as u32;
        for p in line {
            self.push(*p, SOLID, c, [0; 4]);
        }
        for k in 2..line.len() as u32 {
            self.tri(first, first + k - 1, first + k);
        }
    }
    /// A round light. With `add` it only brightens what is behind it.
    pub fn glow(&mut self, c: P, r: f32, col: Ink, add: bool) {
        let mut a = pack(col, 1.);
        if add {
            a[3] = 0;
        }
        let mut id = [0; 4];
        for (k, (x, y)) in [(-1., -1.), (1., -1.), (-1., 1.), (1., 1.)].into_iter().enumerate() {
            id[k] = self.push([c[0] + x * r, c[1] + y * r], [20. + x, 20. + y], a, [0; 4]);
        }
        self.four(id[0], id[1], id[2], id[3]);
    }

    /// Black parts of a picture take colour `a`, white parts `b`.
    pub fn sprite(&mut self, s: &Sprite, a: Ink, b: Ink) {
        self.sprite_rows(s, 1, a, b, |p| (p, 1.));
    }
    /// The same, cut in rows so `place` can bend it and fade it.
    pub fn sprite_rows(&mut self, s: &Sprite, rows: usize, a: Ink, b: Ink, mut place: impl FnMut(P) -> (P, f32)) {
        let [x, y, w, h] = s.px;
        let first = self.v.len() as u32;
        for k in 0..=rows {
            let v = h * k as f32 / rows as f32;
            for u in [0., w] {
                let (p, alpha) = place([s.at[0] + u / s.f, s.at[1] + v / s.f]);
                self.push(p, [(x + u) / SIZE[0], (y + v) / SIZE[1]], pack(a, alpha), pack(b, alpha));
            }
        }
        for k in 0..rows as u32 {
            let n = first + k * 2;
            self.four(n, n + 1, n + 2, n + 3);
        }
    }
    /// A picture repeated sideways as its own mirror image, for windows wider than the art.
    pub fn sprite_wide(&mut self, s: &Sprite, dx: f32, x0: f32, x1: f32, b: Ink) {
        let [x, y, w, h] = s.px;
        let (wide, tall, c) = (w / s.f, h / s.f, pack(b, 1.));
        let left = s.at[0] + dx;
        let from = ((x0 - left) / wide).floor() as i32;
        let to = ((x1 - left) / wide).ceil() as i32;
        for n in from..to {
            let (l, mut u) = (left + n as f32 * wide, [x + 0.5, x + w - 0.5]);
            if n.rem_euclid(2) == 1 {
                u.reverse();
            }
            let mut id = [0; 4];
            for (k, (px, u, v)) in [(l, u[0], 0.), (l + wide, u[1], 0.), (l, u[0], 1.), (l + wide, u[1], 1.)].into_iter().enumerate() {
                id[k] = self.push([px, s.at[1] + v * tall], [u / SIZE[0], (y + 0.5 + v * (h - 1.)) / SIZE[1]], c, c);
            }
            self.four(id[0], id[1], id[2], id[3]);
        }
    }

    // ---- blood shapes ----

    /// A flying or landed drop with its tail pointing along `a`.
    pub fn drop(&mut self, x: f32, y: f32, r: f32, a: f32, st: f32, col: Ink) {
        let (s, k) = a.sin_cos();
        let place = |p: P| [x + p[0] * k - p[1] * s, y + p[0] * s + p[1] * k];
        let mut line = std::mem::take(&mut self.pts);
        line.clear();
        let fine = r / self.px > 1.5;
        let (bend, turn) = if fine { (5, 8) } else { (2, 4) };
        let (tip, c1, c2, top) = ([r * st * 1.9, 0.], [r * st * 0.7, -r * 0.28], [r * 0.75, -r], [0., -r]);
        for i in 0..bend {
            line.push(place(cubic_at(tip, c1, c2, top, i as f32 / bend as f32)));
        }
        for i in 0..=turn {
            let q = -TAU / 4. - i as f32 / turn as f32 * TAU / 2.;
            line.push(place([q.cos() * r, q.sin() * r]));
        }
        for i in 1..bend {
            let p = cubic_at(tip, c1, c2, top, 1. - i as f32 / bend as f32);
            line.push(place([p[0], -p[1]]));
        }
        self.fan([x, y], &line, col);
        self.pts = line;
    }

    /// A run of blood hanging from (x, y).
    pub fn run(&mut self, x: f32, y: f32, len: f32, w: f32, bulb: f32, root: f32, col: Ink) {
        let f = (len * 0.6).min(w * 2.4);
        let r = w * bulb;
        let mut half: [P; 14] = [[0., 0.]; 14];
        for i in 0..5 {
            half[i] = cubic_at([w * root, -1.], [w * 0.8, 0.], [w * 0.55, f * 0.4], [w * 0.5, f], i as f32 / 4.);
        }
        for i in 0..9 {
            half[5 + i] = cubic_at([w * 0.42, len - r], [r, len - r * 0.2], [r * 0.8, len + r * 0.6], [0., len + r * 0.6], i as f32 / 8.);
        }
        let l = half.map(|p| [x - p[0], y + p[1]]);
        let g = half.map(|p| [x + p[0], y + p[1]]);
        self.band(&l, &g, col);
    }
}

/// Keeps the part of an outline inside a box.
pub fn clip(line: &mut Vec<P>, lo: P, hi: P) {
    for side in 0..4 {
        let axis = side & 1;
        let keep = |p: &P| if side < 2 { p[axis] - lo[axis] } else { hi[axis] - p[axis] };
        let old = std::mem::take(line);
        for k in 0..old.len() {
            let (a, b) = (old[k], old[(k + 1) % old.len()]);
            let (da, db) = (keep(&a), keep(&b));
            if da >= 0. {
                line.push(a);
            }
            if (da >= 0.) != (db >= 0.) {
                line.push(mixp(a, b, da / (da - db)));
            }
        }
    }
}
/// Keeps the part of a line inside a box.
pub fn clip_line(a: P, b: P, lo: P, hi: P) -> Option<(P, P)> {
    let (mut t0, mut t1) = (0f32, 1f32);
    for k in 0..2 {
        let d = b[k] - a[k];
        if d.abs() < 1e-6 {
            if a[k] < lo[k] || a[k] > hi[k] {
                return None;
            }
            continue;
        }
        let (u, v) = ((lo[k] - a[k]) / d, (hi[k] - a[k]) / d);
        t0 = t0.max(u.min(v));
        t1 = t1.min(u.max(v));
    }
    (t0 < t1).then(|| (mixp(a, b, t0), mixp(a, b, t1)))
}

#[cfg(test)]
#[test]
fn clipping_stays_inside_the_glass() {
    let (lo, hi) = ([0., 0.], [10., 6.]);
    let mut p = vec![[-5., -5.], [20., -5.], [20., 3.], [-5., 3.]];
    clip(&mut p, lo, hi);
    assert!(p.len() == 4 && p.iter().all(|q| q[0] >= 0. && q[0] <= 10. && q[1] >= 0. && q[1] <= 3.));
    let mut gone = vec![[20., 0.], [30., 0.], [30., 5.]];
    clip(&mut gone, lo, hi);
    assert!(gone.len() < 3);
    assert_eq!(clip_line([-10., 3.], [20., 3.], lo, hi), Some(([0., 3.], [10., 3.])));
    assert!(clip_line([-10., 9.], [20., 9.], lo, hi).is_none());
}

#[cfg(test)]
#[test]
fn shapes_make_whole_triangles() {
    let mut m = Mesh::default();
    m.drop(5., 5., 4., 1., 1.2, ink(0xffffff));
    m.run(0., 0., 30., 5., 0.8, 0.75, ink(0xffffff));
    m.oval([0., 0.], 3., 2., ink(0xffffff));
    m.sprite_wide(&PINE0, 0., -400., 1700., ink(0));
    assert!(m.i.len() % 3 == 0 && m.i.iter().all(|i| (*i as usize) < m.v.len()));
    assert!(m.v.iter().all(|v| v.at[0].is_finite() && v.at[1].is_finite()));
}
