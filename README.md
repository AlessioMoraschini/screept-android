# ScreepT for Android

The secure chat of [ScreepT](https://github.com/AlessioMoraschini/ScreepT_Repository), on the phone: phone to PC and phone to phone, end-to-end encrypted,
with a hybrid post-quantum key exchange, no account and no phone number.

> **This is a beta. Its cryptography has not been verified by independent third parties.** Do not use it for anything critical, or where somebody's safety or freedom depends on it.
> It is provided "as is", without warranty: you use it at your own risk. What it protects and what it does not: [SECURITY.md](SECURITY.md).

All the code is open, so anybody can check it: [the app](https://github.com/AlessioMoraschini/screept-android) (this repository) and [the engine that encrypts](https://github.com/AlessioMoraschini/ScreepT_Repository/tree/master/ScreepT_Crypter), shared with the desktop ScreepT.

[Download the APK](https://github.com/AlessioMoraschini/screept-android/releases/latest) (Android 8 or later). *In italiano: più sotto.*

<p><img src="docs/list.png" width="230" alt="Chats"> <img src="docs/chat.png" width="230" alt="A chat"> <img src="docs/invite.png" width="230" alt="An invite"></p>

## How to start

1. On the PC open the secure chat of ScreepT and press "Invite someone": it shows a QR code.
2. On the phone, on the same Wi-Fi, press "I have an invite" and scan it. The invite can also be sent as text.
3. Compare the safety number on the two screens, then accept.

The phone has a key of its own: for your contacts it is one more person. Do not copy the key of the PC, the two would disturb each other.

## What it does

Chats, files up to 50 MB, groups (up to 8 people, no files), replies from the notification, sharing from and to other apps, safety numbers, relay, SOCKS5
proxy and the optional SCPT Link Server. Chats are kept on the phone, encrypted, unless you turn that off for a chat. Photos and videos leave without place and date.
Replies and reactions with every emoji. Before they leave, photos and videos can be cropped, turned, drawn on, shortened and made smaller.
Themes, colours and backgrounds. English and Italian.

**Basic, Advanced, Nerd**: how many settings you see, in the settings and where you invite, join or create a group. It never changes what is set: it only shows more or less.

**Update**: install the new APK over the old one. Key, chats and settings stay. From 0.3.0 the app can do it by itself, if you turn it on
(Settings, Updates): it looks on GitHub once a day and installs only what has the same signature.

**Somebody cannot be reached any more?** The Resync button at the top of the chat calls them, then makes an invite: used by them, it continues the same chat.

## On a mobile network

| Where the phone is | What works |
|---|---|
| Same Wi-Fi as the other side | Everything, directly |
| Mobile data, and the other side can be reached from the internet (open port, UPnP) | Everything: the phone is the one that calls |
| Mobile data, and the other side is behind a router | Through the SCPT Link Server, by itself (new chats; the older ones as they were set), or through a relay |

Operators do not let anybody call a phone on mobile data: there the server or a relay is needed. The server can be switched off in the settings (Advanced mode).
To receive messages while closed the app keeps a connection and a permanent notification: there is no push service, so nobody else
learns when you are written to, but it uses some battery: the settings have three modes, and can turn it off.

Known limit: when a PC with ScreepT 0.9.126 or older invites *through a relay*, it does not remember the relay for that chat, and the two do not meet again after
the first time. On the PC, write the relay in the details of the contact. Invites made on the phone are not affected.

## Build

JDK 17 and the Android SDK (platform 36). The chat engine is not copied here: it is the `ScreepT_Crypter` module of ScreepT, as a submodule pinned to a release.

```
git clone --recurse-submodules https://github.com/AlessioMoraschini/screept-android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

`:engine` compiles the module, `:app` is the app, `:peer` is a headless contact on the PC used in the tests (it accepts everybody: never use it for real).

### Release

`:app:assembleRelease` signs with the keystore named in a properties file kept out of the repository (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`): `signing.properties` in the root, or the path in the variable `SCREEPT_ANDROID_SIGNING`. Without it the APK is not signed.

## In italiano

La chat sicura di ScreepT sul telefono: da telefono a PC e tra telefoni, cifrata end-to-end, senza account né numero. **È una beta e la sua crittografia non è stata verificata da terze parti indipendenti**:
non usarla per nulla di critico. È fornita "così com'è", senza garanzie, a tuo rischio. Tutto il codice è aperto: [l'app](https://github.com/AlessioMoraschini/screept-android) e [il motore che cifra](https://github.com/AlessioMoraschini/ScreepT_Repository/tree/master/ScreepT_Crypter).
Per iniziare: sul PC "Invita qualcuno", sul telefono (stessa Wi-Fi) "Ho un invito" e inquadra il QR, poi confrontate il numero di sicurezza.
Per aggiornare installa il nuovo APK sopra quello vecchio: chiave, chat e impostazioni restano. Dalla 0.3.0 può farlo da sola, se lo attivi in Impostazioni, Aggiornamenti. Se un contatto non si trova più, usa Risincronizza in cima alla chat.
Fuori casa, con i dati mobili, le chat nuove passano da sole dal SCPT Link Server quando il collegamento diretto non riesce (si spegne nelle Impostazioni, modalità Avanzata). In alternativa un relay.
Le modalità Base, Avanzata e Nerd decidono solo quante impostazioni vedi: passare da una all'altra non cambia nulla di ciò che hai impostato.

Trascina un messaggio verso destra per rispondere citandolo; tienilo premuto per una reaction. Foto e video si ritagliano, ruotano, accorciano e alleggeriscono prima dell'invio, e partono senza luogo e data.

## License

Apache 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
