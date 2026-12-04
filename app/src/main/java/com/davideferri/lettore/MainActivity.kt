package com.davideferri.lettore

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

enum class Formato { PDF, EPUB, SCONOSCIUTO }

class MainActivity : AppCompatActivity() {

    private val selettore =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) apri(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.openButton).setOnClickListener {
            selettore.launch(TIPI_MIME)
        }

        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) {
            intent?.data?.let { apri(it) }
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

        when (riconosci(uri)) {
            Formato.PDF -> lancia(PdfActivity::class.java, uri)
            Formato.EPUB -> lancia(EpubActivity::class.java, uri)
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
