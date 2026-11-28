use crate::AppState;
use anyhow::{Context, Result};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

const SAFE_SETTINGS: &[&str] = &[
    "mode",
    "ping.enabled",
    "ping.interval_sec",
    "ping.protocol",
    "ping.display",
    "ping.graph",
    "ping.loss",
    "ping.timeout_ms",
    "ping.concurrency",
    "ping.samples",
    "select.mode",
    "select.tolerance_ms",
    "select.tolerance_ratio",
    "select.wins_required",
    "select.traffic_guard",
    "select.traffic_guard_kbps",
    "select.failures_to_failover",
    "tun.kill_switch",
    "tun.ipv6",
    "tun.strict_route",
    "proxy.system",
    "proxy.port",
    "proxy.auto_port",
    "proxy.active_port",
    "ui.theme",
    "startup.autoconnect",
    "startup.minimized",
    "startup.close_to_tray",
    "telemetry.enabled",
    "routing.geo_update_hours",
    "routing.geo_source",
    "servers.sort",
    "update.github_repo",
    "update.autocheck",
];

/// Build a support report with versions, settings and the tail of the log.
/// Log lines and setting values are passed through the same redaction layer
/// used by the logger, so subscription tokens never leave the machine.
pub fn create(state: &AppState) -> Result<PathBuf> {
    let dir = state.paths.log_dir.join("diagnostics");
    std::fs::create_dir_all(&dir)?;
    restrict(&dir, 0o700)?;

    let generated = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis();
    let path = dir.join(format!("m3vpn-diagnostics-{generated}.txt"));

    let mut report = String::new();
    report.push_str("# m3vpn diagnostics\n");
    report.push_str(&format!("version: {}\n", env!("CARGO_PKG_VERSION")));
    report.push_str(&format!(
        "platform: {} {}\n",
        std::env::consts::OS,
        std::env::consts::ARCH
    ));
    report.push_str(&format!("generated_at_unix_ms: {generated}\n"));
    report.push_str(&format!("data_dir: {}\n", state.paths.data_dir.display()));
    report.push_str(&format!("helper_available: {}\n", state.helper.available()));
    report.push_str(&format!(
        "tun_active: {}\n",
        state.tun_active.load(std::sync::atomic::Ordering::Relaxed)
    ));

    if let Some(sidecars) = &state.sidecars {
        report.push_str(&format!(
            "xray_version: {}\n",
            sidecars.version().unwrap_or_else(|_| "unknown".to_string())
        ));
        report.push_str(&format!(
            "singbox_version: {}\n",
            sidecars
                .singbox_version()
                .unwrap_or_else(|_| "unknown".to_string())
        ));
        report.push_str(&format!("sidecars_dir: {}\n", sidecars.root.display()));
    } else {
        report.push_str("sidecars: unavailable\n");
    }

    report.push_str("\n# settings\n");
    if let Ok(db) = state.db.lock() {
        if let Ok(settings) = crate::store::all(&db) {
            for key in SAFE_SETTINGS {
                if let Some(value) = settings.get(*key) {
                    report.push_str(&format!("{key}={value}\n"));
                }
            }
        }
    }

    report.push_str("\n# log tail\n");
    report.push_str(&recent_logs(&state.paths.log_dir, 240));
    let report = crate::redact::text(&report);

    let mut file = std::fs::OpenOptions::new()
        .create(true)
        .truncate(true)
        .write(true)
        .open(&path)
        .with_context(|| format!("create {}", path.display()))?;
    file.write_all(report.as_bytes())?;
    file.flush()?;
    restrict(&path, 0o600)?;
    Ok(path)
}

fn recent_logs(dir: &Path, limit: usize) -> String {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return "(log directory is unavailable)\n".to_string();
    };
    let mut files: Vec<PathBuf> = entries
        .flatten()
        .map(|entry| entry.path())
        .filter(|path| {
            path.file_name()
                .and_then(|name| name.to_str())
                .map(|name| name.starts_with("m3vpn.log"))
                .unwrap_or(false)
        })
        .collect();
    files.sort_by_key(|path| {
        path.metadata()
            .and_then(|metadata| metadata.modified())
            .ok()
    });
    files.reverse();

    let mut lines: Vec<String> = Vec::new();
    for path in files.iter().take(2) {
        let Ok(contents) = std::fs::read_to_string(path) else {
            continue;
        };
        let mut tail: Vec<String> = contents
            .lines()
            .rev()
            .take(limit)
            .map(str::to_string)
            .collect();
        tail.reverse();
        lines.extend(tail);
    }
    if lines.len() > limit {
        lines.drain(..lines.len() - limit);
    }
    if lines.is_empty() {
        "(no log entries)\n".to_string()
    } else {
        format!("{}\n", lines.join("\n"))
    }
}

#[cfg(unix)]
fn restrict(path: &Path, mode: u32) -> Result<()> {
    use std::os::unix::fs::PermissionsExt;
    std::fs::set_permissions(path, std::fs::Permissions::from_mode(mode))?;
    Ok(())
}

#[cfg(not(unix))]
fn restrict(_path: &Path, _mode: u32) -> Result<()> {
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::recent_logs;

    #[test]
    fn missing_log_directory_is_not_fatal() {
        let dir = std::env::temp_dir().join("m3vpn-no-logs-xyz");
        let _ = std::fs::remove_dir_all(&dir);
        assert!(recent_logs(&dir, 10).contains("unavailable"));
    }
}
