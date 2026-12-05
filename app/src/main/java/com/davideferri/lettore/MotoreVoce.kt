package com.davideferri.lettore

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/** Chi riceve l'avanzamento della voce: parola in corso, brano finito, errori. */
interface AscoltatoreVoce {
    fun parolaCorrente(identificativo: Int, da: Int, a: Int)
    fun finita(identificativo: Int)
    fun fallita(identificativo: Int, messaggio: String?)
}

/**
 * Sintesi vocale di Android, con i brani messi in coda.
 *
 * `leggi` con `flush` a vero interrompe tutto e riparte; con `flush` a falso accoda.
 * L'accodamento è ciò che evita le pause: il motore sintetizza il brano seguente
 * mentre pronuncia quello corrente e li attacca senza silenzio in mezzo.
 *
 * Fra le voci installate per la lingua corrente si cerca una voce femminile e si
 * abbassa appena l'intonazione: il timbro risulta più caldo. Se il telefono non ne ha,
 * resta la voce predefinita.
 */
class MotoreVoce(contesto: Context, private val avvisoPronto: () -> Unit) {

    var ascoltatore: AscoltatoreVoce? = null

    private val principale = Handler(Looper.getMainLooper())
    private var voce: TextToSpeech? = null
    private var disponibile = false
    private var velocita = 1.0f
    private var descrizione: String? = null

    init {
        voce = TextToSpeech(contesto, TextToSpeech.OnInitListener { stato ->
            val motore = voce
            if (stato == TextToSpeech.SUCCESS && motore != null) {
                val lingua = scegliLingua(motore)
                scegliVoceAvvolgente(motore, lingua)
                motore.setPitch(INTONAZIONE)
                motore.setSpeechRate(velocita)
                motore.setOnUtteranceProgressListener(progresso)
                disponibile = true
            }
            principale.post { avvisoPronto() }
        })
    }

    private fun scegliLingua(motore: TextToSpeech): Locale {
        val candidate = listOf(Locale.getDefault(), Locale.ITALIAN, Locale.US)
        for (lingua in candidate) {
            if (motore.isLanguageAvailable(lingua) >= TextToSpeech.LANG_AVAILABLE) {
                motore.language = lingua
                return lingua
            }
        }
        return Locale.getDefault()
    }

    /** Fra le voci della lingua scelta preferisce una femminile, locale e di qualità. */
    private fun scegliVoceAvvolgente(motore: TextToSpeech, lingua: Locale) {
        val tutte = try {
            motore.voices
        } catch (_: Exception) {
            null
        } ?: return

        val femminili = tutte.filter {
            it.locale?.language == lingua.language && sembraFemminile(it.name)
        }
        val scelta = femminili.maxByOrNull { punteggio(it) } ?: return
        try {
            motore.voice = scelta
            descrizione = scelta.name
        } catch (_: Exception) {
            // il motore può rifiutare una voce: resta quella predefinita
        }
    }

    private fun sembraFemminile(nome: String?): Boolean {
        val n = nome?.lowercase(Locale.ROOT) ?: return false
        return n.contains("female") || n.contains("#f") || n.contains("-f-") ||
            n.contains("_f_") || n.contains("donna") || n.contains("femm")
    }

    /** Voce locale e di qualità alta davanti a una che dipende dalla rete. */
    private fun punteggio(voce: Voice): Int {
        var valore = voce.quality
        if (!voce.isNetworkConnectionRequired) valore += 500
        return valore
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

    fun pronto(): Boolean = disponibile

    /** Nome della voce in uso, quando è stata scelta fra quelle installate. */
    fun descrizioneVoce(): String? = descrizione

    fun leggi(identificativo: Int, testo: String, flush: Boolean) {
        val motore = voce ?: return
        if (flush) motore.setSpeechRate(velocita)
        val modo = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        motore.speak(testo, modo, null, "brano$identificativo")
    }

    fun ferma() {
        voce?.stop()
    }

    fun impostaVelocita(valore: Float) {
        velocita = valore
        voce?.setSpeechRate(valore.coerceAtLeast(0.1f))
    }

    fun chiudi() {
        voce?.stop()
        voce?.shutdown()
        voce = null
    }

    private companion object {
        /** Poco sotto l'intonazione naturale: il timbro risulta più morbido. */
        const val INTONAZIONE = 0.95f
    }
}
