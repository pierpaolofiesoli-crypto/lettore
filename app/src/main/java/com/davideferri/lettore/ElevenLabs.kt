package com.davideferri.lettore

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Client minimo per la sintesi vocale di ElevenLabs.
 *
 * Si usa l'endpoint "with-timestamps", che insieme all'audio restituisce il tempo di
 * inizio di ogni carattere del testo: è quello che tiene il karaoke in sincrono.
 * La chiave API resta sul telefono, inserita dall'utente, e non è mai nel codice.
 */
object ElevenLabs {

    const val MODELLO_PREDEFINITO = "eleven_flash_v2_5"
    private const val BASE = "https://api.elevenlabs.io/v1"

    class Voce(val id: String, val nome: String) {
        override fun toString(): String = nome
    }

    /** Audio di una frase e tempo di inizio, in secondi, di ogni suo carattere. */
    class Audio(val mp3: ByteArray, val tempi: FloatArray)

    class ErroreApi(val codice: Int, messaggio: String) : IOException(messaggio)

    fun voci(chiave: String): List<Voce> {
        val risposta = chiamata("$BASE/voices", chiave, null)
        val elenco = JSONObject(risposta).optJSONArray("voices") ?: JSONArray()
        val risultato = ArrayList<Voce>()
        for (i in 0 until elenco.length()) {
            val voce = elenco.optJSONObject(i) ?: continue
            val id = voce.optString("voice_id")
            val nome = voce.optString("name", id)
            if (id.isNotEmpty()) risultato.add(Voce(id, nome))
        }
        return risultato
    }

    fun sintetizza(chiave: String, voceId: String, modello: String, testo: String): Audio {
        val corpo = JSONObject()
        corpo.put("text", testo)
        corpo.put("model_id", modello)
        val indirizzo = "$BASE/text-to-speech/$voceId/with-timestamps?output_format=mp3_44100_128"
        val risposta = chiamata(indirizzo, chiave, corpo.toString())

        val radice = JSONObject(risposta)
        val mp3 = Base64.decode(radice.getString("audio_base64"), Base64.DEFAULT)
        val allineamento = radice.optJSONObject("alignment")
            ?: radice.optJSONObject("normalized_alignment")
        val tempi = FloatArray(testo.length) { -1f }
        val inizi = allineamento?.optJSONArray("character_start_times_seconds")
        if (inizi != null) {
            val quanti = minOf(inizi.length(), testo.length)
            for (i in 0 until quanti) tempi[i] = inizi.optDouble(i, -1.0).toFloat()
        }
        return Audio(mp3, tempi)
    }

    private fun chiamata(indirizzo: String, chiave: String, corpo: String?): String {
        val connessione = URL(indirizzo).openConnection() as HttpURLConnection
        try {
            connessione.connectTimeout = 15000
            connessione.readTimeout = 90000
            connessione.setRequestProperty("xi-api-key", chiave)
            connessione.setRequestProperty("Accept", "application/json")
            if (corpo != null) {
                connessione.requestMethod = "POST"
                connessione.doOutput = true
                connessione.setRequestProperty("Content-Type", "application/json")
                connessione.outputStream.use { uscita ->
                    uscita.write(corpo.toByteArray(StandardCharsets.UTF_8))
                }
            } else {
                connessione.requestMethod = "GET"
            }

            val codice = connessione.responseCode
            val flusso = if (codice in 200..299) {
                connessione.inputStream
            } else {
                connessione.errorStream
            }
            val testo = flusso?.use { entrata ->
                BufferedReader(entrata.reader(StandardCharsets.UTF_8)).readText()
            } ?: ""

            if (codice !in 200..299) {
                throw ErroreApi(codice, descrizione(codice, testo))
            }
            return testo
        } finally {
            connessione.disconnect()
        }
    }

    /** Traduce in chiaro gli errori che capitano più spesso. */
    private fun descrizione(codice: Int, corpo: String): String {
        val dettaglio = try {
            val oggetto = JSONObject(corpo).optJSONObject("detail")
            oggetto?.optString("message").takeUnless { it.isNullOrBlank() }
                ?: JSONObject(corpo).optString("detail").takeUnless { it.isBlank() }
        } catch (_: Exception) {
            null
        }
        val base = when (codice) {
            401 -> "chiave API non valida"
            403 -> "accesso negato: controlla i permessi della chiave"
            404 -> "voce non trovata"
            422 -> "richiesta rifiutata dal servizio"
            429 -> "troppe richieste o credito esaurito"
            else -> "errore $codice"
        }
        return if (dettaglio.isNullOrBlank()) base else "$base ($dettaglio)"
    }
}
