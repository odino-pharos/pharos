package com.pharosapp.pharos.logic

object PharosParacadute {

    data class Motore(

        val raValidate: Boolean,

        val seqVeicolo: Long,

        val seqNonVeicolo: Long,

        val veicoloDiFilaMs: Long = Long.MAX_VALUE
    )

    data class Stato(

        val attivo: Boolean = false,

        val tettoDaMs: Long = 0L,

        val contrariaDaMs: Long = 0L,

        val seqVeicoloVisto: Long = 0L,
        val seqNonVeicoloVisto: Long = 0L
    )

    enum class Evento { NESSUNO, ENTRA, ESCE, CONTRARIA_VISTA, CONTRARIA_AZZERATA, CHIUDI_CONTO, CHIUDI_TETTO,

        VEICOLO_BREVE }

    data class Esito(
        val stato: Stato,
        val evento: Evento,

        val chiudi: Boolean,

        val restantiMs: Long,

        val ripartenza: Boolean = false
    )

    fun ereditato(daMs: Long, now: Long, durataMs: Long, veicoloMinMs: Long, margineGiaDatoPerMs: Long = 0L): Long? {
        if (daMs !in 1L..now || now - daMs >= durataMs) return null
        val margine = if (daMs == margineGiaDatoPerMs) 0L else (2 * veicoloMinMs).coerceIn(0L, durataMs)
        return maxOf(daMs, now - (durataMs - margine))
    }

    fun giro(prima: Stato, gpsPerso: Boolean, inSessione: Boolean, m: Motore,
             now: Long, contoMs: Long, tettoMs: Long, fermoDaMs: Long = 0L,
             veicoloMinMs: Long = 0L, contoGiaDaMs: Long = 0L, margineGiaDatoPerMs: Long = 0L): Esito {
        val regime = gpsPerso && inSessione && m.raValidate
        if (!regime) {

            return Esito(Stato(), if (prima.attivo) Evento.ESCE else Evento.NESSUNO, false, -1L)
        }
        var s = if (prima.attivo) prima

                else Stato(attivo = true, tettoDaMs = ereditato(fermoDaMs, now, tettoMs, veicoloMinMs) ?: now,
                           contrariaDaMs = ereditato(contoGiaDaMs, now, contoMs, veicoloMinMs, margineGiaDatoPerMs) ?: 0L,
                           seqVeicoloVisto = m.seqVeicolo, seqNonVeicoloVisto = m.seqNonVeicolo)
        var ev = if (prima.attivo) Evento.NESSUNO else Evento.ENTRA

        var ripartenza = false
        val nuovoVeicolo = m.seqVeicolo > s.seqVeicoloVisto
        val nuovoContrario = m.seqNonVeicolo > s.seqNonVeicoloVisto
        if (nuovoVeicolo || nuovoContrario) {

            val ultimoEVeicolo = m.seqVeicolo > m.seqNonVeicolo
            if (ultimoEVeicolo && m.veicoloDiFilaMs < veicoloMinMs) {

                if (nuovoContrario && s.contrariaDaMs == 0L) { s = s.copy(contrariaDaMs = now); ev = Evento.CONTRARIA_VISTA }
                else if (s.contrariaDaMs != 0L && ev == Evento.NESSUNO) ev = Evento.VEICOLO_BREVE

                if (nuovoVeicolo) s = s.copy(tettoDaMs = now)
            } else if (ultimoEVeicolo) {
                if (s.contrariaDaMs != 0L) ev = Evento.CONTRARIA_AZZERATA

                s = s.copy(contrariaDaMs = 0L, tettoDaMs = now)
                ripartenza = true
            } else if (s.contrariaDaMs == 0L) {
                s = s.copy(contrariaDaMs = now)
                ev = Evento.CONTRARIA_VISTA
            }
            s = s.copy(seqVeicoloVisto = m.seqVeicolo, seqNonVeicoloVisto = m.seqNonVeicolo)
        }

        if (now - s.tettoDaMs >= tettoMs) return Esito(s, Evento.CHIUDI_TETTO, true, 0L, ripartenza)

        val restaTetto = tettoMs - (now - s.tettoDaMs)
        if (s.contrariaDaMs != 0L) {
            val resta = contoMs - (now - s.contrariaDaMs)
            if (resta <= 0L) return Esito(s, Evento.CHIUDI_CONTO, true, 0L, ripartenza)
            return Esito(s, ev, false, minOf(resta, restaTetto), ripartenza)
        }
        return Esito(s, ev, false, restaTetto, ripartenza)
    }
}
