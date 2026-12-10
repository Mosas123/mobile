use crate::error::{CoreError, Result};
use std::future::Future;
use std::sync::OnceLock;
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::runtime::Runtime;
use tokio::task::JoinHandle;

pub fn rt() -> &'static Runtime {
    static RT: OnceLock<Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .thread_name("mono-core")
            .enable_all()
            .build()
            .expect("tokio runtime")
    })
}

struct AbortOnDrop<T>(JoinHandle<T>);

impl<T> Drop for AbortOnDrop<T> {
    fn drop(&mut self) {
        self.0.abort();
    }
}

pub async fn run<T, F>(f: F) -> Result<T>
where
    T: Send + 'static,
    F: Future<Output = Result<T>> + Send + 'static,
{
    let mut guard = AbortOnDrop(rt().spawn(f));
    match (&mut guard.0).await {
        Ok(r) => r,
        Err(e) => Err(CoreError::Internal(e.to_string())),
    }
}

pub async fn run_ok<T, F>(f: F) -> T
where
    T: Send + Default + 'static,
    F: Future<Output = T> + Send + 'static,
{
    let mut guard = AbortOnDrop(rt().spawn(f));
    (&mut guard.0).await.unwrap_or_default()
}

pub fn spawn<F>(f: F) -> JoinHandle<F::Output>
where
    F: Future + Send + 'static,
    F::Output: Send + 'static,
{
    rt().spawn(f)
}

pub fn now_ms() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}

pub fn now_s() -> i64 {
    now_ms() / 1000
}
