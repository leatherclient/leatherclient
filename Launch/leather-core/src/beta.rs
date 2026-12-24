// Beta channel support: the Beta tab, log packaging, and installing mod/bridge jars from a local
// file or a single `.beta` bundle.
//
// The whole channel hangs off one value, `IS_BETA_BUILD`, exactly like `IS_DEV_MODE`: build with
// `--features beta` for a tester build. It can also be switched off for a single run with `LEATHER_BETA=0`,
// which is the "disable it without rebuilding or decompiling anything" escape hatch testers get.
//
// Nothing here touches tokens or account data: packaged logs deliberately only pick up log files.

use std::io::{Read, Write};
use std::path::{Path, PathBuf};

pub const IS_BETA_BUILD: bool = cfg!(feature = "beta");

/// Kept in the compiled binary (`#[used]`) regardless of optimization level.
#[used]
static LEATHER_NOTICE: &str = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

/// Largest single log file kept in a support bundle; bigger ones keep their tail.
const MAX_LOG_BYTES: u64 = 8 * 1024 * 1024;
/// Largest jar accepted from a bundle or path.
const MAX_JAR_BYTES: u64 = 64 * 1024 * 1024;

/// True for beta builds, unless `LEATHER_BETA=0|false|off|no` was set for this run.
pub fn beta_mode() -> bool {
    if !IS_BETA_BUILD {
        return false;
    }
    !matches!(
        std::env::var("LEATHER_BETA").as_deref(),
        Ok("0") | Ok("false") | Ok("off") | Ok("no")
    )
}


/// What to include besides the launcher's own log.
pub struct LogContext<'a> {
    pub launcher_dir: &'a Path,
    pub launcher_version: &'a str,
    pub logging_enabled: bool,
    pub instance_name: Option<&'a str>,
    pub instance_dir: Option<&'a Path>,
    pub instance_version: Option<&'a str>,
    pub instance_loader: Option<&'a str>,
}

/// Confirmation text for the Beta tab.
pub struct PackagedLogs {
    pub path: PathBuf,
    pub files: usize,
}

/// Packs launcher + instance logs into one zip under `<data>/logs/`, so a tester can send a single
/// file instead of hunting through folders.
pub fn package_logs(ctx: &LogContext<'_>) -> Result<PackagedLogs, String> {
    let logs_dir = ctx.launcher_dir.join("logs");
    std::fs::create_dir_all(&logs_dir)
        .map_err(|e| format!("Failed to create {}: {}", logs_dir.display(), e))?;

    let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S");
    let out = logs_dir.join(format!("leather-logs-{stamp}.zip"));
    let file = std::fs::File::create(&out)
        .map_err(|e| format!("Failed to create {}: {}", out.display(), e))?;
    let mut zip = zip::ZipWriter::new(file);

    let mut files = 0usize;
    let add = |zip: &mut zip::ZipWriter<std::fs::File>, name: &str, path: &Path| -> usize {
        match read_capped(path) {
            Some(data) if !data.is_empty() => {
                let wrote = zip
                    .start_file(name.to_string(), entry_options())
                    .is_ok()
                    && zip.write_all(&data).is_ok();
                if wrote {
                    1
                } else {
                    0
                }
            }
            _ => 0,
        }
    };

    // A short summary first, so the zip is useful even if every log is empty.
    let mut summary = String::new();
    summary.push_str(&format!("Leather Client {}\n", ctx.launcher_version));
    summary.push_str(&format!("Packaged: {}\n", chrono::Local::now().to_rfc3339()));
    summary.push_str(&format!(
        "System: {} {}\n",
        std::env::consts::OS,
        std::env::consts::ARCH
    ));
    summary.push_str(&format!("Launcher logging enabled: {}\n", ctx.logging_enabled));
    summary.push_str(&format!("Data folder: {}\n", ctx.launcher_dir.display()));
    if let Some(name) = ctx.instance_name {
        summary.push_str(&format!(
            "Instance: {} ({} / {})\n",
            name,
            ctx.instance_version.unwrap_or("?"),
            ctx.instance_loader.unwrap_or("?")
        ));
    } else {
        summary.push_str("Instance: none selected\n");
    }
    summary.push_str("\nNo account files or tokens are included in this archive.\n");
    let wrote_summary = zip
        .start_file("summary.txt".to_string(), entry_options())
        .is_ok()
        && zip.write_all(summary.as_bytes()).is_ok();
    if wrote_summary {
        files += 1;
    }

    files += add(&mut zip, "launcher/launcher.log", &logs_dir.join("launcher.log"));
    files += add(&mut zip, "launcher/launcher.log.1", &logs_dir.join("launcher.log.1"));

    if let Some(dir) = ctx.instance_dir {
        files += add(&mut zip, "instance/logs/latest.log", &dir.join("logs/latest.log"));
        files += add(&mut zip, "instance/logs/debug.log", &dir.join("logs/debug.log"));

        // JVM crashes: the faulting module here is what tells a driver bug from our own.
        for (i, path) in recent_files(dir, "hs_err_pid", 3).into_iter().enumerate() {
            let name = format!("instance/hs_err_{}.log", i + 1);
            files += add(&mut zip, &name, &path);
        }

        for (i, path) in recent_files(&dir.join("crash-reports"), "crash-", 5)
            .into_iter()
            .enumerate()
        {
            let name = format!("instance/crash-reports/{}.txt", i + 1);
            files += add(&mut zip, &name, &path);
        }
    }

    zip.finish()
        .map_err(|e| format!("Failed to finish {}: {}", out.display(), e))?;

    Ok(PackagedLogs { path: out, files })
}

/// Logs are text, so deflate them; a support bundle stays small enough to attach.
fn entry_options() -> zip::write::SimpleFileOptions {
    zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated)
}

/// Whole file, or its tail if it is over `MAX_LOG_BYTES`, trimmed to a line boundary. Only the
/// tail is ever read, so a multi-gigabyte debug.log cannot be pulled into memory.
fn read_capped(path: &Path) -> Option<Vec<u8>> {
    use std::io::{Seek, SeekFrom};

    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() {
        return None;
    }
    if meta.len() <= MAX_LOG_BYTES {
        return std::fs::read(path).ok();
    }

    let mut file = std::fs::File::open(path).ok()?;
    file.seek(SeekFrom::End(-(MAX_LOG_BYTES as i64))).ok()?;
    let mut data = Vec::with_capacity(MAX_LOG_BYTES as usize);
    file.read_to_end(&mut data).ok()?;
    if let Some(idx) = data.iter().position(|b| *b == b'\n') {
        data.drain(..=idx);
    }
    Some(data)
}

/// Up to `limit` newest files in `dir` whose name starts with `prefix`, newest first.
fn recent_files(dir: &Path, prefix: &str, limit: usize) -> Vec<PathBuf> {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return Vec::new();
    };
    let mut files: Vec<(std::time::SystemTime, PathBuf)> = entries
        .flatten()
        .filter_map(|entry| {
            let path = entry.path();
            let name = path.file_name()?.to_string_lossy().to_string();
            if !path.is_file() || !name.starts_with(prefix) {
                return None;
            }
            let modified = entry.metadata().ok()?.modified().ok()?;
            Some((modified, path))
        })
        .collect();
    files.sort_by_key(|a| std::cmp::Reverse(a.0));
    files.into_iter().take(limit).map(|(_, path)| path).collect()
}


/// Copies the companion and/or bridge jar at `mods_dir`, overwriting what is there. Both are
/// optional, but at least one is required.
pub fn install_jars(
    mods_dir: &Path,
    companion: Option<&Path>,
    bridge: Option<&Path>,
) -> Result<Vec<String>, String> {
    let mut installed = Vec::new();
    for (target, source) in [
        ("LeatherCompanion.jar", companion),
        ("LeatherBridge.jar", bridge),
    ] {
        let Some(source) = source else { continue };
        let bytes = read_jar(source)?;
        std::fs::create_dir_all(mods_dir)
            .map_err(|e| format!("Failed to create {}: {}", mods_dir.display(), e))?;
        std::fs::write(mods_dir.join(target), &bytes)
            .map_err(|e| format!("Failed to write {}: {}", target, e))?;
        installed.push(format!("{} from {}", target, source.display()));
    }
    if installed.is_empty() {
        return Err("Choose a companion jar, a bridge jar, or both".to_string());
    }
    Ok(installed)
}

/// Installs LeatherCompanion.jar and LeatherBridge.jar found anywhere inside a `.beta` bundle,
/// which is just a zip with the jars in it. Returns what was written.
pub fn install_bundle(bundle: &Path, mods_dir: &Path) -> Result<Vec<String>, String> {
    let file = std::fs::File::open(bundle)
        .map_err(|e| format!("Couldn't open {}: {}", bundle.display(), e))?;
    let mut archive = zip::ZipArchive::new(file).map_err(|e| {
        format!(
            "{} is not a readable .beta bundle (a zip containing the jars): {}",
            bundle.display(),
            e
        )
    })?;

    let mut installed = Vec::new();
    std::fs::create_dir_all(mods_dir)
        .map_err(|e| format!("Failed to create {}: {}", mods_dir.display(), e))?;

    for index in 0..archive.len() {
        let mut entry = archive
            .by_index(index)
            .map_err(|e| format!("Failed to read bundle entry {}: {}", index, e))?;
        if entry.is_dir() {
            continue;
        }
        let name = entry
            .name()
            .map_err(|e| format!("Failed to read bundle entry name: {}", e))?
            .to_string();
        let lower = name.to_ascii_lowercase();
        if lower.contains("__macosx") || lower.ends_with(".ds_store") {
            continue;
        }
        let target = if lower.ends_with(".jar") && lower.contains("leathercompanion") {
            "LeatherCompanion.jar"
        } else if lower.ends_with(".jar") && lower.contains("leatherbridge") {
            "LeatherBridge.jar"
        } else {
            continue;
        };

        if entry.size() > MAX_JAR_BYTES {
            return Err(format!(
                "{} inside the bundle is too large ({} MB)",
                name,
                entry.size() / (1024 * 1024)
            ));
        }
        let mut bytes = Vec::with_capacity(entry.size() as usize);
        entry
            .read_to_end(&mut bytes)
            .map_err(|e| format!("Failed to read {} from the bundle: {}", name, e))?;
        if !looks_like_jar(&bytes) {
            return Err(format!("{} in the bundle is not a jar archive", name));
        }
        std::fs::write(mods_dir.join(target), &bytes)
            .map_err(|e| format!("Failed to write {}: {}", target, e))?;
        installed.push(format!("{} (from {})", target, name));
    }

    if installed.is_empty() {
        return Err(
            "That bundle has no LeatherCompanion.jar or LeatherBridge.jar in it".to_string(),
        );
    }
    Ok(installed)
}

fn read_jar(path: &Path) -> Result<Vec<u8>, String> {
    if path.extension().is_none_or(|ext| !ext.eq_ignore_ascii_case("jar")) {
        return Err(format!("{} is not a .jar file", path.display()));
    }
    let meta = std::fs::metadata(path)
        .map_err(|e| format!("Couldn't read {}: {}", path.display(), e))?;
    if !meta.is_file() {
        return Err(format!("{} is not a file", path.display()));
    }
    if meta.len() > MAX_JAR_BYTES {
        return Err(format!(
            "{} is too large to be a mod jar ({} MB)",
            path.display(),
            meta.len() / (1024 * 1024)
        ));
    }
    let bytes = std::fs::read(path)
        .map_err(|e| format!("Couldn't read {}: {}", path.display(), e))?;
    if !looks_like_jar(&bytes) {
        return Err(format!("{} is not a jar archive", path.display()));
    }
    Ok(bytes)
}

fn looks_like_jar(bytes: &[u8]) -> bool {
    bytes.len() > 4 && &bytes[..2] == b"PK" && bytes[2..4] == [3, 4]
}

#[cfg(test)]
mod tests {
    use super::*;

    fn test_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "leather-beta-{}-{}",
            tag,
            std::process::id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn write_jar(path: &Path, body: &[u8]) {
        let mut bytes = b"PK\x03\x04".to_vec();
        bytes.extend_from_slice(body);
        std::fs::write(path, bytes).unwrap();
    }

    #[test]
    fn installs_bundle_and_paths() {
        let dir = test_dir("install");
        let mods = dir.join("mods");

        // A bundle laid out like the zips testers actually send: a folder, a README, both jars.
        let bundle = dir.join("beta.tuff");
        let file = std::fs::File::create(&bundle).unwrap();
        let mut zip = zip::ZipWriter::new(file);
        let opts = zip::write::SimpleFileOptions::default();
        zip.start_file("LeatherCompanion.jar", opts).unwrap();
        zip.write_all(b"PK\x03\x04companion").unwrap();
        zip.start_file("sub/LeatherBridge.jar", opts).unwrap();
        zip.write_all(b"PK\x03\x04bridge").unwrap();
        zip.start_file("readme.txt", opts).unwrap();
        zip.write_all(b"ignore me").unwrap();
        zip.finish().unwrap();

        let installed = install_bundle(&bundle, &mods).unwrap();
        assert_eq!(installed.len(), 2);
        assert!(std::fs::read(mods.join("LeatherCompanion.jar")).unwrap().ends_with(b"companion"));
        assert!(std::fs::read(mods.join("LeatherBridge.jar")).unwrap().ends_with(b"bridge"));

        // Path install overwrites one file and leaves the other alone.
        let only_companion = dir.join("only-companion.jar");
        write_jar(&only_companion, b"new");
        let installed = install_jars(&mods, Some(&only_companion), None).unwrap();
        assert_eq!(installed.len(), 1);
        assert!(std::fs::read(mods.join("LeatherCompanion.jar")).unwrap().ends_with(b"new"));
        assert!(std::fs::read(mods.join("LeatherBridge.jar")).unwrap().ends_with(b"bridge"));

        // Rejects non-jars and empty bundles with a readable message.
        let not_a_jar = dir.join("fake.jar");
        std::fs::write(&not_a_jar, b"hello").unwrap();
        assert!(install_jars(&mods, Some(&not_a_jar), None).is_err());
        assert!(install_jars(&mods, None, None).is_err());
    }

    #[test]
    fn packages_logs_into_one_file() {
        let dir = test_dir("logs");
        let logs = dir.join("logs");
        std::fs::create_dir_all(&logs).unwrap();
        std::fs::write(logs.join("launcher.log"), "launcher line\n").unwrap();

        let instance = dir.join("instances").join("abc");
        std::fs::create_dir_all(instance.join("logs")).unwrap();
        std::fs::create_dir_all(instance.join("crash-reports")).unwrap();
        std::fs::write(instance.join("logs/latest.log"), "game line\n").unwrap();
        std::fs::write(instance.join("crash-reports/crash-1.txt"), "crash\n").unwrap();
        std::fs::write(instance.join("hs_err_pid42.log"), "jvm crash\n").unwrap();

        let packed = package_logs(&LogContext {
            launcher_dir: &dir,
            launcher_version: "1.1.3",
            logging_enabled: true,
            instance_name: Some("Test"),
            instance_dir: Some(&instance),
            instance_version: Some("1.21.11"),
            instance_loader: Some("leather"),
        })
        .unwrap();

        let zip = std::fs::File::open(&packed.path).unwrap();
        let mut archive = zip::ZipArchive::new(zip).unwrap();
        let names: Vec<String> = (0..archive.len())
            .map(|i| archive.by_index(i).unwrap().name().unwrap().to_string())
            .collect();
        for expected in [
            "summary.txt",
            "launcher/launcher.log",
            "instance/logs/latest.log",
            "instance/hs_err_1.log",
            "instance/crash-reports/1.txt",
        ] {
            assert!(names.contains(&expected.to_string()), "{expected} missing from {names:?}");
        }

        // No account material ever lands in a bundle.
        assert!(!names.iter().any(|n| n.contains("accounts") || n.contains("user.tuff")));
    }
}
