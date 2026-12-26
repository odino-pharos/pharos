package com.pharosapp.pharos.logic

object LeggeSalute {

    enum class Livello { INDISPENSABILE, IMPORTANTE, FACOLTATIVO }

    enum class Esito { OK, MANCA, NON_SO, NON_RICHIESTO }
    enum class Sintesi { PIENA, INCERTA, A_RISCHIO, NON_PUO_PARTIRE }

    data class Voce(val id: String, val livello: Livello, val esito: Esito)

    data class Misure(
        val posizionePrecisa: Boolean?,
        val posizioneSempre: Boolean?,
        val gpsAcceso: Boolean?,
        val consensoVpn: Boolean?,
        val sentinellaViva: Boolean?,
        val notifiche: Boolean?,
        val batteriaLibera: Boolean?,

        val risparmioAcceso: Boolean?,

        val ripartenzaOk: Boolean?,
        val attivitaFisica: Boolean?,

        val reteMobileAttiva: Boolean?,

        val avvioManuale: Boolean = false,

        val avvioAutomatico: Boolean = true,

        val risparmioSpegneGps: Boolean? = null,

        val reteQualsiasiAttiva: Boolean? = null,

        val fermataUtente: Boolean = false
    )

    data class Valutazione(
        val voci: List<Voce>,
        val sintesi: Sintesi,

        val nonServeOra: Boolean,
        val avvioManuale: Boolean
    ) {
        fun mancanti(l: Livello): List<String> = voci.filter { it.livello == l && it.esito == Esito.MANCA }.map { it.id }

        fun daAvvisare(): Set<String> = mancanti(Livello.INDISPENSABILE).toSet()
    }

    private fun e(b: Boolean?): Esito = when (b) { true -> Esito.OK; false -> Esito.MANCA; null -> Esito.NON_SO }

    fun valuta(m: Misure): Valutazione {
        val ripartenza = when {
            !m.avvioAutomatico -> Esito.NON_RICHIESTO
            m.avvioManuale -> Esito.NON_SO
            else -> when (m.ripartenzaOk) { true -> Esito.OK; false -> Esito.MANCA; null -> Esito.NON_SO }
        }

        val risparmioBlocca = m.risparmioAcceso == true && m.risparmioSpegneGps == true
        val voci = listOf(
            Voce("posizione", Livello.INDISPENSABILE, e(m.posizionePrecisa)),
            Voce("posizione_sempre", Livello.INDISPENSABILE, e(m.posizioneSempre)),
            Voce("gps", Livello.INDISPENSABILE, e(m.gpsAcceso)),
            Voce("vpn", Livello.INDISPENSABILE, e(m.consensoVpn)),
            Voce("sentinella", Livello.INDISPENSABILE,
                if (m.avvioAutomatico && !m.fermataUtente) e(m.sentinellaViva) else Esito.NON_RICHIESTO),
            Voce("notifiche", Livello.IMPORTANTE, e(m.notifiche)),
            Voce("batteria", Livello.IMPORTANTE, e(m.batteriaLibera)),

            Voce("risparmio", if (risparmioBlocca) Livello.INDISPENSABILE else Livello.IMPORTANTE, e(m.risparmioAcceso?.not())),
            Voce("ripartenza", Livello.IMPORTANTE, ripartenza),
            Voce("attivita", Livello.FACOLTATIVO, e(m.attivitaFisica))
        )
        val sintesi = when {
            voci.any { it.livello == Livello.INDISPENSABILE && it.esito == Esito.MANCA } -> Sintesi.NON_PUO_PARTIRE
            voci.any { it.livello == Livello.IMPORTANTE && it.esito == Esito.MANCA } -> Sintesi.A_RISCHIO

            voci.any { it.livello == Livello.INDISPENSABILE && it.esito == Esito.NON_SO } -> Sintesi.INCERTA
            else -> Sintesi.PIENA
        }

        return Valutazione(voci, sintesi, m.reteQualsiasiAttiva == false, m.avvioManuale)
    }

    const val SILENZIO_MS = 24L * 3600_000L

    fun daNotificare(ora: Set<String>, ultimo: Set<String>, ultimoMs: Long, adessoMs: Long): Boolean = when {
        ora.isEmpty() -> false
        ora != ultimo -> true
        ultimoMs <= 0L -> true
        adessoMs - ultimoMs < 0L -> true
        else -> adessoMs - ultimoMs >= SILENZIO_MS
    }

    const val SOGLIA_ACCENSIONI = 3

    const val ATTESA_MS = 1_200_000L

    enum class StatoAvvio { OK, BLOCCATO, ANCORA_BLOCCATO, MANUALE, NON_MISURABILE }

    fun misurabile(ascoltoAttivo: Boolean, vivoPrimaMs: Long, accensioneMs: Long, daAccensioneMs: Long): Boolean =
        ascoltoAttivo && vivoPrimaMs in 1L until (accensioneMs - 5_000L) && daAccensioneMs > ATTESA_MS

    fun contaAccensioni(precedente: Int, ripartita: Boolean): Int =
        if (ripartita) 0 else minOf(maxOf(precedente, 0) + 1, 1000)

    fun statoAvvio(misurabile: Boolean, ripartita: Boolean, conta: Int, correzioneAperta: Boolean): StatoAvvio = when {
        ripartita -> StatoAvvio.OK
        !misurabile -> StatoAvvio.NON_MISURABILE
        conta >= SOGLIA_ACCENSIONI && correzioneAperta -> StatoAvvio.MANUALE
        correzioneAperta -> StatoAvvio.ANCORA_BLOCCATO
        else -> StatoAvvio.BLOCCATO
    }
}
