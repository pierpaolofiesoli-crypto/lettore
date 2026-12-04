package com.davideferri.lettore

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** Mostra un PDF come sequenza di pagine renderizzate, su sfondo bianco. */
class PdfActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())
    private val lucchetto = Any()

    private var descrittore: ParcelFileDescriptor? = null
    private var lettore: PdfRenderer? = null

    private lateinit var elenco: RecyclerView
    private lateinit var stato: TextView
    private var origine: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf)

        scostaDalleBarre(findViewById(R.id.radice))

        val barra: Toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(barra)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        barra.setNavigationOnClickListener { finish() }

        elenco = findViewById(R.id.pageList)
        stato = findViewById(R.id.status)
        elenco.layoutManager = LinearLayoutManager(this)
        elenco.setHasFixedSize(false)

        val uri = intent?.data
        if (uri == null) {
            finish()
            return
        }
        origine = uri

        esecutore.execute {
            try {
                val copia = copiaInCache(uri)
                val fd = ParcelFileDescriptor.open(copia, ParcelFileDescriptor.MODE_READ_ONLY)
                val nuovo = PdfRenderer(fd)
                val pagine = nuovo.pageCount
                principale.post {
                    descrittore = fd
                    lettore = nuovo
                    stato.visibility = View.GONE
                    elenco.adapter = AdattatorePagine(pagine)
                }
            } catch (_: Exception) {
                principale.post { stato.setText(R.string.error_open) }
            }
        }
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
                    intento.putExtra(KaraokeActivity.EXTRA_TIPO, KaraokeActivity.TIPO_PDF)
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

    private fun copiaInCache(uri: Uri): File {
        val destinazione = File(cacheDir, "documento.pdf")
        val flusso = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("flusso non disponibile")
        flusso.use { input ->
            FileOutputStream(destinazione).use { output -> input.copyTo(output) }
        }
        return destinazione
    }

    private fun disegna(indice: Int, larghezza: Int): Bitmap? {
        val corrente = lettore ?: return null
        return try {
            synchronized(lucchetto) {
                corrente.openPage(indice).use { pagina ->
                    val scala = larghezza.toFloat() / pagina.width.toFloat()
                    val altezza = (pagina.height * scala).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(larghezza, altezza, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    pagina.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        esecutore.execute {
            synchronized(lucchetto) {
                try {
                    lettore?.close()
                    descrittore?.close()
                } catch (_: Exception) {
                    // niente da fare in chiusura
                }
            }
        }
        esecutore.shutdown()
    }

    private inner class AdattatorePagine(private val totale: Int) :
        RecyclerView.Adapter<SupportoPagina>() {

        override fun getItemCount() = totale

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SupportoPagina {
            val vista = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_pdf_page, parent, false)
            return SupportoPagina(vista)
        }

        override fun onBindViewHolder(holder: SupportoPagina, position: Int) {
            holder.mostra(position)
        }
    }

    private inner class SupportoPagina(vista: View) : RecyclerView.ViewHolder(vista) {

        private val immagine: ImageView = vista.findViewById(R.id.pageImage)

        fun mostra(indice: Int) {
            immagine.setImageBitmap(null)
            immagine.tag = indice
            val larghezza =
                if (elenco.width > 0) elenco.width else resources.displayMetrics.widthPixels
            esecutore.execute {
                val bitmap = disegna(indice, larghezza) ?: return@execute
                principale.post {
                    if (immagine.tag == indice) immagine.setImageBitmap(bitmap)
                }
            }
        }
    }
}
