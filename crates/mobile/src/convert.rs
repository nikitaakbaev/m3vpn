//! Converts Xray-format proxy outbounds (the shape `m3vpn-parser` emits for
//! vless/vmess/trojan/shadowsocks/socks/http) into sing-box outbounds.
//!
//! The Android client runs a single sing-box core, so every server — including
//! those originally described in Xray's `protocol`/`settings`/`streamSettings`
//! dialect — must be re-expressed in sing-box terms before connect.

use serde_json::{json, Map, Value};

/// Converts a Xray-format outbound into a sing-box outbound, or returns `None`
/// for a protocol the converter does not know how to translate.
pub fn xray_to_singbox(outbound: &Value) -> Option<Value> {
    let protocol = outbound.get("protocol")?.as_str()?;
    let tag = outbound
        .get("tag")
        .and_then(Value::as_str)
        .unwrap_or("proxy")
        .to_string();
    let settings = outbound.get("settings")?;
    let stream = outbound.get("streamSettings");

    let mut converted = match protocol {
        "vless" => convert_vless(&tag, settings)?,
        "vmess" => convert_vmess(&tag, settings)?,
        "trojan" => convert_trojan(&tag, settings)?,
        "shadowsocks" => convert_shadowsocks(&tag, settings)?,
        "socks" => convert_socks(&tag, settings)?,
        "http" => convert_http(&tag, settings)?,
        _ => return None,
    };

    if let Some(stream) = stream {
        apply_transport(&mut converted, stream);
    }

    Some(converted)
}

fn endpoint(settings: &Value) -> Option<(&str, u16)> {
    // vless/vmess: settings.vnext[0]
    if let Some(vnext) = settings.get("vnext").and_then(Value::as_array) {
        let first = vnext.first()?;
        let address = first.get("address")?.as_str()?;
        let port = first.get("port")?.as_u64()? as u16;
        return Some((address, port));
    }
    // trojan/ss/socks/http: settings.servers[0]
    if let Some(servers) = settings.get("servers").and_then(Value::as_array) {
        let first = servers.first()?;
        let address = first.get("address")?.as_str()?;
        let port = first.get("port")?.as_u64()? as u16;
        return Some((address, port));
    }
    None
}

fn convert_vless(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let user = settings
        .get("vnext")?
        .as_array()?
        .first()?
        .get("users")?
        .as_array()?
        .first()?;
    let uuid = user.get("id")?.as_str()?.to_string();
    let flow = user.get("flow").and_then(Value::as_str).unwrap_or_default();
    let mut outbound = json!({
        "type": "vless",
        "tag": tag,
        "server": address,
        "server_port": port,
        "uuid": uuid,
        "packet_encoding": "xudp"
    });
    if !flow.is_empty() {
        outbound["flow"] = json!(flow);
    }
    Some(outbound)
}

fn convert_vmess(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let user = settings
        .get("vnext")?
        .as_array()?
        .first()?
        .get("users")?
        .as_array()?
        .first()?;
    let uuid = user.get("id")?.as_str()?.to_string();
    let security = user
        .get("security")
        .and_then(Value::as_str)
        .unwrap_or("auto");
    let alter_id = user.get("alterId").and_then(Value::as_u64).unwrap_or(0);
    Some(json!({
        "type": "vmess",
        "tag": tag,
        "server": address,
        "server_port": port,
        "uuid": uuid,
        "security": security,
        "alter_id": alter_id
    }))
}

fn convert_trojan(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let server = settings.get("servers")?.as_array()?.first()?;
    let password = server.get("password")?.as_str()?.to_string();
    Some(json!({
        "type": "trojan",
        "tag": tag,
        "server": address,
        "server_port": port,
        "password": password
    }))
}

fn convert_shadowsocks(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let server = settings.get("servers")?.as_array()?.first()?;
    let method = server.get("method")?.as_str()?.to_string();
    let password = server.get("password")?.as_str()?.to_string();
    Some(json!({
        "type": "shadowsocks",
        "tag": tag,
        "server": address,
        "server_port": port,
        "method": method,
        "password": password
    }))
}

fn convert_socks(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let server = settings.get("servers")?.as_array()?.first()?;
    let mut outbound = json!({
        "type": "socks",
        "tag": tag,
        "server": address,
        "server_port": port,
        "version": "5"
    });
    if let Some(users) = server.get("users").and_then(Value::as_array) {
        if let Some(user) = users.first() {
            outbound["username"] =
                json!(user.get("user").and_then(Value::as_str).unwrap_or_default());
            outbound["password"] =
                json!(user.get("pass").and_then(Value::as_str).unwrap_or_default());
        }
    }
    Some(outbound)
}

fn convert_http(tag: &str, settings: &Value) -> Option<Value> {
    let (address, port) = endpoint(settings)?;
    let server = settings.get("servers")?.as_array()?.first()?;
    let mut outbound = json!({
        "type": "http",
        "tag": tag,
        "server": address,
        "server_port": port
    });
    if let Some(users) = server.get("users").and_then(Value::as_array) {
        if let Some(user) = users.first() {
            outbound["username"] =
                json!(user.get("user").and_then(Value::as_str).unwrap_or_default());
            outbound["password"] =
                json!(user.get("pass").and_then(Value::as_str).unwrap_or_default());
        }
    }
    Some(outbound)
}

fn apply_transport(outbound: &mut Value, stream: &Value) {
    let network = stream
        .get("network")
        .and_then(Value::as_str)
        .unwrap_or("tcp");

    let mut transport: Option<Map<String, Value>> = match network {
        "ws" => {
            let ws = stream
                .get("wsSettings")
                .cloned()
                .unwrap_or_else(|| json!({}));
            let path = ws.get("path").and_then(Value::as_str).unwrap_or("/");
            let host = ws
                .pointer("/headers/Host")
                .and_then(Value::as_str)
                .unwrap_or_default();
            Some(map(json!({
                "type": "ws",
                "path": path,
                "headers": { "Host": host }
            })))
        }
        "grpc" => {
            let grpc = stream
                .get("grpcSettings")
                .cloned()
                .unwrap_or_else(|| json!({}));
            let service = grpc
                .get("serviceName")
                .and_then(Value::as_str)
                .unwrap_or_default();
            Some(map(json!({
                "type": "grpc",
                "service_name": service
            })))
        }
        "http" | "h2" => {
            let http = stream
                .get("httpSettings")
                .cloned()
                .unwrap_or_else(|| json!({}));
            let host = http
                .get("host")
                .and_then(Value::as_array)
                .and_then(|hosts| hosts.first())
                .and_then(Value::as_str)
                .unwrap_or_default();
            let path = http.get("path").and_then(Value::as_str).unwrap_or("/");
            Some(map(json!({
                "type": "http",
                "host": [host],
                "path": path
            })))
        }
        _ => None,
    };

    // Xray `tcp` with an HTTP header is sing-box's `http` transport.
    if transport.is_none() && network == "tcp" {
        if let Some(tcp) = stream.get("tcpSettings") {
            if tcp.pointer("/header/type").and_then(Value::as_str) == Some("http") {
                let host = tcp
                    .pointer("/header/request/headers/Host/0")
                    .and_then(Value::as_str)
                    .unwrap_or_default();
                let path = tcp
                    .pointer("/header/request/path/0")
                    .and_then(Value::as_str)
                    .unwrap_or("/");
                transport = Some(map(json!({
                    "type": "http",
                    "host": [host],
                    "path": path
                })));
            }
        }
    }

    if let Some(transport) = transport {
        outbound["transport"] = Value::Object(transport);
    }

    apply_tls(outbound, stream);
}

fn apply_tls(outbound: &mut Value, stream: &Value) {
    let security = stream
        .get("security")
        .and_then(Value::as_str)
        .unwrap_or("none");
    match security {
        "tls" => {
            let tls = stream
                .get("tlsSettings")
                .cloned()
                .unwrap_or_else(|| json!({}));
            let server_name = tls.get("serverName").and_then(Value::as_str).unwrap_or("");
            let mut out = json!({
                "enabled": true,
                "server_name": server_name,
                "insecure": tls.get("allowInsecure").and_then(Value::as_bool).unwrap_or(false)
            });
            if let Some(alpn) = tls.get("alpn").cloned() {
                out["alpn"] = alpn;
            }
            if let Some(fp) = tls.get("fingerprint").and_then(Value::as_str) {
                out["utls"] = json!({ "enabled": true, "fingerprint": fp });
            }
            outbound["tls"] = out;
        }
        "reality" => {
            let reality = stream
                .get("realitySettings")
                .cloned()
                .unwrap_or_else(|| json!({}));
            let server_name = reality
                .get("serverName")
                .and_then(Value::as_str)
                .unwrap_or("");
            let public_key = reality
                .get("publicKey")
                .and_then(Value::as_str)
                .unwrap_or("");
            let short_id = reality.get("shortId").and_then(Value::as_str).unwrap_or("");
            let fingerprint = reality
                .get("fingerprint")
                .and_then(Value::as_str)
                .unwrap_or("chrome");
            outbound["tls"] = json!({
                "enabled": true,
                "server_name": server_name,
                "utls": { "enabled": true, "fingerprint": fingerprint },
                "reality": { "enabled": true, "public_key": public_key, "short_id": short_id }
            });
        }
        _ => {}
    }
}

fn map(value: Value) -> Map<String, Value> {
    value.as_object().cloned().unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::xray_to_singbox;
    use serde_json::json;

    #[test]
    fn converts_vless_reality_over_ws() {
        let xray = json!({
            "tag": "proxy",
            "protocol": "vless",
            "settings": {
                "vnext": [{
                    "address": "185.184.128.167",
                    "port": 443,
                    "users": [{ "id": "00000000-0000-0000-0000-000000000000", "encryption": "none", "flow": "xtls-rprx-vision" }]
                }]
            },
            "streamSettings": {
                "network": "ws",
                "security": "reality",
                "realitySettings": { "serverName": "cdn.example.com", "publicKey": "PKEY", "shortId": "abcd", "fingerprint": "chrome" },
                "wsSettings": { "path": "/ws", "headers": { "Host": "cdn.example.com" } }
            }
        });
        let sb = xray_to_singbox(&xray).expect("convert");
        assert_eq!(sb["type"], "vless");
        assert_eq!(sb["server"], "185.184.128.167");
        assert_eq!(sb["uuid"], "00000000-0000-0000-0000-000000000000");
        assert_eq!(sb["flow"], "xtls-rprx-vision");
        assert_eq!(sb["transport"]["type"], "ws");
        assert_eq!(sb["transport"]["headers"]["Host"], "cdn.example.com");
        assert_eq!(sb["tls"]["reality"]["public_key"], "PKEY");
        assert_eq!(sb["tls"]["reality"]["short_id"], "abcd");
    }

    #[test]
    fn converts_trojan_over_tls() {
        let xray = json!({
            "tag": "proxy",
            "protocol": "trojan",
            "settings": { "servers": [{ "address": "tro.example.com", "port": 443, "password": "p4ss" }] },
            "streamSettings": { "network": "tcp", "security": "tls", "tlsSettings": { "serverName": "tro.example.com", "fingerprint": "chrome" } }
        });
        let sb = xray_to_singbox(&xray).expect("convert");
        assert_eq!(sb["type"], "trojan");
        assert_eq!(sb["password"], "p4ss");
        assert_eq!(sb["tls"]["enabled"], true);
        assert_eq!(sb["tls"]["utls"]["fingerprint"], "chrome");
        assert!(sb.get("transport").is_none());
    }

    #[test]
    fn converts_shadowsocks() {
        let xray = json!({
            "tag": "proxy",
            "protocol": "shadowsocks",
            "settings": { "servers": [{ "address": "ss.example.com", "port": 8388, "method": "aes-256-gcm", "password": "pw" }] }
        });
        let sb = xray_to_singbox(&xray).expect("convert");
        assert_eq!(sb["type"], "shadowsocks");
        assert_eq!(sb["method"], "aes-256-gcm");
        assert_eq!(sb["password"], "pw");
    }
}
