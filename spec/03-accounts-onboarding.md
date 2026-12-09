# Accounts, onboarding and the API key

## Profiles
- Each saved API key is a **profile**, labelled by its TorBox account's `email` from `user/me` and identified by the account's `id` (UNVERIFIED fields, `02-torbox-api.md`).
- A dropdown in the top app bar switches profiles. Each profile has its own cached library, marks and queue. Partial downloads on disk stay where they are, and the interrupted-download scan matches them against the active profile's library.
- Adding a key that belongs to an account already saved replaces that profile's key and keeps its cache and queue.
- If a key is saved offline, its profile is labelled "Unchecked key (…last 4)" until the first successful `user/me`.
- Switching profiles is blocked while a download runs: the app says why and offers to stop the download first.

## First run
Shown only when no profile exists. Each step can be revisited from Settings.
1. **Welcome.** One screen: what TBxDM does, and a note that browsing and queue editing work offline.
2. **API key.** A masked field with a show/hide toggle and a Paste button. A line says where TorBox shows the key (account settings; exact URL UNVERIFIED). **Check & save** calls `user/me`:
   - Success saves the profile under its email and continues.
   - A 401 says "TorBox rejected this key" and keeps the field.
   - Offline: **Save without checking**, with a note that the key is checked on the first refresh.
3. **Storage access and download folder.** Grant storage access (`09-storage.md`), then confirm `Download/torbox` on internal storage or pick another with the default-folder chooser (each storage's `Download/torbox`, or Choose folder…, D-069), showing the free space. It can be changed later in ⋮ → Download location.
After the last step the library screen opens and runs the first refresh with its usual progress bar ("Refreshing library… page i, N torrents"). Offline, it says "No cached library yet. Refresh when online."

## Key storage
- An AES-256-GCM key is generated in Android Keystore. It is non-exportable, and hardware-backed where the chip supports it.
- Each API key is encrypted with it. Only the ciphertext and its IV are stored, in DataStore. That file is excluded from cloud backup and device transfer (`allowBackup="false"` plus data-extraction rules).
- The plaintext key is held in memory only while needed and is never logged.
- `EncryptedSharedPreferences` is not used, because androidx security-crypto is deprecated.

## Settings → TorBox accounts
- A list of profiles: email, "key …last 4", plan, last successful check (shown in local time).
- Per profile: **Replace key** (same screen as onboarding), **Test key**, **Remove** (asks first, then clears the key, cache and queue of that profile).
- **Add account** runs the key step of onboarding.
- Anywhere in the app, a 401 shows a persistent banner, "API key rejected, open Settings", and pauses downloads.
