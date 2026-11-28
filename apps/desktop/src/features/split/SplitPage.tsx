import { useEffect, useMemo, useState } from "react";
import { PageHeader } from "../../components/PageHeader";
import { Card } from "../../components/Card";
import { Button } from "../../components/Button";
import { Icon } from "../../components/Icon";
import { useAppStore, useT } from "../../store/useAppStore";
import * as api from "../../lib/tauri";
import type { SplitApp } from "../../lib/tauri";

function parseSelection(raw: string | undefined): string[] {
  try {
    const parsed: unknown = JSON.parse(raw ?? "[]");
    return Array.isArray(parsed)
      ? parsed.filter((item): item is string => typeof item === "string")
      : [];
  } catch {
    return [];
  }
}

function cgroupLabel(cgroup: string): string {
  const tail = cgroup.split("/").pop() ?? cgroup;
  return tail
    .replace(/^app-/, "")
    .split("@")[0]
    .replace(/\.(service|scope)$/, "")
    .replace(/-(?:\d+|[0-9a-f]{6,})$/i, "")
    .replace(/^Hyprland-/, "")
    .replace(/[-_]/g, " ");
}

function initials(label: string): string {
  const words = label.split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase();
  return (words[0][0] + words[1][0]).toUpperCase();
}

export function SplitPage() {
  const t = useT();
  const settings = useAppStore((state) => state.settings);
  const set = useAppStore((state) => state.set);
  const notify = useAppStore((state) => state.notify);
  const mode = settings["mode"] === "tun" ? "tun" : "proxy";
  const helperAvailable = useAppStore((state) => state.info?.helperAvailable ?? false);

  const [apps, setApps] = useState<SplitApp[]>([]);
  const [loading, setLoading] = useState(true);
  const [query, setQuery] = useState("");
  const selected = useMemo(
    () => parseSelection(settings["tun.split_apps"]),
    [settings],
  );
  const selectedSet = useMemo(() => new Set(selected), [selected]);

  const refresh = async (announce = false) => {
    setLoading(true);
    try {
      setApps(await api.listSplitApps());
      if (announce) notify(t("split.refreshed"));
    } catch {
      setApps([]);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void refresh();
    // Refresh when the window regains focus so newly started apps appear.
    const onFocus = () => void refresh();
    window.addEventListener("focus", onFocus);
    return () => window.removeEventListener("focus", onFocus);
  }, []);

  const saveSelection = (next: string[]) => {
    void set("tun.split_apps", JSON.stringify(next));
  };

  const toggle = (cgroup: string) => {
    if (selectedSet.has(cgroup)) {
      saveSelection(selected.filter((item) => item !== cgroup));
    } else {
      saveSelection([...selected, cgroup]);
    }
  };

  const clearSelection = () => saveSelection([]);

  const filtered = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return apps;
    return apps.filter(
      (app) =>
        app.label.toLowerCase().includes(needle) ||
        app.cgroup.toLowerCase().includes(needle),
    );
  }, [apps, query]);

  const selectedChips = useMemo(
    () =>
      selected.map((cgroup) => ({
        cgroup,
        label: apps.find((app) => app.cgroup === cgroup)?.label ?? cgroupLabel(cgroup),
      })),
    [apps, selected],
  );

  return (
    <>
      <PageHeader
        title={t("split.title")}
        subtitle={t("split.subtitle")}
        badge={<span className="pill pill--accent">TUN</span>}
        actions={
          <Button variant="outlined" icon="refresh" onClick={() => void refresh(true)}>
            {t("split.refresh")}
          </Button>
        }
      />

      <section className={`split-hero${mode === "tun" ? " is-ready" : ""}`}>
        <span className="split-hero__icon">
          <Icon name="call_split" size={26} filled />
        </span>
        <div className="split-hero__copy">
          <h2>{t("split.heroTitle")}</h2>
          <p>
            {mode === "tun"
              ? t("split.heroText")
              : helperAvailable
                ? t("split.heroProxyText")
                : t("split.heroNoHelper")}
          </p>
        </div>
        <div className="split-hero__stats">
          <div>
            <strong>{selectedChips.length}</strong>
            <span>{t("split.selectedCount")}</span>
          </div>
          <div>
            <strong>{apps.length}</strong>
            <span>{t("split.runningCount")}</span>
          </div>
        </div>
      </section>

      <Card className="split-card">
        <div className="split-toolbar">
          <label className="split-search">
            <Icon name="search" size={19} />
            <input
              type="search"
              value={query}
              placeholder={t("split.search")}
              aria-label={t("split.search")}
              onChange={(event) => setQuery(event.target.value)}
            />
            {query ? (
              <button
                type="button"
                className="split-search__clear"
                aria-label={t("split.clearSearch")}
                onClick={() => setQuery("")}
              >
                <Icon name="close" size={17} />
              </button>
            ) : null}
          </label>
          <span className="split-toolbar__hint">{t("split.systemHidden")}</span>
        </div>

        {selectedChips.length > 0 ? (
          <div className="split-selected">
            <div className="split-section-head">
              <span>{t("split.selectedTitle")}</span>
              <button type="button" className="split-link" onClick={clearSelection}>
                {t("split.clearAll")}
              </button>
            </div>
            <div className="split-chips">
              {selectedChips.map((chip) => (
                <button
                  key={chip.cgroup}
                  type="button"
                  className="split-chip"
                  title={chip.cgroup}
                  aria-label={`${t("split.remove")}: ${chip.label}`}
                  onClick={() => toggle(chip.cgroup)}
                >
                  <span>{chip.label}</span>
                  <Icon name="close" size={15} />
                </button>
              ))}
            </div>
          </div>
        ) : null}

        <div className="split-section-head">
          <span>
            {query ? t("split.results") : t("split.allApps")}
            <span className="split-section-count">{filtered.length}</span>
          </span>
        </div>

        {loading ? (
          <div className="split-empty">
            <span className="spinner" />
            <p>{t("split.loading")}</p>
          </div>
        ) : filtered.length > 0 ? (
          <div className="split-list" role="group" aria-label={t("split.allApps")}>
            {filtered.map((app) => {
              const active = selectedSet.has(app.cgroup);
              return (
                <button
                  key={app.cgroup}
                  type="button"
                  role="checkbox"
                  aria-checked={active}
                  className={`split-row${active ? " is-selected" : ""}`}
                  title={app.cgroup}
                  onClick={() => toggle(app.cgroup)}
                >
                  <span className="split-row__avatar">{initials(app.label)}</span>
                  <span className="split-row__body">
                    <strong>{app.label}</strong>
                    <span className="split-row__path">{cgroupLabel(app.cgroup)}</span>
                  </span>
                  <span className={`split-check${active ? " is-on" : ""}`}>
                    <Icon name={active ? "check" : "add"} size={18} />
                  </span>
                </button>
              );
            })}
          </div>
        ) : (
          <div className="split-empty">
            <span className="split-empty__icon">
              <Icon name={query ? "search_off" : "apps"} size={26} />
            </span>
            <strong>{query ? t("split.noResults") : t("split.emptyTitle")}</strong>
            <p>{query ? t("split.noResultsHint") : t("split.emptyText")}</p>
            {!query ? (
              <Button variant="tonal" icon="refresh" onClick={() => void refresh(true)}>
                {t("split.refresh")}
              </Button>
            ) : null}
          </div>
        )}

        <p className="split-footnote">
          <Icon name="info" size={16} />
          {t("split.footnote")}
        </p>
      </Card>
    </>
  );
}
