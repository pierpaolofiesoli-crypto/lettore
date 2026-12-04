package com.davideferri.lettore

import android.content.Context
import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/** Estrazione e lettura della struttura di un ePub, senza librerie esterne. */
object ArchivioEpub {

    /** Estrae l'archivio in una cartella di cache, rifiutando percorsi che ne escono. */
    fun scompatta(context: Context, uri: Uri, nomeCartella: String): File {
        val cartella = File(context.cacheDir, nomeCartella)
        cartella.deleteRecursively()
        cartella.mkdirs()
        val limite = cartella.canonicalPath + File.separator

        val flusso = context.contentResolver.openInputStream(uri)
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
    fun percorsoOpf(radice: File): String {
        val container = File(radice, "META-INF/container.xml")
        container.inputStream().use { input ->
            val analizzatore = Xml.newPullParser()
            analizzatore.setInput(input, null)
            var evento = analizzatore.eventType
            while (evento != XmlPullParser.END_DOCUMENT) {
                if (evento == XmlPullParser.START_TAG && nome(analizzatore) == "rootfile") {
                    val percorso = analizzatore.getAttributeValue(null, "full-path")
                    if (!percorso.isNullOrBlank()) return Uri.decode(percorso)
                }
                evento = analizzatore.next()
            }
        }
        throw IllegalStateException("container.xml non valido")
    }

    /** Capitoli nell'ordine di lettura dichiarato dallo spine. */
    fun leggiSpine(opf: File): List<File> {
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

        val base = opf.parentFile ?: opf
        val risultato = ArrayList<File>()
        for (id in ordine) {
            val href = manifesto[id] ?: continue
            val file = File(base, Uri.decode(href))
            if (file.isFile) risultato.add(file)
        }
        return risultato
    }

    private fun nome(analizzatore: XmlPullParser): String =
        analizzatore.name?.substringAfterLast(':') ?: ""
}
