package com.davideferri.lettore

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/** Chi riceve l'avanzamento della voce, frase per frase e parola per parola. */
interface AscoltatoreVoce {
    fun parolaCorrente(identificativo: Int, da: Int, a: Int)
    fun finita(identificativo: Int)
    fun fallita(identificativo: Int, messaggio: String?)
}

/**
 * Una voce che legge una frase per volta. Due realizzazioni: la sintesi di sistema,
 * gratuita e senza rete, e ElevenLabs, a pagamento e con la voce scelta dall'utente.
 */
interface MotoreVoce {
    var ascoltatore: AscoltatoreVoce?
    fun pronto(): Boolean
    fun leggi(identificativo: Int, testo: String, prossimo: String?)
    fun ferma()
    fun impostaVelocita(valore: Float)
    fun chiudi()

    /** Vero se il cambio di velocità vale già sulla frase in corso. */
    val velocitaImmediata: Boolean
}

// --------------------------------------------------------------------- sistema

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
        utteranceId?.removePrefix("frase")?.toIntOrNull()

    override fun pronto(): Boolean = disponibile

    override fun leggi(identificativo: Int, testo: String, prossimo: String?) {
        val motore = voce ?: return
        motore.setSpeechRate(velocita)
        motore.speak(testo, TextToSpeech.QUEUE_FLUSH, null, "frase$identificativo")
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
 * Chiede a ElevenLabs l'audio della frase insieme ai tempi di ogni carattere, lo riproduce
 * e segnala la parola in corso confrontando i tempi con la posizione della riproduzione.
 * Mentre una frase suona, la successiva viene già scaricata: senza questo la pausa fra
 * due frasi sarebbe quella di una richiesta di rete.
 */
class MotoreEleven(
    private val contesto: Context,
    private val chiave: String,
    private val voceId: String
) : MotoreVoce {

    override var ascoltatore: AscoltatoreVoce? = null
    override val velocitaImmediata = true

    private val rete = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private var lettore: MediaPlayer? = null
    private var velocita = 1.0f
    private var generazione = 0
    private var alternanza = false

    private var idCorrente = -1
    private var testoCorrente = ""
    private var tempiCorrenti = FloatArray(0)

    private var testoInCache: String? = null
    private var audioInCache: ElevenLabs.Audio? = null

    override fun pronto(): Boolean = chiave.isNotBlank() && voceId.isNotBlank()

    override fun leggi(identificativo: Int, testo: String, prossimo: String?) {
        val mia = ++generazione
        fermaRiproduzione()
        idCorrente = identificativo
        testoCorrente = testo

        val pronta = if (testoInCache == testo) audioInCache else null
        if (pronta != null) {
            testoInCache = null
            audioInCache = null
            avvia(mia, identificativo, testo, pronta, prossimo)
            return
        }

        rete.execute {
            try {
                val audio = ElevenLabs.sintetizza(
                    chiave, voceId, ElevenLabs.MODELLO_PREDEFINITO, testo
                )
                principale.post {
                    if (mia == generazione) avvia(mia, identificativo, testo, audio, prossimo)
                }
            } catch (errore: Exception) {
                principale.post {
                    if (mia == generazione) {
                        ascoltatore?.fallita(identificativo, errore.message)
                    }
                }
            }
        }
    }

    private fun avvia(
        mia: Int,
        identificativo: Int,
        testo: String,
        audio: ElevenLabs.Audio,
        prossimo: String?
    ) {
        try {
            alternanza = !alternanza
            val file = File(contesto.cacheDir, if (alternanza) "frase-a.mp3" else "frase-b.mp3")
            FileOutputStream(file).use { uscita -> uscita.write(audio.mp3) }

            tempiCorrenti = audio.tempi
            testoCorrente = testo
            idCorrente = identificativo

            val nuovo = MediaPlayer()
            nuovo.setDataSource(file.absolutePath)
            nuovo.setOnPreparedListener { pronto ->
                if (mia != generazione) {
                    pronto.release()
                } else {
                    applicaVelocita(pronto)
                    pronto.start()
                    principale.removeCallbacks(battito)
                    principale.post(battito)
                }
            }
            nuovo.setOnCompletionListener {
                if (mia == generazione) {
                    principale.removeCallbacks(battito)
                    ascoltatore?.finita(identificativo)
                }
            }
            nuovo.setOnErrorListener { _, _, _ ->
                if (mia == generazione) ascoltatore?.fallita(identificativo, null)
                true
            }
            lettore = nuovo
            nuovo.prepareAsync()

            if (!prossimo.isNullOrBlank()) preleva(mia, prossimo)
        } catch (errore: Exception) {
            ascoltatore?.fallita(identificativo, errore.message)
        }
    }

    /** Scarica in anticipo la frase successiva. */
    private fun preleva(mia: Int, testo: String) {
        rete.execute {
            try {
                val audio = ElevenLabs.sintetizza(
                    chiave, voceId, ElevenLabs.MODELLO_PREDEFINITO, testo
                )
                principale.post {
                    if (mia == generazione) {
                        testoInCache = testo
                        audioInCache = audio
                    }
                }
            } catch (_: Exception) {
                // il prelievo anticipato può fallire senza conseguenze: si riprova al momento
            }
        }
    }

    private val battito = object : Runnable {
        override fun run() {
            val corrente = lettore ?: return
            try {
                if (!corrente.isPlaying) return
                val secondi = corrente.currentPosition / 1000f
                val indice = indiceCarattere(tempiCorrenti, secondi)
                if (indice >= 0) {
                    val da = inizioParola(testoCorrente, indice)
                    val a = fineParola(testoCorrente, indice)
                    if (a > da) ascoltatore?.parolaCorrente(idCorrente, da, a)
                }
                principale.postDelayed(this, 40)
            } catch (_: IllegalStateException) {
                // il lettore è stato rilasciato nel frattempo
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
            // alcuni dispositivi rifiutano certe velocità: si resta a quella normale
        }
    }

    override fun ferma() {
        generazione++
        fermaRiproduzione()
    }

    private fun fermaRiproduzione() {
        principale.removeCallbacks(battito)
        val corrente = lettore
        lettore = null
        try {
            corrente?.release()
        } catch (_: Exception) {
            // niente da fare
        }
    }

    override fun impostaVelocita(valore: Float) {
        velocita = valore
        val corrente = lettore ?: return
        try {
            if (corrente.isPlaying) applicaVelocita(corrente)
        } catch (_: IllegalStateException) {
            // lettore non pronto: la velocità si applicherà alla prossima frase
        }
    }

    override fun chiudi() {
        ferma()
        rete.shutdown()
    }
}
