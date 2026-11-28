use anyhow::{bail, Context, Result};
use reqwest::blocking::Client;
use reqwest::redirect::Policy;
use serde::Serialize;
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::time::Duration;

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateArtifact {
    pub kind: String,
    pub url: String,
    pub sha256: String,
    pub size: u64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UpdateInfo {
    pub configured: bool,
    pub current_version: String,
    pub latest_version: Option<String>,
    pub available: bool,
    pub notes: Option<String>,
    pub published_at: Option<String>,
    pub artifacts: Vec<UpdateArtifact>,
    pub release_url: Option<String>,
    pub preferred_kind: String,
}

pub fn current_version() -> &'static str {
    env!("CARGO_PKG_VERSION")
}

pub fn empty_info() -> UpdateInfo {
    UpdateInfo {
        configured: false,
        current_version: current_version().to_string(),
        latest_version: None,
        available: false,
        notes: None,
        published_at: None,
        artifacts: Vec::new(),
        release_url: None,
        preferred_kind: preferred_kind().to_string(),
    }
}

pub fn preferred_kind() -> &'static str {
    if std::env::var_os("APPIMAGE").is_some() {
        "appimage"
    } else if Path::new("/usr/bin/pacman").exists() {
        "arch"
    } else if Path::new("/usr/bin/apt-get").exists() {
        "deb"
    } else if Path::new("/usr/bin/dnf").exists() || Path::new("/usr/bin/rpm").exists() {
        "rpm"
    } else {
        "portable"
    }
}

/// Downloads a release artifact into the app update cache and verifies its
/// SHA-256. The URL is restricted to GitHub release assets.
pub fn download_artifact(directory: &Path, url: &str, sha256: &str, kind: &str) -> Result<PathBuf> {
    if !url.starts_with("https://github.com/") {
        bail!("обновление должно скачиваться с GitHub Releases");
    }
    if sha256.len() != 64 || !sha256.chars().all(|ch| ch.is_ascii_hexdigit()) {
        bail!("некорректная SHA-256 артефакта");
    }
    let name = url
        .rsplit('/')
        .next()
        .filter(|name| {
            !name.is_empty()
                && name
                    .chars()
                    .all(|ch| ch.is_ascii_alphanumeric() || matches!(ch, '.' | '_' | '-'))
        })
        .ok_or_else(|| anyhow::anyhow!("не удалось определить имя артефакта"))?;
    fs::create_dir_all(directory)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        fs::set_permissions(directory, fs::Permissions::from_mode(0o700))?;
    }
    let destination = directory.join(format!("{kind}-{name}"));
    if destination.exists()
        && sha256_file(&destination)
            .map(|hash| hash == sha256)
            .unwrap_or(false)
    {
        return Ok(destination);
    }
    let temp = destination.with_extension("part");
    let _ = fs::remove_file(&temp);
    let client = Client::builder()
        .timeout(Duration::from_secs(300))
        .user_agent(format!("m3vpn/{}/Linux", current_version()))
        .build()
        .context("build update download client")?;
    let mut response = client
        .get(url)
        .send()
        .context("download update")?
        .error_for_status()
        .context("update download failed")?;
    let mut file = File::create(&temp)?;
    std::io::copy(&mut response, &mut file)?;
    file.flush()?;
    let actual = sha256_file(&temp)?;
    if actual != sha256 {
        let _ = fs::remove_file(&temp);
        bail!("SHA-256 обновления не совпала");
    }
    fs::rename(&temp, &destination)?;
    Ok(destination)
}

pub fn install_artifact(path: &Path, kind: &str) -> Result<()> {
    if !path.is_file() {
        bail!("файл обновления не найден");
    }
    let mut command = std::process::Command::new("pkexec");
    // polkit 128 (pkexec) treats a literal "--" as the program name instead of
    // an option terminator, so the command must follow the flags directly.
    command.arg("--disable-internal-agent");
    match kind {
        "arch" => {
            command.arg("pacman").arg("-U").arg("--noconfirm");
        }
        "deb" => {
            command.arg("apt-get").arg("install").arg("-y");
        }
        "rpm" => {
            if Path::new("/usr/bin/dnf").exists() {
                command.arg("dnf").arg("install").arg("-y");
            } else {
                command.arg("rpm").arg("-Uvh");
            }
        }
        _ => bail!("автоустановка поддерживается только для Arch, Debian и RPM пакетов"),
    }
    command.arg(path);
    let output = command
        .output()
        .context("запустить pkexec (установите polkit/pkexec)")?;
    if !output.status.success() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        let detail = stderr.trim();
        tracing::warn!(
            status = ?output.status,
            stderr = %detail,
            "update installation failed"
        );
        if detail.is_empty() {
            bail!(
                "установка обновления не удалась (код выхода {})",
                output.status
            );
        }
        let mut tail: String = detail.chars().rev().take(400).collect();
        tail = tail.chars().rev().collect();
        bail!("установка обновления не удалась: {tail}");
    }
    Ok(())
}

fn sha256_file(path: &Path) -> Result<String> {
    let mut file = File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buffer = [0u8; 64 * 1024];
    loop {
        let read = file.read(&mut buffer)?;
        if read == 0 {
            break;
        }
        hasher.update(&buffer[..read]);
    }
    Ok(format!("{:x}", hasher.finalize()))
}

pub fn check(repo: &str) -> Result<UpdateInfo> {
    let repo = validate_repo(repo)?;
    let url = format!("https://api.github.com/repos/{repo}/releases/latest");
    let client = Client::builder()
        .timeout(Duration::from_secs(10))
        .redirect(Policy::none())
        .user_agent(format!("m3vpn/{}/Linux", current_version()))
        .build()
        .context("build update client")?;
    let response = client
        .get(&url)
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .send()
        .context("fetch GitHub release")?;
    if !response.status().is_success() {
        if response.status() == reqwest::StatusCode::NOT_FOUND {
            bail!("репозиторий или релиз не найден: {repo}");
        }
        if response.status() == reqwest::StatusCode::FORBIDDEN {
            bail!("GitHub API: лимит запросов или нет доступа к релизам");
        }
        bail!("GitHub API ответил {}", response.status());
    }
    let release: Value = response.json().context("decode GitHub release")?;
    parse_release(&release)
}

fn validate_repo(repo: &str) -> Result<String> {
    let repo = repo.trim().trim_matches('/');
    let Some((owner, name)) = repo.split_once('/') else {
        bail!("укажи репозиторий в формате owner/repo");
    };
    let valid = |part: &str| {
        !part.is_empty()
            && part
                .chars()
                .all(|ch| ch.is_ascii_alphanumeric() || matches!(ch, '-' | '_' | '.'))
    };
    if !valid(owner) || !valid(name) {
        bail!("некорректный GitHub-репозиторий: {repo}");
    }
    Ok(format!("{owner}/{name}"))
}

fn parse_release(release: &Value) -> Result<UpdateInfo> {
    let tag = release
        .get("tag_name")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .ok_or_else(|| anyhow::anyhow!("в релизе нет tag_name"))?;
    let latest = tag
        .trim_start_matches("m3vpn-")
        .trim_start_matches('v')
        .to_string();
    let notes = release
        .get("body")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .map(str::to_string);
    let published_at = release
        .get("published_at")
        .and_then(Value::as_str)
        .map(str::to_string);
    let release_url = release
        .get("html_url")
        .and_then(Value::as_str)
        .filter(|url| url.starts_with("https://github.com/"))
        .map(str::to_string);

    let mut artifacts = Vec::new();
    if let Some(assets) = release.get("assets").and_then(Value::as_array) {
        for asset in assets {
            let Some(name) = asset.get("name").and_then(Value::as_str) else {
                continue;
            };
            let Some(kind) = artifact_kind(name) else {
                continue;
            };
            let Some(url) = asset.get("browser_download_url").and_then(Value::as_str) else {
                continue;
            };
            if !url.starts_with("https://") {
                continue;
            }
            let Some(sha256) = asset
                .get("digest")
                .and_then(Value::as_str)
                .and_then(|digest| digest.strip_prefix("sha256:"))
                .map(str::to_ascii_lowercase)
                .filter(|value| {
                    value.len() == 64 && value.chars().all(|ch| ch.is_ascii_hexdigit())
                })
            else {
                continue;
            };
            artifacts.push(UpdateArtifact {
                kind: kind.to_string(),
                url: url.to_string(),
                sha256,
                size: asset.get("size").and_then(Value::as_u64).unwrap_or(0),
            });
        }
    }

    Ok(UpdateInfo {
        configured: true,
        current_version: current_version().to_string(),
        available: is_newer(&latest, current_version()),
        latest_version: Some(latest),
        notes,
        published_at,
        artifacts,
        release_url,
        preferred_kind: preferred_kind().to_string(),
    })
}

fn artifact_kind(name: &str) -> Option<&'static str> {
    if !name.starts_with("m3vpn-") {
        return None;
    }
    if name.ends_with(".pkg.tar.zst") {
        Some("arch")
    } else if name.ends_with(".deb") {
        Some("deb")
    } else if name.ends_with(".rpm") {
        Some("rpm")
    } else if name.ends_with(".AppImage") {
        Some("appimage")
    } else if name.ends_with(".tar.gz") {
        Some("portable")
    } else {
        None
    }
}

pub(crate) fn is_newer(latest: &str, current: &str) -> bool {
    let latest = version_parts(latest);
    let current = version_parts(current);
    let length = latest.len().max(current.len());
    for index in 0..length {
        let left = latest.get(index).copied().unwrap_or(0);
        let right = current.get(index).copied().unwrap_or(0);
        if left != right {
            return left > right;
        }
    }
    false
}

fn version_parts(version: &str) -> Vec<u64> {
    version
        .split(|ch: char| !ch.is_ascii_digit())
        .filter(|part| !part.is_empty())
        .filter_map(|part| part.parse().ok())
        .take(4)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn compares_versions() {
        assert!(is_newer("0.2.0", "0.1.9"));
        assert!(is_newer("1.0", "0.99.99"));
        assert!(!is_newer("0.1.0", "0.1.0"));
        assert!(!is_newer("0.0.9", "0.1.0"));
    }

    #[test]
    fn validates_github_repository_names() {
        assert_eq!(validate_repo("owner/m3vpn").unwrap(), "owner/m3vpn");
        assert_eq!(validate_repo("/owner/m3vpn/").unwrap(), "owner/m3vpn");
        assert!(validate_repo("owner").is_err());
        assert!(validate_repo("owner/repo/extra").is_err());
        assert!(validate_repo("https://github.com/owner/repo").is_err());
    }

    #[test]
    #[ignore = "requires network access to GitHub Releases"]
    fn checks_the_live_project_release() {
        let info = check("nikitaakbaev/m3vpn").expect("release");
        assert_eq!(info.latest_version.as_deref(), Some(current_version()));
        assert_eq!(info.artifacts.len(), 2);
        assert!(info
            .artifacts
            .iter()
            .any(|artifact| artifact.kind == "arch"));
        assert!(info
            .artifacts
            .iter()
            .any(|artifact| artifact.kind == "portable"));
        assert!(info.release_url.is_some());
    }

    #[test]
    fn parses_github_release_assets_and_digests() {
        let release = serde_json::json!({
            "tag_name": "v0.3.0",
            "published_at": "2026-12-01T12:00:00Z",
            "body": "TUN fixes",
            "html_url": "https://github.com/owner/m3vpn/releases/tag/v0.3.0",
            "assets": [
                {
                    "name": "m3vpn-0.3.0-1-x86_64.pkg.tar.zst",
                    "browser_download_url": "https://github.com/owner/m3vpn/releases/download/v0.2.0/m3vpn-0.3.0-1-x86_64.pkg.tar.zst",
                    "digest": "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "size": 123
                },
                {
                    "name": "m3vpn-0.3.0-linux-x86_64.tar.gz",
                    "browser_download_url": "https://github.com/owner/m3vpn/releases/download/v0.2.0/m3vpn-0.3.0-linux-x86_64.tar.gz",
                    "digest": "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                    "size": 456
                },
                {
                    "name": "source.tar.gz",
                    "browser_download_url": "https://github.com/owner/m3vpn/releases/download/v0.2.0/source.tar.gz",
                    "digest": "sha256:cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
                    "size": 1
                }
            ]
        });
        let info = parse_release(&release).expect("release");
        assert!(info.available);
        assert_eq!(info.latest_version.as_deref(), Some("0.3.0"));
        assert_eq!(info.artifacts.len(), 2);
        assert_eq!(info.artifacts[0].kind, "arch");
        assert_eq!(info.artifacts[1].kind, "portable");
        assert!(info.release_url.is_some());
    }
}
