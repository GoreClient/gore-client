use std::{env, ffi::OsString, fs, path::{Path, PathBuf}, process::Command};

fn target_resource(
    target: &str, rc: &Path, res: &Path, out: &Path,
) -> PathBuf {
    if target == "x86_64-pc-windows-msvc" {
        let status = Command::new("rc.exe").args(["/nologo", "/fo"]).arg(res).arg(rc).status()
            .expect("Windows SDK rc.exe is required for the optional MSVC build");
        assert!(status.success(), "Windows version resource compilation failed");
        return res.to_path_buf();
    }
    assert_eq!(target, "x86_64-pc-windows-gnullvm", "unsupported bootstrap target");
    println!("cargo::rerun-if-env-changed=GORE_BOOTSTRAP_LLVM_MINGW");
    println!("cargo::rerun-if-env-changed=CARGO_TARGET_X86_64_PC_WINDOWS_GNULLVM_LINKER");
    let home = fs::canonicalize(PathBuf::from(env::var_os("GORE_BOOTSTRAP_LLVM_MINGW")
        .expect("point GORE_BOOTSTRAP_LLVM_MINGW at the exact reviewed portable toolchain")))
        .expect("resolve reviewed portable toolchain root");
    let bin = home.join("bin");
    let clang = bin.join("x86_64-w64-mingw32-clang.exe");
    let selected = fs::canonicalize(PathBuf::from(env::var_os("CARGO_TARGET_X86_64_PC_WINDOWS_GNULLVM_LINKER")
        .expect("set the Cargo linker to the exact reviewed LLVM-Mingw x64 Clang executable")))
        .expect("resolve selected LLVM-Mingw linker");
    assert_eq!(selected, fs::canonicalize(clang).expect("portable x64 Clang linker"),
        "unexpected Cargo linker");
    let lib = home.join("x86_64-w64-mingw32").join("lib");
    assert!(lib.join("libunwind.a").is_file(), "the reviewed static libunwind.a is required");
    // Rust's gnullvm unwind crate uses this static archive for +crt-static. Do not
    // add a second -lunwind or global -static that can change other package targets.
    let search = fs::canonicalize(&lib).expect("resolve x64 native lib directory");
    println!("cargo::rustc-link-search=native={}", search.display());
    let mut path = vec![bin.clone()];
    path.extend(env::split_paths(&env::var_os("PATH").unwrap_or_else(OsString::new)));
    let path = env::join_paths(path).expect("LLVM-Mingw resource PATH");
    let result = Command::new(bin.join("llvm-rc.exe")).env("PATH", &path)
        .arg("/FO").arg(res).arg(rc).status().expect("run the portable Windows resource compiler");
    assert!(result.success(), "LLVM version resource compilation failed");
    // GNU-flavor LLD receives an ordinary x64 COFF object, not a raw .res.
    let object = out.join("gore-bootstrap-version.obj");
    let mut dest = OsString::from("/OUT:");
    dest.push(&object);
    let result = Command::new(bin.join("llvm-cvtres.exe")).arg("/MACHINE:X64").arg(dest).arg(res)
        .status().expect("convert LLVM version resource to x64 COFF");
    assert!(result.success(), "LLVM resource object conversion failed");
    object
}

fn main() {
    println!("cargo::rerun-if-changed=windows/gore-bootstrap.rc.in");
    if env::var_os("CARGO_FEATURE_GORE_BOOTSTRAP").is_none() { return; }
    let target = env::var("TARGET").expect("Cargo target");
    let version = env::var("CARGO_PKG_VERSION").expect("package version");
    let nums: Vec<u16> = version.split('.').map(|s| s.parse().expect("Windows version component")).collect();
    let [major, minor, patch]: [u16; 3] = nums.try_into().expect("three file version components");
    println!("cargo::rerun-if-changed=windows/gore-g.ico");
    let icon = PathBuf::from(env::var_os("CARGO_MANIFEST_DIR").expect("Cargo package directory")).join("windows/gore-g.ico");
    let metadata = include_str!("windows/gore-bootstrap.rc.in")
        .replace("__GORE_CROW_PATH__", &icon.to_string_lossy().replace('\\', "/"))
        .replace("__NUMERIC_VERSION__", &format!("{major},{minor},{patch},0"))
        .replace("__TEXT_VERSION__", &format!("{major}.{minor}.{patch}.0"));
    let out = PathBuf::from(env::var_os("OUT_DIR").expect("Cargo OUT_DIR"));
    let rc = out.join("gore-bootstrap.rc");
    let res = out.join("gore-bootstrap.res");
    fs::write(&rc, metadata).expect("write generated bootstrap version resource");
    let resource = target_resource(&target, &rc, &res, &out);
    println!("cargo::rustc-link-arg-bin=GoreClient={}", resource.display());
    // Windows Explorer falls back to the internal filename for the running
    // managed window if only its supervisor carries the product resource.
    if env::var_os("CARGO_FEATURE_GORE_BOOTSTRAP_OWNER_RELEASE").is_some() {
        println!("cargo::rustc-link-arg-bin=gore={}", resource.display());
    }
}
