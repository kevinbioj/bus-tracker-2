use std::time::Duration;

use anyhow::Result;
use redis::aio::{ConnectionManager, ConnectionManagerConfig};

pub fn client() -> Result<redis::Client> {
    let url = match std::env::var("REDIS_SOCK") {
        Ok(path) if !path.is_empty() => format!("redis+unix://{path}"),
        _ => std::env::var("REDIS_URL").unwrap_or_else(|_| "redis://127.0.0.1:6379".to_owned()),
    };
    let mut info = redis::IntoConnectionInfo::into_connection_info(url.as_str())?;
    let username = std::env::var("REDIS_USERNAME").ok().filter(|value| !value.is_empty());
    let password = std::env::var("REDIS_PASSWORD").ok().filter(|value| !value.is_empty());
    if username.is_some() || password.is_some() {
        let mut settings = info.redis_settings().clone();
        if let Some(username) = username {
            settings = settings.set_username(username);
        }
        if let Some(password) = password {
            settings = settings.set_password(password);
        }
        info = info.set_redis_settings(settings);
    }
    Ok(redis::Client::open(info)?)
}

pub async fn manager(client: &redis::Client) -> Result<ConnectionManager> {
    let config = ConnectionManagerConfig::new()
        .set_max_delay(Duration::from_millis(5_000))
        .set_connection_timeout(Some(Duration::from_secs(10)))
        .set_response_timeout(Some(Duration::from_secs(30)));
    Ok(client.get_connection_manager_with_config(config).await?)
}
