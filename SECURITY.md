# Security of ScreepT for Android

**This is a beta, and its cryptography has not been verified by independent third parties.** All the code is open:
[the app](https://github.com/AlessioMoraschini/screept-android) and [the engine](https://github.com/AlessioMoraschini/ScreepT_Repository/tree/master/ScreepT_Crypter). No warranty: see the [license](LICENSE).

An internal review of version 0.2.0 (2026-12-26), made on the code and on emulators by the same side that writes it. **It is not an independent audit.**
The protocol is built from standard parts (Noise, X25519, ML-KEM-768, ChaCha20-Poly1305, Argon2id) but the composition and the implementation are our own and
nobody outside has checked them. **If your life, your freedom or somebody else's depend on it, do not rely on this app**: use tools with public independent audits.

## What it protects

| Against | How |
|---|---|
| Who records the traffic | End-to-end encryption with a hybrid post-quantum exchange, new keys for every session, padded frames |
| Somebody in the middle | The invite carries the fingerprint of the key; the safety number is compared by voice |
| A server that is attacked or ordered to talk | No account, no phone number, no push service. The SCPT Link Server is used only when the direct way fails: it carries encrypted data and sees who meets whom, when, and network addresses. It can be switched off |
| Who finds the phone locked | Files sealed with a key protected by the password; no text in notifications by default; replying needs the phone unlocked |
| Who looks at the screen or at the recent apps | Screenshots blocked by default; Android is asked not to keep a picture of the last screen (13+) |
| Metadata in photos and videos | Place, date, camera, thumbnails and original name removed before sending, by default. Of a video only the pictures and the sound are kept: the tracks where phones, cameras and drones write places and movements are wiped |

## What it does not protect

- **Your address.** Who you write to, and who watches either network, sees the two IP addresses and when you are connected. Only a proxy such as Tor together with
  a relay ("Only through the proxy") hides them, and an invite that does not go through a relay contains the addresses of the phone.
- **When you have the app open, and what you read.** Contacts see it, unless "Show when I have the app open" and "Read receipts" are off. That the phone is connected can be noticed anyway.
- **Updates.** Off until you turn them on. GitHub then sees your IP address once a day (or the one of the proxy) and that you use ScreepT. A file is installed only if
  it is newer and has the same signature, so GitHub cannot slip in another app; who had the signing key could.
- **A compromised phone.** Spyware, a malicious keyboard or an unlocked phone in other hands read everything. Android only *asks* keyboards not to learn.
- **"Open by itself"** (on by default) keeps the private key (not the password) sealed by the Android Keystore: who can break the running system can open the chat. "Strictest settings" turns it off.
- **The memory chips.** Deleted files are unlinked, not overwritten: flash memory does not allow to promise more. With the password, remains could be decrypted.
  "Wipe everything" also destroys the Keystore key.
- **The password.** Who copies the storage can try passwords without limits, slowed only by Argon2id. New keys need 16 characters of four kinds; keys made before 0.6.6 may have 12, with 0.1.0 also 8. A backup file is protected by the same password: who gets the file can try in the same way.
- **The other side.** Contacts keep their copy. "Keep the messages" and "Delete" act on this phone only; "Delete for everybody" asks, and works only while they are online.
- **Documents** leave with their metadata. So does what is inside the pictures themselves: a face, a street sign, a voice.
- **Replies and reactions** hold the first 100 characters of the message they are about. Deleting that message takes the reactions away, not the words inside a reply.
- A chat that is not saved keeps nothing on the disk that can be read after the app ends, except the texts **still waiting to leave**: they are in the sealed state of the engine.
- With an `http://` link server the access code travels in clear.

## Found and fixed in 0.2.0

1. Attachments of a chat "not saved" were written on the disk with the lasting key, until the next start. Now a key that lives only in memory.
2. Turning "save" off deleted the log but not the attachments.
3. Copies in clear made to open or share a file stayed until the process ended, even for days. Now they go at every lock, when the chat closes in the background, and otherwise at the first check after 10 minutes (every 15 minutes, less often in deep sleep). If Android kills the app they go at the next start.
4. Photos left with GPS, date, camera and name.
5. Text of the messages in notifications was on by default, and Android can keep their history.
6. Late news of a deleted chat could write it again on the disk.
7. "Reply" worked from the lock screen of a locked phone.
8. Names of contacts could end in the system log.
9. A malformed intent from another app could crash the app.
10. After meeting through a relay with a contact already known, the inviter did not remember the relay.

## Known limits of the engine (shared with the desktop, not changed here)

- The safety number covers the X25519 key, not the ML-KEM one.
- The saved state is authenticated, but going back to an older copy of it is not detected.
- 16 parallel handshakes at most: who can reach the port can keep them busy for some seconds.

To report a problem open an issue without the details, and ask for a private way to send them.
