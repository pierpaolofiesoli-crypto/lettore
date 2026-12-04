# Lettore

App Android minimale per leggere PDF ed ePub. Schermata bianca, nessuna funzione oltre alla lettura.

## Cosa fa

- All'avvio: schermo bianco con un solo pulsante, **Apri file**.
- PDF: ogni pagina viene renderizzata come immagine e si scorre verticalmente (impaginazione originale conservata).
- ePub: il testo viene mostrato capitolo per capitolo, con **Precedente** / **Successivo** in basso.
- Riconosce il formato dai primi byte del file, non dall'estensione.
- Si può anche aprire un PDF o un ePub da un gestore file e scegliere "Lettore".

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

## Dettagli tecnici

- Kotlin, `minSdk` 26 (Android 8.0), `compileSdk`/`targetSdk` 35.
- Nessuna libreria esterna di lettura: PDF con `PdfRenderer` di Android, ePub letto
  direttamente dallo zip (`container.xml` → OPF → spine) e mostrato in una `WebView`
  con JavaScript disattivato.
- Nessun permesso richiesto: i file arrivano dal selettore di sistema.
- Tema bianco forzato anche con il telefono in modalità scura.

## Struttura

```
app/src/main/java/com/davideferri/lettore/
  MainActivity.kt    schermata bianca, selettore file, riconoscimento formato
  PdfActivity.kt     rendering delle pagine PDF in un RecyclerView
  EpubActivity.kt    estrazione dell'ePub e lettura dei capitoli
app/src/main/res/    layout, stringhe (italiano), tema, icona
.github/workflows/   compilazione automatica dell'APK
```
