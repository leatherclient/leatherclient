//! One Modrinth search used by every search box in the launcher (mods, packs, shaders, modpacks).
//! An empty query lists the most downloaded projects, rate limits and server errors are retried,
//! and failures are returned rather than swallowed.
use serde::Deserialize;
use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

#[derive(Debug, Clone)]
pub struct SearchOptions {
    /// `mod`, `resourcepack`, `shader` or `modpack`.
    pub project_type: &'static str,
    /// Only projects that list this Minecraft version.
    pub version: Option<String>,
    /// Only projects for this loader category (Modrinth has no "leather", so callers map it to fabric).
    pub loader: Option<String>,
    pub limit: u32,
}

impl SearchOptions {
    pub fn new(project_type: &'static str) -> Self {
        Self { project_type, version: None, loader: None, limit: 20 }
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct Hit {
    pub project_id: String,
    pub title: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub icon_url: Option<String>,
}

#[derive(Deserialize)]
struct SearchResponse {
    #[serde(default)]
    hits: Vec<Hit>,
}

fn encode(s: &str) -> String {
    s.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => (b as char).to_string(),
            _ => format!("%{:02X}", b),
        })
        .collect()
}

pub async fn search(query: &str, opts: &SearchOptions) -> Result<Vec<Hit>, String> {
    let mut facets = vec![vec![format!("project_type:{}", opts.project_type)]];
    if let Some(v) = &opts.version {
        facets.push(vec![format!("versions:{v}")]);
    }
    if let Some(l) = &opts.loader {
        facets.push(vec![format!("categories:{l}")]);
    }
    let q = query.trim();
    let url = format!(
        "https://api.modrinth.com/v2/search?query={}&facets={}&index={}&limit={}",
        encode(q),
        encode(&serde_json::to_string(&facets).map_err(|e| e.to_string())?),
        if q.is_empty() { "downloads" } else { "relevance" },
        opts.limit
    );
    let client = reqwest::Client::new();
    let mut last = "Modrinth search failed".to_string();
    for attempt in 0..3u64 {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(600 * attempt)).await;
        }
        match client.get(&url).header("User-Agent", "LeatherClient-Launcher").send().await {
            Ok(res) if res.status().is_success() => {
                return Ok(res.json::<SearchResponse>().await.map(|r| r.hits).unwrap_or_default());
            }
            Ok(res) => {
                last = format!("Modrinth returned {}", res.status().as_u16());
                let code = res.status().as_u16();
                if code < 500 && code != 429 {
                    break; // a bad request will not fix itself
                }
            }
            Err(e) => last = e.to_string(),
        }
    }
    Err(last)
}

#[derive(Deserialize)]
struct VersionFile {
    filename: String,
}
#[derive(Deserialize)]
struct Version {
    #[serde(default)]
    files: Vec<VersionFile>,
}

static FILE_CACHE: OnceLock<Mutex<HashMap<String, Vec<String>>>> = OnceLock::new();

/// Every filename the project has ever published, cached per project for the session.
pub async fn project_files(project_id: &str) -> Result<Vec<String>, String> {
    let cache = FILE_CACHE.get_or_init(Default::default);
    if let Some(hit) = cache.lock().ok().and_then(|c| c.get(project_id).cloned()) {
        return Ok(hit);
    }
    let res = reqwest::Client::new()
        .get(format!("https://api.modrinth.com/v2/project/{}/version", encode(project_id)))
        .header("User-Agent", "LeatherClient-Launcher")
        .send()
        .await
        .map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("Modrinth returned {}", res.status().as_u16()));
    }
    let versions: Vec<Version> = res.json().await.map_err(|e| e.to_string())?;
    let files: Vec<String> = versions.into_iter().flat_map(|v| v.files.into_iter().map(|f| f.filename)).collect();
    if let Ok(mut c) = cache.lock() {
        c.insert(project_id.to_string(), files.clone());
    }
    Ok(files)
}

/// Match published files, not fuzzy project names (which can confuse similarly named packs).
pub fn has_installed_file<S: AsRef<str>>(installed: &[S], published: &[String]) -> bool {
    installed.iter().any(|f| {
        let name = f.as_ref();
        let name = name.strip_suffix(".disabled").unwrap_or(name);
        published.iter().any(|p| p == name)
    })
}

#[derive(Deserialize)]
struct FullFile {
    url: String,
    filename: String,
    #[serde(default)]
    primary: bool,
}
#[derive(Deserialize)]
struct FullVersion {
    #[serde(default)]
    loaders: Vec<String>,
    #[serde(default)]
    game_versions: Vec<String>,
    #[serde(default)]
    files: Vec<FullFile>,
}

async fn versions(project_id: &str) -> Result<Vec<FullVersion>, String> {
    let res = reqwest::Client::new()
        .get(format!("https://api.modrinth.com/v2/project/{}/version", encode(project_id)))
        .header("User-Agent", "LeatherClient-Launcher")
        .send()
        .await
        .map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("Modrinth returned {}", res.status().as_u16()));
    }
    res.json().await.map_err(|e| e.to_string())
}

/// The file to install for a resource pack or shader: the newest version's primary file, plus every
/// filename the project has published (to recognise it as installed later).
pub async fn pick_project_file(project_id: &str) -> Result<Option<(String, String, Vec<String>)>, String> {
    let versions = versions(project_id).await?;
    let all: Vec<String> = versions.iter().flat_map(|v| v.files.iter().map(|f| f.filename.clone())).collect();
    let file = versions
        .first()
        .and_then(|v| v.files.iter().find(|f| f.primary).or_else(|| v.files.first()))
        .map(|f| (f.url.clone(), f.filename.clone(), all));
    Ok(file)
}

/// Newest file of a project that is actually compatible with this game version and loader.
pub async fn latest_compatible_file(project_id: &str, game_version: &str, loader: &str) -> Result<Option<String>, String> {
    let versions = versions(project_id).await?;
    Ok(versions
        .iter()
        .find(|v| v.loaders.iter().any(|l| l == loader) && v.game_versions.iter().any(|g| g == game_version))
        .and_then(|v| v.files.iter().find(|f| f.primary).or_else(|| v.files.first()))
        .map(|f| f.filename.clone()))
}

/// An installed jar that Modrinth has a newer version of for this game version and loader.
#[derive(Debug, Clone)]
pub struct ModUpdate {
    /// The file on disk now (may end in `.disabled`).
    pub filename: String,
    pub title: String,
    pub current: String,
    pub latest: String,
    pub url: String,
    pub new_filename: String,
}

#[derive(Deserialize)]
struct HashVersion {
    id: String,
    project_id: String,
    #[serde(default)]
    version_number: String,
    #[serde(default)]
    files: Vec<FullFile>,
}

#[derive(Deserialize)]
struct ProjectTitle {
    id: String,
    title: String,
    #[serde(default)]
    icon_url: Option<String>,
}

async fn post_json<T: serde::de::DeserializeOwned>(url: &str, body: serde_json::Value) -> Result<T, String> {
    let res = reqwest::Client::new()
        .post(url)
        .header("User-Agent", "LeatherClient-Launcher")
        .json(&body)
        .send()
        .await
        .map_err(|e| e.to_string())?;
    if !res.status().is_success() {
        return Err(format!("Modrinth returned {}", res.status().as_u16()));
    }
    res.json().await.map_err(|e| e.to_string())
}

async fn projects_by_ids(ids: &[&str]) -> Vec<ProjectTitle> {
    let res = reqwest::Client::new()
        .get(format!("https://api.modrinth.com/v2/projects?ids={}", encode(&serde_json::to_string(ids).unwrap_or_default())))
        .header("User-Agent", "LeatherClient-Launcher")
        .send()
        .await;
    match res {
        Ok(r) if r.status().is_success() => r.json().await.unwrap_or_default(),
        _ => Vec::new(),
    }
}

/// Modrinth icon URL per file hash, for packs that ship no icon of their own.
pub async fn icon_urls_by_hash(hashes: &[String]) -> HashMap<String, String> {
    if hashes.is_empty() {
        return HashMap::new();
    }
    let list: Vec<&str> = hashes.iter().map(String::as_str).collect();
    let Ok(versions) = post_json::<HashMap<String, HashVersion>>(
        "https://api.modrinth.com/v2/version_files",
        serde_json::json!({ "hashes": list, "algorithm": "sha1" }),
    )
    .await
    else {
        return HashMap::new();
    };
    let mut ids: Vec<&str> = versions.values().map(|v| v.project_id.as_str()).collect();
    ids.sort_unstable();
    ids.dedup();
    let icons: HashMap<String, String> = projects_by_ids(&ids).await.into_iter().filter_map(|p| Some((p.id, p.icon_url?))).collect();
    versions.into_iter().filter_map(|(hash, v)| icons.get(&v.project_id).map(|u| (hash, u.clone()))).collect()
}

/// Matches installed jars to Modrinth by SHA-1 (exact, no name guessing) and returns the ones with a
/// newer compatible version. Three requests however many mods there are; jars Modrinth doesn't know
/// are left out.
pub async fn find_updates(files: &[(String, String)], game_version: &str, loader: &str) -> Result<Vec<ModUpdate>, String> {
    if files.is_empty() {
        return Ok(Vec::new());
    }
    let hashes: Vec<&str> = files.iter().map(|(_, h)| h.as_str()).collect();
    let current: HashMap<String, HashVersion> =
        post_json("https://api.modrinth.com/v2/version_files", serde_json::json!({ "hashes": hashes, "algorithm": "sha1" })).await?;
    let latest: HashMap<String, HashVersion> = post_json(
        "https://api.modrinth.com/v2/version_files/update",
        serde_json::json!({ "hashes": hashes, "algorithm": "sha1", "loaders": [loader], "game_versions": [game_version] }),
    )
    .await?;

    // Display names; the filename stands in if this lookup fails.
    let mut ids: Vec<&str> = latest.values().map(|v| v.project_id.as_str()).collect();
    ids.sort_unstable();
    ids.dedup();
    let titles: HashMap<String, String> = projects_by_ids(&ids).await.into_iter().map(|p| (p.id, p.title)).collect();

    let mut updates: Vec<ModUpdate> = files
        .iter()
        .filter_map(|(filename, hash)| {
            let (now, new) = (current.get(hash)?, latest.get(hash)?);
            if now.id == new.id {
                return None;
            }
            let file = new.files.iter().find(|f| f.primary).or_else(|| new.files.first())?;
            Some(ModUpdate {
                filename: filename.clone(),
                title: titles.get(&new.project_id).cloned().unwrap_or_else(|| filename.trim_end_matches(".disabled").to_string()),
                current: now.version_number.clone(),
                latest: new.version_number.clone(),
                url: file.url.clone(),
                new_filename: file.filename.clone(),
            })
        })
        .collect();
    updates.sort_by_key(|u| u.title.to_lowercase());
    Ok(updates)
}
