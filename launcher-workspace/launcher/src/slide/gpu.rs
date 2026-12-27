//! OpenGL side of the scene. Everything static is made once; a frame uploads one small vertex buffer.
use super::mesh::{SIZE, Vertex};
use anyhow::{Context as _, Result, anyhow, ensure};
use eframe::glow::{self, HasContext as _};
use std::ops::Range;

/// What one scene frame needs. Built on the interface side and handed over whole.
#[derive(Default)]
pub struct Frame {
    pub v: Vec<Vertex>,
    pub i: Vec<u32>,
    /// Drops that just landed: kept for good, or fading.
    pub stay: Range<i32>,
    pub land: Range<i32>,
    pub wet: Range<i32>,
    pub erase: Range<i32>,
    pub tips: Range<i32>,
    pub slide: Range<i32>,
    pub back: Range<i32>,
    pub front: Range<i32>,
    pub glass: [f32; 4],
    pub t: f32,
    pub pulse: f32,
    pub moon: [f32; 3],
    pub red: f32,
    pub eclipse: f32,
    pub aura: [f32; 4],
    pub shake: [f32; 2],
    /// A sheet as strong as the amount of fading blood to take away.
    pub dry: Range<i32>,
    pub wipe: bool,
}

/// Where scene units sit on the target: left, top, units per pixel, and the size in pixels.
#[derive(Clone, Copy, PartialEq, Default)]
pub struct View {
    pub x: f32,
    pub y: f32,
    pub u: f32,
    pub w: i32,
    pub h: i32,
}

struct Target {
    tex: glow::Texture,
    fbo: glow::Framebuffer,
    w: i32,
    h: i32,
}
struct Prog {
    id: glow::Program,
    at: Vec<Option<glow::UniformLocation>>,
}

pub struct Gpu {
    vao: glow::VertexArray,
    empty: glow::VertexArray,
    vbo: glow::Buffer,
    ibo: glow::Buffer,
    room: [usize; 2],
    atlas: glow::Texture,
    paper: glow::Texture,
    veins: glow::Texture,
    noise: glow::Texture,
    craters: glow::Texture,
    bg: Prog,
    fg: Prog,
    copy: Prog,
    blur: Prog,
    wet: Prog,
    aura: Prog,
    size: Option<Sized>,
}
/// Remade when the window changes size.
struct Sized {
    view: View,
    out: Target,
    stay: Target,
    land: Target,
    hm: Target,
    ha: Target,
    hb: Target,
}

const FULL: &str = "void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.-1.,0.,1.);}";
const HEAD: &str = "precision highp float;precision highp int;out vec4 o;
uniform vec4 V;uniform float t;
float H1(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float N1(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
#define R(a) H1(mod(i+a,289.))
return mix(mix(R(vec2(0.)),R(vec2(1.,0.)),f.x),mix(R(vec2(0.,1.)),R(vec2(1.)),f.x),f.y);}
";
/// Tiling cloud noise and plain noise, 16 units across, so the sky costs lookups instead of maths.
const NOISE: &str = "
float W(vec2 p,float n){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
#define Q(a) H1(mod(i+a,n)+.37)
return mix(mix(Q(vec2(0.)),Q(vec2(1.,0.)),f.x),mix(Q(vec2(0.,1.)),Q(vec2(1.)),f.x),f.y);}
void main(){vec2 p=gl_FragCoord.xy/64.;float a=0.,w=.5;vec2 q=p;for(int i=0;i<5;i++){a+=w*W(q,16.);q=mat2(2.,1.,-1.,2.)*q+7.;w*=.5;}o=vec4(a/.97,W(p,16.),0.,1.);}";
const CRATERS: &str = "
float F(vec2 p){float a=0.,w=.5;for(int i=0;i<5;i++){a+=w*N1(p);p=mat2(1.6,1.2,-1.2,1.6)*p+7.1;w*=.5;}return a/.97;}
void main(){vec2 d=(gl_FragCoord.xy/384.-1.)*1.05*180.;o=vec4(smoothstep(.44,.70,F(d*.0125+3.)*.72+F(d*.033+9.)*.34));}";
const BG: &str = "
uniform vec4 m;uniform vec2 e;uniform sampler2D T,Z,C;
float F(vec2 p){return texture(Z,p/16.).r;}
float G1(vec2 p){uvec2 q=uvec2(p*1.6+4000.)+uint(t*12.)*uvec2(7919u,104729u);uint n=q.x*374761393u+q.y*668265263u;n=(n^(n>>13))*1274126177u;return float((n^(n>>16))&1023u)/1023.;}
void main(){vec2 p=gl_FragCoord.xy*vec2(V.z,-V.z)+V.xy;float h=e.x,ec=e.y,bone=m.w;
 float r=length(p-m.xy),fib=texture(T,p/410.).r;vec2 q=p*.0042;float w1=F(q+vec2(t*.018,-t*.006)),cl=F(q*1.4+vec2(w1*1.5-t*.022,w1));
 vec3 hot=mix(vec3(.86,.055,.045),vec3(.50,.47,.45),bone),deep=mix(vec3(.21,.012,.022),vec3(.085,.075,.08),bone),blk=mix(vec3(.022,.008,.012),vec3(.018,.015,.018),bone);
 float halo=exp(-max(0.,r-m.z)/170.);vec3 c=mix(blk,deep,clamp(halo*1.15+.35*smoothstep(.45,.8,cl),0.,1.)*smoothstep(1.,.3,abs(p.x-m.x)/1000.));c+=hot*halo*halo*(.34+.10*h)*smoothstep(.2,.75,cl);
 c+=deep*1.1*smoothstep(380.,600.,p.y)*(.55+.7*cl);
 float dsk=smoothstep(1.,-1.,r-m.z);
 if(dsk>0.){vec2 mn=(p-m.xy)/m.z;
  float ud=length(mn-normalize(vec2(-.86,-.5))*mix(3.75,.9,ec))-2.6,um=smoothstep(.07,-.10,ud)*step(.0005,ec),mb=1.-um;
  vec3 lit=mix(vec3(1.,.235,.135),vec3(.93,.89,.81),mb),shd=mix(vec3(.60,.018,.03),vec3(.50,.45,.41),mb);float bl=texture(C,mn/2.1+.5).r;
  vec3 mc=mix(lit,shd,bl*.92)*(1.06-.30*dot(mn,mn)+.12*dot(mn,vec2(-.7,-.6)))*(1.+(fib-.55)*.75);mc+=lit*.30*smoothstep(m.z-5.,m.z,r);mc*=1.+.10*h+.025*sin(t*1.3);mc*=1.-step(.0005,ec)*(.62*exp(-pow((ud+.02)/.20,2.))+.25*um*smoothstep(-.9,0.,ud));
  float vl=smoothstep(.50,.78,F(vec2(p.x*.0052-t*.03,p.y*.017+2.)));mc=mix(mc,deep*1.3,vl*.62);c=mix(c,mc,dsk);}
 c*=1.+(fib-.55)*.55;c+=(G1(p)-.5)*.045;c*=1.-.45*smoothstep(500.,668.,p.y);o=vec4(c,1.);}";
const FG_V: &str = "layout(location=0) in vec2 a;layout(location=1) in vec2 b;layout(location=2) in vec4 c;layout(location=3) in vec4 d;
uniform vec4 V;uniform vec4 S;out vec2 u;out vec4 p,q;void main(){u=b;p=c;q=d;vec2 k=(a+S.xy-V.xy)*S.zw;gl_Position=vec4(k.x*2.-1.,1.-k.y*2.,0.,1.);}";
const FG_F: &str = "precision highp float;in vec2 u;in vec4 p,q;out vec4 o;uniform sampler2D T;
void main(){vec2 x=texture(T,u).rg;if(u.x>5.){float l=length(u-20.);o=p*(l<.45?mix(1.,.3,l/.45):.3*clamp((1.-l)/.55,0.,1.));}else if(u.x<-5.)o=p;else o=p*max(0.,x.g-x.r)+q*x.r;}";
const COPY: &str = "uniform sampler2D T,Z;uniform vec2 s;void main(){vec2 u=(gl_FragCoord.xy+s)/V.xy;float a=texture(T,u).r,b=texture(Z,u).r;o=vec4(1.-(1.-a)*(1.-b));}";
/// Two blurs at once, a tight one and a wide one, half size.
const BLUR: &str = "uniform sampler2D T;uniform vec4 s;void main(){vec2 u=gl_FragCoord.xy*V.xy;vec2 a=vec2(0.),n=vec2(0.);
for(int i=-8;i<=8;i++){float x=float(i);vec2 w=vec2(exp(-x*x*.5/s.z),exp(-x*x*.5/s.w));vec2 h=texture(T,u+s.xy*x).rg;a+=(t>.5?h:h.rr)*w;n+=w;}a/=n;
o=t>.5?vec4(a.x*.5+a.y*.5):vec4(a,0.,1.);}";
/// Blood is a height map; this lights it so it looks wet.
const WET: &str = "uniform sampler2D T,B,Z;uniform vec2 z;
float N(vec2 p){return texture(Z,p/16.).g;}
float SW(vec2 p){vec2 q=p+vec2(26.*N(p*.009+t*.13),34.*N(p*.007-t*.1));return N(vec2(q.x*.011,q.y*.0042-t*.22))+.42*N(vec2(q.x*.027+t*.1,q.y*.010-t*.34));}
float HH(vec2 v){v=clamp(v,vec2(.012,.018),vec2(.988,.982));return texture(B,vec2(v.x,1.-v.y)).r;}
void main(){float a=texelFetch(T,ivec2(gl_FragCoord.xy),0).r;if(a<.02)discard;
 vec2 p=gl_FragCoord.xy*vec2(V.z,-V.z)+V.xy,u=(p-vec2(V.x,V.w))/z,e=1.2/z;
 float hb=HH(u),big=smoothstep(.86,1.,hb);
 vec2 g=vec2(HH(u+vec2(e.x,0.))-HH(u-vec2(e.x,0.)),HH(u+vec2(0.,e.y))-HH(u-vec2(0.,e.y)))*3.4;
 if(big>.01){float f0=SW(p),fx=SW(p+vec2(2.,0.)),fy=SW(p+vec2(0.,2.));g+=vec2(f0-fx,f0-fy)*-9.*big;}
 vec3 n=normalize(vec3(-g,.62)),L=normalize(vec3(-.45,-.75,.62));float df=max(0.,dot(n,L)),sp=pow(max(0.,reflect(-L,n).z),26.),sp2=pow(max(0.,reflect(-normalize(vec3(.6,-.3,.5)),n).z),14.);
 vec3 c=mix(vec3(.66,.018,.03),vec3(.47,.006,.018),smoothstep(.35,1.,hb));c*=.42+.86*df;c+=vec3(1.,.80,.74)*sp*.8*smoothstep(.2,.62,hb)+vec3(.9,.10,.08)*sp2*.28;
 float al=smoothstep(0.,.92,a);o=vec4(c*al,al);}";
/// The veins of the original G art, streaming outward and flickering.
const AURA: &str = "uniform sampler2D T;uniform vec4 s;
float K(vec2 u,float k){vec2 d=u-vec2(.5,.52);u-=d*(k-.5)*.20;u+=(vec2(N1(u*9.+vec2(0.,t*.9)),N1(u*9.+vec2(7.3,-t*.8)))-.5)*.045;return texture(T,u).r;}
void main(){vec2 u=(gl_FragCoord.xy*vec2(V.z,-V.z)+V.xy-s.xy)/s.z+.5;float a=fract(t*.42),b=fract(t*.42+.5),wa=1.-abs(a*2.-1.);float v=K(u,a)*wa+K(u,b)*(1.-wa);
 float an=atan(u.y-.52,u.x-.5),fl=.62+.75*N1(vec2(an*2.6+t*.5,t*1.9))+.5*pow(N1(u*7.+vec2(t*.7,-t*1.6)),3.);v*=fl*s.w;
 vec3 c=vec3(.88,.03,.035)*v+vec3(.9,.32,.2)*pow(max(0.,v-.62),2.);o=vec4(c,clamp(v*.5,0.,1.));}";

fn program(gl: &glow::Context, vert: &str, frag: &[&str], names: &[&str]) -> Result<Prog> {
    let head = if gl.version().is_embedded { "#version 300 es\n" } else { "#version 330 core\n" };
    unsafe {
        let id = gl.create_program().map_err(|e| anyhow!(e))?;
        for (kind, text) in [(glow::VERTEX_SHADER, vert.to_owned()), (glow::FRAGMENT_SHADER, frag.concat())] {
            let s = gl.create_shader(kind).map_err(|e| anyhow!(e))?;
            gl.shader_source(s, &format!("{head}{text}"));
            gl.compile_shader(s);
            ensure!(gl.get_shader_compile_status(s), "shader: {}", gl.get_shader_info_log(s));
            gl.attach_shader(id, s);
            gl.delete_shader(s);
        }
        gl.link_program(id);
        ensure!(gl.get_program_link_status(id), "program: {}", gl.get_program_info_log(id));
        gl.use_program(Some(id));
        for (n, name) in ["T", "Z", "B"].iter().enumerate() {
            gl.uniform_1_i32(gl.get_uniform_location(id, name).as_ref(), n as i32);
        }
        gl.uniform_1_i32(gl.get_uniform_location(id, "C").as_ref(), 2);
        Ok(Prog { id, at: names.iter().map(|n| gl.get_uniform_location(id, n)).collect() })
    }
}

fn texture(gl: &glow::Context, w: i32, h: i32, channels: usize, data: Option<&[u8]>, wrap: u32, mips: i32) -> Result<glow::Texture> {
    let (inner, outer) = match channels {
        1 => (glow::R8, glow::RED),
        2 => (glow::RG8, glow::RG),
        _ => (glow::RGBA8, glow::RGBA),
    };
    unsafe {
        let tex = gl.create_texture().map_err(|e| anyhow!(e))?;
        gl.active_texture(glow::TEXTURE0);
        gl.bind_texture(glow::TEXTURE_2D, Some(tex));
        gl.pixel_store_i32(glow::UNPACK_ALIGNMENT, 1);
        gl.tex_image_2d(glow::TEXTURE_2D, 0, inner as i32, w, h, 0, outer, glow::UNSIGNED_BYTE, glow::PixelUnpackData::Slice(data));
        gl.pixel_store_i32(glow::UNPACK_ALIGNMENT, 4);
        let min = if mips > 0 { glow::LINEAR_MIPMAP_LINEAR } else { glow::LINEAR };
        for (k, v) in [
            (glow::TEXTURE_WRAP_S, wrap),
            (glow::TEXTURE_WRAP_T, wrap),
            (glow::TEXTURE_MIN_FILTER, min),
            (glow::TEXTURE_MAG_FILTER, glow::LINEAR),
            (glow::TEXTURE_MAX_LEVEL, mips as u32),
        ] {
            gl.tex_parameter_i32(glow::TEXTURE_2D, k, v as i32);
        }
        if mips > 0 {
            gl.generate_mipmap(glow::TEXTURE_2D);
        }
        Ok(tex)
    }
}

impl Target {
    fn new(gl: &glow::Context, w: i32, h: i32, channels: usize, wrap: u32) -> Result<Self> {
        let tex = texture(gl, w, h, channels, None, wrap, 0)?;
        unsafe {
            let fbo = gl.create_framebuffer().map_err(|e| anyhow!(e))?;
            gl.bind_framebuffer(glow::FRAMEBUFFER, Some(fbo));
            gl.framebuffer_texture_2d(glow::FRAMEBUFFER, glow::COLOR_ATTACHMENT0, glow::TEXTURE_2D, Some(tex), 0);
            ensure!(gl.check_framebuffer_status(glow::FRAMEBUFFER) == glow::FRAMEBUFFER_COMPLETE, "framebuffer");
            gl.clear_color(0., 0., 0., 0.);
            gl.clear(glow::COLOR_BUFFER_BIT);
            Ok(Self { tex, fbo, w, h })
        }
    }
    unsafe fn bind(&self, gl: &glow::Context) {
        unsafe {
            gl.bind_framebuffer(glow::FRAMEBUFFER, Some(self.fbo));
            gl.viewport(0, 0, self.w, self.h);
        }
    }
    unsafe fn free(&self, gl: &glow::Context) {
        unsafe {
            gl.delete_framebuffer(self.fbo);
            gl.delete_texture(self.tex);
        }
    }
}

/// Pictures, unpacked on a worker thread while the window opens.
pub struct Art {
    atlas: Vec<u8>,
    paper: Vec<u8>,
    veins: Vec<u8>,
}
impl Art {
    pub fn load() -> Result<Self> {
        let read = |b: &[u8]| image::load_from_memory_with_format(b, image::ImageFormat::Png);
        let atlas = read(include_bytes!("atlas.png")).context("atlas")?.into_luma_alpha8();
        ensure!([atlas.width() as f32, atlas.height() as f32] == SIZE, "atlas size");
        let paper = read(include_bytes!("stock.png")).context("paper")?.into_luma8();
        let veins = read(include_bytes!("aura.png")).context("veins")?.into_luma8();
        ensure!(paper.dimensions() == (512, 512) && veins.dimensions() == (256, 256), "art size");
        Ok(Self { atlas: atlas.into_raw(), paper: paper.into_raw(), veins: veins.into_raw() })
    }
}

impl Gpu {
    pub fn new(gl: &glow::Context, art: Art) -> Result<Self> {
        unsafe {
            let old = gl.get_parameter_i32(glow::DRAW_FRAMEBUFFER_BINDING) as u32;
            gl.disable(glow::BLEND);
            gl.disable(glow::SCISSOR_TEST);
            let empty = gl.create_vertex_array().map_err(|e| anyhow!(e))?;
            gl.bind_vertex_array(Some(empty));
            let once = |frag: &str, size: i32, ch: usize, wrap: u32| -> Result<glow::Texture> {
                let p = program(gl, FULL, &[HEAD, frag], &[])?;
                let to = Target::new(gl, size, size, ch, wrap)?;
                to.bind(gl);
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
                gl.delete_program(p.id);
                gl.delete_framebuffer(to.fbo);
                Ok(to.tex)
            };
            let noise = once(NOISE, 1024, 2, glow::REPEAT)?;
            let craters = once(CRATERS, 768, 1, glow::CLAMP_TO_EDGE)?;
            let vao = gl.create_vertex_array().map_err(|e| anyhow!(e))?;
            let vbo = gl.create_buffer().map_err(|e| anyhow!(e))?;
            let ibo = gl.create_buffer().map_err(|e| anyhow!(e))?;
            gl.bind_vertex_array(Some(vao));
            gl.bind_buffer(glow::ARRAY_BUFFER, Some(vbo));
            gl.bind_buffer(glow::ELEMENT_ARRAY_BUFFER, Some(ibo));
            let stride = size_of::<Vertex>() as i32;
            for (n, size, kind, norm, at) in [
                (0, 2, glow::FLOAT, false, 0),
                (1, 2, glow::FLOAT, false, 8),
                (2, 4, glow::UNSIGNED_BYTE, true, 16),
                (3, 4, glow::UNSIGNED_BYTE, true, 20),
            ] {
                gl.enable_vertex_attrib_array(n);
                gl.vertex_attrib_pointer_f32(n, size, kind, norm, stride, at);
            }
            gl.bind_vertex_array(None);
            let me = Self {
                vao, empty, vbo, ibo, room: [0; 2], noise, craters,
                atlas: texture(gl, SIZE[0] as i32, SIZE[1] as i32, 2, Some(&art.atlas), glow::CLAMP_TO_EDGE, 2)?,
                paper: texture(gl, 512, 512, 1, Some(&art.paper), glow::REPEAT, 2)?,
                veins: texture(gl, 256, 256, 1, Some(&art.veins), glow::CLAMP_TO_EDGE, 2)?,
                bg: program(gl, FULL, &[HEAD, BG], &["V", "t", "m", "e"])?,
                fg: program(gl, FG_V, &[FG_F], &["V", "S"])?,
                copy: program(gl, FULL, &[HEAD, COPY], &["V", "s"])?,
                blur: program(gl, FULL, &[HEAD, BLUR], &["V", "s", "t"])?,
                wet: program(gl, FULL, &[HEAD, WET], &["V", "t", "z"])?,
                aura: program(gl, FULL, &[HEAD, AURA], &["V", "t", "s"])?,
                size: None,
            };
            gl.bind_framebuffer(glow::FRAMEBUFFER, std::num::NonZeroU32::new(old).map(glow::NativeFramebuffer));
            Ok(me)
        }
    }

    unsafe fn tex(gl: &glow::Context, unit: u32, t: glow::Texture) {
        unsafe {
            gl.active_texture(glow::TEXTURE0 + unit);
            gl.bind_texture(glow::TEXTURE_2D, Some(t));
        }
    }
    unsafe fn part(gl: &glow::Context, r: &Range<i32>) {
        if r.end > r.start {
            unsafe { gl.draw_elements(glow::TRIANGLES, r.end - r.start, glow::UNSIGNED_INT, r.start * 4) }
        }
    }
    unsafe fn fill(&mut self, gl: &glow::Context, f: &Frame) {
        fn bytes<T>(s: &[T]) -> &[u8] {
            // Vertex and u32 are plain data without padding.
            unsafe { std::slice::from_raw_parts(s.as_ptr().cast(), size_of_val(s)) }
        }
        unsafe {
            gl.bind_vertex_array(Some(self.vao));
            gl.bind_buffer(glow::ARRAY_BUFFER, Some(self.vbo));
            for (n, kind, data) in [(0, glow::ARRAY_BUFFER, bytes(&f.v)), (1, glow::ELEMENT_ARRAY_BUFFER, bytes(&f.i))] {
                if data.len() > self.room[n] {
                    self.room[n] = data.len().next_power_of_two();
                }
                // A fresh block each frame, so the driver never waits for the last one.
                gl.buffer_data_size(kind, self.room[n] as i32, glow::STREAM_DRAW);
                gl.buffer_sub_data_u8_slice(kind, 0, data);
            }
        }
    }

    /// True when the blood that stays has to be sent again.
    pub fn fresh(&self, view: View) -> bool {
        self.size.as_ref().is_none_or(|s| s.view != view)
    }

    pub fn render(&mut self, gl: &glow::Context, view: View, f: &Frame) -> Result<()> {
        unsafe {
            gl.disable(glow::SCISSOR_TEST);
            gl.disable(glow::BLEND);
            if self.fresh(view) {
                if let Some(old) = self.size.take() {
                    for t in [&old.out, &old.stay, &old.land, &old.hm, &old.ha, &old.hb] {
                        t.free(gl);
                    }
                }
                let (w, h, edge) = (view.w, view.h, glow::CLAMP_TO_EDGE);
                let (w2, h2) = ((w / 2).max(1), (h / 2).max(1));
                self.size = Some(Sized {
                    view,
                    out: Target::new(gl, w, h, 4, edge)?,
                    stay: Target::new(gl, w, h, 1, edge)?,
                    land: Target::new(gl, w, h, 1, edge)?,
                    hm: Target::new(gl, w, h, 1, edge)?,
                    ha: Target::new(gl, w2, h2, 2, edge)?,
                    hb: Target::new(gl, w2, h2, 1, edge)?,
                });
            }
            self.fill(gl, f);
            let s = self.size.as_ref().context("scene size")?;
            let (tall, wide) = (view.h as f32 * view.u, view.w as f32 * view.u);
            let v = [view.x, view.y + tall, view.u, view.y];
            let set4 = |p: &Prog, n: usize, v: [f32; 4]| gl.uniform_4_f32(p.at[n].as_ref(), v[0], v[1], v[2], v[3]);
            let shapes = |shake: [f32; 2]| {
                gl.use_program(Some(self.fg.id));
                gl.bind_vertex_array(Some(self.vao));
                Self::tex(gl, 0, self.atlas);
                set4(&self.fg, 0, [view.x, view.y, 0., 0.]);
                set4(&self.fg, 1, [shake[0], shake[1], 1. / wide, 1. / tall]);
            };
            let full = |p: &Prog| {
                gl.use_program(Some(p.id));
                gl.bind_vertex_array(Some(self.empty));
            };
            gl.blend_equation(glow::FUNC_ADD);
            // Blood that landed.
            if f.wipe {
                s.land.bind(gl);
                gl.clear_color(0., 0., 0., 0.);
                gl.clear(glow::COLOR_BUFFER_BIT);
            } else if f.dry.end > f.dry.start {
                // Lower everything by a hair. Exact in eight bits, so nothing is left behind.
                shapes([0.; 2]);
                s.land.bind(gl);
                gl.enable(glow::BLEND);
                gl.blend_equation(glow::FUNC_REVERSE_SUBTRACT);
                gl.blend_func(glow::ONE, glow::ONE);
                Self::part(gl, &f.dry);
                gl.blend_equation(glow::FUNC_ADD);
            }
            gl.enable(glow::BLEND);
            gl.blend_func(glow::ONE, glow::ONE_MINUS_SRC_ALPHA);
            for (to, r) in [(&s.stay, &f.stay), (&s.land, &f.land)] {
                if r.end > r.start {
                    shapes([0.; 2]);
                    to.bind(gl);
                    Self::part(gl, r);
                }
            }
            // Height map: what landed, what runs, minus the letters, plus what hangs from them.
            s.hm.bind(gl);
            gl.disable(glow::BLEND);
            full(&self.copy);
            set4(&self.copy, 0, [view.w as f32, view.h as f32, 0., 0.]);
            gl.uniform_2_f32(self.copy.at[1].as_ref(), -f.shake[0] / view.u, f.shake[1] / view.u);
            Self::tex(gl, 1, s.land.tex);
            Self::tex(gl, 0, s.stay.tex);
            gl.draw_arrays(glow::TRIANGLES, 0, 3);
            gl.enable(glow::BLEND);
            shapes(f.shake);
            Self::part(gl, &f.wet);
            gl.blend_func(glow::ZERO, glow::ONE_MINUS_SRC_ALPHA);
            Self::part(gl, &f.erase);
            gl.blend_func(glow::ONE, glow::ONE_MINUS_SRC_ALPHA);
            Self::part(gl, &f.tips);
            gl.enable(glow::SCISSOR_TEST);
            let k = 1. / view.u;
            gl.scissor(
                ((f.glass[0] + f.shake[0] - view.x) * k) as i32,
                ((view.y + tall - f.glass[3] - f.shake[1]) * k) as i32,
                ((f.glass[2] - f.glass[0]) * k) as i32,
                ((f.glass[3] - f.glass[1]) * k) as i32,
            );
            Self::part(gl, &f.slide);
            gl.disable(glow::SCISSOR_TEST);
            gl.disable(glow::BLEND);
            // Soft copy for the slopes.
            full(&self.blur);
            let step = (1. / view.u).max(1.);
            let zoom = (0.5 / view.u / step).powi(2);
            for (from, to, x, y, last) in [(s.hm.tex, &s.ha, step / s.ha.w as f32, 0., 0.), (s.ha.tex, &s.hb, 0., step / s.ha.h as f32, 1.)] {
                to.bind(gl);
                Self::tex(gl, 0, from);
                set4(&self.blur, 0, [1. / to.w as f32, 1. / to.h as f32, 0., 0.]);
                set4(&self.blur, 1, [x, y, (zoom * 4.).max(0.3), (zoom * 49.).max(1.)]);
                gl.uniform_1_f32(self.blur.at[2].as_ref(), last);
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
            }
            // Picture.
            s.out.bind(gl);
            full(&self.bg);
            set4(&self.bg, 0, v);
            gl.uniform_1_f32(self.bg.at[1].as_ref(), f.t);
            set4(&self.bg, 2, [f.moon[0], f.moon[1], f.moon[2], 1. - f.red]);
            gl.uniform_2_f32(self.bg.at[3].as_ref(), f.pulse, f.eclipse);
            Self::tex(gl, 2, self.craters);
            Self::tex(gl, 1, self.noise);
            Self::tex(gl, 0, self.paper);
            gl.draw_arrays(glow::TRIANGLES, 0, 3);
            gl.enable(glow::BLEND);
            shapes(f.shake);
            Self::part(gl, &f.back);
            full(&self.wet);
            set4(&self.wet, 0, v);
            gl.uniform_1_f32(self.wet.at[1].as_ref(), f.t);
            gl.uniform_2_f32(self.wet.at[2].as_ref(), wide, tall);
            Self::tex(gl, 2, s.hb.tex);
            Self::tex(gl, 1, self.noise);
            Self::tex(gl, 0, s.hm.tex);
            gl.draw_arrays(glow::TRIANGLES, 0, 3);
            if f.aura[3] > 0. {
                full(&self.aura);
                set4(&self.aura, 0, v);
                gl.uniform_1_f32(self.aura.at[1].as_ref(), f.t);
                set4(&self.aura, 2, f.aura);
                Self::tex(gl, 0, self.veins);
                let r = f.aura[2] * 0.5;
                gl.enable(glow::SCISSOR_TEST);
                gl.scissor(((f.aura[0] - r - view.x) * k) as i32, ((view.y + tall - f.aura[1] - r) * k) as i32, (r * 2. * k) as i32, (r * 2. * k) as i32);
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
                gl.disable(glow::SCISSOR_TEST);
            }
            shapes([0.; 2]);
            Self::part(gl, &f.front);
            gl.bind_vertex_array(None);
            gl.active_texture(glow::TEXTURE0);
            Ok(())
        }
    }

    /// Copies the last finished picture to the window. This is all a quiet frame costs.
    pub fn show(&self, gl: &glow::Context, to: Option<glow::Framebuffer>, w: i32, h: i32) {
        if let Some(s) = &self.size {
            unsafe {
                gl.disable(glow::SCISSOR_TEST);
                gl.bind_framebuffer(glow::READ_FRAMEBUFFER, Some(s.out.fbo));
                gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, to);
                let same = s.view.w == w && s.view.h == h;
                gl.blit_framebuffer(0, 0, s.view.w, s.view.h, 0, 0, w, h, glow::COLOR_BUFFER_BIT, if same { glow::NEAREST } else { glow::LINEAR });
                gl.bind_framebuffer(glow::FRAMEBUFFER, to);
            }
        }
    }

    pub fn free(&mut self, gl: &glow::Context) {
        unsafe {
            if let Some(old) = self.size.take() {
                for t in [&old.out, &old.stay, &old.land, &old.hm, &old.ha, &old.hb] {
                    t.free(gl);
                }
            }
            for t in [self.atlas, self.paper, self.veins, self.noise, self.craters] {
                gl.delete_texture(t);
            }
            for p in [&self.bg, &self.fg, &self.copy, &self.blur, &self.wet, &self.aura] {
                gl.delete_program(p.id);
            }
            for v in [self.vao, self.empty] {
                gl.delete_vertex_array(v);
            }
            for b in [self.vbo, self.ibo] {
                gl.delete_buffer(b);
            }
        }
    }
}
