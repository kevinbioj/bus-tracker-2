use std::sync::atomic::{AtomicUsize, Ordering};

static SCOPE_WIDTH: AtomicUsize = AtomicUsize::new(8);

pub fn align_scopes(scopes: &[&str]) {
    let width = scopes.iter().map(|scope| scope.len()).max().unwrap_or(0).max("provider".len());
    SCOPE_WIDTH.store(width, Ordering::Relaxed);
}

fn line(level: &str, scope: &str, message: &str, error: Option<&anyhow::Error>) -> String {
    let width = SCOPE_WIDTH.load(Ordering::Relaxed);
    let timestamp = format!("{:.3}", jiff::Timestamp::now());
    match error {
        Some(error) => format!("{timestamp} {level:<5} [{scope:<width$}] {message}: {error:#}"),
        None => format!("{timestamp} {level:<5} [{scope:<width$}] {message}"),
    }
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

    pub fn error(&self, message: &str, error: &anyhow::Error) {
        eprintln!("{}", line("ERROR", &self.scope, message, Some(error)));
    }
}

pub fn provider() -> Logger {
    Logger::new("provider")
}
