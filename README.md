# SSH Pilot (Android)

Client SSH per Android con terminale, chiave nel Keystore protetta dall'impronta e,
nelle prossime tappe, sincronizzazione cifrata (git + age) dell'elenco host e di una cartella.

Pensato per il Samsung Z Fold: l'app e' ridimensionabile, non viene ricreata quando si apre
o si chiude il telefono (le sessioni restano vive) e a schermo aperto mostra elenco host e
terminale affiancati.

## Stato

Tappa 1 (questa): elenco host, chiave Ed25519 nel Keystore, sessione SSH con terminale e barra tasti.

Limiti noti della tappa 1:
- la dimensione del terminale non viene ancora comunicata al server (vim/htop a dimensione fissa);
- l'host key va incollata a mano (`ssh-keyscan -t ed25519 <ip>`), niente richiesta al primo collegamento;
- il nome del metodo di autenticazione a chiave in sshlib va verificato con la build (`SshConnection.kt`).

## Build

La build gira su GitHub Actions (`.github/workflows/build.yml`) e l'APK di debug e' fra gli artefatti
del run. A ogni esecuzione il log degli errori e' pubblicato sul ramo `ci-log` (file `build.log`).

Nota: ogni build CI e' firmata con una chiave di debug diversa, quindi per aggiornare l'app
bisogna prima disinstallare la versione precedente. Una chiave di firma fissa (come secret) e' prevista.

## Librerie

- SSH: `org.connectbot.sshlib:sshlib` (cbssh)
- Terminale: `org.connectbot:termlib`
- Chiavi: Android Keystore + `androidx.biometric`
