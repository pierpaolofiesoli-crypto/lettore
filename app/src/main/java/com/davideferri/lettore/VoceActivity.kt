package com.davideferri.lettore

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import java.util.concurrent.Executors

/** Scelta della voce: sintesi di sistema oppure una voce del proprio account ElevenLabs. */
class VoceActivity : AppCompatActivity() {

    private val impostazioni by lazy { ImpostazioniVoce(this) }
    private val rete = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private lateinit var interruttore: SwitchCompat
    private lateinit var campoChiave: EditText
    private lateinit var elencoVoci: Spinner
    private lateinit var stato: TextView
    private lateinit var pulsanteCarica: Button

    private var voci: List<ElevenLabs.Voce> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voce)

        scostaDalleBarre(findViewById(R.id.radice))
        val barra: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(barra)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        barra.setNavigationOnClickListener { finish() }

        interruttore = findViewById(R.id.interruttoreEleven)
        campoChiave = findViewById(R.id.campoChiave)
        elencoVoci = findViewById(R.id.elencoVoci)
        stato = findViewById(R.id.stato)
        pulsanteCarica = findViewById(R.id.pulsanteCarica)

        campoChiave.setText(impostazioni.chiave)
        interruttore.isChecked = impostazioni.usaElevenLabs
        aggiornaAbilitazioni(interruttore.isChecked)
        interruttore.setOnCheckedChangeListener { _: CompoundButton, attivo: Boolean ->
            aggiornaAbilitazioni(attivo)
        }

        if (impostazioni.nomeVoce.isNotBlank()) {
            stato.text = getString(R.string.voce_scelta, impostazioni.nomeVoce)
        }

        pulsanteCarica.setOnClickListener { caricaVoci() }
        findViewById<Button>(R.id.pulsanteSalva).setOnClickListener { salva() }
    }

    private fun aggiornaAbilitazioni(attivo: Boolean) {
        campoChiave.isEnabled = attivo
        pulsanteCarica.isEnabled = attivo
        elencoVoci.isEnabled = attivo && voci.isNotEmpty()
    }

    private fun caricaVoci() {
        val chiave = campoChiave.text.toString().trim()
        if (chiave.isEmpty()) {
            Toast.makeText(this, R.string.manca_chiave, Toast.LENGTH_SHORT).show()
            return
        }
        pulsanteCarica.isEnabled = false
        stato.setText(R.string.caricamento_voci)
        rete.execute {
            try {
                val trovate = ElevenLabs.voci(chiave)
                principale.post { mostraVoci(trovate) }
            } catch (errore: Exception) {
                val messaggio = errore.message ?: getString(R.string.voce_errore)
                principale.post {
                    pulsanteCarica.isEnabled = true
                    stato.text = messaggio
                }
            }
        }
    }

    private fun mostraVoci(trovate: List<ElevenLabs.Voce>) {
        pulsanteCarica.isEnabled = true
        voci = trovate
        if (trovate.isEmpty()) {
            stato.setText(R.string.nessuna_voce)
            elencoVoci.isEnabled = false
            return
        }
        val adattatore = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            trovate.map { it.nome }
        )
        elencoVoci.adapter = adattatore
        elencoVoci.isEnabled = true
        elencoVoci.visibility = View.VISIBLE
        val precedente = trovate.indexOfFirst { it.id == impostazioni.voceId }
        if (precedente >= 0) elencoVoci.setSelection(precedente)
        stato.text = getString(R.string.voci_caricate, trovate.size)
    }

    private fun salva() {
        val attivo = interruttore.isChecked
        val chiave = campoChiave.text.toString().trim()

        if (attivo && chiave.isEmpty()) {
            Toast.makeText(this, R.string.manca_chiave, Toast.LENGTH_SHORT).show()
            return
        }

        val posizione = elencoVoci.selectedItemPosition
        val scelta = voci.getOrNull(posizione)
        if (attivo && scelta == null && impostazioni.voceId.isBlank()) {
            Toast.makeText(this, R.string.manca_voce, Toast.LENGTH_LONG).show()
            return
        }

        impostazioni.chiave = chiave
        if (scelta != null) {
            impostazioni.voceId = scelta.id
            impostazioni.nomeVoce = scelta.nome
        }
        impostazioni.usaElevenLabs = attivo

        Toast.makeText(this, R.string.salvato, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        rete.shutdown()
    }
}
