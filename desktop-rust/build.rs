// SPDX-License-Identifier: GPL-3.0-only
use flate2::{write::GzEncoder, Compression};
use std::{env, fs, io::Write, path::PathBuf};

fn main() {
    if env::var("TARGET").unwrap() == "x86_64-pc-windows-gnu" {
        println!("cargo:rerun-if-changed=windows.rc");
        let object = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("windows.o");
        let status = std::process::Command::new("windres")
            .args(["-i", "windows.rc", "-O", "coff", "-o"])
            .arg(&object)
            .status()
            .expect("install MinGW windres to build Windows resources");
        assert!(status.success(), "windres failed");
        println!("cargo:rustc-link-arg-bin=jumpflix={}", object.display());
    }
    compress("../app/src/main/assets/catalog-seed.json", "seed.gz");
    compress("vendor/hls.light.min.js", "hls.gz");
}

fn compress(source: &str, name: &str) {
    println!("cargo:rerun-if-changed={source}");
    let target = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join(name);
    let mut gzip = GzEncoder::new(fs::File::create(target).unwrap(), Compression::best());
    gzip.write_all(&fs::read(source).unwrap()).unwrap();
    gzip.finish().unwrap();
}
