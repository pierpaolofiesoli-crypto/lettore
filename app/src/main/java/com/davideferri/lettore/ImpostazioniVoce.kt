package com.davideferri.lettore

import android.content.Context

/** Preferenze della voce, salvate solo nello spazio privato dell'app. */
class ImpostazioniVoce(context: Context) {

    private val memoria =
        context.applicationContext.getSharedPreferences("voce", Context.MODE_PRIVATE)

    var chiave: String
        get() = memoria.getString("chiave", "") ?: ""
        set(valore) = memoria.edit().putString("chiave", valore.trim()).apply()

    var voceId: String
        get() = memoria.getString("voce_id", "") ?: ""
        set(valore) = memoria.edit().putString("voce_id", valore).apply()

    var nomeVoce: String
        get() = memoria.getString("nome_voce", "") ?: ""
        set(valore) = memoria.edit().putString("nome_voce", valore).apply()

    var usaElevenLabs: Boolean
        get() = memoria.getBoolean("usa_eleven", false)
        set(valore) = memoria.edit().putBoolean("usa_eleven", valore).apply()

    /** Vero solo se ElevenLabs è attivo e completamente configurato. */
    val elevenPronto: Boolean
        get() = usaElevenLabs && chiave.isNotBlank() && voceId.isNotBlank()

    /** Cambia quando cambia qualcosa che richiede di ricostruire il motore vocale. */
    fun firma(): String =
        if (elevenPronto) "eleven:$voceId:${chiave.length}" else "sistema"
}
