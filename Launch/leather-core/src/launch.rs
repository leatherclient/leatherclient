//! The launch sequence formerly in `launchInstance.ts`: make sure Java, the game, the Companion
//! Mod and the Leather performance mods are in place, then spawn Minecraft. Shared by the Play
//! tab and the Instance Manager window so the two can't drift apart.
use crate::shim::{AppHandle, State};
use crate::{kv, AppState};
use serde::Deserialize;
use std::collections::HashSet;
use std::future::Future;
use std::pin::Pin;

pub struct LaunchableInstance {
    pub id: String,
    pub name: String,
    pub version: String,
    pub mod_loader: String,
}

impl From<&crate::Instance> for LaunchableInstance {
    fn from(i: &crate::Instance) -> Self {
        Self {
            id: i.id.clone(),
            name: i.name.clone(),
            version: i.version.clone(),
            mod_loader: i.mod_loader.clone(),
        }
    }
}

pub type Log<'a> = &'a (dyn Fn(String) + Send + Sync);

#[derive(Deserialize)]
struct ModrinthFile {
    url: String,
    filename: String,
    #[serde(default)]
    primary: bool,
}

#[derive(Deserialize)]
struct ModrinthDependency {
    project_id: Option<String>,
    dependency_type: String,
}

#[derive(Deserialize)]
struct ModrinthVersion {
    version_type: String,
    loaders: Vec<String>,
    game_versions: Vec<String>,
    files: Vec<ModrinthFile>,
    #[serde(default)]
    dependencies: Vec<ModrinthDependency>,
}

// Modrinth (and the user's connection) hiccup now and then; a retry beats a half-installed Leather.
async fn fetch_with_retry(client: &reqwest::Client, url: &str, tries: u32) -> Result<reqwest::Response, String> {
    let mut last = "request failed".to_string();
    for attempt in 0..tries {
        if attempt > 0 {
            tokio::time::sleep(std::time::Duration::from_millis(800 * attempt as u64)).await;
        }
        match client.get(url).header("User-Agent", "LeatherClient-Launcher").send().await {
            Ok(res) => {
                let status = res.status();
                if status.is_success() || (status.is_client_error() && status.as_u16() != 429) {
                    return Ok(res);
                }
                last = format!("HTTP {}", status.as_u16());
            }
            Err(e) => last = e.to_string(),
        }
    }
    Err(last)
}

/// Returns true only if the mod AND every required dependency made it onto disk.
pub fn download_mod_with_dependencies<'a>(
    state: &'a AppState,
    instance_id: &'a str,
    game_version: &'a str,
    mod_loader: &'a str,
    project: &'a str,
    done: &'a mut HashSet<String>,
) -> Pin<Box<dyn Future<Output = bool> + Send + 'a>> {
    Box::pin(async move {
        if !done.insert(project.to_lowercase()) {
            return true;
        }
        let loader = if mod_loader == "leather" { "fabric" } else { mod_loader };
        let client = reqwest::Client::new();
        let url = format!("https://api.modrinth.com/v2/project/{}/version", project);
        let Ok(res) = fetch_with_retry(&client, &url, 3).await else { return false };
        if !res.status().is_success() {
            return false;
        }
        let Ok(versions) = res.json::<Vec<ModrinthVersion>>().await else { return false };
        if versions.is_empty() {
            return false;
        }

        // Prefer a stable release over a beta/alpha build of the same mod.
        let pick = |matches: &dyn Fn(&ModrinthVersion) -> bool| -> Option<&ModrinthVersion> {
            versions
                .iter()
                .find(|v| v.version_type == "release" && matches(v))
                .or_else(|| versions.iter().find(|v| matches(v)))
        };

        let mut chosen = pick(&|v| {
            v.loaders.iter().any(|l| l == loader) && v.game_versions.iter().any(|g| g == game_version)
        });

        // 2. 1.x only: the same minor line (1.21.10 can use a mod built for "1.21" or 1.21.9). 26.x and
        //    later get no fallback - each of those releases can break mods, so only an exact listing
        //    counts.
        let parts: Vec<&str> = game_version.split('.').collect();
        let major: u32 = parts.first().and_then(|p| p.parse().ok()).unwrap_or(0);
        if chosen.is_none() && major < 26 {
            let minor = parts.iter().take(2).cloned().collect::<Vec<_>>().join(".");
            chosen = pick(&|v| {
                v.loaders.iter().any(|l| l == loader)
                    && v.game_versions
                        .iter()
                        .any(|g| *g == minor || g.starts_with(&format!("{}.", minor)))
            });
        }
        let Some(version) = chosen else { return false };
        let Some(file) = version.files.iter().find(|f| f.primary).or_else(|| version.files.first()) else {
            return false;
        };

        if crate::download_mod(
            State(state),
            instance_id.to_string(),
            file.url.clone(),
            file.filename.clone(),
        )
        .await
        .is_err()
        {
            return false;
        }

        let mut all_ok = true;
        for dep in &version.dependencies {
            if dep.dependency_type == "required" {
                if let Some(id) = &dep.project_id {
                    if !download_mod_with_dependencies(state, instance_id, game_version, mod_loader, id, done).await {
                        all_ok = false;
                    }
                }
            }
        }
        all_ok
    })
}

// True if `filename` is the jar of mod `name` itself ("sodium-fabric-0.6.jar") and not a different
// mod that merely starts with the same word ("sodium-extra-fabric-0.5.jar").
fn is_mod_file(filename: &str, name: &str) -> bool {
    let lower = filename.to_lowercase();
    let lower = lower.strip_suffix(".disabled").unwrap_or(&lower);
    let Some(rest) = lower.strip_prefix(name) else { return false };
    let rest = rest.trim_start_matches(|c| "-_+ ".contains(c));
    let rest = ["fabric", "neoforge", "forge", "quilt", "mc", "v"]
        .iter()
        .find_map(|p| rest.strip_prefix(p))
        .unwrap_or(rest);
    let rest = rest.trim_start_matches(|c| "-_+ ".contains(c));
    rest.chars().next().map_or(false, |c| c.is_ascii_digit())
}

/// Everything a Leather instance needs next to the Companion Mod. Runs on EVERY launch (not only
/// first install), so an interrupted or partial install heals itself the next time Play is
/// pressed. Fabric API is required by the Companion; the rest are performance mods that are
/// retried but never block the launch.
pub async fn ensure_leather_dependencies(
    state: &AppState,
    instance: &LaunchableInstance,
    log: Log<'_>,
) -> Result<(), String> {
    if instance.mod_loader != "leather" || instance.version == "1.8.9" {
        return Ok(());
    }

    // Truncated or corrupt jars crash Fabric at startup; set them aside so they count as missing.
    match crate::quarantine_corrupt_mods(State(state), instance.id.clone()) {
        Ok(bad) => {
            for name in bad {
                log(format!("⚠ {} was corrupt - set aside, reinstalling its mod.", name));
            }
        }
        Err(e) => log(format!("[WARNING] Could not check mods for corruption: {}", e)),
    }

    let essentials = vec![
        ("P7dR8mSH", "Fabric API", "fabric-api", true),
        ("AANobbMI", "Sodium", "sodium", false),
        ("PtjYWJkn", "Sodium Extra", "sodium-extra", false),
        ("Bh37bMuy", "Reese's Sodium Options", "reeses-sodium-options", false),
        ("YL57xq9U", "Iris Shaders", "iris", false),
        ("gvQqBUqZ", "Lithium", "lithium", false),
        ("uXXizFIs", "FerriteCore", "ferritecore", false),
        ("5ZwdcRci", "ImmediatelyFast", "immediatelyfast", false),
        ("NNAgCjsB", "Entity Culling", "entityculling", false),
        ("g96Z4WVZ", "BadOptimizations", "badoptimizations", false),
        ("LQ3K71Q1", "Dynamic FPS", "dynamic-fps", false),
        ("mOgUt4GM", "Mod Menu", "modmenu", false),
    ];

    let installed_has = |m: &str| -> bool {
        crate::get_instance_mods(State(state), instance.id.clone())
            .map(|mods| mods.iter().any(|x| is_mod_file(&x.filename, m)))
            .unwrap_or(false)
    };

    let mut missing_required = Vec::new();
    for (id, name, matcher, required) in essentials {
        if installed_has(matcher) {
            continue;
        }
        log(format!("Installing {} and its dependencies...", name));
        let mut ok = false;
        for attempt in 1..=3 {
            if ok {
                break;
            }
            if attempt > 1 {
                log(format!("Retrying {} (attempt {}/3)...", name, attempt));
            }
            ok = download_mod_with_dependencies(
                state,
                &instance.id,
                &instance.version,
                &instance.mod_loader,
                id,
                &mut HashSet::new(),
            )
            .await;
        }
        if !ok {
            log(format!(
                "[{}] Could not install {} for {}.",
                if required { "ERROR" } else { "WARNING" },
                name,
                instance.version
            ));
            if required {
                missing_required.push(name);
            }
        }
    }
    if !missing_required.is_empty() {
        return Err(format!(
            "Missing required mod(s): {}. Check your connection and press Play again.",
            missing_required.join(", ")
        ));
    }
    Ok(())
}

/// Ensures Java, the game files, and (for Leather instances) the Companion Mod + essential
/// performance mods are all in place. Split out so a first-run wizard can prepare a fresh
/// instance without launching it.
pub async fn prepare_instance(
    app: &AppHandle,
    state: &AppState,
    instance: &LaunchableInstance,
    on_downloading: &(dyn Fn() + Send + Sync),
    log: Log<'_>,
) -> Result<(), String> {
    on_downloading();
    log(format!("Preparing instance {} ({})...", instance.name, instance.version));
    crate::download_java(app.clone(), State(state), Some(instance.version.clone())).await?;
    crate::download_game(
        app.clone(),
        State(state),
        instance.version.clone(),
        instance.mod_loader.clone(),
    )
    .await?;

    if instance.mod_loader == "leather" {
        log("Injecting Leather Companion Mod...".into());
        match crate::inject_companion_mod(
            app.clone(),
            State(state),
            instance.id.clone(),
            instance.version.clone(),
        )
        .await
        {
            Ok(r) if r.action == "downloaded" => log(format!("✓ {}", r.message)),
            Ok(r) if r.action == "cached_offline" => log(format!("⚠ {}", r.message)),
            Ok(_) => {}
            Err(e) => log(format!("[WARNING] Failed to inject Companion Mod: {}", e)),
        }
        log("Ensuring Performance Engine is active...".into());
        ensure_leather_dependencies(state, instance, log).await?;
    }
    Ok(())
}

/// The one launch sequence used by both the Play tab and the Instance Manager's Launch button.
pub async fn launch_instance(
    app: &AppHandle,
    state: &AppState,
    instance: &LaunchableInstance,
    on_downloading: &(dyn Fn() + Send + Sync),
    on_launching: &(dyn Fn() + Send + Sync),
    log: Log<'_>,
) -> Result<(), String> {
    let discord_token = kv::get(&state.launcher_dir, "leather_discord_token");
    let accounts = crate::list_accounts(State(state)).await?;
    let account_id = accounts.active_account_id.clone();

    // Sync the cosmetic queued from the Leather Network tab in the background (non-blocking).
    if let (Some(queued), Some(token), Some(active)) = (
        kv::get(&state.launcher_dir, "leather_equipped_cape"),
        discord_token.clone(),
        accounts.accounts.iter().find(|a| Some(&a.id) == account_id.as_ref()),
    ) {
        let linked_name = kv::get(&state.launcher_dir, "leather_discord_linked_mc");
        let linked_type = kv::get(&state.launcher_dir, "leather_discord_linked_type")
            .unwrap_or_else(|| "msa".to_string());
        let active_type = if active.account_type == "offline" { "cracked" } else { "msa" };
        if linked_name.map_or(false, |n| n.eq_ignore_ascii_case(&active.username)) && active_type == linked_type {
            let url = format!("{}/api/user/{}/equip", crate::api_base(), active.username);
            let body = serde_json::json!({
                "discordToken": token,
                "accountType": active_type,
                "item": if queued == "none" { serde_json::Value::Null } else { queued.into() },
            });
            tokio::spawn(async move {
                let _ = reqwest::Client::new().post(url).json(&body).send().await;
            });
        }
    }

    on_launching();
    log(format!("Insta-launching {}...", instance.name));
    let _ = crate::update_discord_rpc(
        State(state),
        format!("Playing {}", instance.name),
        "In-Game".to_string(),
    );

    let Some(account_id) = account_id else {
        log("[ERROR] No account selected. Please select or add an account in Settings.".into());
        return Err("No account selected.".into());
    };

    // Always check the CDN for Leather Companion Mod updates on every launch.
    if instance.mod_loader == "leather" {
        log("Checking for Leather Companion updates...".into());
        match crate::inject_companion_mod(
            app.clone(),
            State(state),
            instance.id.clone(),
            instance.version.clone(),
        )
        .await
        {
            Ok(r) if r.action == "cached_offline" => log(format!("⚠ {}", r.message)),
            Ok(r) => log(format!("✓ {}", r.message)),
            Err(e) => log(format!("[WARNING] Failed to check Companion Mod update: {}", e)),
        }
    }

    // Heal a partial Leather install before every launch, not only after a failed one: a launch
    // that "works" without them just crashes or runs without performance mods.
    if let Err(e) = ensure_leather_dependencies(state, instance, log).await {
        log(format!("[ERROR] {}", e));
        return Err(e);
    }

    // INSTA LAUNCH: launch immediately, fall back to preparing files if that fails.
    let go = || {
        crate::launch_game(
            app.clone(),
            State(state),
            account_id.clone(),
            instance.version.clone(),
            instance.id.clone(),
            instance.mod_loader.clone(),
            discord_token.clone(),
        )
    };
    if let Err(err) = go().await {
        log(format!("Files missing or check needed ({}). Preparing instance...", err));
        prepare_instance(app, state, instance, on_downloading, log).await?;
        on_launching();
        go().await?;
    }
    Ok(())
}

/// "Check for Updates" in the Instance Manager: hashes every installed jar and asks Modrinth which
/// have a newer compatible version. Only finds them; `apply_mod_updates` installs the ones the user
/// ticks. Leather's own jars are skipped: the launcher updates those on every launch.
pub async fn find_mod_updates(state: &AppState, instance: &crate::Instance) -> Result<Vec<crate::modrinth::ModUpdate>, String> {
    let dir = crate::instance_dir(&State(state), &instance.id)?.join("mods");
    let installed = crate::get_instance_mods(State(state), instance.id.clone())?;
    let files = tokio::task::spawn_blocking(move || {
        use sha1::{Digest, Sha1};
        installed
            .into_iter()
            .filter(|m| {
                let lower = m.filename.to_lowercase();
                !lower.starts_with("leathercompanion") && !lower.starts_with("leatherbridge")
            })
            .filter_map(|m| {
                let data = std::fs::read(dir.join(&m.filename)).ok()?;
                Some((m.filename, format!("{:x}", Sha1::digest(&data))))
            })
            .collect::<Vec<_>>()
    })
    .await
    .map_err(|e| e.to_string())?;
    let loader = if instance.mod_loader == "leather" { "fabric" } else { instance.mod_loader.as_str() };
    crate::modrinth::find_updates(&files, &instance.version, loader).await
}

/// Installs the chosen updates: downloads each new jar, keeps it disabled if the old one was, then
/// removes the old jar so the instance never ends up with two versions of a mod. Returns how many
/// were updated and a line per failure (a failed download leaves the old jar in place).
pub async fn apply_mod_updates(state: &AppState, instance_id: &str, updates: Vec<crate::modrinth::ModUpdate>) -> (usize, Vec<String>) {
    let dir = match crate::instance_dir(&State(state), instance_id) {
        Ok(d) => d.join("mods"),
        Err(e) => return (0, vec![e]),
    };
    let (mut done, mut failed) = (0, Vec::new());
    for u in updates {
        if let Err(e) = crate::download_mod(State(state), instance_id.to_string(), u.url.clone(), u.new_filename.clone()).await {
            failed.push(format!("{}: {e}", u.title));
            continue;
        }
        let mut name = u.new_filename.clone();
        if u.filename.ends_with(".disabled") {
            name.push_str(".disabled");
            let _ = std::fs::rename(dir.join(&u.new_filename), dir.join(&name));
        }
        if u.filename != name {
            let _ = std::fs::remove_file(dir.join(&u.filename));
        }
        done += 1;
    }
    (done, failed)
}

#[cfg(test)]
mod tests {
    use super::is_mod_file;

    #[test]
    fn mod_matchers_match_published_filenames() {
        let cases = [
            ("fabric-api-0.141.7+1.21.11.jar", "fabric-api"),
            ("sodium-fabric-0.8.15+mc1.21.11.jar", "sodium"),
            ("sodium-extra-fabric-0.9.6+mc1.21.11.jar", "sodium-extra"),
            ("reeses-sodium-options-fabric-2.2.9+mc1.21.11.jar", "reeses-sodium-options"),
            ("iris-fabric-1.10.8+mc1.21.11.jar", "iris"),
            ("lithium-fabric-0.21.4+mc1.21.11.jar", "lithium"),
            ("ferritecore-8.2.0-fabric.jar", "ferritecore"),
            ("ImmediatelyFast-Fabric-1.14.5+1.21.11.jar", "immediatelyfast"),
            ("entityculling-fabric-1.12.3-mc1.21.11.jar", "entityculling"),
            ("BadOptimizations-3.0.3-1.21.10-11.jar", "badoptimizations"),
            ("dynamic-fps-3.11.6+minecraft-1.21.11-fabric.jar", "dynamic-fps"),
            ("modmenu-17.0.1.jar", "modmenu"),
        ];
        for (file, matcher) in cases {
            assert!(is_mod_file(file, matcher), "{file} should match {matcher}");
        }
        assert!(!is_mod_file("sodium-extra-fabric-0.9.6+mc1.21.11.jar", "sodium"));
    }
}
