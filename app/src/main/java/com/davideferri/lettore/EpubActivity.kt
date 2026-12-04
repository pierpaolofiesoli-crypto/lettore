package com.davideferri.lettore

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Xml
import android.view.View
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/** Mostra un ePub capitolo per capitolo in una WebView, su sfondo bianco. */
class EpubActivity : AppCompatActivity() {

    private val esecutore = Executors.newSingleThreadExecutor()
    private val principale = Handler(Looper.getMainLooper())

    private lateinit var vista: WebView
    private lateinit var etichetta: TextView
    private lateinit var stato: TextView

    private var capitoli: List<File> = emptyList()
    private var indice = 0

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_epub)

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

        esecutore.execute {
            try {
                val radice = scompatta(uri)
                val opf = File(radice, percorsoOpf(radice))
                val elenco = leggiSpine(opf)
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

    /** Estrae l'archivio in cache, rifiutando percorsi che escono dalla cartella. */
    private fun scompatta(uri: Uri): File {
        val cartella = File(cacheDir, "epub")
        cartella.deleteRecursively()
        cartella.mkdirs()
        val limite = cartella.canonicalPath + File.separator

        val flusso = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("flusso non disponibile")
        flusso.use { input ->
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var voce = zip.nextEntry
                while (voce != null) {
                    val destinazione = File(cartella, voce.name).canonicalFile
                    if (!destinazione.path.startsWith(limite)) {
                        throw SecurityException("percorso non valido nell'archivio")
                    }
                    if (voce.isDirectory) {
                        destinazione.mkdirs()
                    } else {
                        destinazione.parentFile?.mkdirs()
                        FileOutputStream(destinazione).use { output -> zip.copyTo(output) }
                    }
                    zip.closeEntry()
                    voce = zip.nextEntry
                }
            }
        }
        return cartella
    }

    /** Legge META-INF/container.xml e restituisce il percorso del file OPF. */
    private fun percorsoOpf(radice: File): String {
        val container = File(radice, "META-INF/container.xml")
        container.inputStream().use { input ->
            val analizzatore = Xml.newPullParser()
            analizzatore.setInput(input, null)
            var evento = analizzatore.eventType
            while (evento != XmlPullParser.END_DOCUMENT) {
                if (evento == XmlPullParser.START_TAG &&
                    nome(analizzatore) == "rootfile"
                ) {
                    val percorso = analizzatore.getAttributeValue(null, "full-path")
                    if (!percorso.isNullOrBlank()) return Uri.decode(percorso)
                }
                evento = analizzatore.next()
            }
        }
        throw IllegalStateException("container.xml non valido")
    }

    /** Legge manifest e spine dell'OPF e restituisce i capitoli nell'ordine di lettura. */
    private fun leggiSpine(opf: File): List<File> {
        val manifesto = HashMap<String, String>()
        val ordine = ArrayList<String>()

        opf.inputStream().use { input ->
            val analizzatore = Xml.newPullParser()
            analizzatore.setInput(input, null)
            var evento = analizzatore.eventType
            while (evento != XmlPullParser.END_DOCUMENT) {
                if (evento == XmlPullParser.START_TAG) {
                    when (nome(analizzatore)) {
                        "item" -> {
                            val id = analizzatore.getAttributeValue(null, "id")
                            val href = analizzatore.getAttributeValue(null, "href")
                            if (id != null && href != null) manifesto[id] = href
                        }
                        "itemref" -> {
                            val riferimento = analizzatore.getAttributeValue(null, "idref")
                            if (riferimento != null) ordine.add(riferimento)
                        }
                    }
                }
                evento = analizzatore.next()
            }
        }

        val base = opf.parentFile ?: cacheDir
        val risultato = ArrayList<File>()
        for (id in ordine) {
            val href = manifesto[id] ?: continue
            val file = File(base, Uri.decode(href))
            if (file.isFile) risultato.add(file)
        }
        return risultato
    }

    /** Nome del tag senza eventuale prefisso di namespace. */
    private fun nome(analizzatore: XmlPullParser): String =
        analizzatore.name?.substringAfterLast(':') ?: ""

    override fun onDestroy() {
        super.onDestroy()
        esecutore.shutdown()
    }
}
