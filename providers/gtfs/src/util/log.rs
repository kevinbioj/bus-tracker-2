use std::sync::atomic::{AtomicUsize, Ordering};

static SCOPE_WIDTH: AtomicUsize = AtomicUsize::new(8);

pub fn align_scopes(scopes: &[&str]) {
    let width = scopes.iter().map(|scope| scope.len()).max().unwrap_or(0).max("provider".len());
    SCOPE_WIDTH.store(width, Ordering::Relaxed);
}

fn line(level: &str, scope: &str, message: &str, error: Option<&dyn std::fmt::Display>) -> String {
    let width = SCOPE_WIDTH.load(Ordering::Relaxed);
    let timestamp = real_iso_now();
    match error {
        Some(error) => format!("{timestamp} {level:<5} [{scope:<width$}] {message}: {error}"),
        None => format!("{timestamp} {level:<5} [{scope:<width$}] {message}"),
    }
}

fn real_iso_now() -> String {
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|duration| duration.as_millis() as i64)
        .unwrap_or_default();
    let base = crate::util::time::fast_format_iso(now, 0);
    format!("{}.{:03}Z", &base[..base.len() - 6], now.rem_euclid(1000))
}

#[derive(Clone)]
pub struct Logger {
    scope: String,
}

impl Logger {
    pub fn new(scope: &str) -> Logger {
        Logger { scope: scope.to_owned() }
    }

    pub fn info(&self, message: &str) {
        println!("{}", line("INFO", &self.scope, message, None));
    }

    pub fn warn(&self, message: &str, error: Option<&dyn std::fmt::Display>) {
        eprintln!("{}", line("WARN", &self.scope, message, error));
    }

    pub fn error(&self, message: &str, error: Option<&dyn std::fmt::Display>) {
        eprintln!("{}", line("ERROR", &self.scope, message, error));
    }
}

pub fn provider() -> Logger {
    Logger::new("provider")
}
