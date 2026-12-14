# Private jobs and jobs from a device's own account

Decided 2026-12-10 (D-082, D-083); built in 0.7.14 (D-122) with the light encryption the user chose on 2026-12-13. A device paired to a host (`18-sessions.md`) as a Guest or Owner can queue files from its **own** TorBox account onto the host's storage. As a **private job**, nobody on the host sees what they are. Example: two people each save shows from their own accounts to the SD card in a shared phone, and later move them off.

## Adding (D-122)
- In this device's own Library, select files, then ⋮ → **Queue on another device…**: pick a paired host and **Private** (on by default), then **Queue**. The dialog shows each step ("Getting download links 3/12", "Connecting to Phone", "Sending 12 file(s) to Phone") and the host's answer.
- This device asks TorBox for each file's link itself and sends only the links (`guestAdd`, protocol 5). The API key never leaves it. If one link fails, nothing is sent.
- It connects to the host for the send: through the open session if that host is open, else a short connection that closes afterwards. A host that isn't paired yet, a Viewer role, or a host before 0.7.14 is refused with the reason.
- This device remembers what it sent, in `files/remote/sent-jobs.json` (app-private, never backed up): host, torrent and file ids, the name as shown here, size, private, and the account that resolves its links. Entries go when the host's queue no longer has them.
- The host refuses jobs whose ids it already queues for someone else, and links that aren't `https://`.

## What each side sees
- **The host and other Owners and Viewers:** a private job shows as "Private · <device>", with its size, progress and time left. No name, path, torrent or account. The host can still pause, reorder or remove it (it is the host's storage). A job that isn't private shows its name.
- **Guests** see every job that isn't theirs as "Added by <device>" (D-120).
- **The device that added it:** its own jobs on the host show their real names, private ones marked 🔒, because the session's copy of the queue takes them from `sent-jobs.json` as it arrives.
- What only the host keeps for these jobs (the link, the sealed data key, the blob's name and trailer; the `guest` column) never leaves it: not in sync, the queue backup, logs or Diagnostics. Other devices' jobs are left out of the queue backup and the reconcile scan, and never go into Saved. History records the path the host has ("Private · <device>" for a private job).
- Sizes and times are visible; they are not padded (storage is scarce).

## Links (D-082, D-122)
- A link is used for 2.5 hours after it arrives (TorBox's last about 3, UNVERIFIED).
- When a job's turn comes with an older link, the host asks the device that added it (`need`, protocol 5) if it is attached, and waits up to 45 s for its answer (`links`). That device resolves the links with its own key.
- If the device isn't attached, the job stays queued with "Waiting for <device> to attach (its link expired)" and the run moves on, so it never blocks anyone. A run with only such jobs left ends with "N job(s) wait for the device that added them".
- When a device attaches, the host asks it for fresh links of its next 5 jobs whose links expired. If any of them was waiting and the run isn't going (and wasn't paused), downloads start.
- **Lend key until done** (D-082) is not built; link mode is the only mode.

## Where the files go
- A job that isn't private: `<default download folder>/Guests/<device>/<torrent>/<path>`. No destination rules or sorting folders (those are the host's own library).
- A private job: `<default download folder>/Private/<device>/<device>-<UTC date>-<random>.tbx`, where device is the adding device's name when it added the job. One blob per file.

## The blob (D-122)
Light by the user's choice: it hides what a file is from people using the host, costs almost nothing while downloading, and unpacks in place. It does not stop a determined attacker.
- The host writes the file's own bytes at their own offsets, so resume works as for any download. The first **4 MiB** and the last **1 MiB** (the whole file when smaller than 5 MiB) are encrypted with AES-256-CTR as they arrive; the middle stays plain. That covers container headers and the index at the end of MP4 and MKV files.
- When the bytes are complete, the host appends the **trailer**: the manifest (torrent name, path, torrent and file ids, size, account, when added) encrypted with AES-256-GCM, then the 16-byte file id, the manifest's length, the file size, and `TBXPRIV1`. A file with its trailer is finished; one without is still downloading or was cut off.
- **Keys:** the adding person's bundle key (below) derives two keys per file id with HMAC-SHA256: the **data key**, sent to the host, which seals it with its own Keystore key at once and uses it only to encrypt the ends; and the **manifest key**, which never leaves the adding device: that device builds the trailer itself and the host only appends it. So the host can't read the names even while it holds a data key.
- Replaces age (D-082): no library is needed, and the light scheme is the user's choice.

## Unpacking (D-122)
- **Remote access → Private files → Find private files** looks in each mounted storage's `Download/torbox/Private` (three levels deep) for `.tbx` files and tries each trailer with this person's key: "3 private file(s) for you (4.2 GB) · 2 for someone else (1.1 GB), left alone · 1 still downloading or incomplete".
- **Unpack N here** works in place and needs no spare room: it decrypts the two ends, writes them to a small journal beside the blob (`<blob>.unpack`, at most 5 MiB), writes them into the blob, cuts the trailer, and moves the file (a rename, never a copy) to `Download/torbox/<sorting folder>/<torrent>/<path>` on the same storage, then deletes the journal. An unpack cut off after the journal finishes from the journal next time, so the ends are never decrypted twice. The sorting folder follows auto-sorting (`17-auto-sorting.md`), decided from the files of each torrent being unpacked. A file already at the target is left as it is and named.
- On the SD card through SAF (the tablet), the move uses the provider's move (UNVERIFIED on the tablet).
- **Over the session** (later): pull one's blobs from the host over the LAN. Bluetooth tethering is slow (UNVERIFIED throughput), so moving the card is usually faster.

## The private-bundle key (D-083)
- One per person, not per device: 32 random bytes, made on first use, sealed by Android Keystore in `files/remote/bundle.key`.
- **Export key…** shows it as text (`tbdm-key1.` and base64 of a PBKDF2-HMAC-SHA256 salt, 120,000 rounds, and AES-GCM) protected by a passphrase of at least 8 characters, with Copy. **Import key…** takes that text and the passphrase on another device; it replaces that device's own key (the dialog says files queued from it before then unpack only where its old key is).
- Without an export, losing it makes the blobs unreadable by anyone; the files can still be downloaded again from TorBox while they are there.

## What it protects against
- Protected: other people using the host's app or browsing its files (names, folders, Diagnostics, backups, History, and the start and end of each file), and anyone seeing the adding person's TorBox account (the key never leaves their device).
- Not protected: the middle of each file, which a determined person could recover or identify (for example against a torrent's piece hashes); someone with root or adb on the host reading memory during a download; sizes and times; the host's owner deleting the blobs.
