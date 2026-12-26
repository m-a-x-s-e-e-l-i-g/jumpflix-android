// SPDX-License-Identifier: GPL-3.0-only
// Only the opt-in flag lives on disk. A guest launch never prompts to unlock a keychain.
use crate::api::{Result, EXPIRED};
use keyring::{Entry, Error};
use std::path::PathBuf;

const LOCKED: &str = "Could not open the system keychain. Unlock it and retry, or sign in again.";
const SAVE: &str = "Could not save your session. You will need to sign in next time.";
const REMOVE: &str = "Could not remove the saved sign-in. Unlock your keychain and retry.";

pub struct Vault {
    flag: Option<PathBuf>,
    entry: Option<Entry>,
}

impl Default for Vault {
    fn default() -> Self {
        #[cfg(not(test))]
        let (flag, entry) = (
            dirs::data_local_dir().map(|dir| dir.join("jumpflix-rust/remember-v1")),
            Entry::new("tv.jumpflix.desktop.rust", "refresh-v1").ok(),
        );
        #[cfg(test)]
        let (flag, entry) = (
            Some(std::env::temp_dir().join(format!("jumpflix-test-{}", crate::oauth::random()))),
            Some(Entry::new_with_credential(Box::<
                keyring::mock::MockCredential,
            >::default())),
        );
        Self { flag, entry }
    }
}

impl Vault {
    pub fn read(&self) -> Result<Option<(String, String)>> {
        let Some(flag) = &self.flag else {
            return Ok(None);
        };
        if !flag.try_exists().map_err(|_| LOCKED)? {
            return Ok(None);
        }
        match self.entry.as_ref().ok_or(LOCKED)?.get_password() {
            Ok(raw) => serde_json::from_str::<(String, String)>(&raw)
                .ok()
                .filter(|(id, token)| !id.is_empty() && !token.is_empty())
                .map(Some)
                .ok_or(EXPIRED),
            Err(Error::NoEntry) => Ok(None),
            Err(_) => Err(LOCKED),
        }
    }

    pub fn save(&self, owner: &str, refresh: &str) -> Result<()> {
        let flag = self.flag.as_ref().ok_or(SAVE)?;
        std::fs::create_dir_all(flag.parent().ok_or(SAVE)?).map_err(|_| SAVE)?;
        let secret = serde_json::to_string(&(owner, refresh)).map_err(|_| SAVE)?;
        let entry = self.entry.as_ref().ok_or(SAVE)?;
        entry.set_password(&secret).map_err(|_| SAVE)?;
        if std::fs::write(flag, b"1").is_err() {
            let _ = entry.delete_credential();
            return Err(SAVE);
        }
        Ok(())
    }

    pub fn clear(&self) -> Result<()> {
        let Some(flag) = &self.flag else {
            return Ok(());
        };
        match std::fs::remove_file(flag) {
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(()),
            Err(_) => return Err(REMOVE),
            Ok(()) => {}
        }
        match self.entry.as_ref().ok_or(REMOVE)?.delete_credential() {
            Ok(()) | Err(Error::NoEntry) => Ok(()),
            Err(_) => Err(REMOVE),
        }
    }
}

#[test]
#[ignore = "uses a disposable entry in the local system keychain"]
fn system_keychain_round_trip() {
    let name = format!("jumpflix-test-{}", crate::oauth::random());
    let open = || Vault {
        entry: Some(Entry::new("tv.jumpflix.desktop.test", &name).unwrap()),
        flag: Some(std::env::temp_dir().join(&name)),
    };
    open().save("fixture", "dummy").unwrap();
    let result = open().read();
    open().clear().unwrap();
    assert_eq!(result.unwrap(), Some(("fixture".into(), "dummy".into())));
    assert!(matches!(
        open().entry.unwrap().get_password(),
        Err(Error::NoEntry)
    ));
}
