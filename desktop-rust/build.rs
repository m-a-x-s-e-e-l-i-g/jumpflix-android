// SPDX-License-Identifier: GPL-3.0-only
use flate2::{write::GzEncoder, Compression};
use std::{env, fs, io::Write, path::PathBuf};

fn main() {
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
