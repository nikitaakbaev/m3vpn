use regex::Regex;
use std::sync::OnceLock;

struct Patterns {
    credentials: Regex,
    bearer: Regex,
    url_userinfo: Regex,
    url_path: Regex,
    uuid: Regex,
    long_token: Regex,
}

fn patterns() -> &'static Patterns {
    static PATTERNS: OnceLock<Patterns> = OnceLock::new();
    PATTERNS.get_or_init(|| Patterns {
        credentials: Regex::new(
            r"(?i)\b(token|secret|password|passwd|api[_-]?key|authorization|bearer|sub(?:scription)?[_-]?url)\b(\s*[=:]\s*|\s+)([^\s,;]+)",
        )
        .expect("credential regex"),
        bearer: Regex::new(r"(?i)\b(bearer)\s+[A-Za-z0-9._~+/=-]+").expect("bearer regex"),
        url_userinfo: Regex::new(r"(?i)\b([a-z][a-z0-9+.-]*://)[^/\s@]+@")
            .expect("url userinfo regex"),
        url_path: Regex::new(r"(?i)\b(https?://[^/\s?#]+)(?:/[^\s]*)?").expect("url regex"),
        uuid: Regex::new(
            r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b",
        )
        .expect("uuid regex"),
        long_token: Regex::new(r"\b[A-Za-z0-9+/_=-]{32,}\b").expect("long token regex"),
    })
}

/// Remove credentials, subscription tokens, UUIDs and long opaque keys before
/// a line is written to the log or copied into a diagnostics report.
pub fn text(input: &str) -> String {
    let patterns = patterns();
    let mut output = patterns
        .bearer
        .replace_all(input, "$1 <redacted>")
        .into_owned();
    output = patterns
        .credentials
        .replace_all(&output, "$1$2<redacted>")
        .into_owned();
    output = patterns
        .url_userinfo
        .replace_all(&output, "$1<redacted>@")
        .into_owned();
    output = patterns
        .url_path
        .replace_all(&output, "$1/<redacted>")
        .into_owned();
    output = patterns.uuid.replace_all(&output, "<uuid>").into_owned();
    patterns
        .long_token
        .replace_all(&output, "<redacted>")
        .into_owned()
}

#[cfg(test)]
mod tests {
    use super::text;

    #[test]
    fn redacts_credentials_and_urls() {
        let input = "GET https://user:pass@example.com/sub/abc123?token=supersecret\n\
                     uuid=0f8fad5b-d9cb-469f-a165-70867728950e\n\
                     Authorization: Bearer abcdefghijklmnopqrstuvwxyz012345\n\
                     authorization: Bearer shorttoken";
        let output = text(input);
        assert!(!output.contains("user:pass"));
        assert!(!output.contains("supersecret"));
        assert!(!output.contains("0f8fad5b-d9cb-469f-a165-70867728950e"));
        assert!(!output.contains("abcdefghijklmnopqrstuvwxyz012345"));
        assert!(!output.contains("shorttoken"));
        assert!(output.contains("<redacted>"));
        assert!(output.contains("<uuid>"));
    }

    #[test]
    fn keeps_plain_diagnostics() {
        let input = "m3vpn starting version=\"1.0.0\" port=10810";
        assert_eq!(text(input), input);
    }
}
