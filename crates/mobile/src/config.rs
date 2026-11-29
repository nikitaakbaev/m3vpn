//! Builds the sing-box runtime config the Android client hands to its core.
//!
//! On Android the tun device is created by `VpnService`, so sing-box does not
//! set `auto_route`; routing and the per-app split are configured through the
//! service builder instead. The `tun` inbound still declares its addresses and
//! stack here.

use serde_json::{json, Value};

#[derive(Clone, Debug)]
pub struct TunOptions {
    pub interface_name: String,
    pub mtu: u32,
    /// A single-host /30 so the tun device owns a routable address.
    pub inet4_address: String,
    pub dns_server: String,
}

impl Default for TunOptions {
    fn default() -> Self {
        Self {
            interface_name: "tun0".to_string(),
            mtu: 1500,
            inet4_address: "10.0.0.2/30".to_string(),
            dns_server: "1.1.1.1".to_string(),
        }
    }
}

/// Wraps a sing-box proxy outbound into a complete TUN config.
pub fn build_tun_config(outbound: Value, options: &TunOptions) -> Value {
    let proxy_tag = outbound
        .get("tag")
        .and_then(Value::as_str)
        .unwrap_or("proxy")
        .to_string();
    json!({
        "log": { "level": "info", "timestamp": true },
        "dns": {
            "servers": [{
                "type": "udp",
                "tag": "remote",
                "server": options.dns_server,
                "detour": proxy_tag
            }],
            "final": "remote"
        },
        "inbounds": [{
            "type": "tun",
            "tag": "tun-in",
            "interface_name": options.interface_name,
            "mtu": options.mtu,
            "address": [options.inet4_address],
            "auto_route": false,
            "strict_route": false,
            "stack": "gvisor"
        }],
        "outbounds": [
            outbound,
            { "type": "direct", "tag": "direct" },
            { "type": "block", "tag": "block" }
        ],
        "route": {
            "final": proxy_tag,
            "auto_detect_interface": true,
            "default_mark": 0
        }
    })
}

/// Normalizes a `ParsedServer` config into a single sing-box outbound, ready
/// for `build_tun_config`. Sing-box-native protocols pass through untouched;
/// Xray-format outbounds are converted.
pub fn proxy_outbound(config: &Value) -> Result<Value, String> {
    let outbound = first_proxy_outbound(config)?;
    if is_singbox_format(&outbound) {
        normalize_tag(outbound)
    } else {
        let converted = crate::convert::xray_to_singbox(&outbound)
            .ok_or_else(|| "unsupported protocol".to_string())?;
        normalize_tag(converted)
    }
}

fn first_proxy_outbound(config: &Value) -> Result<Value, String> {
    let outbounds = config
        .get("outbounds")
        .and_then(Value::as_array)
        .ok_or_else(|| "config has no outbounds".to_string())?;
    outbounds
        .iter()
        .find(|outbound| {
            let kind = outbound
                .get("type")
                .or_else(|| outbound.get("protocol"))
                .and_then(Value::as_str)
                .unwrap_or_default();
            !matches!(
                kind,
                "direct" | "block" | "dns" | "selector" | "urltest" | "freedom" | "blackhole"
            )
        })
        .cloned()
        .ok_or_else(|| "config has no proxy outbound".to_string())
}

fn is_singbox_format(outbound: &Value) -> bool {
    // sing-box outbounds carry a `type`; Xray ones carry `protocol`.
    outbound.get("type").is_some()
}

/// Full pipeline for a single parsed server: extract the proxy outbound,
/// convert it to sing-box, and wrap it in a TUN config.
pub fn build_config_from_server(server_config: &Value) -> Result<Value, String> {
    let outbound = proxy_outbound(server_config)?;
    Ok(build_tun_config(outbound, &TunOptions::default()))
}

fn normalize_tag(mut outbound: Value) -> Result<Value, String> {
    if outbound.get("tag").and_then(Value::as_str).is_none() {
        outbound["tag"] = json!("proxy");
    }
    Ok(outbound)
}

#[cfg(test)]
mod tests {
    use super::{build_tun_config, proxy_outbound, TunOptions};
    use serde_json::json;

    #[test]
    fn wraps_a_proxy_outbound_into_a_tun_config() {
        let outbound = json!({
            "type": "hysteria2",
            "tag": "proxy",
            "server": "example.com",
            "server_port": 8443,
            "password": "pw",
            "tls": { "enabled": true, "server_name": "cdn.example.com" }
        });
        let config = build_tun_config(outbound, &TunOptions::default());
        assert_eq!(config["inbounds"][0]["type"], "tun");
        assert_eq!(config["inbounds"][0]["auto_route"], false);
        assert_eq!(config["route"]["final"], "proxy");
        assert_eq!(config["outbounds"][0]["type"], "hysteria2");
        assert!(config["outbounds"]
            .as_array()
            .unwrap()
            .iter()
            .any(|outbound| outbound["tag"] == "direct"));
    }

    #[test]
    fn extracts_and_converts_an_xray_proxy_outbound() {
        // The shape `m3vpn-parser` wraps for a vless server.
        let parsed = json!({
            "inbounds": [{ "type": "mixed", "listen": "127.0.0.1", "listen_port": 10808 }],
            "outbounds": [
                {
                    "tag": "proxy",
                    "protocol": "vless",
                    "settings": {
                        "vnext": [{
                            "address": "185.184.128.167",
                            "port": 443,
                            "users": [{ "id": "00000000-0000-0000-0000-000000000000", "encryption": "none" }]
                        }]
                    },
                    "streamSettings": { "network": "tcp", "security": "reality", "realitySettings": { "serverName": "sni", "publicKey": "pk", "shortId": "ab", "fingerprint": "chrome" } }
                },
                { "type": "direct", "tag": "direct" }
            ],
            "route": { "final": "proxy" }
        });
        let outbound = proxy_outbound(&parsed).expect("proxy outbound");
        assert_eq!(outbound["type"], "vless");
        assert_eq!(outbound["server"], "185.184.128.167");
        assert_eq!(outbound["tls"]["reality"]["public_key"], "pk");
    }

    #[test]
    fn passes_through_singbox_native_outbounds() {
        let parsed = json!({
            "outbounds": [
                { "type": "tuic", "tag": "proxy", "server": "t.example.com", "server_port": 8443, "uuid": "u", "password": "p" },
                { "type": "direct", "tag": "direct" }
            ]
        });
        let outbound = proxy_outbound(&parsed).expect("proxy outbound");
        assert_eq!(outbound["type"], "tuic");
    }
}
