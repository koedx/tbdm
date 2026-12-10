# Private jobs

Decided 2026-12-10 (D-082, D-083); not built yet. A device attached to a host (`18-sessions.md`) as a Guest or Owner can queue files from its **own** TorBox account onto the host's storage without anyone on the host seeing what they are. Example: two people each save shows from their own private accounts to the SD card in a shared phone, and later move them off.

## What each side sees
- **The host and other devices:** "Private · <device> · 1.4 GB", progress and time left. No name, path, torrent or account. The host can still pause, reorder or remove it (it is the host's storage).
- **The device that added it:** the real names. It keeps the details in its own database and matches progress by job id, showing its private jobs normally with a lock marker.
- Private jobs are left out of the details in the host's queue backup, Diagnostics (redacted) and Saved. The host's History records "Private · <device> · <size>".
- Sizes and times are visible; they are not padded (storage is scarce).

## Credentials (D-082)
A TorBox API key gives full control of its account, and no read-only keys are known (UNVERIFIED), so the key is not handed to the host by default.
- **Link mode (default):** the adding device asks TorBox for each file's download link itself and sends the host only the link (valid about 3 hours). When a private job's turn comes without a fresh link, the host asks the adding device if it is attached; if not, the job shows "Waiting for <device>" and the run moves on to the next job, so it never blocks anyone. It resumes when that device attaches again. The key never leaves the adding device.
- **Lend key until done (optional, per batch):** for queueing and leaving. The key is sent over the session, kept only in the host's Keystore-protected storage, attached to those jobs only, never added to the host's accounts, and wiped when the last of them finishes or is removed. The adding device shows "Key lent to <host>" until then. The dialog states the trade-off.

## The blob
- The host downloads the file and encrypts it as it writes, in fixed-size chunks, so a resume continues from the last complete chunk. Plaintext never reaches storage.
- Format: **age**, addressed to the adding person's private-bundle key, so the `age` tool (also in Termux) can open it too. If no age library works on API 29 (UNVERIFIED), the fallback is the same chunked design on Tink's streaming AEAD, which the `age` tool can't open.
- Inside, encrypted: the file and a manifest (torrent, path, account, category), so unpacking can sort it.
- Name and place: `Download/torbox/Private/<name>/<name>-<UTC date>-<random>.tbx`, where name is the host's display name for the adding device when the job was added. One blob per file; a torrent's files share a bundle id.

## Unpacking
- **From storage:** TBxDM scans any folder or card it can reach for `.tbx` files, tries each with its key (header only), and offers "3 private files for you (4.2 GB)". Unpack decrypts into the TBxDM root, sorted by auto-sorting (`17-auto-sorting.md`), after the usual space preflight (room for the plaintext while the blob exists), then deletes the blob after asking. Blobs for someone else are counted and left alone.
- **Over the session** (later): pull one's blobs from the host over the LAN. Bluetooth tethering is slow (UNVERIFIED throughput), so moving the card is usually faster.

## The private-bundle key (D-083)
- One per person, not per device. Stored wrapped by Android Keystore. It can be exported as a passphrase-protected age identity and imported on the person's other devices, so each can unpack.
- Without an export, losing it makes the blobs unreadable by anyone; the files can still be downloaded again from TorBox while they are there.

## What it protects against
- Protected: other people using the host's app or browsing its files (names, folders, Diagnostics, backups, History), and anyone seeing the adding person's TorBox account.
- Not protected: someone with root or adb on the host reading memory during a download; a modified TBxDM on the host capturing a lent key (link mode avoids this); sizes and times; the host's owner deleting the blobs.
