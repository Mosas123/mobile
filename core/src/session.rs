use crate::error::{CoreError, Result};
use crate::http::Ctx;
use crate::json::*;
use crate::rt::{now_ms, now_s, run_ok};
use crate::store::JsonFile;
use serde::{Deserialize, Serialize};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::sync::oneshot;

const RENEW_MARGIN: i64 = 30 * 60;
pub const CHALLENGE_URL: &str = "https://monochrome.st/challenge";

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ChallengeState {
    Idle,
    Running,
    Interactive,
    Failed,
}

#[uniffi::export(with_foreign)]
pub trait ChallengeHandler: Send + Sync {
    fn on_challenge(&self, state: ChallengeState);
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct SessionData {
    #[serde(default)]
    pub session: String,
    #[serde(default)]
    pub expires: i64,
}

#[derive(uniffi::Object)]
pub struct Session {
    ctx: Arc<Ctx>,
    data: JsonFile<SessionData>,
    lock: tokio::sync::Mutex<()>,
    pending: Mutex<Option<oneshot::Sender<Option<String>>>>,
    last_failure: AtomicI64,
    challenge: Mutex<ChallengeState>,
    handler: Arc<dyn ChallengeHandler>,
}

impl Session {
    pub fn new(ctx: Arc<Ctx>, handler: Arc<dyn ChallengeHandler>) -> Self {
        let data = JsonFile::load(ctx.file("session.json"));
        Session {
            ctx,
            data,
            lock: tokio::sync::Mutex::new(()),
            pending: Mutex::new(None),
            last_failure: AtomicI64::new(0),
            challenge: Mutex::new(ChallengeState::Idle),
            handler,
        }
    }

    pub fn import(&self, session: String, expires: i64) {
        if self.data.read(|d| d.session.is_empty() && d.expires == 0) {
            self.data.set(SessionData { session, expires });
        }
    }

    fn set_challenge(&self, state: ChallengeState) {
        {
            let mut c = self.challenge.lock().unwrap();
            if *c == state {
                return;
            }
            *c = state;
        }
        self.handler.on_challenge(state);
    }

    pub async fn ensure_inner(&self, quiet: bool) -> String {
        if !self.ctx.is_default_root() {
            return String::new();
        }
        if self.fresh() {
            return self.current();
        }
        if now_ms() - self.last_failure.load(Ordering::Relaxed) < 15_000 {
            return self.current();
        }
        let _guard = self.lock.lock().await;
        if self.fresh() {
            return self.current();
        }
        let (tx, rx) = oneshot::channel();
        *self.pending.lock().unwrap() = Some(tx);
        self.set_challenge(ChallengeState::Running);
        let token = tokio::time::timeout(Duration::from_secs(90), rx).await.ok().and_then(Result::ok).flatten();
        *self.pending.lock().unwrap() = None;
        match token {
            None => {
                if !quiet {
                    self.last_failure.store(now_ms(), Ordering::Relaxed);
                }
                self.set_challenge(if quiet { ChallengeState::Idle } else { ChallengeState::Failed });
            }
            Some(t) => {
                self.set_challenge(ChallengeState::Idle);
                if self.exchange(&t).await.is_err() {
                    self.last_failure.store(now_ms(), Ordering::Relaxed);
                }
            }
        }
        self.current()
    }

    async fn exchange(&self, token: &str) -> Result<()> {
        let body = serde_json::json!({ "token": token }).to_string();
        let res = self
            .ctx
            .http
            .post(format!("{}/session", self.ctx.root()))
            .header("Content-Type", "application/json; charset=utf-8")
            .body(body)
            .send()
            .await?;
        let code = res.status().as_u16();
        if !res.status().is_success() {
            return Err(CoreError::api(code, format!("Session request failed ({code})")));
        }
        let v: serde_json::Value = serde_json::from_str(&res.text().await?)?;
        let o = v.as_object().ok_or_else(|| CoreError::Malformed("Malformed response".into()))?;
        let s = content_of(o, "session").unwrap_or_default();
        let exp = if s.is_empty() { now_s() + RENEW_MARGIN + 600 } else { long_of(o, "expires").unwrap_or(0) };
        self.data.set(SessionData { session: s, expires: exp });
        Ok(())
    }

    fn fresh(&self) -> bool {
        self.data.read(|d| d.expires - RENEW_MARGIN > now_s())
    }
}

#[uniffi::export]
impl Session {
    pub async fn ensure(self: Arc<Self>, quiet: bool) -> String {
        run_ok(async move { self.ensure_inner(quiet).await }).await
    }

    pub fn current(&self) -> String {
        self.data.read(|d| d.session.clone())
    }

    pub fn is_fresh(&self) -> bool {
        self.fresh()
    }

    pub fn challenge(&self) -> ChallengeState {
        *self.challenge.lock().unwrap()
    }

    pub fn invalidate(&self) {
        self.data.set(SessionData::default());
    }

    pub fn on_challenge_state(&self, interactive: bool) {
        if self.pending.lock().unwrap().is_some() {
            self.set_challenge(if interactive { ChallengeState::Interactive } else { ChallengeState::Running });
        }
    }

    pub fn on_token(&self, token: String) {
        if let Some(tx) = self.pending.lock().unwrap().take() {
            let _ = tx.send(Some(token));
        }
    }

    pub fn on_challenge_error(&self) {
        if let Some(tx) = self.pending.lock().unwrap().take() {
            let _ = tx.send(None);
        }
    }

    pub fn dismiss_failure(&self) {
        if self.challenge() == ChallengeState::Failed {
            self.set_challenge(ChallengeState::Idle);
        }
    }

    pub fn retry(&self) {
        self.last_failure.store(0, Ordering::Relaxed);
        self.set_challenge(ChallengeState::Idle);
    }

    pub fn challenge_url(&self) -> String {
        CHALLENGE_URL.into()
    }
}
