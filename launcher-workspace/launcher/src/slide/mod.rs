//! The Blood slide scene: what moves, and the shapes one frame is made of. Nothing in here
//! starts, stops or knows about the game; the launcher only says what state to show.
mod gpu;
mod mesh;
mod screen;
use eframe::{egui, egui_glow, glow};
pub(super) use gpu::Art;
pub(super) use screen::Screen;
use gpu::{Frame, Gpu, View};
use mesh::*;
use std::{
    f32::consts::{PI, TAU},
    ops::Range,
    sync::{Arc, Mutex, atomic::{AtomicBool, Ordering}},
};

/// The size everything is drawn for. Bigger windows show more around it.
pub(super) const W: f32 = 1090.;
pub(super) const H: f32 = 668.;
/// Middle of the slide, its size, and the line for the version under it.
pub(super) const SLIDE: P = [354., 384.];
pub(super) const GLASS: P = [356., 92.];
const MOON: [f32; 3] = [790., 262., 180.];
const CROW: [f32; 3] = [588., 160., 0.64];
/// The one drop, in the middle of the glass right of the label. The word lies over it.
const DROP: P = [SLIDE[0] + 35., SLIDE[1]];
const CREAM: Ink = ink(0xf3e4cf);
const WHITE: Ink = [1.; 4];
/// Seconds from the click until the buttons are back. The moon stays red after that.
const SHOW: f32 = 3.6;

fn clamp(x: f32) -> f32 {
    x.clamp(0., 1.)
}
fn ss(a: f32, b: f32, x: f32) -> f32 {
    let x = clamp((x - a) / (b - a));
    x * x * (3. - 2. * x)
}
fn eo(x: f32) -> f32 {
    1. - (1. - clamp(x)).powi(4)
}
/// The old text (0) leaves upwards before the new one (1) comes up from below: strength and height.
fn swap(n: usize, t: f32, far: f32) -> (f32, f32) {
    if n == 0 {
        let k = eo(t / 0.45);
        (1. - k, -far * k)
    } else {
        let k = eo((t - 0.3) / 0.7);
        (k, far * (1. - k))
    }
}
fn wob(t: f32, s: f32) -> f32 {
    ((t * 1.3 + s).sin() + (t * 2.17 + s * 1.7).sin() * 0.6 + (t * 0.53 + s * 2.3).sin()) / 2.6
}
struct Dice(u32);
impl Dice {
    fn one(&mut self) -> f32 {
        self.0 = self.0.wrapping_mul(1664525).wrapping_add(1013904223);
        (self.0 >> 8) as f32 / 16777216.
    }
    fn to(&mut self, a: f32, b: f32) -> f32 {
        a + self.one() * (b - a)
    }
    fn bell(&mut self) -> f32 {
        (self.one() + self.one() + self.one() - 1.5) / 1.5
    }
    fn sign(&mut self) -> f32 {
        if self.one() < 0.5 { -1. } else { 1. }
    }
}
#[derive(Default)]
struct Spring {
    x: f32,
    v: f32,
}
impl Spring {
    fn to(&mut self, y: f32, k: f32, d: f32, dt: f32) {
        self.v += ((y - self.x) * k - self.v * d) * dt;
        self.x += self.v * dt;
    }
}

#[derive(Clone, Copy)]
struct Spot {
    at: P,
    r: f32,
    a: f32,
    st: f32,
    blot: bool,
}
struct Fly {
    s: Spot,
    from: P,
    l: f32,
    d: f32,
    keep: bool,
}
/// Blood that grows down, swells and lets go.
struct Run {
    at: P,
    w: f32,
    max: f32,
    len: f32,
    goal: f32,
    b: f32,
    wait: f32,
    s: f32,
    full: bool,
    back: f32,
    life: f32,
}
struct Fall {
    at: P,
    v: f32,
    w: f32,
}
struct Feather {
    at: P,
    v: P,
    r: f32,
    s: f32,
    p: f32,
    l: f32,
    life: f32,
}
struct Bat {
    at: P,
    v: P,
    s: f32,
    l: f32,
    r: f32,
    p: f32,
}
struct Ember {
    at: P,
    r: f32,
    v: f32,
    p: f32,
}
struct Crack {
    p: Vec<P>,
    t0: f32,
}
struct Cracks {
    t: f32,
    lines: Vec<Crack>,
    chips: Vec<Vec<P>>,
}

/// What the launcher tells the scene each time it draws.
#[derive(Clone, Copy, Default)]
pub(super) struct Mood {
    pub mouse: Option<P>,
    pub over: bool,
    pub down: bool,
    /// 0 on the home page, 1 on a page with text over the scene.
    pub cover: f32,
    pub old_game: bool,
    /// The game is starting, or running.
    pub busy: bool,
    pub running: bool,
}

pub(super) struct Scene {
    gpu: Arc<Mutex<Option<Gpu>>>,
    spare: Arc<Mutex<Option<Frame>>>,
    failed: Arc<AtomicBool>,
    view: View,
    dirty: bool,
    dice: Dice,
    t: f32,
    intro: f32,
    hv: f32,
    lean: Spring,
    press: Spring,
    look: P,
    open: f32,
    caw: f32,
    shake: f32,
    /// 0 a small drop, 1 a full circle.
    spread: f32,
    prog: f32,
    hold: f32,
    was_on: bool,
    over: bool,
    cracks: Option<Cracks>,
    first: Vec<Spot>,
    landed_first: bool,
    fly: Vec<Fly>,
    land: Vec<Spot>,
    stay: Vec<Spot>,
    /// How many of those are on the glass already.
    painted: usize,
    runs: Vec<Run>,
    tips: Vec<Run>,
    falls: Vec<Fall>,
    feathers: Vec<Feather>,
    swarm: Vec<Bat>,
    swarm_n: f32,
    embers: Vec<Ember>,
    dry: f32,
    /// Which word is on the glass and which it replaces, the same for the version, and how far along.
    word: [usize; 2],
    word_t: f32,
    label: [bool; 2],
    label_t: f32,
    eye: P,
    mouse_at: P,
    since_move: f32,
}

fn blot(m: &mut Mesh, dice: &mut Dice, at: P, r: f32) {
    let mut p = [0f32; 26];
    for q in &mut p {
        *q = r * (0.72 + dice.to(0., 0.34));
        if dice.one() < 0.24 {
            *q += r * dice.to(0.3, 1.2);
        }
    }
    let on = |a: f32, q: f32| [at[0] + a.cos() * q, at[1] + a.sin() * q];
    let mut line = Vec::with_capacity(26 * 4);
    for i in 0..26 {
        let (a, b) = (i as f32 / 26. * TAU, (i + 1) as f32 / 26. * TAU);
        let mid = on((a + b) * 0.5, r * 0.72);
        for k in 0..4 {
            line.push(quad_at(on(a, p[i]), mid, on(b, p[(i + 1) % 26]), k as f32 / 4.));
        }
    }
    m.fan(at, &line, WHITE);
}
fn paint(m: &mut Mesh, dice: &mut Dice, s: &Spot) {
    if s.blot { blot(m, dice, s.at, s.r) } else { m.drop(s.at[0], s.at[1], s.r, s.a, s.st, WHITE) }
}

/// Where each drop of a splash lands, how big it is and which way it was flying.
fn spray(dice: &mut Dice, at: P, s: f32, dir: f32, wide: f32) -> Vec<Spot> {
    let mut a = vec![Spot { at, r: s * 0.36, a: 0., st: 0., blot: true }];
    let from = |q: f32, d: f32| [at[0] + q.cos() * d, at[1] + q.sin() * d];
    for _ in 0..4 {
        let (q, d) = (dir + dice.bell() * wide, s * dice.to(0.3, 0.9));
        a.push(Spot { at: from(q, d), r: s * dice.to(0.07, 0.16), a: 0., st: 0., blot: true });
    }
    for _ in 0..(s * 3.4) as usize {
        let (q, k) = (dir + dice.bell() * wide * 1.2, dice.one().powf(1.7));
        let r = s * 0.012 + s * 0.085 * dice.one().powf(3.4) * (1.25 - k);
        a.push(Spot { at: from(q, s * (0.42 + k * 5.6)), r: r.max(0.6), a: q, st: 0.62 + k * dice.to(0.1, 1.15), blot: false });
    }
    for _ in 0..(s * 6.) as usize {
        let (q, d) = (dir + dice.bell() * wide * 2.2, s * (0.3 + dice.one().powf(1.3) * 6.4));
        a.push(Spot { at: from(q, d), r: dice.to(0.3, 0.85), a: q, st: 0.6, blot: false });
    }
    a
}

impl Run {
    fn new(dice: &mut Dice, at: P, w: f32, max: f32) -> Self {
        Self {
            at, w, max, b: 0.75, back: 0., full: false, life: f32::INFINITY,
            len: max * dice.to(0.15, 0.95), goal: max * dice.to(0.6, 1.), wait: dice.to(0., 2.), s: dice.to(0., 99.),
        }
    }
    fn step(&mut self, dt: f32, t: f32, sp: f32, dice: &mut Dice) -> Option<Fall> {
        let mut fall = None;
        if self.wait > 0. {
            self.wait -= dt * sp;
            self.b = mix(self.b, 0.95, dt * 1.5 * sp);
            if self.wait <= 0. && self.full {
                self.full = false;
                fall = Some(Fall { at: [self.at[0], self.at[1] + self.len], v: 20., w: self.w });
                self.back = self.len * dice.to(0.5, 0.8);
                self.goal = self.max * dice.to(0.55, 1.);
            }
        } else if self.back > 0. {
            self.len = mix(self.len, self.back, 1. - (-dt * 5.).exp());
            self.b = mix(self.b, 0.62, dt * 5.);
            if self.len - self.back < 1. {
                self.back = 0.;
            }
        } else {
            self.len += self.max * (0.05 + 0.3 * wob(t * 1.1, self.s).max(0.)) * dt * sp;
            if self.len >= self.goal {
                self.full = true;
                self.wait = dice.to(0.35, 0.9);
            }
        }
        fall
    }
}

fn bat(m: &mut Mesh, at: P, s: f32, f: f32, a: f32, c: Ink) {
    const X: [f32; 11] = [0., 1.6, 2.4, 5., 8., 11., 12.8, 14.5, 16.2, 17.3, 18.];
    let u = f * 7.;
    let along = |line: &[P], x: f32| {
        let k = line.windows(2).position(|w| x <= w[1][0]).unwrap_or(line.len() - 2);
        let (p, q) = (line[k], line[k + 1]);
        mix(p[1], q[1], clamp((x - p[0]) / (q[0] - p[0]).max(1e-4)))
    };
    let top = [[0., -2.], [1.6, -4.], [2.4, -1.5], [5., -2.55 - u * 0.75], [8., -2.72 - u * 1.08], [11., -2.5 - u * 1.25], [14.7, -0.4 - u * 0.61], [18., 3. - u * 0.2]];
    let low = [[0., 5.], [2., 3.], [4., 2.6], [6.5, 4.], [8.6, 2.2 - u * 0.17], [10.4, 2.4 - u * 0.24], [12., 4. - u * 0.3], [14.4, 1.9 - u * 0.28], [18., 3. - u * 0.2]];
    let old = m.turn;
    m.turn = Turn::about([0., 0.], a, s, s, at).then(&old);
    let px = m.px;
    m.px = px / s;
    let mut l = [[0.; 2]; 21];
    let mut r = l;
    for k in 0..21 {
        let (x, side) = if k < 10 { (X[10 - k], -1.) } else { (X[k - 10], 1.) };
        l[k] = [x * side, along(&top, x)];
        r[k] = [x * side, along(&low, x)];
    }
    m.band(&l, &r, c);
    m.px = px;
    m.turn = old;
}

impl Scene {
    pub(super) fn new(gl: Option<&Arc<glow::Context>>, art: anyhow::Result<Art>) -> Self {
        let gpu = gl.and_then(|gl| {
            art.and_then(|a| Gpu::new(gl, a)).map_err(|e| eprintln!("event=scene_unavailable reason={e:#}")).ok()
        });
        let mut dice = Dice(std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(7, |d| d.subsec_nanos()));
        let first = include_bytes!("first.bin").chunks_exact(24).map(|c| {
            let f = |n: usize| f32::from_le_bytes([c[n * 4], c[n * 4 + 1], c[n * 4 + 2], c[n * 4 + 3]]);
            Spot { at: [f(0), f(1)], r: f(2), a: f(3), st: f(4), blot: f(5) > 0. }
        }).collect();
        let tips = TIPS.iter().zip([(31., 6.), (17., 4.), (26., 5.), (13., 3.5)])
            .map(|(p, (max, w))| Run::new(&mut dice, [p[0], p[1] + 2.], w, max)).collect();
        let embers = (0..46).map(|_| Ember {
            at: [dice.to(0., W), dice.to(0., H)], r: dice.to(0.8, 2.6), v: dice.to(8., 34.), p: dice.to(0., 9.),
        }).collect();
        Self {
            failed: Arc::new(AtomicBool::new(gpu.is_none())), gpu: Arc::new(Mutex::new(gpu)), spare: Default::default(),
            view: View::default(), dirty: true, t: dice.to(4., 9.), dice, intro: 0., hv: 0., lean: Default::default(),
            press: Default::default(), look: [-0.5, 0.2], open: 0., caw: -9., shake: 0., spread: 0., prog: -1., hold: 0., was_on: false,
            over: false, cracks: None, first, landed_first: false,
            fly: vec![], land: vec![], stay: vec![], painted: 0, runs: vec![], tips, falls: vec![], feathers: vec![], swarm: vec![],
            swarm_n: 0., embers, dry: 0., word: [0; 2], word_t: 1., label: [false; 2], label_t: 1., eye: [809., 260.], mouse_at: SLIDE, since_move: 9.,
        }
    }
    /// False when the graphics driver could not run it. The launcher then draws a plain backdrop.
    pub(super) fn works(&self) -> bool {
        !self.failed.load(Ordering::Relaxed)
    }
    pub(super) fn launching(&self) -> bool {
        self.prog >= 0.
    }
    /// How far into the launch show we are, or -1.
    pub(super) fn progress(&self) -> f32 {
        self.prog
    }
    /// Something moves quickly, so every screen refresh counts.
    pub(super) fn lively(&self) -> bool {
        self.launching() || self.over || self.hv > 0.001 || self.intro < 2.2 || !self.fly.is_empty() || self.shake > 0.01
            || (self.spread > 0. && self.spread < 1.) || self.word_t < 1. || self.label_t < 1. || !self.swarm.is_empty() || self.since_move < 0.6 || self.feathers.len() > 2 || (self.hold > 0. && self.hold < 1.)
    }

    pub(super) fn splash(&mut self, at: P) {
        if self.prog >= 0. {
            return;
        }
        let (s, dir) = (self.dice.to(13., 20.), self.dice.to(-2.6, -0.5));
        self.splash_at(at, s, dir, 1.5, false);
    }
    fn splash_at(&mut self, at: P, s: f32, dir: f32, wide: f32, dry: bool) {
        for spot in spray(&mut self.dice, at, s, dir, wide) {
            let (l, d) = (-self.dice.to(0., 0.02), self.dice.to(0.09, 0.2));
            self.fly.push(Fly { s: spot, from: at, l, d, keep: false });
        }
        if s > 15. && !dry && self.runs.len() < 40 {
            for _ in 0..(s / 11.).ceil() as usize {
                let p = [at[0] + self.dice.bell() * s * 0.2, at[1] + self.dice.to(0., s * 0.08)];
                let (w, max) = (self.dice.to(2.5, 5.5), self.dice.to(30., 130.));
                let mut run = Run::new(&mut self.dice, p, w, max);
                (run.len, run.wait, run.goal, run.life) = (0., 0., max, self.dice.to(5., 7.));
                self.runs.push(run);
            }
        }
    }
    /// The click: crack the glass where it was hit and start the show.
    pub(super) fn launch(&mut self, at: Option<P>) {
        if self.prog >= 0. {
            return;
        }
        let at = at.unwrap_or([SLIDE[0] + 90., SLIDE[1]]);
        let x = at[0].clamp(SLIDE[0] - GLASS[0] / 2. + 90., SLIDE[0] + GLASS[0] / 2. - 20.);
        let y = at[1].clamp(SLIDE[1] - 30., SLIDE[1] + 30.);
        let (mut lines, mut chips, mut rays) = (vec![], vec![], vec![]);
        let d = &mut self.dice;
        for i in 0..11 {
            let mut q = (i as f32 + d.to(0.15, 0.85)) / 11. * TAU;
            let mut p = vec![[x, y]];
            for _ in 0..9 {
                let l = d.to(14., 46.);
                q += d.to(-0.2, 0.2);
                let e = p[p.len() - 1];
                p.push([e[0] + q.cos() * l, e[1] + q.sin() * l]);
            }
            if d.one() < 0.6 {
                let (b, r) = (p[2], q + d.to(0.5, 0.9) * d.sign());
                lines.push(Crack { t0: 0.35, p: vec![b, [b[0] + r.cos() * 40., b[1] + r.sin() * 40.], [b[0] + (r + 0.2).cos() * 110., b[1] + (r + 0.2).sin() * 110.]] });
            }
            rays.push(p.clone());
            lines.push(Crack { t0: 0., p });
        }
        for i in 0..11 {
            let (a, b) = (&rays[i], &rays[(i + 1) % 11]);
            for (n, odds, t0) in [(1, 0.75, 0.2), (2, 0.45, 0.4)] {
                if d.one() < odds {
                    lines.push(Crack { p: vec![a[n], b[n]], t0 });
                }
            }
            if d.one() < 0.35 {
                chips.push(vec![a[1], a[2], a[3], b[3], b[2], b[1]]);
            }
        }
        self.cracks = Some(Cracks { t: 0., lines, chips });
        self.shake = 0.9;
        self.splash_at([x, y], 40., -0.2, 3., true);
        self.caw = self.t + 0.05;
        self.prog = 0.;
    }
    /// The game did not start: let the light come back from wherever the show was.
    pub(super) fn cancel(&mut self) {
        if (0. ..0.95).contains(&self.prog) {
            let shade = self.eclipse();
            self.prog = -1.;
            self.hold = (0.5 - ((1. - 2. * shade).asin() / 3.).sin()).clamp(0.02, 1.);
        }
    }
    pub(super) fn step(&mut self, dt: f32, mood: &Mood) {
        let n = (dt * 90.).round().max(1.);
        for _ in 0..n as usize {
            self.tick(dt / n, mood);
        }
    }
    fn tick(&mut self, dt: f32, mood: &Mood) {
        self.t += dt;
        let t = self.t;
        let was = self.intro;
        self.intro = (self.intro + dt).min(3.);
        if was < 0.38 && self.intro >= 0.38 && !self.landed_first {
            self.landed_first = true;
            for s in &self.first {
                let (l, d) = (-self.dice.to(0., 0.05), self.dice.to(0.08, 0.2));
                self.fly.push(Fly { s: *s, from: [560., 470.], l, d, keep: true });
            }
            self.shake = 0.7;
        }
        self.over = mood.over;
        let word = if mood.running { 2 } else if mood.busy { 1 } else { 0 };
        self.word_t = (self.word_t + dt / 0.3).min(1.);
        if word != self.word[1] && self.word_t >= 1. {
            (self.word, self.word_t) = ([self.word[1], word], 0.);
        }
        self.label_t = (self.label_t + dt / 0.26).min(1.);
        if mood.old_game != self.label[1] && self.label_t >= 1. {
            (self.label, self.label_t) = ([self.label[1], mood.old_game], 0.);
        }
        let on = mood.over || (0. ..0.93).contains(&self.prog);
        if on && !self.was_on {
            self.caw = t + 0.12;
            for _ in 0..7 {
                let d = &mut self.dice;
                self.feathers.push(Feather {
                    at: [MOON[0] + 60. + d.to(-70., 70.), 380. + d.to(-50., 90.)], v: [d.to(-260., 120.), d.to(-300., -40.)],
                    r: d.to(0., 6.), s: d.to(0.5, 1.15), p: d.to(0., 6.), l: 0., life: d.to(2.2, 4.2),
                });
            }
        }
        self.was_on = on;
        let go = if on { 1. } else { 0. };
        self.hv = clamp(self.hv + (go * 2. - 1.) * dt / 0.3);
        self.lean.to(go, 60., 11., dt);
        // It stays spread for as long as the game is open.
        self.spread = clamp(self.spread + if on || mood.busy { dt / 0.6 } else { -dt / 0.45 });
        self.press.to(if mood.down { 1. } else { 0. }, 500., 30., dt);
        let mouse = mood.mouse.unwrap_or(SLIDE);
        if (mouse[0] - self.mouse_at[0]).abs() + (mouse[1] - self.mouse_at[1]).abs() > 0.5 {
            self.since_move = 0.;
        }
        self.since_move += dt;
        self.mouse_at = mouse;
        let q = t - self.caw;
        let caw = if q > 0. && q < 0.8 { (q / 0.8 * PI).sin().max(0.).powf(0.7) * (0.78 + 0.22 * (q * 42.).sin()) } else { 0. };
        self.open = mix(self.open, caw, 1. - (-dt * 22.).exp());
        let k = 1. - (-dt * 8.).exp();
        let eye = [CROW[0] + 346. * CROW[2], CROW[1] + 157. * CROW[2]];
        self.look = mixp(self.look, [((mouse[0] - eye[0]) / 260.).clamp(-1., 1.), ((mouse[1] - eye[1]) / 180.).clamp(-1., 1.)], k);
        for d in &mut self.tips {
            if let Some(f) = d.step(dt, t, 0.7, &mut self.dice) {
                self.falls.push(f);
            }
        }
        self.falls.retain_mut(|p| {
            p.v += 900. * dt;
            p.at[1] += p.v * dt;
            p.at[1] < H + 200.
        });
        let away = self.eye;
        self.feathers.retain_mut(|f| {
            f.l += dt;
            f.v[0] *= 1. - 1.8 * dt;
            f.v[1] += (46. - f.v[1]) * 1.8 * dt;
            f.at[0] += (f.v[0] + (f.l * 2.6 + f.p).sin() * 46.) * dt;
            f.at[1] += f.v[1] * dt;
            f.r += (f.l * 2.6 + f.p).cos() * 1.5 * dt;
            // Never in front of the eye.
            let d = [f.at[0] - away[0], f.at[1] - away[1]];
            let l = d[0].hypot(d[1]).max(1.);
            if l < 95. {
                let k = (95. - l) * (dt * 9.).min(1.) / l;
                f.at = [f.at[0] + d[0] * k, f.at[1] + d[1] * k];
            }
            f.l < f.life && f.at[1] < H + 40.
        });
        self.shake *= (-dt * 9.).exp();
        let (land, stay) = (&mut self.land, &mut self.stay);
        self.fly.retain_mut(|d| {
            d.l += dt;
            if d.l >= d.d {
                if d.keep { stay.push(d.s) } else { land.push(d.s) }
            }
            d.l < d.d
        });
        let dice = &mut self.dice;
        self.runs.retain_mut(|d| {
            d.step(dt, t, 2.2, dice);
            d.life -= dt;
            if d.life < 1.2 {
                d.w *= 1. - dt * 1.5;
            }
            d.life > 0.
        });
        self.dry += dt * 18.;
        for p in &mut self.embers {
            p.at[1] -= p.v * dt;
            p.at[0] += (t * 0.7 + p.p).sin() * 10. * dt;
            if p.at[1] < -10. {
                p.at = [self.dice.to(0., W), H + 5.];
            }
        }
        if let Some(c) = &mut self.cracks {
            c.t += dt;
        }
        self.swarm.retain_mut(|b| {
            b.l += dt * b.r;
            b.l < 1.5
        });
        if self.prog >= 0. {
            let was = self.prog;
            self.prog += dt / SHOW;
            if self.prog > 0.36 && self.prog < 0.74 {
                self.swarm_n += dt * 26.;
                while self.swarm_n > 1. {
                    self.swarm_n -= 1.;
                    let d = &mut self.dice;
                    let a = d.to(0., TAU);
                    self.swarm.push(Bat {
                        at: [a.cos() * d.to(0., 90.), a.sin() * d.to(0., 90.)],
                        v: [a.cos() * d.to(380., 760.) - 120., a.sin() * d.to(230., 480.) - 60.],
                        s: d.to(0.9, 3.2), l: 0., r: d.to(0.75, 1.2), p: d.to(0., 9.),
                    });
                }
            }
            if was < 0.62 && self.prog >= 0.62 {
                self.caw = t;
            }
            if was < 0.95 && self.prog >= 0.95 {
                // The moon stays red. If the game is already gone, it fades back from here.
                self.hold = 1.;
            }
            if self.prog >= 1. {
                self.prog = -1.;
            }
        } else if !mood.busy && self.hold > 0. {
            // The game closed: the shadow leaves the moon and the glass is whole again.
            self.hold = (self.hold - dt / 2.2).max(0.);
            if self.hold == 0. {
                self.cracks = None;
            }
        }
    }

    fn eclipse(&self) -> f32 {
        let p = self.prog;
        if (0. ..0.95).contains(&p) { ss(0.04, 0.9, p) } else { let h = self.hold; h * h * (3. - 2. * h) }
    }

    fn build(&mut self, mood: &Mood, mut f: Frame, all_stay: bool) -> Frame {
        let mut m = Mesh::default();
        (m.v, m.i, m.px) = (std::mem::take(&mut f.v), std::mem::take(&mut f.i), self.view.u);
        m.clear();
        let mut from = 0;
        let mut mark = |m: &Mesh| -> Range<i32> {
            let r = from..m.i.len() as i32;
            from = r.end;
            r
        };
        let (x0, y0) = (self.view.x, self.view.y);
        let (x1, y1) = (x0 + self.view.w as f32 * self.view.u, y0 + self.view.h as f32 * self.view.u);
        let t = self.t;
        let a = eo(self.intro / 1.3);
        let px = mood.mouse.map_or(0., |p| (p[0] - W / 2.) / W);
        let shake = [(t * 71.).sin() * self.shake * 5., (t * 83.).cos() * self.shake * 4.];
        let hv = self.hv * self.hv * (3. - 2. * self.hv);
        let ec = self.eclipse();
        let red = ss(0.25, 0.95, ec);

        // ---- blood that landed ----
        let done = if all_stay { 0 } else { self.painted };
        for (n, s) in self.stay.iter().enumerate().skip(done) {
            // The same rough edge each time, also after the window changed size.
            paint(&mut m, &mut Dice(3560 + n as u32 * 977), s);
        }
        self.painted = self.stay.len();
        f.stay = mark(&m);
        for s in std::mem::take(&mut self.land) {
            paint(&mut m, &mut self.dice, &s);
        }
        f.land = mark(&m);
        let less = self.dry.floor().min(200.);
        if less >= 1. {
            self.dry -= less;
            m.rect(x0, y0, x1, y1, fade(WHITE, less / 255.));
        }
        f.dry = mark(&m);
        f.wipe = all_stay;

        // ---- height map ----
        for d in &self.runs {
            if d.len > 3. {
                m.run(d.at[0], d.at[1], d.len, d.w, d.b, 2.1, WHITE);
            }
        }
        for d in &self.fly {
            if d.l < 0. {
                continue;
            }
            let k = 1. - (1. - d.l / d.d).powi(2);
            let p = mixp(d.from, d.s.at, k);
            let r = (d.s.r * if d.s.blot { 0.6 } else { 0.9 }).max(0.6);
            m.drop(p[0], p[1], r, (d.s.at[1] - d.from[1]).atan2(d.s.at[0] - d.from[0]) + PI, 2.6, WHITE);
        }
        f.wet = mark(&m);
        m.sprite(&GORE, WHITE, WHITE);
        m.sprite(&CLIENT, WHITE, WHITE);
        f.erase = mark(&m);
        if self.intro > 0.6 {
            let k = ss(0.6, 1.6, self.intro);
            for d in &self.tips {
                if d.len * k > 3. {
                    m.run(d.at[0], d.at[1], d.len * k, d.w, d.b, 0.75, WHITE);
                }
            }
            for p in &self.falls {
                let k = clamp(p.v / 500.);
                let (r, l) = (p.w * mix(0.55, 0.4, k), p.w * mix(1.2, 3.4, k));
                m.drop(p.at[0], p.at[1], r, -PI / 2., l / r / 1.9, WHITE);
            }
        }
        let level = y1 - 17.;
        let n = ((x1 - x0) / 10.).ceil() as usize;
        let wave: Vec<P> = (0..=n).map(|i| {
            let x = x0 + (x1 - x0) * i as f32 / n as f32;
            [x, level + (x * 0.013 + t * 1.6).sin() * 3.2 + (x * 0.031 - t * 2.1).sin() * 2. + (x * 0.0061 - t * 0.9).sin() * 3.]
        }).collect();
        let base: Vec<P> = wave.iter().map(|p| [p[0], y1 + 20.]).collect();
        m.band(&wave, &base, WHITE);
        f.tips = mark(&m);
        let squeeze = Turn::about(SLIDE, 0., 1. - 0.03 * self.press.x, 1. - 0.03 * self.press.x, SLIDE);
        m.turn = squeeze;
        let wide = self.drop_size();
        let edge: Vec<P> = (0..72).map(|i| {
            let a = i as f32 / 72. * TAU;
            let r = wide * (1. + 0.012 * (a * 3. + 0.6).sin() + 0.01 * (a * 5. + 2.).sin());
            [DROP[0] + a.cos() * r, DROP[1] + a.sin() * r]
        }).collect();
        m.fan(DROP, &edge, WHITE);
        f.slide = mark(&m);
        m.turn = Turn::NONE;
        let (gx, gy) = (SLIDE[0] - GLASS[0] / 2., SLIDE[1] - GLASS[1] / 2.);
        f.glass = [gx + 73., gy + 4., gx + GLASS[0] - 4., gy + GLASS[1] - 4.];

        // ---- picture behind the blood ----
        let night = ink(0x090405);
        for i in 0..6 {
            let n = i as f32;
            let q = t * (0.16 + n * 0.013) + n * 1.7;
            let at = [MOON[0] - 30. + q.cos() * (150. + n * 17.), MOON[1] - 70. + (q * 1.6 + n).sin() * 62.];
            bat(&mut m, at, 0.55 + 0.14 * (i % 4) as f32, (t * (11. + n) + n * 2.).sin(), q.sin() * 0.35, night);
        }
        let tone = |a: u32, b: u32| { let (a, b) = (ink(a), ink(b)); [mix(a[0], b[0], red), mix(a[1], b[1], red), mix(a[2], b[2], red), 1.] };
        let pine = |m: &mut Mesh, s: &Sprite, k: f32, c: Ink| {
            m.sprite_wide(s, -px * k, x0 - 8., x1 + 8., c);
            m.rect(x0 - 8., s.at[1] + s.px[3] / s.f - 0.5, x1 + 8., y1 + 8., c);
        };
        pine(&mut m, &PINE0, 8., tone(0x2a2628, 0x3d090e));
        for (i, s) in [&BRANCH0, &BRANCH1].into_iter().enumerate() {
            let n = i as f32;
            m.turn = Turn::about([W, 0.], [0.004, 0.007][i] * wob(t * (0.8 + n * 0.3), n), 1., 1., [x1 - px * 18. * (n + 1.), y0]);
            m.sprite(s, ink(0x070304), ink(0x070304));
        }
        m.turn = Turn::NONE;
        self.crow(&mut m, px, a, hv, red);
        pine(&mut m, &PINE1, 16., tone(0x171517, 0x220609));
        pine(&mut m, &PINE2, 28., tone(0x0a090a, 0x0c0405));
        let fog = |a: f32| fade(ink(0x080304), a);
        m.shade(x0 - 8., 470., x1 + 8., 559., [fog(0.), fog(0.), fog(0.62), fog(0.62)]);
        m.shade(x0 - 8., 559., x1 + 8., H, [fog(0.62), fog(0.62), fog(0.86), fog(0.86)]);
        m.rect(x0 - 8., H, x1 + 8., y1 + 8., fog(0.86));
        for b in &self.swarm {
            let k = b.l * b.l;
            let at = [MOON[0] + b.at[0] + b.v[0] * k, MOON[1] + b.at[1] + b.v[1] * k + (b.l * 5. + b.p).sin() * 9.];
            bat(&mut m, at, 0.35 + b.s * k, (t * (15. + b.p % 4.) + b.p).sin(), (b.v[0] / 900.).clamp(-0.5, 0.5), night);
        }
        for (x, y, c) in [(-1., 8., ink(0x4d0508)), (-1., 4., ink(0xa80d13)), (0., 0., CREAM)] {
            m.turn = Turn::shift(x, y);
            m.sprite(&GORE, fade(c, a), fade(c, a));
        }
        m.sprite(&CLIENT, fade(CREAM, a), fade(CREAM, a));
        m.turn = squeeze;
        m.rect(gx, gy, gx + GLASS[0], gy + GLASS[1], fade(ink(0x0b0a0c), 0.6));
        m.rect(gx, gy, gx + GLASS[0], gy + GLASS[1], fade(ink(0xdfe9ea), 0.11));
        for q in &self.feathers {
            let a = ss(0., 0.12, q.l) * ss(0., 0.7, q.life - q.l);
            m.turn = Turn::about([0., 0.], q.r, q.s, q.s * (1.15 + 0.45 * (q.l * 1.9 + q.p).sin()), q.at);
            m.sprite(&FEATHER, fade(ink(0x0d0a0a), a), fade(ink(0xe8e5d8), a));
        }
        m.turn = Turn::NONE;
        let warm = ss(0.35, 0.65, ec);
        for p in &self.embers {
            let a = (0.35 + 0.65 * wob(t * 2.4, p.p).max(0.)) * a;
            let c = [mix(0.82, 1., warm), mix(0.74, 0.43, warm), mix(0.66, 0.18, warm), a * mix(0.6, 1., warm)];
            // Spread them over the whole window, also a wide one.
            m.glow([x0 + p.at[0] / W * (x1 - x0), y0 + p.at[1] / H * (y1 - y0)], p.r * 2.4, c, true);
        }
        m.shade(x0 - 8., y0 - 8., x0 + 92., y1 + 8., [ink(0x080304), fade(ink(0x0a0405), 0.88), ink(0x080304), fade(ink(0x0a0405), 0.88)]);
        f.back = mark(&m);

        // ---- in front of the blood ----
        m.turn = squeeze.then(&Turn::shift(shake[0], shake[1]));
        self.glass(&mut m, gx, gy);
        m.turn = Turn::NONE;
        if mood.cover > 0. {
            // Dark enough to read on, and clear of the pool at the bottom.
            let k = fade(ink(0x080304), 0.955 * mood.cover);
            m.rect(x0 + 92., y0, x1, y1 - 44., k);
            m.shade(x0 + 92., y1 - 44., x1, y1 - 22., [k, k, fade(k, 0.), fade(k, 0.)]);
        }
        let g = [x0 + 46., y0 + 56.];
        m.turn = Turn::about([128., 128.], 0., 82. / 256., 82. / 256., g);
        m.sprite(&MARK, ink(0xc30a10), ink(0xc30a10));
        m.turn = Turn::NONE;
        f.front = mark(&m);

        f.v = std::mem::take(&mut m.v);
        f.i = std::mem::take(&mut m.i);
        f.t = t;
        f.pulse = hv + red * 0.6;
        f.moon = [MOON[0] - px * 5., MOON[1], MOON[2] * (1. + 0.02 * self.lean.x + 0.05 * red)];
        f.red = red;
        f.eclipse = ec;
        f.aura = [g[0], g[1], 82., 0.9 + 0.35 * hv + 0.5 * red];
        f.shake = shake;
        f
    }

    fn crow(&mut self, m: &mut Mesh, px: f32, a: f32, hv: f32, red: f32) {
        let (t, s, lean) = (self.t, CROW[2], self.lean.x);
        let at = [CROW[0] - px * 14. - 10. * lean, CROW[1] + mix(26., 0., a) + wob(t * 0.6, 0.) * 2.];
        let (rot, nx, ny) = (-0.03 * lean, -10. * lean + 4. * wob(t * 0.7, 0.), 6. * lean);
        let lit = mix(0.15, 1., a);
        let blink = if self.prog >= 0. { 1. } else { t % 5.3 };
        let eye = a * if blink < 0.16 { (blink - 0.08).abs() / 0.08 } else { 1. };
        let whole = Turn::about([600. * s, 700. * s], rot, 1., 1., [at[0] + 600. * s, at[1] + 700. * s]);
        // The neck sways, the feet stay. The body sinks into the fog.
        let place = |p: P| -> (P, f32) {
            let k = 1. - clamp(p[1] / s / 640.);
            let q = whole.at([p[0] + nx * k * k + wob(t * 0.9, (p[1] + 36. * s) * 0.004) * 3. * k, p[1] + ny * k]);
            (q, 1. - 0.97 * clamp((q[1] - 430.) / 160.))
        };
        let (black, bone) = (ink(0x0b0b0d), ink(0xe8e5d8));
        m.sprite_rows(&SIL, 36, black, bone, place);
        m.sprite_rows(&BODY, 36, fade(black, lit), fade(bone, lit), place);
        let hinge = [262. * s, 214. * s];
        let jaw = |angle: f32| { let q = Turn::about(hinge, angle, 1., 1., hinge); move |p: P| place(q.at(p)) };
        let open = self.open;
        if open > 0.01 {
            let up = Turn::about(hinge, 0.055 * open, 1., 1., hinge);
            let low = Turn::about(hinge, -0.2 * open, 1., 1., hinge);
            let cut = [[104., 217.], [140., 214.], [204., 215.], [262., 214.]];
            let mut l = [[0.; 2]; 4];
            let mut r = l;
            for k in 0..4 {
                l[k] = place(up.at([cut[k][0] * s, cut[k][1] * s])).0;
                r[k] = place(low.at([cut[k][0] * s, (cut[k][1] + 3.) * s])).0;
            }
            m.band(&l, &r, ink(0x7d090d));
        }
        m.sprite_rows(&LOS, 4, black, bone, jaw(-0.2 * open));
        m.sprite_rows(&UPS, 6, black, bone, jaw(0.055 * open));
        let k = mix(0.35, 1., lit);
        m.sprite_rows(&LO, 4, fade(black, k), fade(bone, k), jaw(-0.2 * open));
        m.sprite_rows(&UP, 6, fade(black, k), fade(bone, k), jaw(0.055 * open));
        m.sprite_rows(&BROW, 6, fade(black, k), fade(bone, k), place);
        let look = self.look;
        let c = place([(346. + look[0] * 2.) * s, (157. + look[1] * 1.5) * s]).0;
        let tall = eye.max(0.05);
        for (r, col, dx, dy) in [(19., ink(0x0f0d0c), 0., 0.), (15.5, ink(0xff1f1c), 0., 0.), (9., ink(0x0f0d0c), look[0] * 4., look[1] * 3.)] {
            m.oval([c[0] + dx * s, c[1] + dy * s * tall], r * s, r * s * tall, col);
        }
        let power = eye * (0.82 + 0.12 * (t * 2.3).sin() + 0.35 * hv + 0.4 * red);
        for (r, col, k) in [(120., 0xff100c, 0.42), (52., 0xff1a12, 0.62), (20., 0xff5038, 0.9)] {
            m.glow(c, r, fade(ink(col), k * power), true);
        }
        let p = [c[0] + look[0] * 5. * s, c[1] + look[1] * 4. * s];
        let r = 7. * s * (eye + 0.01).min(1.);
        m.oval(p, r, r, ink(0x120304));
        if eye > 0.05 {
            m.oval([p[0] - 2., p[1] - 2.5], 1.9 * eye, 1.9 * eye, ink(0xffe9df));
        }
        self.eye = c;
    }

    fn drop_size(&self) -> f32 {
        // Quick at first, then slower and slower, as blood does under pressure.
        mix(21., 41., 1. - (1. - self.spread).powi(3))
    }
    fn glass(&self, m: &mut Mesh, x: f32, y: f32) {
        let (lo, hi) = ([x, y], [x + GLASS[0], y + GLASS[1]]);
        let lx = x + (self.t * 46.) % 900. - 200. + self.look[0] * 30.;
        for (a, b, c, d) in [(0., 58., 8., -50.), (72., 84., 34., 22.)] {
            let mut p = vec![[lx + a, y - 4.], [lx + b, y - 4.], [lx + c, hi[1] + 4.], [lx + d, hi[1] + 4.]];
            clip(&mut p, lo, hi);
            m.flat(&p, fade(WHITE, 0.09));
        }
        m.rect(x, y, x + 70., hi[1], ink(0xe9e4d8));
        let base = m.turn;
        for (n, old_game) in self.label.into_iter().enumerate() {
            let (a, dy) = swap(n, self.label_t, 9.);
            if a > 0. {
                m.turn = Turn::shift(x + 35., SLIDE[1] + dy).then(&base);
                let c = fade(ink(0x2a1012), a);
                m.sprite(if old_game { &V1710 } else { &V189 }, c, c);
            }
        }
        m.turn = base;
        let edge = ink(0xe6f0f0);
        for (a, b) in [([x, y], [hi[0], y]), ([hi[0], y], hi), (hi, [x, hi[1]]), ([x, hi[1]], [x, y])] {
            m.stroke(a, b, 1.5, edge);
        }
        let back = fade(edge, 0.35);
        m.stroke([x + 4., hi[1] + 3.], [hi[0] + 3., hi[1] + 3.], 1.5, back);
        m.stroke([hi[0] + 3., hi[1] + 3.], [hi[0] + 3., y + 4.], 1.5, back);
        // The cover slip over the drop.
        // A small drop is round and shiny. Spread out it lies flat, darker at the rim.
        let (r, k) = (self.drop_size(), ss(0.1, 0.8, self.spread));
        for (r, c, a) in [(r + 0.6, 0x4a0407, 0.62), (r - 2.6, 0x97090e, 0.72), (r - 5.5, 0xa30b10, 0.7)] {
            m.oval(DROP, r, r, fade(ink(c), a * k));
        }
        // The word sits on its own middle, whatever it says.
        for (n, word) in self.word.into_iter().enumerate() {
            let (a, dy) = swap(n, self.word_t, 7.);
            if a > 0. {
                m.turn = Turn::shift(DROP[0], SLIDE[1] + 17. + dy).then(&base);
                m.sprite([&T_LAUNCH, &T_STARTING, &T_RUNNING][word], fade(ink(0x1a0204), a), fade(CREAM, a));
            }
        }
        m.turn = base;
        if let Some(c) = &self.cracks {
            let k = eo(c.t / 0.22);
            let seen = if self.prog < 0. { clamp(self.hold * 2.) } else { 1. };
            for (col, w, a, o) in [(ink(0), 2.4, 0.55, 1.3), (ink(0xf4fbfb), 1.1, 0.95, 0.)] {
                let col = fade(col, a * seen);
                for q in &c.lines {
                    let reach = clamp((k - q.t0) / (1. - q.t0)) * (q.p.len() - 1) as f32;
                    for i in 1..=reach.ceil() as usize {
                        let u = (reach - i as f32 + 1.).min(1.);
                        let (p, e) = (q.p[i - 1], mixp(q.p[i - 1], q.p[i], u));
                        if let Some((p, e)) = clip_line([p[0] + o, p[1] + o], [e[0] + o, e[1] + o], lo, hi) {
                            m.stroke(p, e, w, col);
                        }
                    }
                }
            }
            for chip in &c.chips {
                let mut p = chip.clone();
                clip(&mut p, lo, hi);
                m.flat(&p, fade(ink(0xf4fbfb), 0.13 * seen));
            }
        }
    }

    /// Adds the scene to `ui`. With `fresh` it makes a new picture, else it shows the last one again.
    pub(super) fn show(&mut self, ui: &egui::Ui, mood: &Mood, fresh: bool) {
        let (r, ppp) = (ui.ctx().screen_rect(), ui.ctx().pixels_per_point());
        let view = View {
            x: -(r.width() - W) * 0.5, y: -(r.height() - H) * 0.5, u: 1. / ppp,
            w: (r.width() * ppp).round() as i32, h: (r.height() * ppp).round() as i32,
        };
        if view.w < 8 || view.h < 8 {
            return;
        }
        let resized = view != self.view;
        self.view = view;
        let frame = (fresh || resized || self.dirty).then(|| {
            let first = resized || self.dirty;
            self.dirty = false;
            let spare = self.spare.lock().ok().and_then(|mut s| s.take()).unwrap_or_default();
            self.build(mood, spare, first)
        });
        let (gpu, spare, failed) = (self.gpu.clone(), self.spare.clone(), self.failed.clone());
        let frame = Mutex::new(frame);
        ui.painter().add(egui::PaintCallback {
            rect: r,
            callback: Arc::new(egui_glow::CallbackFn::new(move |info, painter| {
                let (Ok(mut gpu), Ok(mut frame)) = (gpu.lock(), frame.lock()) else { return };
                let Some(g) = gpu.as_mut() else { return };
                let gl = painter.gl();
                if let Some(f) = frame.take() {
                    if let Err(e) = g.render(gl, view, &f) {
                        eprintln!("event=scene_unavailable reason={e:#}");
                        failed.store(true, Ordering::Relaxed);
                    }
                    if let Ok(mut s) = spare.lock() {
                        *s = Some(f);
                    }
                }
                g.show(gl, painter.intermediate_fbo(), info.screen_size_px[0] as i32, info.screen_size_px[1] as i32);
            })),
        });
    }
    pub(super) fn free(&mut self, gl: &glow::Context) {
        if let Some(g) = self.gpu.lock().ok().and_then(|mut g| g.take()).as_mut() {
            g.free(gl);
        }
    }
}
