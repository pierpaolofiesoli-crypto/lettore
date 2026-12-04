package com.davideferri.lettore

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.Executors

/** Chi riceve l'avanzamento della voce: parola in corso, brano finito, errori. */
interface AscoltatoreVoce {
    fun parolaCorrente(identificativo: Int, da: Int, a: Int)
    fun finita(identificativo: Int)
    fun fallita(identificativo: Int, messaggio: String?)
}

/**
 * Una voce che legge brani di testo uno dopo l'altro senza stacchi.
 *
 * `leggi` con `flush` a vero interrompe tutto e riparte; con `flush` a falso accoda,
 * e l'accodamento è ciò che evita la pausa: il brano seguente è già in lavorazione
 * mentre quello corrente si sente.
 */
interface MotoreVoce {
    var ascoltatore: AscoltatoreVoce?
    fun pronto(): Boolean
    fun leggi(identificativo: Int, testo: String, flush: Boolean)
    fun ferma()
    fun impostaVelocita(valore: Float)
    fun chiudi()

    /** Vero se il cambio di velocità vale già sul brano in corso. */
    val velocitaImmediata: Boolean
}

// --------------------------------------------------------------------- sistema

/**
 * Sintesi vocale di Android. I brani vengono messi in coda con QUEUE_ADD: il motore
 * li sintetizza in anticipo e li pronuncia attaccati, senza il silenzio che si
 * sentiva quando ogni frase era una chiamata a sé.
 */
class MotoreSistema(contesto: Context, private val avvisoPronto: () -> Unit) : MotoreVoce {

    override var ascoltatore: AscoltatoreVoce? = null
    override val velocitaImmediata = false

    private val principale = Handler(Looper.getMainLooper())
    private var voce: TextToSpeech? = null
    private var disponibile = false
    private var velocita = 1.0f

    init {
        voce = TextToSpeech(contesto, TextToSpeech.OnInitListener { stato ->
            val motore = voce
            if (stato == TextToSpeech.SUCCESS && motore != null) {
                val lingue = listOf(Locale.getDefault(), Locale.ITALIAN, Locale.US)
                for (lingua in lingue) {
                    if (motore.isLanguageAvailable(lingua) >= TextToSpeech.LANG_AVAILABLE) {
                        motore.language = lingua
                        break
                    }
                }
                motore.setSpeechRate(velocita)
                motore.setOnUtteranceProgressListener(progresso)
                disponibile = true
            }
            principale.post { avvisoPronto() }
        })
    }

    private val progresso = object : UtteranceProgressListener() {

        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            val id = identificativo(utteranceId) ?: return
            principale.post { ascoltatore?.finita(id) }
        }

        @Deprecated("richiesto dalla classe astratta")
        override fun onError(utteranceId: String?) {
            val id = identificativo(utteranceId) ?: return
            principale.post { ascoltatore?.fallita(id, null) }
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            val id = identificativo(utteranceId) ?: return
            principale.post { ascoltatore?.parolaCorrente(id, start, end) }
        }
    }

    private fun identificativo(utteranceId: String?): Int? =
        utteranceId?.removePrefix("brano")?.toIntOrNull()

    override fun pronto(): Boolean = disponibile

    override fun leggi(identificativo: Int, testo: String, flush: Boolean) {
        val motore = voce ?: return
        if (flush) motore.setSpeechRate(velocita)
        val modo = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        motore.speak(testo, modo, null, "brano$identificativo")
    }

    override fun ferma() {
        voce?.stop()
    }

    override fun impostaVelocita(valore: Float) {
        velocita = valore
        voce?.setSpeechRate(valore.coerceAtLeast(0.1f))
    }

    override fun chiudi() {
        voce?.stop()
        voce?.shutdown()
        voce = null
    }
}

// ------------------------------------------------------------------ ElevenLabs

/**
 * Voce ElevenLabs. I brani accodati vengono sintetizzati in anticipo, uno alla volta,
 * e il lettore del brano seguente viene preparato mentre quello corrente suona: così
 * il passaggio è immediato e non si sente la rete.
 */
class MotoreEleven(
    private val contesto: Context,
    private val chiave: String,
    private val voceId: String
) : MotoreVoce {

    private class Richiesta(val id: Int, val testo: String)

    private class Pronto(
        val id: Int,
        val testo: String,
        val tempi: FloatArray,
        val file: File
    )

    override var ascoltatore: AscoltatoreVoce? = null
    override val velocitaImmediata = true

    private val rete = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private val daSintetizzare = ArrayDeque<Richiesta>()
    private val sintetizzate = ArrayDeque<Pronto>()
    private var sintesiInCorso = false

    private var corrente: MediaPlayer? = null
    private var datiCorrente: Pronto? = null
    private var successivo: MediaPlayer? = null
    private var datiSuccessivo: Pronto? = null
    private var successivoPronto = false
    private var avviaAppenaPronto = false

    private var velocita = 1.0f
    private var generazione = 0
    private var contatoreFile = 0

    override fun pronto(): Boolean = chiave.isNotBlank() && voceId.isNotBlank()

    override fun leggi(identificativo: Int, testo: String, flush: Boolean) {
        if (flush) {
            generazione++
            svuota()
        }
        daSintetizzare.addLast(Richiesta(identificativo, testo))
        avviaSintesi()
    }

    // ------------------------------------------------------------- sintesi

    private fun avviaSintesi() {
        if (sintesiInCorso) return
        val richiesta = daSintetizzare.pollFirst() ?: return
        sintesiInCorso = true
        val mia = generazione
        rete.execute {
            try {
                val audio = ElevenLabs.sintetizza(
                    chiave, voceId, ElevenLabs.MODELLO_PREDEFINITO, richiesta.testo
                )
                val file = File(contesto.cacheDir, "brano-${contatoreFile++ % 6}.mp3")
                FileOutputStream(file).use { uscita -> uscita.write(audio.mp3) }
                principale.post {
                    sintesiInCorso = false
                    if (mia == generazione) {
                        sintetizzate.addLast(
                            Pronto(richiesta.id, richiesta.testo, audio.tempi, file)
                        )
                        sistemaRiproduzione()
                        avviaSintesi()
                    }
                }
            } catch (errore: Exception) {
                principale.post {
                    sintesiInCorso = false
                    if (mia == generazione) {
                        ascoltatore?.fallita(richiesta.id, errore.message)
                    }
                }
            }
        }
    }

    // --------------------------------------------------------- riproduzione

    /** Avvia ciò che è pronto e prepara il brano dopo, in modo da non avere stacchi. */
    private fun sistemaRiproduzione() {
        if (corrente == null) promuovi()
        preparaSuccessivo()
    }

    private fun preparaSuccessivo() {
        if (successivo != null) return
        val dati = sintetizzate.pollFirst() ?: return
        val mia = generazione
        try {
            val lettore = MediaPlayer()
            lettore.setDataSource(dati.file.absolutePath)
            lettore.setOnPreparedListener {
                if (mia != generazione) return@setOnPreparedListener
                successivoPronto = true
                if (avviaAppenaPronto) {
                    avviaAppenaPronto = false
                    promuovi()
                }
            }
            lettore.setOnErrorListener { _, _, _ ->
                if (mia == generazione) ascoltatore?.fallita(dati.id, null)
                true
            }
            successivo = lettore
            datiSuccessivo = dati
            successivoPronto = false
            lettore.prepareAsync()
        } catch (errore: Exception) {
            ascoltatore?.fallita(dati.id, errore.message)
        }
    }

    /** Fa partire il brano preparato, se c'è e se è pronto. */
    private fun promuovi() {
        if (corrente != null) return
        val lettore = successivo
        val dati = datiSuccessivo
        if (lettore == null || dati == null) {
            preparaSuccessivo()
            return
        }
        if (!successivoPronto) {
            avviaAppenaPronto = true
            return
        }

        val mia = generazione
        successivo = null
        datiSuccessivo = null
        successivoPronto = false
        corrente = lettore
        datiCorrente = dati

        lettore.setOnCompletionListener {
            if (mia != generazione) return@setOnCompletionListener
            principale.post {
                if (mia != generazione) return@post
                ascoltatore?.finita(dati.id)
                avanza()
            }
        }
        applicaVelocita(lettore)
        lettore.start()
        principale.removeCallbacks(battito)
        principale.post(battito)
        preparaSuccessivo()
    }

    private fun avanza() {
        principale.removeCallbacks(battito)
        val vecchio = corrente
        corrente = null
        datiCorrente = null
        try {
            vecchio?.release()
        } catch (_: Exception) {
            // niente da fare
        }
        promuovi()
        preparaSuccessivo()
    }

    private val battito = object : Runnable {
        override fun run() {
            val lettore = corrente ?: return
            val dati = datiCorrente ?: return
            try {
                if (!lettore.isPlaying) return
                val secondi = lettore.currentPosition / 1000f
                val indice = indiceCarattere(dati.tempi, secondi)
                if (indice >= 0) {
                    val da = inizioParola(dati.testo, indice)
                    val a = fineParola(dati.testo, indice)
                    if (a > da) ascoltatore?.parolaCorrente(dati.id, da, a)
                }
                principale.postDelayed(this, 40)
            } catch (_: IllegalStateException) {
                // lettore rilasciato nel frattempo
            }
        }
    }

    private fun indiceCarattere(tempi: FloatArray, secondi: Float): Int {
        var trovato = -1
        for (i in tempi.indices) {
            val tempo = tempi[i]
            if (tempo < 0f) continue
            if (tempo <= secondi) trovato = i else break
        }
        return trovato
    }

    private fun inizioParola(testo: String, indice: Int): Int {
        if (indice >= testo.length) return testo.length
        if (testo[indice].isWhitespace()) return indice
        var da = indice
        while (da > 0 && !testo[da - 1].isWhitespace()) da--
        return da
    }

    private fun fineParola(testo: String, indice: Int): Int {
        if (indice >= testo.length) return testo.length
        if (testo[indice].isWhitespace()) return indice + 1
        var a = indice + 1
        while (a < testo.length && !testo[a].isWhitespace()) a++
        return a
    }

    private fun applicaVelocita(lettore: MediaPlayer) {
        try {
            val valore = velocita.coerceIn(0.25f, 4.0f)
            lettore.playbackParams = lettore.playbackParams.setSpeed(valore)
        } catch (_: Exception) {
            // alcuni dispositivi rifiutano certe velocità
        }
    }

    override fun ferma() {
        generazione++
        svuota()
    }

    private fun svuota() {
        principale.removeCallbacks(battito)
        daSintetizzare.clear()
        sintetizzate.clear()
        avviaAppenaPronto = false
        successivoPronto = false
        val uno = corrente
        val due = successivo
        corrente = null
        datiCorrente = null
        successivo = null
        datiSuccessivo = null
        try {
            uno?.release()
        } catch (_: Exception) {
        }
        try {
            due?.release()
        } catch (_: Exception) {
        }
    }

    override fun impostaVelocita(valore: Float) {
        velocita = valore
        val lettore = corrente ?: return
        try {
            if (lettore.isPlaying) applicaVelocita(lettore)
        } catch (_: IllegalStateException) {
            // si applicherà al brano seguente
        }
    }

    override fun chiudi() {
        ferma()
        rete.shutdown()
    }
}
