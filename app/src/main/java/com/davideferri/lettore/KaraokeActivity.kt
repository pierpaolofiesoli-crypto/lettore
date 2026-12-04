package com.davideferri.lettore

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.view.Menu
import android.view.MenuItem
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lettura karaoke: il testo del documento viene mostrato in chiaro e la parola
 * pronunciata in quel momento resta evidenziata, in sincrono con la voce.
 */
class KaraokeActivity : AppCompatActivity() {

    private class Blocco(val testo: String, val scostamento: Int)

    private val esecutore = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())
    private val evidenziatore = BackgroundColorSpan(COLORE_EVIDENZA)

    private lateinit var corpo: TextView
    private lateinit var scorrimento: ScrollView
    private lateinit var etichettaSezione: TextView
    private lateinit var pulsanteLettura: Button
    private lateinit var pulsanteVelocita: Button
    private lateinit var pulsantePrecedente: Button
    private lateinit var pulsanteSuccessivo: Button

    private var voce: TextToSpeech? = null
    private var vocePronta = false

    private var sezioni: List<String> = emptyList()
    private var sezioneCorrente = 0
    private var blocchi: List<Blocco> = emptyList()
    private var contenuto: Spannable = SpannableString("")

    private var inLettura = false
    private var velocita = 1.0f
    private var ultimaRiga = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_karaoke)

        val barra: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(barra)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        barra.setNavigationOnClickListener { finish() }

        corpo = findViewById(R.id.corpo)
        scorrimento = findViewById(R.id.scorrimento)
        etichettaSezione = findViewById(R.id.etichettaSezione)
        pulsanteLettura = findViewById(R.id.pulsanteLettura)
        pulsanteVelocita = findViewById(R.id.pulsanteVelocita)
        pulsantePrecedente = findViewById(R.id.pulsantePrecedente)
        pulsanteSuccessivo = findViewById(R.id.pulsanteSuccessivo)

        pulsanteLettura.setOnClickListener { alternaLettura() }
        pulsanteVelocita.setOnClickListener { chiediVelocita() }
        pulsantePrecedente.setOnClickListener { cambiaSezione(sezioneCorrente - 1) }
        pulsanteSuccessivo.setOnClickListener { cambiaSezione(sezioneCorrente + 1) }
        aggiornaVelocita()

        val uri = intent?.data
        val tipo = intent?.getStringExtra(EXTRA_TIPO)
        if (uri == null || tipo == null) {
            finish()
            return
        }

        preparaVoce()

        corpo.text = getString(R.string.estrazione_in_corso)
        esecutore.execute {
            try {
                val testo =
                    if (tipo == TIPO_PDF) EstrattoreTesto.daPdf(this, uri)
                    else EstrattoreTesto.daEpub(this, uri)
                val pezzi = dividiInSezioni(testo)
                principale.post {
                    if (pezzi.isEmpty()) {
                        corpo.text = getString(R.string.nessun_testo)
                    } else {
                        sezioni = pezzi
                        mostraSezione(0)
                    }
                }
            } catch (_: Exception) {
                principale.post { corpo.text = getString(R.string.error_open) }
            }
        }
    }

    // ------------------------------------------------------------------ voce

    private fun preparaVoce() {
        voce = TextToSpeech(this, TextToSpeech.OnInitListener { stato ->
            val motore = voce
            if (stato != TextToSpeech.SUCCESS || motore == null) {
                Toast.makeText(this, R.string.voce_assente, Toast.LENGTH_LONG).show()
            } else {
                val lingue = listOf(Locale.getDefault(), Locale.ITALIAN, Locale.US)
                for (lingua in lingue) {
                    if (motore.isLanguageAvailable(lingua) >= TextToSpeech.LANG_AVAILABLE) {
                        motore.language = lingua
                        break
                    }
                }
                motore.setSpeechRate(velocita)
                motore.setOnUtteranceProgressListener(ascoltatore)
                vocePronta = true
            }
        })
    }

    private val ascoltatore = object : UtteranceProgressListener() {

        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            val indice = indiceDi(utteranceId) ?: return
            if (indice < blocchi.size - 1) return
            principale.post {
                if (sezioneCorrente < sezioni.size - 1) {
                    mostraSezione(sezioneCorrente + 1)
                    avviaLettura(0)
                } else {
                    fermaLettura()
                }
            }
        }

        @Deprecated("richiesto dalla classe astratta")
        override fun onError(utteranceId: String?) {
            principale.post { fermaLettura() }
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            val indice = indiceDi(utteranceId) ?: return
            if (indice >= blocchi.size) return
            val scostamento = blocchi[indice].scostamento
            principale.post { evidenzia(scostamento + start, scostamento + end) }
        }
    }

    private fun indiceDi(utteranceId: String?): Int? =
        utteranceId?.removePrefix("blocco")?.toIntOrNull()

    // --------------------------------------------------------------- lettura

    private fun alternaLettura() {
        if (sezioni.isEmpty()) return
        if (!vocePronta) {
            Toast.makeText(this, R.string.voce_assente, Toast.LENGTH_SHORT).show()
            return
        }
        if (inLettura) fermaLettura() else avviaLettura(0)
    }

    private fun avviaLettura(daBlocco: Int) {
        val motore = voce ?: return
        if (velocita < VELOCITA_MINIMA) {
            Toast.makeText(this, R.string.velocita_zero, Toast.LENGTH_SHORT).show()
            return
        }
        motore.stop()
        motore.setSpeechRate(velocita)
        for (indice in daBlocco until blocchi.size) {
            val modo =
                if (indice == daBlocco) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            motore.speak(blocchi[indice].testo, modo, null, "blocco$indice")
        }
        inLettura = true
        aggiornaPulsanteLettura()
    }

    private fun fermaLettura() {
        voce?.stop()
        inLettura = false
        aggiornaPulsanteLettura()
        contenuto.removeSpan(evidenziatore)
    }

    private fun aggiornaPulsanteLettura() {
        pulsanteLettura.setText(
            if (inLettura) R.string.ferma_lettura else R.string.leggi_ad_alta_voce
        )
    }

    // -------------------------------------------------------------- velocita

    private fun chiediVelocita() {
        val contenitore = LinearLayout(this)
        contenitore.orientation = LinearLayout.VERTICAL
        val margine = (24 * resources.displayMetrics.density).toInt()
        contenitore.setPadding(margine, margine, margine, margine)

        val valore = TextView(this)
        valore.textSize = 18f
        valore.text = testoVelocita()
        contenitore.addView(valore)

        val cursore = SeekBar(this)
        cursore.max = (VELOCITA_MASSIMA * 10).toInt()
        cursore.progress = (velocita * 10).toInt()
        contenitore.addView(cursore)

        val nota = TextView(this)
        nota.textSize = 13f
        nota.setText(R.string.nota_velocita)
        contenitore.addView(nota)

        cursore.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(barra: SeekBar?, progresso: Int, da: Boolean) {
                velocita = progresso / 10f
                valore.text = testoVelocita()
                aggiornaVelocita()
            }

            override fun onStartTrackingTouch(barra: SeekBar?) = Unit

            override fun onStopTrackingTouch(barra: SeekBar?) {
                if (inLettura) {
                    if (velocita < VELOCITA_MINIMA) fermaLettura() else avviaLettura(0)
                }
            }
        })

        AlertDialog.Builder(this)
            .setTitle(R.string.velocita_titolo)
            .setView(contenitore)
            .setPositiveButton(R.string.chiudi, null)
            .show()
    }

    private fun testoVelocita(): String =
        String.format(Locale.getDefault(), "%.1fx", velocita)

    private fun aggiornaVelocita() {
        pulsanteVelocita.text = testoVelocita()
    }

    // --------------------------------------------------------------- sezioni

    private fun cambiaSezione(destinazione: Int) {
        if (sezioni.isEmpty()) return
        if (destinazione < 0 || destinazione > sezioni.size - 1) return
        val stavaLeggendo = inLettura
        fermaLettura()
        mostraSezione(destinazione)
        if (stavaLeggendo) avviaLettura(0)
    }

    private fun mostraSezione(indice: Int) {
        sezioneCorrente = indice.coerceIn(0, sezioni.size - 1)
        corpo.setText(SpannableString(sezioni[sezioneCorrente]), TextView.BufferType.SPANNABLE)
        contenuto = corpo.text as Spannable
        blocchi = dividiInBlocchi(sezioni[sezioneCorrente])
        ultimaRiga = -1
        scorrimento.scrollTo(0, 0)
        etichettaSezione.text =
            getString(R.string.sezione, sezioneCorrente + 1, sezioni.size)
        val piuDiUna = sezioni.size > 1
        pulsantePrecedente.isEnabled = piuDiUna && sezioneCorrente > 0
        pulsanteSuccessivo.isEnabled = piuDiUna && sezioneCorrente < sezioni.size - 1
    }

    /** Spezza il testo in sezioni visualizzabili, tagliando a fine paragrafo. */
    private fun dividiInSezioni(testo: String): List<String> {
        if (testo.isBlank()) return emptyList()
        val risultato = ArrayList<String>()
        var inizio = 0
        while (inizio < testo.length) {
            var fine = (inizio + SEZIONE_MASSIMA).coerceAtMost(testo.length)
            if (fine < testo.length) {
                val taglio = testo.lastIndexOf("\n\n", fine)
                if (taglio > inizio + SEZIONE_MASSIMA / 4) fine = taglio + 2
            }
            risultato.add(testo.substring(inizio, fine))
            inizio = fine
        }
        return risultato
    }

    /** Spezza una sezione in enunciati che il motore vocale accetta. */
    private fun dividiInBlocchi(testo: String): List<Blocco> {
        val risultato = ArrayList<Blocco>()
        var inizio = 0
        while (inizio < testo.length) {
            var fine = (inizio + BLOCCO_MASSIMO).coerceAtMost(testo.length)
            if (fine < testo.length) {
                val taglio = testo.lastIndexOfAny(
                    charArrayOf('\n', '.', '!', '?', ';', ':', '\t'),
                    fine - 1
                )
                if (taglio > inizio + BLOCCO_MASSIMO / 5) fine = taglio + 1
            }
            risultato.add(Blocco(testo.substring(inizio, fine), inizio))
            inizio = fine
        }
        return risultato
    }

    // ------------------------------------------------------------- evidenza

    private fun evidenzia(inizio: Int, fine: Int) {
        if (inizio < 0 || fine > contenuto.length || fine <= inizio) return
        contenuto.removeSpan(evidenziatore)
        contenuto.setSpan(evidenziatore, inizio, fine, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        scorriSu(inizio)
    }

    private fun scorriSu(posizione: Int) {
        val disposizione = corpo.layout ?: return
        val riga = disposizione.getLineForOffset(posizione)
        if (riga == ultimaRiga) return
        ultimaRiga = riga
        val alto = disposizione.getLineTop(riga) + corpo.paddingTop
        val obiettivo = (alto - scorrimento.height / 3).coerceAtLeast(0)
        scorrimento.smoothScrollTo(0, obiettivo)
    }

    // ----------------------------------------------------------------- menu

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_karaoke, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.azione_riparti -> {
                cambiaSezione(0)
                avviaLettura(0)
                true
            }
            R.id.azione_velocita -> {
                chiediVelocita()
                true
            }
            R.id.azione_chiudi -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        voce?.stop()
        voce?.shutdown()
        voce = null
        esecutore.shutdown()
    }

    companion object {
        const val EXTRA_TIPO = "tipo"
        const val TIPO_PDF = "pdf"
        const val TIPO_EPUB = "epub"

        private val COLORE_EVIDENZA = 0xFFFFE082.toInt()
        private const val SEZIONE_MASSIMA = 30000
        private const val BLOCCO_MASSIMO = 2000
        private const val VELOCITA_MINIMA = 0.1f
        private const val VELOCITA_MASSIMA = 2.7f
    }
}
