package com.pharosapp.pharos.logic

import com.pharosapp.pharos.AutoStartService

object ReplicaPartenza {

    val CAMPIONE_MS   get() = AutoStartService.POLL_INTERVAL_MS
    val FINESTRA_MS   get() = AutoStartService.GPS_WINDOW_MS
    val PROROGA_MS    get() = AutoStartService.EARLY_ABORT_MS
    val PROROGA_DIST_M get() = AutoStartService.EARLY_ABORT_DIST_M
    val SOGLIA_KMH    get() = AutoStartService.CONFIRM_KMH
    val LETTURE       get() = AutoStartService.CONFIRM_HITS

    enum class Esito { IN_CORSO, CONFERMATA, PROROGATA, NON_CONFERMATA }

    data class Stato(

        val inizioMs: Long,

        val ultimoCampioneMs: Long = -1L,

        val letture: Int = 0,

        val primoFixMs: Long = -1L,

        val maxDistM: Float = 0f,
        val prorogata: Boolean = false,

        val chiusa: Esito = Esito.IN_CORSO
    ) {
        val scadenzaMs: Long get() = inizioMs + FINESTRA_MS + (if (prorogata) PROROGA_MS else 0L)
    }

    fun nuova(inizioMs: Long) = Stato(inizioMs)

    fun fix(s: Stato, now: Long, distanzaDalPrimoM: Float): Stato =
        if (s.chiusa != Esito.IN_CORSO) s
        else if (s.primoFixMs < 0L) s.copy(primoFixMs = now)
        else if (distanzaDalPrimoM.isFinite() && distanzaDalPrimoM > s.maxDistM) s.copy(maxDistM = distanzaDalPrimoM)
        else s

    fun campione(s: Stato, now: Long, velocitaKmh: Double): Stato {
        if (s.chiusa != Esito.IN_CORSO) return s
        if (velocitaKmh.isNaN()) return s
        if (s.ultimoCampioneMs >= 0L && now - s.ultimoCampioneMs < CAMPIONE_MS) return s
        val sopra = velocitaKmh >= SOGLIA_KMH
        return s.copy(ultimoCampioneMs = now, letture = s.letture + if (sopra) 1 else 0)
    }

    fun valuta(s: Stato, now: Long): Pair<Stato, Esito> {
        if (s.chiusa != Esito.IN_CORSO) return s to s.chiusa
        if (s.letture >= LETTURE) return s.copy(chiusa = Esito.CONFERMATA) to Esito.CONFERMATA
        if (now < s.scadenzaMs) return s to Esito.IN_CORSO

        val giovane = s.primoFixMs >= 0L && now - s.primoFixMs < PROROGA_MS
        val lontano = s.maxDistM >= PROROGA_DIST_M
        if (!s.prorogata && (giovane || lontano)) return s.copy(prorogata = true) to Esito.PROROGATA
        return s.copy(chiusa = Esito.NON_CONFERMATA) to Esito.NON_CONFERMATA
    }
}
