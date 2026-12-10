use crate::account::{AccountState, AuthEvent};
use crate::downloads::{DownloadProgress, DownloadsState};
use crate::home::HomeState;
use crate::library::LibraryState;
use crate::playlists::PlaylistsState;
use crate::sync::SyncStatus;

#[uniffi::export(with_foreign)]
pub trait SecureStorage: Send + Sync {
    fn read(&self, key: String) -> Option<String>;
    fn write(&self, key: String, value: Option<String>);
}

#[uniffi::export(with_foreign)]
pub trait CoreListener: Send + Sync {
    fn on_library(&self, state: LibraryState, revision: u64);
    fn on_playlists(&self, state: PlaylistsState, revision: u64);
    fn on_account(&self, state: AccountState);
    fn on_account_message(&self, message: String);
    fn on_sync_status(&self, status: SyncStatus);
    fn on_api_root(&self, root: String);
    fn on_home(&self, state: HomeState);
    fn on_auth_event(&self, event: AuthEvent);
    fn on_downloads(&self, state: DownloadsState, revision: u64);
    fn on_download_progress(&self, progress: DownloadProgress);
}
