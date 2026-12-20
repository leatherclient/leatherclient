//! Display name, version and icon read from inside a mod jar, so the mod lists can show more than a
//! filename. Covers Fabric (`fabric.mod.json`), Quilt (`quilt.mod.json`) and NeoForge/Forge
//! (`META-INF/neoforge.mods.toml` / `mods.toml`). Everything is best effort: a jar we can't read just
//! comes back with no metadata.
use std::collections::HashMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::SystemTime;

#[derive(Debug, Clone, Default)]
pub struct ModMeta {
    pub name: Option<String>,
    pub version: Option<String>,
    /// Raw PNG bytes of the mod's own icon.
    pub icon: Option<Vec<u8>>,
}

/// Icons bigger than this are skipped: a mod list doesn't need a poster.
const MAX_ICON: u64 = 512 * 1024;

type Jar = zip::ZipArchive<std::fs::File>;

fn entry(jar: &mut Jar, name: &str, limit: u64) -> Option<Vec<u8>> {
    let f = jar.by_name(name.trim_start_matches('/')).ok()?;
    if f.size() > limit {
        return None;
    }
    let mut out = Vec::with_capacity(f.size() as usize);
    f.take(limit).read_to_end(&mut out).ok()?;
    Some(out)
}

fn text(jar: &mut Jar, name: &str) -> Option<String> {
    entry(jar, name, 1024 * 1024).map(|b| String::from_utf8_lossy(&b).into_owned())
}

/// Unfilled build placeholders (`${version}`) are no use to a person.
fn clean(s: Option<&str>) -> Option<String> {
    let s = s?.trim();
    (!s.is_empty() && !s.contains("${")).then(|| s.to_string())
}

/// `"icon": "x.png"` or `"icon": {"16": "a.png", "128": "b.png"}` (pick the largest up to 128).
fn icon_path(v: &serde_json::Value) -> Option<String> {
    match v {
        serde_json::Value::String(s) => Some(s.clone()),
        serde_json::Value::Object(map) => {
            let mut sizes: Vec<(u32, &str)> = map.iter().filter_map(|(k, v)| Some((k.parse().ok()?, v.as_str()?))).collect();
            sizes.sort_by_key(|(s, _)| *s);
            sizes.iter().rev().find(|(s, _)| *s <= 128).or(sizes.first()).map(|(_, p)| p.to_string())
        }
        _ => None,
    }
}

/// `key = "value"` from the first `[[mods]]` block of a mods.toml (no full TOML parser needed).
fn toml_value(src: &str, key: &str) -> Option<String> {
    let mut in_mods = false;
    for line in src.lines() {
        let l = line.trim();
        if l.starts_with("[[") {
            if in_mods && l != "[[mods]]" {
                break;
            }
            in_mods = l == "[[mods]]";
            continue;
        }
        let Some((k, v)) = l.split_once('=') else { continue };
        if k.trim() != key {
            continue;
        }
        // logoFile sits at the top level in older files, the rest inside [[mods]].
        if in_mods || key == "logoFile" {
            let v = v.trim();
            let v = v.strip_prefix('"').and_then(|v| v.split('"').next()).unwrap_or(v);
            return Some(v.to_string());
        }
    }
    None
}

fn manifest_version(jar: &mut Jar) -> Option<String> {
    let mf = text(jar, "META-INF/MANIFEST.MF")?;
    mf.lines().find_map(|l| l.strip_prefix("Implementation-Version:")).and_then(|v| clean(Some(v)))
}

pub fn read(path: &Path) -> ModMeta {
    let Ok(file) = std::fs::File::open(path) else { return ModMeta::default() };
    let Ok(mut jar) = zip::ZipArchive::new(file) else { return ModMeta::default() };
    let mut meta = ModMeta::default();
    let mut icon = None;

    if let Some(json) = text(&mut jar, "fabric.mod.json").and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok()) {
        meta.name = clean(json["name"].as_str()).or_else(|| clean(json["id"].as_str()));
        meta.version = clean(json["version"].as_str());
        icon = icon_path(&json["icon"]);
    } else if let Some(json) = text(&mut jar, "quilt.mod.json").and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok()) {
        let q = &json["quilt_loader"];
        meta.name = clean(q["metadata"]["name"].as_str()).or_else(|| clean(q["id"].as_str()));
        meta.version = clean(q["version"].as_str());
        icon = icon_path(&q["metadata"]["icon"]);
    } else if let Some(toml) = text(&mut jar, "META-INF/neoforge.mods.toml").or_else(|| text(&mut jar, "META-INF/mods.toml")) {
        meta.name = clean(toml_value(&toml, "displayName").as_deref());
        meta.version = clean(toml_value(&toml, "version").as_deref()).or_else(|| manifest_version(&mut jar));
        icon = toml_value(&toml, "logoFile");
    }
    meta.icon = icon.and_then(|p| entry(&mut jar, &p, MAX_ICON));
    meta
}

/// SHA-1 of a file, for matching packs without an embedded icon to Modrinth.
pub fn sha1(path: &Path) -> Option<String> {
    use sha1::{Digest, Sha1};
    let data = std::fs::read(path).ok()?;
    Some(format!("{:x}", Sha1::digest(&data)))
}

/// Raw bytes of the first matching icon file inside a resource or shader pack (zip or folder).
pub fn pack_icon(path: &Path, names: &[&str]) -> Option<Vec<u8>> {
    if path.is_dir() {
        return names.iter().find_map(|name| {
            let file = path.join(name);
            if std::fs::metadata(&file).ok()?.len() > MAX_ICON {
                return None;
            }
            std::fs::read(file).ok()
        });
    }
    let file = std::fs::File::open(path).ok()?;
    let mut jar = zip::ZipArchive::new(file).ok()?;
    names.iter().find_map(|name| entry(&mut jar, name, MAX_ICON))
}

#[derive(Hash, PartialEq, Eq)]
struct CacheKey {
    path: PathBuf,
    len: u64,
    mtime: Option<SystemTime>,
}

fn cache() -> &'static Mutex<HashMap<CacheKey, ModMeta>> {
    static CACHE: OnceLock<Mutex<HashMap<CacheKey, ModMeta>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

fn read_cached(path: &Path) -> ModMeta {
    let key = std::fs::metadata(path).ok().map(|m| CacheKey {
        path: path.to_path_buf(),
        len: m.len(),
        mtime: m.modified().ok(),
    });
    if let Some(k) = &key {
        if let Ok(guard) = cache().lock() {
            if let Some(hit) = guard.get(k) {
                return hit.clone();
            }
        }
    }
    let meta = read(path);
    if let Some(k) = key {
        if let Ok(mut guard) = cache().lock() {
            guard.insert(k, meta.clone());
        }
    }
    meta
}

/// Reads every listed file in an instance's `mods` folder in parallel, with an in-memory cache
/// keyed by `(path, size, mtime)` so reopening Mods or Instance Manager is instant.
/// Blocking: run it off the UI thread.
pub fn read_all(mods_dir: &Path, filenames: &[String]) -> Vec<(String, ModMeta)> {
    if filenames.len() <= 4 {
        return filenames.iter().map(|f| (f.clone(), read_cached(&mods_dir.join(f)))).collect();
    }
    let threads = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(4).min(8).min(filenames.len());
    let chunk_size = (filenames.len() + threads - 1) / threads;
    std::thread::scope(|s| {
        let handles: Vec<_> = filenames
            .chunks(chunk_size)
            .map(|chunk| {
                s.spawn(move || {
                    chunk.iter().map(|f| (f.clone(), read_cached(&mods_dir.join(f)))).collect::<Vec<_>>()
                })
            })
            .collect();
        let mut out = Vec::with_capacity(filenames.len());
        for h in handles {
            if let Ok(part) = h.join() {
                out.extend(part);
            }
        }
        out
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mods_toml_values() {
        let src = "modLoader=\"javafml\"\nlogoFile=\"logo.png\"\n[[mods]]\nmodId=\"x\"\nversion=\"${file.jarVersion}\"\ndisplayName=\"Example Mod\" # comment\n[[dependencies.x]]\nversion=\"1\"\n";
        assert_eq!(toml_value(src, "displayName").as_deref(), Some("Example Mod"));
        assert_eq!(clean(toml_value(src, "version").as_deref()), None);
        assert_eq!(toml_value(src, "logoFile").as_deref(), Some("logo.png"));
    }

    #[test]
    fn icon_sizes() {
        let v = serde_json::json!({"16": "a.png", "128": "b.png", "512": "c.png"});
        assert_eq!(icon_path(&v).as_deref(), Some("b.png"));
        assert_eq!(icon_path(&serde_json::json!("i.png")).as_deref(), Some("i.png"));
    }

    #[test]
    fn pack_icon_from_zip() {
        let path = std::env::temp_dir().join(format!("leather-pack-icon-{}.zip", std::process::id()));
        let file = std::fs::File::create(&path).unwrap();
        let mut zip = zip::ZipWriter::new(file);
        zip.start_file("pack.png", zip::write::SimpleFileOptions::default()).unwrap();
        std::io::Write::write_all(&mut zip, b"png-bytes").unwrap();
        zip.finish().unwrap();
        assert_eq!(pack_icon(&path, &["pack.png"]).as_deref(), Some(b"png-bytes".as_slice()));
        assert_eq!(pack_icon(&path, &["missing.png"]), None);
        let _ = std::fs::remove_file(path);
    }
}
