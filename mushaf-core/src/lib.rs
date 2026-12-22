//! mushaf-core — the mushaf data and logic, with no UI and no Android in it.
//!
//! Every front end (the Kotlin app, the probe, tests) talks to it through one
//! function: `api::handle_api(&store, method, path, body) -> (status, bytes)`.
//! Same contract as sho-core, so a JNI wrapper can call it directly.

pub mod api;
pub mod boxes;
pub mod hijri;
pub mod imsakiya;
pub mod prayers;
pub mod tasmee;
pub mod store;

pub use store::Store;

pub const VERSION: &str = env!("CARGO_PKG_VERSION");
pub const CORE: &str = "mushaf-core";
