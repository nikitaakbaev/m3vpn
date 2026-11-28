//! Shared mobile core for the m3vpn Android client.
//!
//! The desktop app runs Xray + sing-box behind a local SOCKS proxy, with the
//! TUN device managed by a privileged helper. Android has no such helper:
//! `VpnService` owns the tun device and the proxy core runs in-process or as a
//! child process. This crate therefore exposes subscription parsing and
//! sing-box config generation that the Android app drives through JNI.

pub mod config;
pub mod convert;
pub mod jni;
pub mod parse;

pub const VERSION: &str = env!("CARGO_PKG_VERSION");
