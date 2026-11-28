//! Subscription parsing for the Android client, built on `m3vpn-parser`.

use m3vpn_parser::{parse_body, uses_singbox, ParsedServer};
use serde::Serialize;
use serde_json::Value;

/// A parsed server plus its raw runtime config, ready for the UI and for the
/// connect path (the `config` field is passed back to `buildConfig`).
#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct MobileServer {
    pub id: String,
    pub name: String,
    pub protocol: String,
    pub host: Option<String>,
    pub port: Option<u16>,
    /// "sing-box" for awg/hysteria2/tuic, "xray" otherwise. The Android client
    /// converts the Xray protocols to sing-box outbounds at connect time.
    pub engine: &'static str,
    pub config: Value,
}

/// Parses a subscription body (base64 links, plain links, full Xray JSON, or
/// an AmneziaWG config) into server records. Errors are returned as plain
/// strings so the JNI layer stays trivial.
pub fn parse_subscription(body: &str) -> Result<Vec<MobileServer>, String> {
    let result = parse_body(body).map_err(|error| error.to_string())?;
    Ok(result
        .servers
        .into_iter()
        .enumerate()
        .map(|(index, server)| to_mobile(index, server))
        .collect())
}

/// Parses and returns JSON so callers that prefer a string keep one code path.
pub fn parse_subscription_json(body: &str) -> Result<String, String> {
    let servers = parse_subscription(body)?;
    serde_json::to_string(&servers).map_err(|error| error.to_string())
}

fn to_mobile(index: usize, server: ParsedServer) -> MobileServer {
    MobileServer {
        id: format!("s{index}"),
        name: server.name.clone(),
        protocol: server.protocol.clone(),
        host: server.host.clone(),
        port: server.port,
        engine: if uses_singbox(&server.protocol) {
            "sing-box"
        } else {
            "xray"
        },
        config: server.config,
    }
}

#[cfg(test)]
mod tests {
    use super::parse_subscription;

    #[test]
    fn parses_vless_share_links() {
        let body = "vless://00000000-0000-0000-0000-000000000000@example.com:443?security=tls&sni=cdn.example.com&type=ws&host=cdn.example.com&path=%2Fws#Node%20One";
        let servers = parse_subscription(body).expect("parse");
        assert_eq!(servers.len(), 1);
        let server = &servers[0];
        assert_eq!(server.protocol, "vless");
        assert_eq!(server.engine, "xray");
        assert_eq!(server.host.as_deref(), Some("example.com"));
        assert_eq!(server.port, Some(443));
        assert_eq!(server.name, "Node One");
        assert!(server.config.get("outbounds").is_some());
    }

    #[test]
    fn parses_singbox_protocols() {
        let body = "hysteria2://secret@example.com:8443?sni=cdn.example.com&insecure=0#HY2";
        let servers = parse_subscription(body).expect("parse");
        assert_eq!(servers.len(), 1);
        assert_eq!(servers[0].protocol, "hysteria2");
        assert_eq!(servers[0].engine, "sing-box");
    }

    #[test]
    fn rejects_empty_input() {
        assert!(parse_subscription("  \n ").is_err());
    }
}
