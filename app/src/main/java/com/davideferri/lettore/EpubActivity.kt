package com.davideferri.lettore

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import java.io.File
import java.util.concurrent.Executors

/** Mostra un ePub capitolo per capitolo in una WebView, su sfondo bianco. */
class EpubActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private lateinit var vista: WebView
    private lateinit var etichetta: TextView
    private lateinit var stato: TextView

    private var capitoli: List<File> = emptyList()
    private var indice = 0
    private var origine: Uri? = null

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_epub)

        scostaDalleBarre(findViewById(R.id.radice))

        val barra: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(barra)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        barra.setNavigationOnClickListener { finish() }

        vista = findViewById(R.id.webView)
        etichetta = findViewById(R.id.label)
        stato = findViewById(R.id.status)

        vista.setBackgroundColor(Color.WHITE)
        vista.settings.javaScriptEnabled = false
        vista.settings.allowFileAccess = true
        vista.settings.allowFileAccessFromFileURLs = true
        vista.settings.textZoom = 100

        findViewById<Button>(R.id.previous).setOnClickListener { mostra(indice - 1) }
        findViewById<Button>(R.id.next).setOnClickListener { mostra(indice + 1) }

        val uri = intent?.data
        if (uri == null) {
            finish()
            return
        }
        origine = uri

        esecutore.execute {
            try {
                val radice = ArchivioEpub.scompatta(this, uri, "epub")
                val opf = File(radice, ArchivioEpub.percorsoOpf(radice))
                val elenco = ArchivioEpub.leggiSpine(opf)
                if (elenco.isEmpty()) throw IllegalStateException("nessun capitolo")
                principale.post {
                    capitoli = elenco
                    stato.visibility = View.GONE
                    mostra(0)
                }
            } catch (_: Exception) {
                principale.post { stato.setText(R.string.error_open) }
            }
        }
    }

    private fun mostra(destinazione: Int) {
        if (capitoli.isEmpty()) return
        indice = destinazione.coerceIn(0, capitoli.size - 1)
        vista.loadUrl(Uri.fromFile(capitoli[indice]).toString())
        etichetta.text = getString(R.string.position, indice + 1, capitoli.size)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_lettore, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.azione_karaoke -> {
                val uri = origine
                if (uri != null) {
                    val intento = Intent(this, KaraokeActivity::class.java)
                    intento.data = uri
                    intento.putExtra(KaraokeActivity.EXTRA_TIPO, KaraokeActivity.TIPO_EPUB)
                    intento.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(intento)
                }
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
        esecutore.shutdown()
    }
}
