//! Selected-account icon only. No HTTP, no profile edits, no texture writes.
use eframe::egui::{ColorImage, Context, TextureHandle, TextureOptions};
use image::{ImageFormat, ImageReader, Limits};
use sha2::{Digest, Sha256};
use std::{fs, io::{Cursor, Read}, path::Path, sync::mpsc, time::Duration};

const MAX_BYTES: u64 = 128 * 1024;
type Face = [u8; 8 * 8 * 4];

fn decode(raw: &[u8]) -> Option<Face> {
    if raw.len() > MAX_BYTES as usize || !raw.starts_with(b"\x89PNG\r\n\x1a\n") {
        return None;
    }
    let mut reader = ImageReader::with_format(Cursor::new(raw), ImageFormat::Png);
    let mut limits = Limits::default();
    limits.max_image_width = Some(64);
    limits.max_image_height = Some(64);
    limits.max_alloc = Some(2 * 1024 * 1024);
    reader.limits(limits);
    let img = reader.decode().ok()?.into_rgba8();
    if !matches!(img.dimensions(), (64, 32 | 64)) {
        return None;
    }
    // Classic skins sometimes fill the entire unused hat quadrant with opaque black.
    let legacy_no_hat = img.height() == 32
        && (0..32).all(|y| (32..64).all(|x| img.get_pixel(x, y)[3] >= 128));
    let mut face = [0; 256];
    for y in 0..8 {
        for x in 0..8 {
            let base = img.get_pixel(8+x, 8+y);
            let hat = img.get_pixel(40+x, 8+y);
            let alpha = if legacy_no_hat { 0 } else { u32::from(hat[3]) };
            let i = (y * 8 + x) as usize * 4;
            for c in 0..3 {
                face[i+c] = ((u32::from(base[c]) * (255-alpha)
                    + u32::from(hat[c]) * alpha + 127) / 255) as u8;
            }
            // Minecraft makes the base head layer opaque.
            face[i+3] = 255;
        }
    }
    Some(face)
}

fn cached(root: &Path, hash: &str) -> Option<Face> {
    use std::os::windows::fs::MetadataExt;
    if hash.len() != 64 || !hash.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    let mut path = root.to_path_buf();
    for name in ["assets", "skins", &hash[..2], hash] {
        path.push(name);
        let meta = path.symlink_metadata().ok()?;
        if meta.file_attributes() & 0x400 != 0 { return None; } // reparse point
    }
    let f = fs::File::open(path).ok()?;
    let meta = f.metadata().ok()?;
    if !meta.is_file() || meta.len() > MAX_BYTES { return None; }
    let mut raw = Vec::with_capacity(meta.len() as usize);
    f.take(MAX_BYTES + 1).read_to_end(&mut raw).ok()?;
    if raw.len() > MAX_BYTES as usize || format!("{:x}", Sha256::digest(&raw)) != hash {
        return None;
    }
    decode(&raw)
}

#[derive(Default)]
pub(super) struct Slot {
    key: Option<(String, String)>,
    texture: Option<TextureHandle>,
    pending: Option<mpsc::Receiver<Option<((String, String), Face)>>>,
}

impl Slot {
    // Each refresh owns a distinct receiver. A late result from a previous
    // account, even after A -> B -> A, cannot land in the current slot.
    fn request(&mut self, work: impl FnOnce() -> Option<((String, String), Face)> + Send + 'static) {
        *self = Self::default();
        let (tx, rx) = mpsc::channel();
        if std::thread::Builder::new().name("account-icon".into()).spawn(move || {
            let _ = tx.send(work());
        }).is_ok() {
            self.pending = Some(rx);
        }
    }
    pub(super) fn initial(root: &Path) -> Self {
        let root = root.to_owned();
        let mut slot = Self::default();
        slot.request(move || {
            let list = crate::auth::list_accounts(&root).ok()?;
            let key = (list.selected?, list.selected_skin_sha256?);
            let face = cached(&root, &key.1)?;
            Some((key, face))
        });
        slot
    }
    pub(super) fn select(&mut self, root: &Path, id: Option<String>, hash: Option<String>) {
        let Some(key) = id.zip(hash) else { *self = Self::default(); return; };
        if self.key.as_ref() == Some(&key) && self.texture.is_some() { return; }
        let root = root.to_owned();
        self.request(move || {
            let face = cached(&root, &key.1)?;
            Some((key, face))
        });
    }
    pub(super) fn tick(&mut self, ctx: &Context) {
        let Some(rx) = self.pending.take() else { return; };
        match rx.try_recv() {
            Ok(Some((key, rgba))) => {
                self.key = Some(key);
                self.texture = Some(ctx.load_texture("account-face",
                    ColorImage::from_rgba_unmultiplied([8, 8], &rgba), TextureOptions::NEAREST));
            }
            Err(mpsc::TryRecvError::Empty) => {
                self.pending = Some(rx);
                ctx.request_repaint_after(Duration::from_millis(50));
            }
            _ => (),
        }
    }
    pub(super) fn texture(&self) -> Option<&TextureHandle> { self.texture.as_ref() }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn png(img: image::RgbaImage) -> Vec<u8> {
        let mut out = Cursor::new(Vec::new());
        image::DynamicImage::ImageRgba8(img).write_to(&mut out, ImageFormat::Png).unwrap();
        out.into_inner()
    }
    #[test]
    fn skin_face_layers_legacy_and_cache() {
        for height in [32, 64] {
            let mut img = image::RgbaImage::new(64,height);
            img.put_pixel(8,8,image::Rgba([20,40,60,255]));
            img.put_pixel(40,8,image::Rgba([220,140,60,128]));
            img.put_pixel(15,15,image::Rgba([1,2,3,255]));
            img.put_pixel(41,8,image::Rgba([7,8,9,255]));
            let bytes=png(img);
            let face=decode(&bytes).unwrap();
            assert_eq!(&face[..8], &[120,90,60,255,7,8,9,255]);
            assert_eq!(&face[252..], &[1,2,3,255]);
            let temp = tempfile::tempdir().unwrap();
            let hash = format!("{:x}",Sha256::digest(&bytes));
            let folder = temp.path().join("assets/skins").join(&hash[..2]);
            fs::create_dir_all(&folder).unwrap();
            let file = folder.join(&hash);
            fs::write(&file,bytes).unwrap();
            assert_eq!(cached(temp.path(),&hash),Some(face));
            fs::write(&file,png(image::RgbaImage::new(64,64))).unwrap();
            assert!(cached(temp.path(),&hash).is_none());
            assert!(cached(temp.path(),"../elsewhere").is_none());
        }
        let mut classic = image::RgbaImage::from_pixel(64,32,image::Rgba([0,0,0,255]));
        classic.put_pixel(8,8,image::Rgba([100,90,80,255]));
        assert_eq!(&decode(&png(classic)).unwrap()[..4], &[100,90,80,255]);
        for (w,h) in [(64,33),(63,64),(65,64),(128,64)] {
            assert!(decode(&png(image::RgbaImage::new(w,h))).is_none());
        }
        assert!(decode(b"not an image").is_none());
    }
    #[test]
    fn skin_face_late_old_selection_cannot_replace_new_icon() {
        let mut slot=Slot::default();
        let (old,rx)=mpsc::channel();
        slot.pending=Some(rx);
        slot.select(Path::new("."),None,None);
        assert!(old.send(Some((("old".into(),"hash".into()),[0;256]))).is_err());
        let (new,rx)=mpsc::channel();
        slot.pending=Some(rx);
        new.send(Some((("new".into(),"hash".into()),[255;256]))).unwrap();
        slot.tick(&Context::default());
        assert_eq!(slot.key.as_ref().unwrap().0,"new");
        assert_eq!(slot.texture().unwrap().size(),[8,8]);
        slot.select(Path::new("."),Some("different".into()),None);
        assert!(slot.texture().is_none());
    }
}
