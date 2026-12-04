# Lettore

App Android minimale per leggere PDF ed ePub. Schermata bianca, nessuna funzione oltre alla lettura.

## Cosa fa

- All'avvio: schermo bianco con un solo pulsante, **Apri file**.
- PDF: ogni pagina viene renderizzata come immagine e si scorre verticalmente (impaginazione originale conservata).
- ePub: il testo viene mostrato capitolo per capitolo, con **Precedente** / **Successivo** in basso.
- Riconosce il formato dai primi byte del file, non dall'estensione.
- Si può anche aprire un PDF o un ePub da un gestore file e scegliere "Lettore".

### Karaoke e lettura ad alta voce

Dal menù a tendina in alto a destra (o dalla voce "Apri un file in karaoke" nella
schermata iniziale) si apre la lettura karaoke:

- il testo del documento viene estratto e mostrato in chiaro, tabelle comprese:
  le celle diventano testo separato da tabulazioni e ogni riga della tabella va a capo,
  così la voce le legge nell'ordine;
- il pulsante **Leggi ad alta voce** avvia la sintesi vocale del telefono e la parola
  pronunciata in quel momento resta evidenziata, con scorrimento automatico;
- il pulsante con la velocità apre un regolatore **da 0,0x a 2,7x** (0,0x tiene la voce
  in pausa, 1,0x è la velocità normale);
- i tasti **‹** e **›** si spostano di una frase alla volta: a voce attiva la lettura
  riparte da quella frase, a voce ferma cambia solo la frase evidenziata;
- la lettura si ferma **solo sul punto** (e su esclamativo, interrogativo e puntini
  di sospensione) oppure alla fine di un paragrafo, cioè su una riga vuota. I ritorni
  a capo interni alla frase, le tabulazioni, il punto e virgola e i due punti non
  interrompono: nei PDF le righe vanno a capo in mezzo alle frasi, e fermarsi lì
  spezzettava la lettura. I capi riga interni vengono letti come spazi;
- l'unità di lettura è la frase, quindi la voce passa da sola alla successiva fino alla
  fine del testo; dal menù si salta anche di sezione.

### Karaoke Plus

Il pulsante blu **Karaoke Plus · schermata blu**, in fondo alla schermata karaoke, passa a una schermata blu a tutto schermo che
mostra **una frase per volta**, grande e centrata, con le parole già pronunciate in giallo.
Finita la frase passa da sola alla successiva, alla velocità impostata. In basso restano
‹ e ›, Leggi/Pausa, la velocità e Esci; anche il tasto indietro del telefono torna alla
modalità normale. Lo schermo resta acceso mentre la voce legge e le barre di sistema
spariscono, per avere la schermata blu a tinta unita su tutto il display.

Dalla schermata iniziale si può anche aprire un file direttamente in Karaoke Plus, con
l'omonimo pulsante.

Una frase sola può quindi coprire più righe, e una tabella intera, che non contiene punti,
viene letta come un unico blocco senza pause.

La frase è l'unità del karaoke, non quella della voce. La voce riceve **brani** di più
frasi di fila (circa 1800 caratteri, il primo più corto per partire subito) e i brani
seguenti vengono accodati mentre il primo si sente ancora: con la sintesi di sistema
tramite `QUEUE_ADD`, con ElevenLabs sintetizzando in anticipo e preparando il lettore
successivo durante la riproduzione. Dentro un brano le uniche pause sono quelle che la
voce mette da sé sul punto, come farebbe un lettore. L'evidenza continua a seguire la
singola frase: la posizione della parola dice in quale frase si è, e la schermata blu
cambia frase da sola a metà brano.

Il testo dei PDF viene estratto con PdfBox; nei PDF che sono scansioni fotografiche non
c'è testo da estrarre e il karaoke lo segnala.

Niente annotazioni, niente segnalibri, niente ricerca: quello arriva dopo, se serve.

## Ottenere l'APK con GitHub (senza installare nulla)

1. Su GitHub crea un repository nuovo e vuoto (anche privato), per esempio `lettore`.
2. Carica il contenuto di questa cartella nel repository. Dalla pagina del repo:
   **Add file > Upload files**, trascina tutti i file e le cartelle, poi **Commit changes**.
   Se usi il terminale:
   ```
   git init
   git add .
   git commit -m "Lettore: prima versione"
   git branch -M main
   git remote add origin https://github.com/TUO-UTENTE/lettore.git
   git push -u origin main
   ```
3. Il workflow parte da solo. Apri la scheda **Actions**, entra nell'ultima esecuzione
   ("Build APK") e attendi il segno di spunta verde (circa 3-6 minuti la prima volta).
4. In fondo alla pagina dell'esecuzione, sezione **Artifacts**, scarica
   `lettore-debug-apk`. Dentro c'è `app-debug.apk`.
5. Copia l'APK sul telefono e installalo. Android chiederà di autorizzare
   l'installazione da fonte sconosciuta: è normale per un APK non passato dal Play Store.

Nota sul caricamento manuale: assicurati che vengano caricati anche i file nascosti,
cioè la cartella `.github` (altrimenti la compilazione non parte) e `gradlew`.

## Compilare in locale, in alternativa

Con Android Studio: **File > Open**, scegli questa cartella, attendi la sincronizzazione,
poi **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.

Da terminale (serve l'Android SDK installato e `ANDROID_HOME` impostata):
```
./gradlew assembleDebug
```
L'APK finisce in `app/build/outputs/apk/debug/app-debug.apk`.

### Voce: sistema o ElevenLabs

Dal menù, "Scegli la voce":

- **voce di sistema** (predefinita): la sintesi vocale di Android, gratuita e senza
  internet;
- **ElevenLabs**: una voce del proprio account, molto più naturale. Serve la propria
  chiave API, che si incolla nell'app e resta solo sul telefono, mai nel codice né nel
  repository. Il pulsante "Carica le voci del mio account" verifica la chiave ed elenca
  le voci disponibili. Chi ha l'ID di una voce può incollarlo nel campo "ID della voce":
  viene usato così com'è, utile per una voce condivisa che non compare nella libreria.

Con ElevenLabs si usa l'endpoint `with-timestamps`, che insieme all'audio restituisce il
tempo di inizio di ogni carattere: è così che l'evidenza resta sincronizzata anche con
l'audio scaricato. Mentre una frase suona, la successiva viene già richiesta, per non
sentire la pausa della rete. La velocità si applica in riproduzione (`PlaybackParams`),
quindi cambia subito anche a frase iniziata.

Ogni frase sintetizzata consuma credito ElevenLabs in proporzione ai caratteri: qualche
pagina costa poco, un libro intero no. Se il credito finisce o la rete manca, l'app lo
dice e basta spegnere l'interruttore per tornare alla voce di sistema.

## Firma dell'APK e aggiornamenti

Android rifiuta di installare un APK sopra un altro se i due sono firmati con certificati
diversi: l'errore e' "conflitto con un pacchetto gia' esistente". Senza una chiave stabile
ogni compilazione genera un certificato nuovo, quindi ogni aggiornamento richiede di
disinstallare prima l'app.

Per avere aggiornamenti diretti serve una chiave di firma fissa, che non va messa nel
repository. Si configura una volta sola, con due secret:

1. Repository -> **Settings** -> **Secrets and variables** -> **Actions** -> **New repository secret**
2. Primo secret: nome `FIRMA_BASE64`, valore il file `.jks` convertito in base64
3. Secondo secret: nome `FIRMA_PASSWORD`, valore la password del keystore

Da quel momento il workflow ricostruisce la chiave a ogni build e gli APK si installano
uno sopra l'altro. Senza i secret la compilazione funziona comunque, con un certificato di
debug temporaneo, e ogni installazione richiede di disinstallare la versione precedente.

Per generare una chiave da zero:

```
keytool -genkeypair -keystore firma-lettore.jks -storetype PKCS12 \
  -storepass LA_TUA_PASSWORD -keypass LA_TUA_PASSWORD -alias lettore \
  -dname "CN=Lettore, O=Lettore, C=IT" -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 firma-lettore.jks > firma-base64.txt
```

La chiave va conservata: perderla significa non poter piu' aggiornare l'app installata.
Per una pubblicazione sul Play Store serve una chiave di rilascio, custodita con la stessa
cura e mai committata.

## Dettagli tecnici

- Kotlin, `minSdk` 26 (Android 8.0), `compileSdk`/`targetSdk` 35.
- Visualizzazione: PDF con `PdfRenderer` di Android, ePub letto direttamente dallo zip
  (`container.xml` → OPF → spine) e mostrato in una `WebView` con JavaScript disattivato.
- Karaoke: `TextToSpeech` di Android con `onRangeStart` per la sincronia parola per parola;
  testo dei PDF estratto con `com.tom-roush:pdfbox-android`.
- Nessun permesso richiesto: i file arrivano dal selettore di sistema e la voce è quella
  di sistema.
- Tema bianco forzato anche con il telefono in modalità scura.

## Struttura

```
app/src/main/java/com/davideferri/lettore/
  MainActivity.kt    schermata bianca, menù, selettore file, riconoscimento formato
  PdfActivity.kt     rendering delle pagine PDF in un RecyclerView
  EpubActivity.kt    lettura dei capitoli dell'ePub in WebView
  KaraokeActivity.kt lettura karaoke: frasi, evidenza, velocità, schermata blu
  MotoreVoce.kt      due voci: sintesi di sistema e ElevenLabs con tempi per carattere
  ElevenLabs.kt      client delle API ElevenLabs (voci e sintesi con timestamp)
  VoceActivity.kt    scelta della voce e della chiave API
  ImpostazioniVoce.kt preferenze della voce, nello spazio privato dell'app
  Finestra.kt        scostamento dalle barre di sistema e schermo pieno
  EstrattoreTesto.kt testo da PDF ed ePub, tabelle comprese
  ArchivioEpub.kt    estrazione e struttura dell'ePub (container.xml, OPF, spine)
app/src/main/res/    layout, stringhe (italiano), tema, icona
.github/workflows/   compilazione automatica dell'APK
```
