# Changelog

## 0.6.14 - 2027-01-02

> What you write is no longer lost: many corrections for when the app is closed, locked or the phone is full.

### Fixed
- **What you are writing stays**: in the saved chats and in the groups the text in the box, and the message it answers to, are still there after the app or the phone was closed. They are kept encrypted.
- **A reply from the notification is no longer lost** when the app was closed or the chat is locked: it leaves, or a notification tells you that it did not.
- A text that cannot leave goes back in the box, instead of looking sent.
- A text shared from another app is added to what you were writing, it does not take its place. Shared together with a photo, it waits in the box of that chat.
- **When the phone is full** the messages keep leaving and arriving, you are told, and the chat is saved as soon as there is space.
- A saved chat that cannot be read is never overwritten, and can be emptied.
- If the chat cannot open by itself, the page of the password says why: before, a bar went on for ever.
- The backup, and the files you save elsewhere, are finished also if you leave the page. One that fails does not leave half a file.
- "Lock now" also takes away the notifications, and the chat does not open again by itself.
- With the PIN or the fingerprint, leaving the app while it asks no longer makes you open it twice.
- Two quick touches no longer make two keys or two groups.
- Without the permission for the camera you are told what to do, instead of reading that the camera is broken.
- Very long texts no longer freeze the page, and a damaged picture no longer closes the app.
- The notices leave room for the chats, also on small screens and with large letters. The lists keep their place when you come back.
- On Android 8 the keyboard no longer comes up by itself.
- Screen readers say the colours and the widths of the drawing.

*Correzioni: ciò che stai scrivendo resta nella casella anche se l'app o il telefono si chiudono; la risposta dalla notifica non si perde più; un testo che non può partire torna nella casella; con il telefono pieno i messaggi continuano a partire e ad arrivare, e la chat si salva appena c'è spazio; il testo condiviso insieme a una foto non si perde; backup e salvataggi finiscono anche se lasci la pagina; con PIN o impronta non serve più aprire l'app due volte; senza il permesso della fotocamera ti dice cosa fare.*

## 0.6.13 - 2027-01-01

> Corrections for the chats, found by testing it hard.

### Fixed
- **A text that waits can be stopped**: hold it and choose "Do not send any more".
- **Delete for everybody takes away the right message** when the same words were written more than once. Who has an older version deletes nothing, instead of the wrong one.
- **Reactions stay on their message** when another one with the same words is deleted, and in a group two people with the same name no longer take away each other's reactions.
- A reply keeps the message it answers to when you look at another chat in the meantime.
- A reaction to a message you no longer have does not count as a new message.
- Copy and share keep the first line of a text that begins with ">" and is not a reply.
- A damaged line in a saved chat no longer stops the chats from opening, and the messages after it are read.
- Files leave as soon as the contact is back, without the two minutes of rest, and keep their place among the messages after a restart.
- The old addresses of a contact that changes network often no longer pile up: the ones that worked stay, and connecting is quicker.
- An invite you cancel while it is being tried is really cancelled.

*Correzioni: un testo in attesa si può fermare; "Elimina per tutti" toglie il messaggio giusto anche se le stesse parole sono state scritte più volte; le reazioni restano sul loro messaggio; la risposta conserva la citazione se cambi chat; una riga rovinata non impedisce più di aprire le chat; i file partono appena il contatto torna; i vecchi indirizzi di chi cambia spesso rete non si accumulano più.*

## 0.6.12 - 2027-01-01

> Files and invites wait for the other person: you do not have to be online together.

### New
- **Files to who is not online wait and leave by themselves** as soon as the contact is back, also after the app or the phone was restarted. Until then they stay on your phone, encrypted. You can stop one that waits.
- **Invites wait too**: if who invited you does not have the chat open, the app tries again by itself until the invite expires, and tells you. You can cancel it.
- **The invites you make stay good after the app is closed**: who got one enters when you open it again.

### Battery and traffic
- The tries are few, and follow the battery choice: the phone wakes up no more often than it already does for the messages, and a file that waits for more than an hour is looked at every quarter of an hour.

### Fixed
- In deep sleep some phones could refuse the alarm that looks for messages: now there is a second way.

### Good to know
- In the chats that are not saved a file waits only while the app is open.
- For a couple of minutes after the other person closes the app, they can still look online: the file seems still, then it waits.
- An invite that was already used by somebody else waits until it expires.

*File e inviti aspettano l'altra persona: partono da soli appena torna, anche se nel frattempo chiudi l'app. Gli inviti che crei restano validi anche dopo aver chiuso ScreepT. I tentativi sono pochi e seguono la scelta sulla batteria.*

## 0.6.11 - 2027-01-01

> Replies, reactions with every emoji, and an editor for photos and videos before they leave.

### New
- **Replies**: drag a message to the right, or hold it and press Reply. The message you answer to is shown above yours, and a touch on it takes you there.
- **Reactions**: hold a message and choose an emoji, or open the list with more than 1900 of them (the ones your phone can draw), with the last ones used, the colours of the skin and a search by name in English and Italian. The same emoji again takes it back. In the groups too.
- **Photos and videos are prepared before they leave**: crop, rotate, mirror, light and colours, drawing on the photos; videos can also be shortened and left without sound.
- **Size**: original, large, medium or small for the photos, with the quality in Advanced and Nerd; the resolution for the videos. You see how big the file will be. A video over 50 MB is made smaller by itself.
- **Videos lose place, date, phone and camera too**, as the photos already did. If it cannot be done for a file, that file is not sent and the app says so.

### Good to know
- Who has an older version sees replies and reactions as texts: the emoji with the first words of the message under it. ScreepT for the PC will show them from the next version.
- A reply holds the first words of the message it answers to: they stay in the reply also if that message is deleted.

*Rispondi citando: trascina un messaggio verso destra. Reaction con più di 1900 emoji, tenendo premuto un messaggio. Foto e video si ritagliano, ruotano, accorciano, disegnano e alleggeriscono prima dell'invio, e anche i video partono senza luogo, data e telefono. Chi ha una versione vecchia vede risposte e reaction come testo.*

## 0.6.10 - 2026-12-31

> Basic, Advanced or Nerd: you decide how many settings to see.

### New
- Three modes, in the settings and where you invite, use an invite or create a group. **Basic** shows only the essential, with the official server; **Advanced** almost everything; **Nerd** everything, proxy, port and background diary included.
- Changing mode changes only what you see: no setting and no data is touched. What you had changed and is hidden goes on working, and the settings list what matters.
- In the Nerd mode: durations of your own for the invites, for the lock and for how long messages are kept, and the relay of a group while you create it.

### Improved
- New phones start in Basic. Who already had the app starts in Advanced.
- In Basic, if the server is off, a button turns it on again.

## 0.6.9 - 2026-12-31

> Clearer words when the server is not reached, readable with big fonts, and the licenses of the parts inside the app.

### New
- Open source licenses in the app: Settings, About.

### Improved
- When the server cannot be reached the app says so in plain words, no more technical text.
- The diary of the wake-ups keeps the last 14 days only, and says it. A backup interrupted halfway leaves nothing in the temporary files.
- Before everything is deleted, the app says also what the server still knows and when it forgets it.

### Fixed
- With big fonts, the notice of the beta squeezed the list of the chats into a narrow column.
- When many messages arrive together the chat goes down to the last one, if you were at the end.
- Amber and green texts can be read on the light theme too, and the letters of the pictures stay inside their square.
- The state of the server is no longer "ok" when nobody has asked it.

## 0.6.8 - 2026-12-30

> No more files lost at the end of a line, and the privacy policy inside the app.

### New
- Privacy policy one tap away, in the settings of the server and in the information. The settings say what the server sees and what it never can.

### Fixed
- Through the server, a file sent in the very moment in which the other side gave back the line could get lost without a word. Now the app sends it only when the other one has answered. With older versions on the other side it works too.

## 0.6.7 - 2026-12-30

> A new, much faster server for the chat.

### New
- The SCPT Link Server has a new home, `https://chat.am-design-development.com/v1`: messages and files pass much faster. Who had the server of ScreepT goes to it by itself, any other address stays as it is. Its code is [open source](https://github.com/AlessioMoraschini/scpt-link-relay).
- How much of the traffic of the day is used: in the settings, "SCPT Link Server", and before a file is sent through the server. That note can be hidden.

### Improved
- **You and your contacts must use the same server.** The people you write to need this version too. On a PC, until ScreepT 0.9.134 is out, write the new address in the settings of the chat.
- Files through the server are sent faster, and connections are used again instead of opened each time.

### Fixed
- When the server asks to slow down, the chat waits and goes on: before, a big file could stop with "Too many requests".

## 0.6.6 - 2026-12-29

> A backup of your chat, to begin again on another phone or on a PC.

### New
- Settings, "Export backup": one encrypted file with your private key, contacts, groups and saved chats with their files. Only the password of your key opens it. "Restore a backup" is on the first screen and where the password is asked. What was on the phone is put aside, not deleted. The same file will work on the PC from 0.9.134 on.
- Not in the backup: the chats you do not save and the settings of the app. After restoring an old backup some contacts may need a new invite: the chat stays the same. Do not go on using the same key on two devices.
- While you choose the password of a new key you see how strong it is and what it still lacks.

### Improved
- A new key wants a password of at least 16 characters, with an uppercase letter, a lowercase letter, a number and a symbol. The passwords already in use go on working.
- Before a new key is created the app says that nobody can recover its password, and asks you to confirm that you saved it.

### Fixed
- Read receipts: with equal messages the last one was not marked as read.

## 0.6.5 - 2026-12-29

> Delete for everybody, pictures and groups included.

### New
- Delete for everybody also works on your pictures and files, and in the groups. In a group you can also delete a message only for you. Who has an older version (before 0.9.134 on the PC) goes on seeing pictures, files and group messages; in the groups the sealed copy stays in the log of the group.
- Settings, "Background and battery": share the background log, with the times at which ScreepT was woken up and the delays. No names, no messages. It says why a message came late.
- In the same place, a button leads to the page of Android where the fixed notification can be hidden.

### Improved
- A reserve alarm looks for messages about every three minutes also with "Immediate", and with less delay on phones that slow the app down in deep sleep. Some phones may still freeze the app.
- The fixed notification no longer comes back every time the app is opened.
- Read receipts work with the PC too, from 0.9.134 on.

### Fixed
- Messages in the groups no longer show the check of "delivered": nobody had said so.

## 0.6.4 - 2026-12-29

> Room for many more people on the same server.

### Improved
- A chat through the server takes a line only while you write, send a file or a group has news, and gives it back after about three minutes of silence: before, every pair of contacts with the app running kept one. You go on seeing who is there; the first message after a silence may take a few seconds more (up to about 15 when the server has many people), a file waits for the line.
- Fewer questions to the server when nobody writes.
- Deleting a message for everybody and "read" also reach a contact who has no line at that moment.
- Groups: the news reach the members without a line, also through a common friend.
- Works with the older versions, but only two devices that both have this one (0.9.133 on the PC, coming soon) free the line.

## 0.6.3 - 2026-12-28

> Messages arrive with the app closed too.

### Fixed
- After creating the key or writing the password the part of the app that receives messages in the background was not started: closing ScreepT, nothing arrived until it was opened again. It started only going out and back in.

### New
- ScreepT asks once, with the window of Android, to work in the background: without it the phone puts off the moments in which it looks for messages.
- Settings, "Background and battery" says how things are (all right, slowed down, blocked, notifications off) with one button to put them right, and what to do on the phones that close apps by themselves.
- If the phone closed ScreepT, it says from when to when no message could arrive, and what to do about it.

### Improved
- Settings, profile and details of a contact are saved by themselves, with no button: when you close the keyboard, change a switch or leave the page. What is written wrong is told and not saved.

## 0.6.2 - 2026-12-28

> Write to who is away: the message arrives as soon as they open the app.

### New
- If the chat may use the server your messages wait there, sealed (it cannot read them), and your contact finds them a moment after opening ScreepT, even if your phone is off by then. They are deleted from the server as soon as they arrive, after 30 days at most. Both need this version (0.9.132 on the PC, server 0.1.5), the server allowed for that chat, and to have been online together once since the update.
- Every message says where it is: still on this phone, on the server, delivered, read. A chat with messages that wait says why and what to do.

### Improved
- Opening the app is much faster when Android had closed it: the messages that wait are there in about two seconds.
- "Open by itself" keeps your key sealed in the Android Keystore, no longer the password.
- A thin line moves while the server is asked for new messages. With nobody connected the phone still asks every few minutes in the background.
- After joining a chat the app says that you are connected and leads you to it; the safety number can be compared later.
- Settings: relay, proxy and port are under "Advanced options", with a relay explained; saving the server says at once whether it works.

## 0.6.1 - 2026-12-28

> Always in touch, without reconnecting by hand.

### Improved
- Opening the app or a chat finds the connections that only look alive and makes them again in a few seconds, even when the other one changed network or address.
- When a connection falls the other side learns it from the server and comes back by itself, in about half a minute while both are awake (ScreepT 0.9.132 and server 0.1.4 needed).
- In the background the server knows that the phone is reachable, and the phone stays awake a little longer only when somebody is there waiting for it. More messages arrive on time; in deep sleep some can still be late.
- When the server lets in only who has its access code (it is still in development) the app says so: in the settings, in the invites and in a chat that cannot connect, with what to do without the code. When the server is busy the chat waits instead of falling.

### Fixed
- Two contacts whose connection fell at the wrong moment could look for each other at the server without ever meeting.

## 0.6.0 - 2026-12-28

> It works away from home by itself, from the first invite.

### New
- New chats and invites work from anywhere, mobile data too: first directly, then, if that fails, through the SCPT Link Server by itself. It never sees what you write. One switch in Settings, Connection turns it off for good, and a chat can be left "direct only" in its details. Chats you already had stay as you set them.
- Invite somebody by the user name they have on the server: the invite arrives in their chat, nothing to share.
- When the server asks for its access code, it can be written right there, while inviting or joining.

### Improved
- The user name of the server keeps its capital letters.

## 0.5.1 - 2026-12-28

> The settings of the server can be saved again, and an invite that fails says why.

### Improved
- When an invite does not work the app says why (mobile data, chat closed, nobody answers, invite no longer good, no network) and what to do, step by step.

### Fixed
- The user name of the server was refused when the keyboard had put a capital letter or a space in it, and nothing of the server settings could be saved.

## 0.5.0 - 2026-12-28

> The engine of ScreepT 0.9.128, and a clear notice: this is a beta, not verified by third parties.

### New
- At the first start, and in the settings, the app says what it is not: a beta, whose cryptography has not been verified by independent third parties, without warranty. With the links to the code of the app and of the engine, all open.

### Improved
- Names chosen by others are cleaned before they are shown: no invisible characters that change how a line reads.
- Who connects and then sends nothing, or one byte at a time, is dropped after 30 seconds; who sends data without end is stopped before it fills the memory.
- A failed connection no longer stops the app from receiving the next ones.
- The relay of an invite is remembered by the engine itself, on both sides.

*Italiano*

> Il motore di ScreepT 0.9.128 e un avviso chiaro: è una beta, non verificata da terze parti.

### Novità
- Al primo avvio, e nelle impostazioni, l'app dice che cosa non è: una beta, la cui crittografia non è stata verificata da terze parti indipendenti, senza garanzie. Con i link al codice dell'app e del motore, tutto aperto.

### Migliorato
- I nomi scelti dagli altri vengono ripuliti prima di essere mostrati: niente caratteri invisibili che cambiano come si legge una riga.
- Chi si collega e poi non manda nulla, o un byte alla volta, viene chiuso dopo 30 secondi; chi manda dati senza fine viene fermato prima che riempia la memoria.
- Un collegamento fallito non impedisce più di ricevere i successivi.
- Il relay di un invito è ricordato dal motore stesso, da entrambe le parti.

## 0.4.0 - 2026-12-26

> You choose how long an invite lasts.

### New
- **Duration of the invites**: 10 or 30 minutes, 1, 6, 12 or 24 hours. The app remembers the last choice. An invite is still good for one person, once, and only while ScreepT keeps running on the phone.

### Improved
- An invite already used or cancelled no longer delays an automatic update.

*Italiano*

> Scegli tu quanto dura un invito.

### Novità
- **Durata degli inviti**: 10 o 30 minuti, 1, 6, 12 o 24 ore. L'app ricorda l'ultima scelta. Un invito vale sempre per una persona, una volta sola, e solo finché ScreepT resta attivo sul telefono.

### Migliorato
- Un invito già usato o annullato non ritarda più un aggiornamento automatico.

## 0.3.0 - 2026-12-26

> The app can update itself. This version still has to be installed by hand over the old one: key, chats and settings stay.

### New
- **Automatic updates**, off until you turn them on: once a day it looks on GitHub, downloads the new version and checks its signature. From Android 12 it installs alone while you are not using it, unless something would be lost (chats not saved, files on their way, open invites); otherwise it asks you.
- **Read receipts**: two ticks when the contact has read the message, one when it is on their device. Between phones with 0.3.0; they can be turned off, and then you do not see those of the others either.
- "Look for a new version" in the settings now downloads and installs it from the app. With a proxy it goes through the proxy.

*Italiano*

> L'app può aggiornarsi da sola. Questa versione va ancora installata a mano sopra la vecchia: chiave, chat e impostazioni restano.

### Novità
- **Aggiornamenti automatici**, spenti finché non li attivi: una volta al giorno controlla su GitHub, scarica la nuova versione e ne verifica la firma. Da Android 12 si installa da sola mentre non la usi, a meno che si perda qualcosa (chat non salvate, file in viaggio, inviti aperti); altrimenti te lo chiede.
- **Conferme di lettura**: due spunte quando il contatto ha letto il messaggio, una quando è arrivato sul suo dispositivo. Tra telefoni con la 0.3.0; si possono spegnere, e allora non vedi nemmeno quelle degli altri.
- "Cerca una nuova versione" nelle impostazioni ora la scarica e la installa dall'app. Se c'è un proxy passa da lì.

## 0.2.0 - 2026-12-26

> Resync, your own look, less battery, more privacy. Install it over 0.1.0: key, chats and settings stay.

### New
- **Resync** at the top of every chat: when somebody moved to another network it calls them, then makes an invite. As soon as it is used the same chat goes on, with what was waiting. If somebody else uses it, you are warned.
- **Appearance**: light, dark, black or system theme, colours, bubbles, text size, backgrounds (gradient, dots, guitar strings, paws, your own picture).
- Menu in the chat: search, "Save chat on this device", delete the messages, delete the chat. The choice to save is also asked when a contact is added.
- Photos leave without place, date, camera and original name. Messages can be deleted after 1, 7 or 30 days. "Strictest settings", "Only through the proxy" (Tor), "Wipe everything".

### Improved
- "Online" now means that the contact has the app on the screen, not just connected in the background. Between phones with 0.2.0; it can be turned off. The PC and 0.1.0 do not say it yet: for them it still means connected.
- Battery: the processor sleeps while you are connected and wakes up for a moment every minute. Three modes to choose from.
- Screenshots are blocked and the text is not shown in notifications, unless you turn them on in the settings.

### Fixed
- A chat that is not saved no longer leaves its files on the phone. The other findings of the review are in SECURITY.md.

*Italiano*

> Risincronizza, aspetto personalizzabile, meno batteria, più riservatezza. Si installa sopra la 0.1.0: chiave, chat e impostazioni restano.

### Novità
- **Risincronizza** in cima a ogni chat: se qualcuno ha cambiato rete lo richiama, poi crea un invito. Appena viene usato continua la stessa chat, con quello che era in attesa. Se lo usa un estraneo vieni avvisato.
- **Aspetto**: tema chiaro, scuro, nero o di sistema, colori, bolle, dimensione del testo, sfondi (sfumatura, punti, corde di chitarra, zampette, una tua immagine).
- Menu nella chat: cerca, "Salva chat su questo dispositivo", elimina i messaggi, elimina la chat. La scelta di salvare c'è anche quando si aggiunge un contatto.
- Le foto partono senza luogo, data, fotocamera e nome originale. I messaggi si possono eliminare dopo 1, 7 o 30 giorni. "Protezione massima", "Solo tramite il proxy" (Tor), "Cancella tutto".

### Migliorato
- "Online" ora vuol dire che il contatto ha l'app sullo schermo, non che è solo connesso in background. Vale tra telefoni con la 0.2.0 e si può spegnere. Il PC e la 0.1.0 non lo dicono ancora: per loro vuol dire connesso.
- Batteria: il processore dorme mentre sei connesso e si sveglia un attimo ogni minuto. Tre modalità a scelta.
- Screenshot bloccati e testo nascosto nelle notifiche, salvo riattivarli nelle impostazioni.

### Corretto
- Una chat non salvata non lascia più i suoi file sul telefono. Il resto della revisione è in SECURITY.md.

## 0.1.0 - 2026-12-26

First version. The secure chat of ScreepT 0.9.124 on Android: chats, files, groups, QR invites, notifications with reply, SCPT Link Server.

*Italiano: prima versione. La chat sicura di ScreepT 0.9.124 su Android: chat, file, gruppi, inviti con QR, notifiche con risposta, SCPT Link Server.*
