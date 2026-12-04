package com.davideferri.lettore

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

/**
 * Ricava il testo leggibile da un PDF o da un ePub.
 * Le tabelle non vengono scartate: le celle diventano testo separato da tabulazioni
 * e ogni riga della tabella finisce a capo, così la voce le legge nell'ordine.
 */
object EstrattoreTesto {

    fun daPdf(context: Context, uri: Uri): String {
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
        } catch (_: Throwable) {
            // le risorse dei font servono solo in alcuni casi: si procede comunque
        }
        val flusso = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("flusso non disponibile")
        flusso.use { input ->
            PDDocument.load(input).use { documento ->
                val estrattore = PDFTextStripper()
                estrattore.sortByPosition = true
                estrattore.paragraphStart = ""
                return normalizza(estrattore.getText(documento))
            }
        }
    }

    fun daEpub(context: Context, uri: Uri): String {
        val radice = ArchivioEpub.scompatta(context, uri, "epub-karaoke")
        val opf = java.io.File(radice, ArchivioEpub.percorsoOpf(radice))
        val capitoli = ArchivioEpub.leggiSpine(opf)
        val costruttore = StringBuilder()
        for (capitolo in capitoli) {
            val testo = daHtml(capitolo.readText(Charsets.UTF_8))
            if (testo.isNotBlank()) {
                costruttore.append(testo).append("\n\n")
            }
        }
        return normalizza(costruttore.toString())
    }

    /** Converte un XHTML in testo semplice conservando l'ordine delle celle di tabella. */
    fun daHtml(html: String): String {
        var t = SCRIPT_STILE.replace(html, " ")
        t = INTERRUZIONE.replace(t, "\n")
        t = CELLA.replace(t, "\t")
        t = RIGA_TABELLA.replace(t, "\n")
        t = BLOCCO.replace(t, "\n\n")
        t = TAG.replace(t, "")
        t = entita(t)
        return t
    }

    private fun normalizza(testo: String): String {
        var t = testo.replace("\r\n", "\n").replace('\r', '\n')
        t = SPAZI_FINE_RIGA.replace(t, "\n")
        t = RIGHE_VUOTE.replace(t, "\n\n")
        return t.trim()
    }

    private fun entita(s: String): String {
        var t = s
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&mdash;", "\u2014")
            .replace("&ndash;", "\u2013")
            .replace("&hellip;", "\u2026")
            .replace("&laquo;", "\u00ab")
            .replace("&raquo;", "\u00bb")
            .replace("&rsquo;", "\u2019")
            .replace("&lsquo;", "\u2018")
            .replace("&ldquo;", "\u201c")
            .replace("&rdquo;", "\u201d")
        t = DECIMALE.replace(t) { trovato ->
            val codice = trovato.groupValues[1].toIntOrNull()
            if (codice != null && codice in 1..0x10FFFF) Char(codice).toString() else ""
        }
        t = ESADECIMALE.replace(t) { trovato ->
            val codice = trovato.groupValues[1].toIntOrNull(16)
            if (codice != null && codice in 1..0x10FFFF) Char(codice).toString() else ""
        }
        return t.replace("&amp;", "&")
    }

    private val SCRIPT_STILE = Regex(
        "<(script|style)[^>]*>.*?</\\1>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val INTERRUZIONE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val CELLA = Regex("</(td|th)>", RegexOption.IGNORE_CASE)
    private val RIGA_TABELLA = Regex("</tr>", RegexOption.IGNORE_CASE)
    private val BLOCCO = Regex(
        "</(p|div|li|h1|h2|h3|h4|h5|h6|table|caption|section|article|blockquote)>",
        RegexOption.IGNORE_CASE
    )
    private val TAG = Regex("<[^>]*>", RegexOption.DOT_MATCHES_ALL)
    private val SPAZI_FINE_RIGA = Regex("[ \\t]+\n")
    private val RIGHE_VUOTE = Regex("\n{3,}")
    private val DECIMALE = Regex("&#(\\d+);")
    private val ESADECIMALE = Regex("&#x([0-9a-fA-F]+);")
}
