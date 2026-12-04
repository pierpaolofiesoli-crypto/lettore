package com.davideferri.lettore

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar

enum class Formato { PDF, EPUB, SCONOSCIUTO }

class MainActivity : AppCompatActivity() {

    /** Vero quando il file scelto deve aprirsi direttamente in karaoke. */
    private var versoKaraoke = false

    /** Vero quando il karaoke deve partire subito nella schermata blu. */
    private var versoPlus = false

    private val selettore =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                apri(uri)
            } else {
                versoKaraoke = false
                versoPlus = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        scostaDalleBarre(findViewById(R.id.radice))
        setSupportActionBar(findViewById<Toolbar>(R.id.toolbar))

        findViewById<Button>(R.id.openButton).setOnClickListener {
            versoKaraoke = false
            versoPlus = false
            selettore.launch(TIPI_MIME)
        }
        findViewById<Button>(R.id.openKaraokeButton).setOnClickListener {
            versoKaraoke = true
            versoPlus = false
            selettore.launch(TIPI_MIME)
        }
        findViewById<Button>(R.id.openPlusButton).setOnClickListener {
            versoKaraoke = true
            versoPlus = true
            selettore.launch(TIPI_MIME)
        }

        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) {
            intent?.data?.let { apri(it) }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_principale, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.azione_apri_karaoke -> {
                versoKaraoke = true
                versoPlus = false
                selettore.launch(TIPI_MIME)
                true
            }
            R.id.azione_apri_plus -> {
                versoKaraoke = true
                versoPlus = true
                selettore.launch(TIPI_MIME)
                true
            }
            R.id.azione_voce -> {
                startActivity(Intent(this, VoceActivity::class.java))
                true
            }
            R.id.azione_informazioni -> {
                AlertDialog.Builder(this)
                    .setTitle(R.string.informazioni)
                    .setMessage(R.string.testo_informazioni)
                    .setPositiveButton(R.string.chiudi, null)
                    .show()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun apri(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // Alcuni URI non sono persistenti: la lettura immediata funziona comunque.
        }

        val karaoke = versoKaraoke
        val plus = versoPlus
        versoKaraoke = false
        versoPlus = false

        when (riconosci(uri)) {
            Formato.PDF ->
                if (karaoke) lanciaKaraoke(uri, KaraokeActivity.TIPO_PDF, plus)
                else lancia(PdfActivity::class.java, uri)

            Formato.EPUB ->
                if (karaoke) lanciaKaraoke(uri, KaraokeActivity.TIPO_EPUB, plus)
                else lancia(EpubActivity::class.java, uri)

            Formato.SCONOSCIUTO ->
                Toast.makeText(this, R.string.unsupported_file, Toast.LENGTH_LONG).show()
        }
    }

    private fun lancia(destinazione: Class<*>, uri: Uri) {
        val intento = Intent(this, destinazione)
        intento.data = uri
        intento.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(intento)
    }

    private fun lanciaKaraoke(uri: Uri, tipo: String, plus: Boolean = false) {
        val intento = Intent(this, KaraokeActivity::class.java)
        intento.data = uri
        intento.putExtra(KaraokeActivity.EXTRA_TIPO, tipo)
        intento.putExtra(KaraokeActivity.EXTRA_PLUS, plus)
        intento.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(intento)
    }

    /** Riconosce il formato dai primi byte, non dall'estensione. */
    private fun riconosci(uri: Uri): Formato {
        val testa = ByteArray(4)
        try {
            val flusso = contentResolver.openInputStream(uri) ?: return Formato.SCONOSCIUTO
            flusso.use { input ->
                var letti = 0
                while (letti < 4) {
                    val n = input.read(testa, letti, 4 - letti)
                    if (n <= 0) break
                    letti += n
                }
                if (letti < 4) return Formato.SCONOSCIUTO
            }
        } catch (_: Exception) {
            return Formato.SCONOSCIUTO
        }

        val firma = String(testa, Charsets.ISO_8859_1)
        return when {
            firma == "%PDF" -> Formato.PDF
            testa[0] == 0x50.toByte() && testa[1] == 0x4B.toByte() -> Formato.EPUB
            else -> Formato.SCONOSCIUTO
        }
    }

    private companion object {
        val TIPI_MIME = arrayOf(
            "application/pdf",
            "application/epub+zip",
            "application/zip",
            "application/octet-stream"
        )
    }
}
