package com.davideferri.lettore

import android.view.View
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Da Android 15 le app disegnano sotto la barra di stato e quella di navigazione.
 * Senza questo scostamento la barra del titolo finirebbe sotto l'orologio e i suoi
 * pulsanti sarebbero in parte inservibili.
 */
fun scostaDalleBarre(vista: View) {
    ViewCompat.setOnApplyWindowInsetsListener(vista) { bersaglio, insiemi ->
        val barre = insiemi.getInsets(WindowInsetsCompat.Type.systemBars())
        bersaglio.setPadding(barre.left, barre.top, barre.right, barre.bottom)
        insiemi
    }
}

/** Mostra o nasconde le barre di sistema: serve allo schermo pieno del Karaoke Plus. */
fun barreDiSistema(finestra: Window, mostra: Boolean) {
    val controllore = WindowCompat.getInsetsController(finestra, finestra.decorView)
    if (mostra) {
        controllore.show(WindowInsetsCompat.Type.systemBars())
    } else {
        controllore.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controllore.hide(WindowInsetsCompat.Type.systemBars())
    }
}
