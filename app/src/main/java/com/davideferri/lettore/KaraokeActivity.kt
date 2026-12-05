package com.davideferri.lettore

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.GestureDetector
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lettura karaoke. Due modalità sulla stessa base:
 *
 * - normale: il testo resta visibile, la frase in lettura è evidenziata e la parola
 *   pronunciata lo è più intensamente; i tasti ‹ › si spostano di frase;
 * - Karaoke Plus: schermata blu che mostra una frase per volta, con le parole già
 *   pronunciate in giallo, e passa da sola alla frase seguente.
 *
 * L'unità di lettura è la frase: ogni frase è un enunciato della sintesi vocale, così
 * spostarsi, ripartire e cambiare velocità funzionano allo stesso modo nelle due modalità.
 */
class KaraokeActivity : AppCompatActivity(), AscoltatoreVoce {

    private class Frase(val testo: String, val inizio: Int)

    /** Pezzo di testo consegnato alla voce in un solo colpo: più frasi di fila. */
    private class Brano(val inizio: Int, val primaFrase: Int, val ultimaFrase: Int)

    private class Sezione(val testo: String, val inizio: Int)

    private val esecutore = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private val spanFrase = BackgroundColorSpan(COLORE_FRASE)
    private val spanParola = BackgroundColorSpan(COLORE_PAROLA)
    private val spanLette = ForegroundColorSpan(COLORE_LETTE)
    private val spanTrovato = BackgroundColorSpan(COLORE_TROVATO)

    private lateinit var vistaNormale: View
    private lateinit var corpo: TextView
    private lateinit var scorrimento: ScrollView
    private lateinit var etichettaPosizione: TextView
    private lateinit var pulsanteLettura: Button
    private lateinit var pulsanteVelocita: Button
    private lateinit var pulsantePrecedente: Button
    private lateinit var pulsanteSuccessivo: Button

    private lateinit var vistaPlus: View
    private lateinit var frasePlus: TextView
    private lateinit var etichettaPlus: TextView
    private lateinit var pulsanteLetturaPlus: Button
    private lateinit var pulsanteVelocitaPlus: Button
    private lateinit var pulsantePrecedentePlus: Button
    private lateinit var pulsanteSuccessivoPlus: Button

    private var motore: MotoreVoce? = null
    private var ultimaRicerca = ""
    private var ultimaPosizioneTrovata = -1


    private var testoCompleto = ""
    private var sezioni: List<Sezione> = emptyList()
    private var frasi: List<Frase> = emptyList()
    private var contenuto: Spannable = SpannableString("")
    private var testoPlus: Spannable = SpannableString("")

    private val braniInCorso = LinkedHashMap<Int, Brano>()
    private var prossimoIdBrano = 0
    private var prossimaFraseDaAccodare = 0

    private var fraseCorrente = 0
    private var sezioneMostrata = -1
    private var inLettura = false
    private var plusAttivo = false
    private var velocita = 1.0f
    private var ultimaRiga = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_karaoke)

        val barra: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(barra)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        barra.setNavigationOnClickListener { finish() }

        vistaNormale = findViewById(R.id.vistaNormale)
        scostaDalleBarre(vistaNormale)
        corpo = findViewById(R.id.corpo)
        scorrimento = findViewById(R.id.scorrimento)
        etichettaPosizione = findViewById(R.id.etichettaPosizione)
        pulsanteLettura = findViewById(R.id.pulsanteLettura)
        pulsanteVelocita = findViewById(R.id.pulsanteVelocita)
        pulsantePrecedente = findViewById(R.id.pulsantePrecedente)
        pulsanteSuccessivo = findViewById(R.id.pulsanteSuccessivo)

        vistaPlus = findViewById(R.id.vistaPlus)
        frasePlus = findViewById(R.id.frasePlus)
        etichettaPlus = findViewById(R.id.etichettaPlus)
        pulsanteLetturaPlus = findViewById(R.id.pulsanteLetturaPlus)
        pulsanteVelocitaPlus = findViewById(R.id.pulsanteVelocitaPlus)
        pulsantePrecedentePlus = findViewById(R.id.pulsantePrecedentePlus)
        pulsanteSuccessivoPlus = findViewById(R.id.pulsanteSuccessivoPlus)

        corpo.setOnTouchListener { _, evento -> gesti.onTouchEvent(evento) }

        pulsanteLettura.setOnClickListener { alternaLettura() }
        pulsanteLetturaPlus.setOnClickListener { alternaLettura() }
        pulsanteVelocita.setOnClickListener { chiediVelocita() }
        pulsanteVelocitaPlus.setOnClickListener { chiediVelocita() }
        pulsantePrecedente.setOnClickListener { vaiAllaFrase(fraseCorrente - 1) }
        pulsanteSuccessivo.setOnClickListener { vaiAllaFrase(fraseCorrente + 1) }
        pulsantePrecedentePlus.setOnClickListener { vaiAllaFrase(fraseCorrente - 1) }
        pulsanteSuccessivoPlus.setOnClickListener { vaiAllaFrase(fraseCorrente + 1) }
        findViewById<Button>(R.id.pulsanteEsciPlus).setOnClickListener { chiudiPlus() }
        findViewById<Button>(R.id.pulsantePlus).setOnClickListener { apriPlus() }

        aggiornaVelocita()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (plusAttivo) {
                    chiudiPlus()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val uri = intent?.data
        val tipo = intent?.getStringExtra(EXTRA_TIPO)
        if (uri == null || tipo == null) {
            finish()
            return
        }

        preparaMotore()

        corpo.text = getString(R.string.estrazione_in_corso)
        esecutore.execute {
            try {
                val testo =
                    if (tipo == TIPO_PDF) EstrattoreTesto.daPdf(this, uri)
                    else EstrattoreTesto.daEpub(this, uri)
                val pezzi = dividiInSezioni(testo)
                val enunciati = dividiInFrasi(testo)
                principale.post {
                    if (enunciati.isEmpty()) {
                        corpo.text = getString(R.string.nessun_testo)
                    } else {
                        testoCompleto = testo
                        sezioni = pezzi
                        frasi = enunciati
                        fraseCorrente = 0
                        if (intent?.getBooleanExtra(EXTRA_PLUS, false) == true) {
                            apriPlus()
                        } else {
                            aggiornaVista()
                            Toast.makeText(
                                this,
                                R.string.suggerimento_doppio_tocco,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            } catch (_: Exception) {
                principale.post { corpo.text = getString(R.string.error_open) }
            }
        }
    }

    // ----------------------------------------------------------- motore voce

    private fun preparaMotore() {
        if (motore != null) return
        val nuovo = MotoreVoce(this) { aggiornaSottotitolo() }
        nuovo.ascoltatore = this
        nuovo.impostaVelocita(velocita)
        motore = nuovo
        aggiornaSottotitolo()
    }

    private fun aggiornaSottotitolo() {
        val nome = motore?.descrizioneVoce()
        supportActionBar?.subtitle = if (nome.isNullOrBlank()) {
            getString(R.string.voce_sistema)
        } else {
            getString(R.string.voce_scelta, nome)
        }
    }

    // ------------------------------------------------- tocco sul testo

    /** Doppio tocco su una frase: la lettura riprende da quella frase. */
    private val gesti by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {

            override fun onDown(evento: MotionEvent): Boolean = true

            override fun onDoubleTap(evento: MotionEvent): Boolean {
                leggiDallaPosizione(evento.x, evento.y)
                return true
            }
        })
    }

    private fun leggiDallaPosizione(x: Float, y: Float) {
        if (frasi.isEmpty() || sezioneMostrata < 0) return
        val disposizione = corpo.layout ?: return
        val verticale = (y - corpo.totalPaddingTop).toInt().coerceAtLeast(0)
        val riga = disposizione.getLineForVertical(verticale)
        val orizzontale = x - corpo.totalPaddingLeft
        val posizione = disposizione.getOffsetForHorizontal(riga, orizzontale)
        val globale = sezioni[sezioneMostrata].inizio + posizione
        avviaLettura(indiceFrasePer(globale))
    }

    // ------------------------------------------------------- avanzamento voce

    override fun parolaCorrente(identificativo: Int, da: Int, a: Int) {
        val brano = braniInCorso[identificativo] ?: return
        if (frasi.isEmpty()) return
        val globaleDa = brano.inizio + da
        val globaleA = brano.inizio + a
        val indice = indiceFrasePer(globaleDa)
        if (indice != fraseCorrente) {
            fraseCorrente = indice
            aggiornaVista()
        }
        evidenziaGlobale(globaleDa, globaleA)
    }

    override fun finita(identificativo: Int) {
        if (braniInCorso.remove(identificativo) == null) return
        if (!inLettura) return
        // Tiene la coda piena: il brano seguente parte senza attese.
        val accodato = accodaBrano(false)
        if (!accodato && braniInCorso.isEmpty()) fermaLettura()
    }

    override fun fallita(identificativo: Int, messaggio: String?) {
        if (!inLettura) return
        fermaLettura()
        val avviso = if (messaggio.isNullOrBlank()) {
            getString(R.string.voce_errore)
        } else {
            getString(R.string.voce_errore_dettaglio, messaggio)
        }
        Toast.makeText(this, avviso, Toast.LENGTH_LONG).show()
    }

    // --------------------------------------------------------------- lettura

    private fun alternaLettura() {
        if (frasi.isEmpty()) return
        if (motore?.pronto() != true) {
            Toast.makeText(this, R.string.voce_assente, Toast.LENGTH_SHORT).show()
            return
        }
        if (inLettura) fermaLettura() else avviaLettura(fraseCorrente)
    }

    /**
     * Avvia la lettura dalla frase indicata. La voce riceve brani di più frasi, non
     * una frase per volta: dentro un brano le uniche pause sono quelle che la sintesi
     * mette da sé sul punto. I brani successivi vengono accodati subito, così la voce
     * non si ferma mai in attesa del prossimo.
     */
    private fun avviaLettura(daFrase: Int) {
        val corrente = motore ?: return
        if (frasi.isEmpty()) return
        if (velocita < VELOCITA_MINIMA) {
            Toast.makeText(this, R.string.velocita_zero, Toast.LENGTH_SHORT).show()
            return
        }
        braniInCorso.clear()
        contenuto.removeSpan(spanTrovato)
        prossimaFraseDaAccodare = daFrase.coerceIn(0, frasi.size - 1)
        fraseCorrente = prossimaFraseDaAccodare
        inLettura = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        aggiornaVista()
        corrente.impostaVelocita(velocita)
        accodaBrano(true)
        accodaBrano(false)
        accodaBrano(false)
        aggiornaPulsantiLettura()
    }

    /**
     * Prepara il brano che inizia dalla prima frase non ancora accodata e lo consegna
     * alla voce. Il primo brano è più corto, per iniziare a sentire la voce subito.
     */
    private fun accodaBrano(primo: Boolean): Boolean {
        val corrente = motore ?: return false
        if (prossimaFraseDaAccodare >= frasi.size) return false

        val limite = if (primo) BRANO_PRIMO else BRANO_MASSIMO
        val prima = prossimaFraseDaAccodare
        val inizio = frasi[prima].inizio
        var ultima = prima
        while (ultima + 1 < frasi.size) {
            val seguente = frasi[ultima + 1]
            if (seguente.inizio + seguente.testo.length - inizio > limite) break
            ultima++
        }
        val fine = frasi[ultima].inizio + frasi[ultima].testo.length
        if (fine <= inizio) return false

        // Capi riga e tabulazioni diventano spazi: un carattere per un carattere, così
        // le posizioni restano quelle del testo mostrato e l'evidenza resta allineata.
        val testo = testoCompleto.substring(inizio, fine)
            .replace('\n', ' ')
            .replace('\t', ' ')

        val id = prossimoIdBrano++
        braniInCorso[id] = Brano(inizio, prima, ultima)
        prossimaFraseDaAccodare = ultima + 1
        corrente.leggi(id, testo, primo)
        return true
    }

    private fun fermaLettura() {
        motore?.ferma()
        braniInCorso.clear()
        inLettura = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        aggiornaPulsantiLettura()
        contenuto.removeSpan(spanParola)
        testoPlus.removeSpan(spanLette)
    }

    /** Sposta di una frase: se la voce è attiva riparte da lì, altrimenti aggiorna la vista. */
    private fun vaiAllaFrase(indice: Int) {
        if (frasi.isEmpty()) return
        if (indice < 0 || indice >= frasi.size) return
        if (inLettura) {
            avviaLettura(indice)
        } else {
            fraseCorrente = indice
            aggiornaVista()
        }
    }

    /** Indice della frase che contiene una posizione del testo completo. */
    private fun indiceFrasePer(posizione: Int): Int {
        var basso = 0
        var alto = frasi.size - 1
        var trovato = 0
        while (basso <= alto) {
            val mezzo = (basso + alto) / 2
            if (frasi[mezzo].inizio <= posizione) {
                trovato = mezzo
                basso = mezzo + 1
            } else {
                alto = mezzo - 1
            }
        }
        return trovato
    }

    private fun aggiornaPulsantiLettura() {
        val etichetta = if (inLettura) R.string.ferma_lettura else R.string.leggi_ad_alta_voce
        pulsanteLettura.setText(etichetta)
        pulsanteLetturaPlus.setText(
            if (inLettura) R.string.pausa_breve else R.string.leggi_breve
        )
    }

    // ----------------------------------------------------------- Karaoke Plus

    private fun apriPlus() {
        if (frasi.isEmpty()) return
        plusAttivo = true
        vistaPlus.visibility = View.VISIBLE
        vistaNormale.visibility = View.INVISIBLE
        supportActionBar?.hide()
        barreDiSistema(window, false)
        aggiornaVista()
    }

    private fun chiudiPlus() {
        plusAttivo = false
        vistaPlus.visibility = View.GONE
        vistaNormale.visibility = View.VISIBLE
        supportActionBar?.show()
        barreDiSistema(window, true)
        aggiornaVista()
    }

    // ----------------------------------------------------------------- vista

    private fun aggiornaVista() {
        if (frasi.isEmpty()) return
        val frase = frasi[fraseCorrente]
        if (plusAttivo) {
            testoPlus = SpannableString(frase.testo)
            frasePlus.setText(testoPlus, TextView.BufferType.SPANNABLE)
            testoPlus = frasePlus.text as Spannable
            etichettaPlus.text =
                getString(R.string.frase_di, fraseCorrente + 1, frasi.size)
        } else {
            mostraSezioneDi(frase.inizio)
            evidenziaFrase(frase)
            etichettaPosizione.text = getString(
                R.string.posizione_karaoke,
                fraseCorrente + 1,
                frasi.size,
                sezioneMostrata + 1,
                sezioni.size
            )
        }
        aggiornaPulsantiLettura()
        val haPrecedente = fraseCorrente > 0
        val haSuccessiva = fraseCorrente < frasi.size - 1
        pulsantePrecedente.isEnabled = haPrecedente
        pulsanteSuccessivo.isEnabled = haSuccessiva
        pulsantePrecedentePlus.isEnabled = haPrecedente
        pulsanteSuccessivoPlus.isEnabled = haSuccessiva
    }

    private fun mostraSezioneDi(posizione: Int) {
        val indice = indiceSezione(posizione)
        if (indice == sezioneMostrata) return
        sezioneMostrata = indice
        corpo.setText(SpannableString(sezioni[indice].testo), TextView.BufferType.SPANNABLE)
        contenuto = corpo.text as Spannable
        ultimaRiga = -1
    }

    private fun indiceSezione(posizione: Int): Int {
        var trovato = 0
        for (i in sezioni.indices) {
            if (sezioni[i].inizio <= posizione) trovato = i else break
        }
        return trovato
    }

    private fun evidenziaFrase(frase: Frase) {
        val base = sezioni[sezioneMostrata].inizio
        val da = (frase.inizio - base).coerceIn(0, contenuto.length)
        val a = (da + frase.testo.length).coerceIn(da, contenuto.length)
        contenuto.removeSpan(spanFrase)
        contenuto.removeSpan(spanParola)
        if (a > da) {
            contenuto.setSpan(spanFrase, da, a, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            scorriSu(da)
        }
    }

    /** Evidenzia la parola in corso, con posizioni riferite al testo completo. */
    private fun evidenziaGlobale(da: Int, a: Int) {
        if (a <= da || frasi.isEmpty()) return
        if (plusAttivo) {
            val frase = frasi[fraseCorrente]
            val fine = (a - frase.inizio).coerceIn(0, testoPlus.length)
            if (fine <= 0) return
            testoPlus.removeSpan(spanLette)
            testoPlus.setSpan(spanLette, 0, fine, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            return
        }
        if (sezioneMostrata < 0) return
        val base = sezioni[sezioneMostrata].inizio
        val inizio = (da - base).coerceIn(0, contenuto.length)
        val fine = (a - base).coerceIn(inizio, contenuto.length)
        if (fine <= inizio) return
        contenuto.removeSpan(spanParola)
        contenuto.setSpan(spanParola, inizio, fine, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        scorriSu(inizio)
    }

    private fun scorriSu(posizione: Int) {
        val disposizione = corpo.layout ?: return
        if (posizione > corpo.text.length) return
        val riga = disposizione.getLineForOffset(posizione)
        if (riga == ultimaRiga) return
        ultimaRiga = riga
        val alto = disposizione.getLineTop(riga) + corpo.paddingTop
        val obiettivo = (alto - scorrimento.height / 3).coerceAtLeast(0)
        scorrimento.smoothScrollTo(0, obiettivo)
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
                motore?.impostaVelocita(velocita)
            }

            override fun onStartTrackingTouch(barra: SeekBar?) = Unit

            override fun onStopTrackingTouch(barra: SeekBar?) {
                if (!inLettura) return
                if (velocita < VELOCITA_MINIMA) {
                    fermaLettura()
                } else {
                    // la sintesi di sistema applica la velocità dal brano seguente
                    avviaLettura(fraseCorrente)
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
        val etichetta = testoVelocita()
        pulsanteVelocita.text = etichetta
        pulsanteVelocitaPlus.text = etichetta
    }

    // -------------------------------------------------------- suddivisioni

    /** Sezioni visualizzabili, tagliate a fine paragrafo. */
    private fun dividiInSezioni(testo: String): List<Sezione> {
        if (testo.isBlank()) return emptyList()
        val risultato = ArrayList<Sezione>()
        var inizio = 0
        while (inizio < testo.length) {
            var fine = (inizio + SEZIONE_MASSIMA).coerceAtMost(testo.length)
            if (fine < testo.length) {
                val taglio = testo.lastIndexOf("\n\n", fine)
                if (taglio > inizio + SEZIONE_MASSIMA / 4) fine = taglio + 2
            }
            risultato.add(Sezione(testo.substring(inizio, fine), inizio))
            inizio = fine
        }
        return risultato
    }

    /**
     * Frasi: si stacca solo dove un lettore si fermerebbe, cioè sul punto (e sui suoi
     * parenti: esclamativo, interrogativo, puntini) seguito da spazio o da fine testo,
     * e in corrispondenza di una riga vuota, che chiude un paragrafo.
     *
     * Non si stacca sui ritorni a capo interni, sulle tabulazioni, sul punto e virgola
     * né sui due punti: erano loro a spezzettare la lettura, perché nei PDF le righe
     * vanno a capo in mezzo alle frasi.
     */
    private fun dividiInFrasi(testo: String): List<Frase> {
        val risultato = ArrayList<Frase>()
        var inizio = 0
        var i = 0
        while (i < testo.length) {
            val carattere = testo[i]
            var chiude = false
            var fineFrase = i + 1
            var ripresa = i + 1

            if (carattere == '.' || carattere == '!' || carattere == '?' || carattere == '\u2026') {
                if (i + 1 >= testo.length || testo[i + 1].isWhitespace()) {
                    chiude = true
                }
            } else if (carattere == '\n') {
                // Conta quante righe consecutive: due o più significano paragrafo chiuso.
                var j = i
                var righe = 0
                while (j < testo.length && testo[j].isWhitespace()) {
                    if (testo[j] == '\n') righe++
                    j++
                }
                if (righe >= 2) {
                    chiude = true
                    fineFrase = i
                    ripresa = j
                }
            }

            if (chiude) {
                aggiungiFrase(risultato, testo, inizio, fineFrase)
                var prossimo = ripresa
                while (prossimo < testo.length && testo[prossimo].isWhitespace()) prossimo++
                inizio = prossimo
                i = prossimo
            } else {
                i++
            }
        }
        if (inizio < testo.length) aggiungiFrase(risultato, testo, inizio, testo.length)
        return risultato
    }

    private fun aggiungiFrase(
        destinazione: MutableList<Frase>,
        testo: String,
        da: Int,
        a: Int
    ) {
        var inizio = da
        var fine = a
        while (inizio < fine && testo[inizio].isWhitespace()) inizio++
        while (fine > inizio && testo[fine - 1].isWhitespace()) fine--
        if (fine - inizio < 2) return
        if (fine - inizio <= FRASE_MASSIMA) {
            destinazione.add(Frase(testo.substring(inizio, fine), inizio))
            return
        }
        // Frase troppo lunga per il motore vocale: la si spezza su virgole o spazi.
        var p = inizio
        while (p < fine) {
            var q = (p + FRASE_MASSIMA).coerceAtMost(fine)
            if (q < fine) {
                val taglio = testo.lastIndexOf(' ', q - 1)
                if (taglio > p + 100) q = taglio + 1
            }
            destinazione.add(Frase(testo.substring(p, q), p))
            p = q
        }
    }

    // --------------------------------------------------------------- ricerca

    private fun chiediCosaTrovare() {
        if (testoCompleto.isEmpty()) return
        val campo = EditText(this)
        campo.setSingleLine()
        campo.hint = getString(R.string.trova_suggerimento)
        campo.setText(ultimaRicerca)
        campo.setSelection(campo.text.length)

        AlertDialog.Builder(this)
            .setTitle(R.string.trova)
            .setView(campo)
            .setPositiveButton(R.string.trova_azione) { _, _ ->
                val cosa = campo.text.toString().trim()
                if (cosa.isNotEmpty()) {
                    ultimaRicerca = cosa
                    cerca(cosa, partenzaRicerca())
                }
            }
            .setNegativeButton(R.string.annulla, null)
            .show()
    }

    private fun partenzaRicerca(): Int =
        if (frasi.isEmpty()) 0 else frasi[fraseCorrente].inizio

    private fun trovaSuccessivo() {
        if (ultimaRicerca.isBlank()) {
            chiediCosaTrovare()
            return
        }
        cerca(ultimaRicerca, ultimaPosizioneTrovata + 1)
    }

    /** Cerca dalla frase corrente in avanti e, se serve, riparte dall'inizio. */
    private fun cerca(cosa: String, da: Int) {
        if (testoCompleto.isEmpty()) return
        var posizione = testoCompleto.indexOf(cosa, da.coerceAtLeast(0), ignoreCase = true)
        var dallInizio = false
        if (posizione < 0) {
            posizione = testoCompleto.indexOf(cosa, 0, ignoreCase = true)
            dallInizio = true
        }
        if (posizione < 0) {
            Toast.makeText(
                this,
                getString(R.string.non_trovato, cosa),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        ultimaPosizioneTrovata = posizione
        val indice = indiceFrasePer(posizione)
        val stavaLeggendo = inLettura
        fraseCorrente = indice
        if (stavaLeggendo) {
            avviaLettura(indice)
        } else {
            aggiornaVista()
            evidenziaTrovato(posizione, posizione + cosa.length)
        }
        if (dallInizio) {
            Toast.makeText(this, R.string.ricerca_dallinizio, Toast.LENGTH_SHORT).show()
        }
    }

    private fun evidenziaTrovato(da: Int, a: Int) {
        if (plusAttivo || sezioneMostrata < 0) return
        val base = sezioni[sezioneMostrata].inizio
        val inizio = (da - base).coerceIn(0, contenuto.length)
        val fine = (a - base).coerceIn(inizio, contenuto.length)
        if (fine <= inizio) return
        contenuto.removeSpan(spanTrovato)
        contenuto.setSpan(spanTrovato, inizio, fine, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        scorriSu(inizio)
    }

    // ----------------------------------------------------------------- menu

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_karaoke, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.azione_plus -> {
                apriPlus()
                true
            }
            R.id.azione_riparti -> {
                avviaLettura(0)
                true
            }
            R.id.azione_velocita -> {
                chiediVelocita()
                true
            }
            R.id.azione_trova -> {
                chiediCosaTrovare()
                true
            }
            R.id.azione_trova_successivo -> {
                trovaSuccessivo()
                true
            }
            R.id.azione_sezione_precedente -> {
                saltaSezione(-1)
                true
            }
            R.id.azione_sezione_successiva -> {
                saltaSezione(1)
                true
            }
            R.id.azione_chiudi -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    /** Porta la lettura alla prima frase della sezione precedente o successiva. */
    private fun saltaSezione(passo: Int) {
        if (sezioni.isEmpty() || frasi.isEmpty()) return
        val destinazione = (indiceSezione(frasi[fraseCorrente].inizio) + passo)
            .coerceIn(0, sezioni.size - 1)
        val partenza = sezioni[destinazione].inizio
        val indice = frasi.indexOfFirst { it.inizio >= partenza }
        if (indice >= 0) vaiAllaFrase(indice)
    }

    override fun onDestroy() {
        super.onDestroy()
        motore?.chiudi()
        motore = null
        esecutore.shutdown()
    }

    companion object {
        const val EXTRA_TIPO = "tipo"
        const val EXTRA_PLUS = "plus"
        const val TIPO_PDF = "pdf"
        const val TIPO_EPUB = "epub"

        private val COLORE_FRASE = 0xFFFFF7C2.toInt()
        private val COLORE_PAROLA = 0xFFFFD54F.toInt()
        private val COLORE_LETTE = 0xFFFFEB3B.toInt()
        private val COLORE_TROVATO = 0xFFB3E5FC.toInt()
        private const val SEZIONE_MASSIMA = 30000
        private const val FRASE_MASSIMA = 2500

        // Primo brano corto per partire subito, poi brani lunghi per non avere stacchi.
        private const val BRANO_PRIMO = 600
        private const val BRANO_MASSIMO = 1800
        private const val VELOCITA_MINIMA = 0.1f
        private const val VELOCITA_MASSIMA = 2.7f
    }
}
